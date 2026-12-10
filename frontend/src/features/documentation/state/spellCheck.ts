import { Extension } from '@tiptap/core'
import type { Node as ProseMirrorNode } from '@tiptap/pm/model'
import { Plugin, PluginKey, type EditorState, type Transaction } from '@tiptap/pm/state'
import { Decoration, DecorationSet, type EditorView } from '@tiptap/pm/view'
import {
  MatchCache,
  SPELL_CACHE_MAX,
  SPELL_CONCURRENCY,
  SPELL_PAUSE_MS,
  SPELL_REQUEST_MAX,
  SPELL_REQUEST_TIMEOUT_MS,
  SPELL_RETRY_MS,
  batchesOf,
  spellKey,
  spellScheduler,
  splitText,
  type SpellBatch,
  type SpellCategory,
  type SpellCheckFn,
  type SpellClient,
  type SpellMatch,
  type SpellOutcome,
} from './spellScheduler'

// the constants, the cache and the batches moved to the shared scheduler; they stay importable from here
export { MatchCache, SPELL_CACHE_MAX, SPELL_CONCURRENCY, SPELL_PAUSE_MS, SPELL_REQUEST_MAX, SPELL_REQUEST_TIMEOUT_MS, SPELL_RETRY_MS, batchesOf }
export type { SpellCategory, SpellMatch, SpellOutcome }

// The spell checking of the chapter editor (design D6 and D7 of us-082-spell-checking; US-082, REQ-080): a ProseMirror
// plugin that sends the text blocks of the chapter to the LanguageTool check of the backend 500 ms after the last change
// and underlines the matches by category (spelling, grammar, style). The browser checks the root of the editor by itself
// (`spellcheck` and `lang`, set by this plugin); this plugin adds what LanguageTool finds and never removes the browser check.

/** What the editor gives the plugin. */
export interface SpellCheckOptions {
  /** the check is sent: the editor is editable, the instance offers LanguageTool and the person switched it on */
  active: () => boolean
  /** the check of the browser: the person switched the spell checking on */
  browser: () => boolean
  /** the language of the check, also the `lang` of the editor root */
  language: () => string
  /** whether style matches are underlined */
  styleHints: () => boolean
  /** one request; it must end when the signal aborts */
  check: SpellCheckFn
  /** the indicator of the toolbar: `true` after a failure, `false` after the next answer */
  onFailure: (failed: boolean) => void
  /** the popover at a match; `undefined` closes it */
  onSuggest: (state: SpellSuggestionState | undefined) => void
}

/** What the popover shows. */
export interface SpellSuggestionState {
  category: SpellCategory
  message: string
  suggestions: string[]
  /** the position of the match in viewport coordinates */
  rect: { left: number; bottom: number } | undefined
  /** replaces the text of the match, only if it is still the text that was checked */
  apply: (suggestion: string) => boolean
  /** drops this match until its block changes */
  ignore: () => void
  close: () => void
}

/** What the component calls after a setting changed. */
export interface SpellCheckHandle {
  /** sends the blocks again soon (the language, the capability or the switch changed) */
  recheck: () => void
  /** draws the underlines and the attributes of the root again (the style hints or the switch changed) */
  refresh: () => void
}

interface Block {
  text: string
  /** the document position of every character of `text` */
  positions: number[]
  /** the ranges of `text` that are never checked: mentions, references, inline code, URLs as link text */
  masks: [number, number][]
}

interface Unit {
  key: string
  text: string
  block: Block
  /** the offset of the unit in the text of its block */
  offset: number
}

interface Decorated {
  from: number
  to: number
  /** the text that was checked there */
  original: string
  match: SpellMatch
  ignoreKey: string
}

const PLUGIN_KEY = new PluginKey<DecorationSet>('oeaSpellCheck')
const INLINE_ATOMS = ['entityMention', 'chapterReference']
const UNTURNED_REFERENCE = /\[\[.*?(?:\]\]|$)|\{\{.*?(?:\}\}|$)/gs

/** The text blocks of the document: no code blocks (Mermaid, PlantUML, Draw.io, plain code). */
export function collectBlocks(doc: ProseMirrorNode): Block[] {
  const blocks: Block[] = []
  doc.descendants((node, position) => {
    if (node.type.name === 'codeBlock') return false
    if (!node.isTextblock) return true
    blocks.push(blockOf(node, position + 1))
    return false
  })
  return blocks
}

function blockOf(node: ProseMirrorNode, start: number): Block {
  let text = ''
  const positions: number[] = []
  const masks: [number, number][] = []
  const add = (value: string, position: (index: number) => number, masked: boolean) => {
    if (masked && value.length > 0) masks.push([text.length, text.length + value.length])
    for (let index = 0; index < value.length; index++) positions.push(position(index))
    text += value
  }
  node.forEach((child, offset) => {
    const at = start + offset
    if (child.isText) {
      const value = child.text ?? ''
      const code = child.marks.some((mark) => mark.type.name === 'code')
      const link = child.marks.find((mark) => mark.type.name === 'link')
      const url = link !== undefined && String(link.attrs.href ?? '').trim() === value.trim()
      add(value, (index) => at + index, code || url)
    } else if (child.type.name === 'hardBreak') {
      add('\n', () => at, false)
    } else if (INLINE_ATOMS.includes(child.type.name)) {
      add(String(child.attrs.name ?? ''), () => at, true)
    } else {
      add(' ', () => at, true)
    }
  })
  for (const match of text.matchAll(UNTURNED_REFERENCE)) {
    masks.push([match.index, match.index + match[0].length])
  }
  return { text, positions, masks }
}

/** The units of the blocks: a block longer than the request limit is cut into pieces at the last whitespace before it. */
export function unitsOf(blocks: Block[], language: string): Unit[] {
  return blocks.flatMap((block) => splitText(block.text).map((piece) => ({ key: spellKey(language, piece.text), text: piece.text, block, offset: piece.offset })))
}

/** The decoration of a match, with the data the popover needs. */
function decorate(decorated: Decorated): Decoration {
  return Decoration.inline(
    decorated.from,
    decorated.to,
    { class: `oea-spell oea-spell-${decorated.match.category}`, 'data-spell-category': decorated.match.category },
    { spell: decorated },
  )
}

/** Removes the decorations of the blocks that a transaction changed: their text is not the checked text any more. */
function prune(set: DecorationSet, transaction: Transaction): DecorationSet {
  let result = set
  transaction.mapping.maps.forEach((map, index) => {
    const rest = transaction.mapping.slice(index + 1)
    map.forEach((_oldStart, _oldEnd, newStart, newEnd) => {
      const from = Math.min(rest.map(newStart, -1), transaction.doc.content.size)
      const to = Math.min(rest.map(newEnd, 1), transaction.doc.content.size)
      const first = transaction.doc.resolve(from)
      const last = transaction.doc.resolve(Math.max(from, to))
      const start = first.parent.isTextblock ? first.start(first.depth) : from
      const end = last.parent.isTextblock ? last.end(last.depth) : to
      result = result.remove(result.find(start, end))
    })
  })
  return result
}

/**
 * The extension of the spell checking. `handle` lets the editor tell the plugin that a setting changed; the
 * underlines follow from the answers of `options.check`.
 */
export function spellCheckExtension(options: SpellCheckOptions): { extension: Extension; handle: SpellCheckHandle } {
  const cache = spellScheduler.cache
  const ignored = new Set<string>()
  let view: EditorView | undefined
  let timer: ReturnType<typeof setTimeout> | undefined
  const client: SpellClient = spellScheduler.client(options.check, (failed) => options.onFailure(failed))
  let open = false

  const schedule = (delay: number) => {
    clearTimeout(timer)
    timer = setTimeout(() => void pass(), delay)
  }

  const close = () => {
    if (open) {
      open = false
      options.onSuggest(undefined)
    }
  }

  /** The decorations of the current document from the cache. */
  function render() {
    if (!view || view.isDestroyed) return
    const state = view.state
    const language = options.language()
    const decorations: Decoration[] = []
    if (options.active()) {
      for (const unit of unitsOf(collectBlocks(state.doc), language)) {
        const matches = cache.get(unit.key)
        if (!matches) continue
        for (const match of matches) {
          if (match.category === 'style' && !options.styleHints()) continue
          const from = unit.offset + match.offset
          const to = from + match.length
          if (unit.block.masks.some(([maskFrom, maskTo]) => from < maskTo && to > maskFrom)) continue
          const ignoreKey = `${unit.key}\u0000${match.offset}\u0000${match.length}`
          if (ignored.has(ignoreKey)) continue
          decorations.push(
            decorate({
              from: unit.block.positions[from]!,
              to: unit.block.positions[to - 1]! + 1,
              original: unit.text.slice(match.offset, match.offset + match.length),
              match,
              ignoreKey,
            }),
          )
        }
      }
    }
    view.dispatch(state.tr.setMeta(PLUGIN_KEY, DecorationSet.create(state.doc, decorations)).setMeta('addToHistory', false))
  }

  async function pass() {
    client.abort()
    if (!view || view.isDestroyed) return
    if (!options.active()) {
      render()
      return
    }
    const wait = spellScheduler.retryIn()
    if (wait > 0) {
      schedule(wait)
      return
    }
    const language = options.language()
    const units = unitsOf(collectBlocks(view.state.doc), language)
    const pending = new Map<string, Unit>()
    for (const unit of units) {
      if (!cache.has(unit.key) && !pending.has(unit.key)) pending.set(unit.key, unit)
    }
    render()
    if (pending.size === 0) return
    await client.run(batchesOf([...pending.values()]) as SpellBatch[], language, render)
  }

  /** The decoration the position touches, if any. */
  function decorationAt(state: EditorState, position: number): Decoration | undefined {
    return PLUGIN_KEY.getState(state)?.find(position, position).find((decoration) => decoration.spec.spell !== undefined)
  }

  function suggest(editorView: EditorView, decoration: Decoration): void {
    const spell = decoration.spec.spell as Decorated
    let rect: { left: number; bottom: number } | undefined
    try {
      const box = editorView.coordsAtPos(spell.from)
      rect = { left: box.left, bottom: box.bottom }
    } catch {
      rect = undefined
    }
    open = true
    options.onSuggest({
      category: spell.match.category,
      message: spell.match.message,
      suggestions: spell.match.suggestions,
      rect,
      apply: (suggestion) => {
        const current = editorView.state.doc.textBetween(spell.from, spell.to, '\n', '\n')
        // the text changed since it was checked: nothing is replaced
        if (current !== spell.original) return false
        editorView.dispatch(editorView.state.tr.insertText(suggestion, spell.from, spell.to))
        close()
        editorView.focus()
        return true
      },
      ignore: () => {
        ignored.add(spell.ignoreKey)
        close()
        render()
      },
      close,
    })
  }

  const extension = Extension.create({
    name: 'oeaSpellCheck',
    addKeyboardShortcuts() {
      return {
        'Mod-.': () => {
          const editorView = this.editor.view
          const decoration = decorationAt(editorView.state, editorView.state.selection.head)
          if (!decoration) return false
          suggest(editorView, decoration)
          return true
        },
      }
    },
    addProseMirrorPlugins() {
      return [
        new Plugin<DecorationSet>({
          key: PLUGIN_KEY,
          state: {
            init: () => DecorationSet.empty,
            apply(transaction, set) {
              const replaced = transaction.getMeta(PLUGIN_KEY) as DecorationSet | undefined
              if (replaced) return replaced
              return transaction.docChanged ? prune(set.map(transaction.mapping, transaction.doc), transaction) : set
            },
          },
          props: {
            decorations: (state) => PLUGIN_KEY.getState(state),
            attributes: () => ({ spellcheck: options.browser() ? 'true' : 'false', lang: options.language() }),
            // a click on an underline; the event of the DOM is used, as ProseMirror's own click handling depends on the selection
            handleDOMEvents: {
              click: (editorView, event) => {
                const target = event.target instanceof Element ? event.target.closest('.oea-spell') : null
                const decoration = target ? decorationAt(editorView.state, editorView.posAtDOM(target, 0)) : undefined
                if (decoration) suggest(editorView, decoration)
                else close()
                return false
              },
            },
          },
          view: (editorView) => {
            view = editorView
            schedule(SPELL_PAUSE_MS)
            return {
              update: (updated, previous) => {
                if (!previous.doc.eq(updated.state.doc)) {
                  close()
                  schedule(SPELL_PAUSE_MS)
                }
              },
              destroy: () => {
                clearTimeout(timer)
                client.dispose()
                close()
                view = undefined
              },
            }
          },
        }),
      ]
    },
  })

  return {
    extension,
    handle: {
      recheck: () => schedule(0),
      refresh: () => {
        if (view && !view.isDestroyed) {
          // an empty transaction draws the attributes of the root again
          view.dispatch(view.state.tr.setMeta('addToHistory', false))
          render()
        }
      },
    },
  }
}

