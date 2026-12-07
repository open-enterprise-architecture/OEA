import { Extension, Node, type Editor, type Range } from '@tiptap/core'
import { PluginKey } from '@tiptap/pm/state'
import Suggestion from '@tiptap/suggestion'
import {
  CHAPTER_REFERENCE_AT_START,
  chapterReferenceText,
  referenceName,
  suggestChapters,
  targetsByReference,
  type ChapterReferenceTarget,
} from '../../../shared/state/chapterReference'

// The chapter cross-reference in the editor (design D1 and D2 of us-131-chapter-cross-references; US-131, REQ-134): an
// inline atom node `chapterReference` that reads and writes `{{name#chapter:<referenceId>}}` unchanged, and the
// suggestion that `{{` opens: the chapters of the open document, searchable by title and alias. In a code block, and in
// inline code, a selection inserts the plain title instead of the node.

/** What the page gives the editor: the chapters of the shown document and the texts of the node. */
export interface ChapterReferenceOptions {
  /** the chapters of the open document in the order of the tree */
  targets: () => ChapterReferenceTarget[]
  /** the text of the node whose chapter is gone */
  deleted: () => string
}

/** What the list under the cursor shows; `undefined` closes it. */
export interface ChapterSuggestionState {
  items: ChapterReferenceTarget[]
  selected: number
  /** the position of the cursor in viewport coordinates */
  rect: { left: number; bottom: number } | undefined
  choose: (target: ChapterReferenceTarget) => void
}

/** The node views of an editor, to show the current titles again after the chapters changed. */
export interface ChapterReferenceHandle {
  refresh: () => void
}

/** Whether the cursor is in code: a code block or inline code. */
export function inCode(editor: Editor): boolean {
  return editor.isActive('codeBlock') || editor.isActive('code')
}

/** Inserts the reference of the chapter in place of the typed range, or its plain title in code. */
export function insertReference(editor: Editor, range: Range, target: ChapterReferenceTarget) {
  const content = inCode(editor)
    ? { type: 'text', text: target.title }
    : { type: 'chapterReference', attrs: { referenceId: target.referenceId, name: referenceName(target.title) } }
  editor.chain().focus().deleteRange(range).insertContent(content).run()
}

/**
 * The extensions of the chapter references: the node and the `{{` suggestion. `onSuggestion` receives the state of the
 * list, or `undefined` when it closes. The handle refreshes the titles shown by the nodes.
 */
export function chapterReferenceExtensions(
  options: ChapterReferenceOptions,
  onSuggestion: (state: ChapterSuggestionState | undefined) => void,
): { extensions: [Node, Extension]; handle: ChapterReferenceHandle } {
  const views = new Set<() => void>()

  const node = Node.create({
    name: 'chapterReference',
    group: 'inline',
    inline: true,
    atom: true,
    selectable: true,
    addAttributes() {
      return { referenceId: { default: '' }, name: { default: '' } }
    },
    parseHTML() {
      return [{ tag: 'span[data-chapter-reference]' }]
    },
    renderHTML({ node: reference }) {
      return ['span', { 'data-chapter-reference': reference.attrs.referenceId }, reference.attrs.name]
    },
    // the node view shows the current title of the chapter; the node keeps the name of the source
    addNodeView() {
      return ({ node: initial }) => {
        const dom = document.createElement('span')
        dom.setAttribute('data-testid', 'chapter-reference')
        dom.contentEditable = 'false'
        let current = initial
        const render = () => {
          const target = targetsByReference(options.targets()).get(String(current.attrs.referenceId).toLowerCase())
          dom.textContent = target ? target.title : options.deleted()
          dom.className = target
            ? 'rounded bg-elevated px-1 text-primary'
            : 'rounded bg-elevated px-1 text-error'
          dom.dataset.resolved = target ? 'true' : 'false'
        }
        views.add(render)
        render()
        return {
          dom,
          update(updated) {
            if (updated.type !== current.type) return false
            current = updated
            render()
            return true
          },
          destroy() {
            views.delete(render)
          },
        }
      }
    },
    markdownTokenName: 'chapterReference',
    markdownTokenizer: {
      name: 'chapterReference',
      level: 'inline',
      start: (source: string) => source.indexOf('{{'),
      tokenize: (source: string) => {
        const match = CHAPTER_REFERENCE_AT_START.exec(source)
        return match ? { type: 'chapterReference', raw: match[0], name: match[1], referenceId: match[2] } : undefined
      },
    },
    parseMarkdown: (token) => ({
      type: 'chapterReference',
      attrs: { referenceId: String(token.referenceId ?? ''), name: String(token.name ?? '') },
    }),
    renderMarkdown: (reference) => chapterReferenceText(String(reference.attrs?.name ?? ''), String(reference.attrs?.referenceId ?? '')),
  })

  const suggestion = Extension.create({
    name: 'chapterReferenceSuggestion',
    addProseMirrorPlugins() {
      return [
        Suggestion<ChapterReferenceTarget, ChapterReferenceTarget>({
          editor: this.editor,
          pluginKey: new PluginKey('chapterReferenceSuggestion'),
          char: '{{',
          allowSpaces: true,
          allowedPrefixes: null,
          items: ({ query }) => suggestChapters(options.targets(), query),
          command: ({ editor, range, props }) => insertReference(editor, range, props),
          render: () => {
            let selected = 0
            let items: ChapterReferenceTarget[] = []
            let choose: (target: ChapterReferenceTarget) => void = () => undefined
            let rect: (() => DOMRect | null) | null | undefined
            const publish = () => {
              const box = rect?.()
              onSuggestion(
                items.length === 0 ? undefined : { items, selected, rect: box ? { left: box.left, bottom: box.bottom } : undefined, choose },
              )
            }
            const take = (props: { items: ChapterReferenceTarget[]; command: (target: ChapterReferenceTarget) => void; clientRect?: (() => DOMRect | null) | null }) => {
              items = props.items
              choose = props.command
              rect = props.clientRect
              selected = Math.min(selected, Math.max(items.length - 1, 0))
              publish()
            }
            return {
              onStart: (props) => {
                selected = 0
                take(props)
              },
              onUpdate: (props) => {
                selected = 0
                take(props)
              },
              onExit: () => {
                items = []
                onSuggestion(undefined)
              },
              onKeyDown: ({ event }) => {
                if (items.length === 0) return false
                if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
                  selected = (selected + (event.key === 'ArrowDown' ? 1 : items.length - 1)) % items.length
                  publish()
                  return true
                }
                if (event.key === 'Enter' || event.key === 'Tab') {
                  choose(items[selected]!)
                  return true
                }
                return false
              },
            }
          },
        }),
      ]
    },
  })

  return { extensions: [node, suggestion], handle: { refresh: () => views.forEach((render) => render()) } }
}
