import { Extension, Node, type Editor, type Range } from '@tiptap/core'
import { PluginKey } from '@tiptap/pm/state'
import Suggestion from '@tiptap/suggestion'
import {
  ENTITY_MENTION_NAME,
  MENTION_DEBOUNCE_MS,
  entityMentionAtStart,
  entityMentionText,
  mentionKey,
  mentionName,
  type MentionItem,
  type MentionResolver,
  type MentionSearch,
} from '../../../shared/state/entityMention'
import { inCode } from './chapterReference'

// The entity mention in the editor (design D1, D2 and D6 of us-073-entity-mentions; US-073, REQ-070): an inline atom node
// `entityMention` that reads and writes `[[name#entity:<id>]]` and `[[name#delta:<uuid>]]` unchanged, and the suggestion that
// `[[` opens: a live search of the entities by name. In a code block, and in inline code, a selection inserts the plain name
// instead of the node; in a `drawio` or `oea-diagram` block there is no search. The search closes as soon as the query holds
// `]`, so that a Mermaid subroutine `A[[text]]` and a PlantUML link `[[url]]` can be typed.

/** What the page gives the editor: the search, the names of the nodes and the text of a mention whose entity is gone. */
export interface EntityMentionOptions {
  /** the search of the `[[` list; without one the editor offers none */
  search?: MentionSearch
  /** what a node shows; without one it shows the name of the source */
  resolve?: MentionResolver
  /** the text of the node whose entity is gone */
  deleted: () => string
}

/** What the list under the cursor shows; `undefined` closes it. */
export interface MentionSuggestionState {
  items: MentionItem[]
  selected: number
  /** the search failed: the list shows the message and no item */
  failed: boolean
  /** the position of the cursor in viewport coordinates */
  rect: { left: number; bottom: number } | undefined
  choose: (item: MentionItem) => void
}

/** The node views of an editor, to show the current names again after they were resolved. */
export interface EntityMentionHandle {
  refresh: () => void
}

/** The blocks whose content is no text for the reader: a mention is never offered there. */
const RAW_BLOCKS = ['drawio', 'oea-diagram']

/** Whether the position of the document is in a block that holds raw XML or a diagram ID. */
export function inRawBlock(doc: Editor['state']['doc'], position: number): boolean {
  const parent = doc.resolve(position).parent
  return parent.type.name === 'codeBlock' && RAW_BLOCKS.includes(String(parent.attrs.language ?? ''))
}

/** Inserts the mention of the item in place of the typed range, or its plain name in code. */
export function insertMention(editor: Editor, range: Range, item: MentionItem) {
  const content = inCode(editor)
    ? { type: 'text', text: item.name }
    : { type: 'entityMention', attrs: { entityId: item.entityId, deltaId: item.deltaId, name: mentionName(item.name) } }
  editor.chain().focus().deleteRange(range).insertContent(content).run()
}

/**
 * The extensions of the entity mentions: the node and the `[[` suggestion. `onSuggestion` receives the state of the list, or
 * `undefined` when it closes. The handle refreshes what the nodes show.
 */
export function entityMentionExtensions(
  options: EntityMentionOptions,
  onSuggestion: (state: MentionSuggestionState | undefined) => void,
): { extensions: [Node, Extension]; handle: EntityMentionHandle } {
  const views = new Set<() => void>()

  const node = Node.create({
    name: 'entityMention',
    group: 'inline',
    inline: true,
    atom: true,
    selectable: true,
    addAttributes() {
      return { entityId: { default: null }, deltaId: { default: null }, name: { default: '' } }
    },
    parseHTML() {
      return [{ tag: 'span[data-entity-mention]' }]
    },
    renderHTML({ node: mention }) {
      return ['span', { 'data-entity-mention': mentionKey(mention.attrs) }, mention.attrs.name]
    },
    // the node view shows the current name of the entity; the node keeps the name of the source
    addNodeView() {
      return ({ node: initial }) => {
        const dom = document.createElement('span')
        dom.setAttribute('data-testid', 'entity-mention')
        dom.contentEditable = 'false'
        let current = initial
        const render = () => {
          const resolution = options.resolve?.(mentionKey(current.attrs))
          if (resolution?.status === 'resolved') {
            dom.textContent = resolution.name
            dom.className = 'rounded bg-elevated px-1 text-primary'
          } else if (resolution?.status === 'deleted') {
            dom.textContent = options.deleted()
            dom.className = 'rounded bg-elevated px-1 text-error'
          } else {
            dom.textContent = String(current.attrs.name)
            dom.className = 'rounded bg-elevated px-1 text-muted'
          }
          dom.dataset.resolved = resolution?.status === 'resolved' ? 'true' : resolution?.status === 'deleted' ? 'false' : 'pending'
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
    markdownTokenName: 'entityMention',
    markdownTokenizer: {
      name: 'entityMention',
      level: 'inline',
      start: (source: string) => source.indexOf('[['),
      tokenize: (source: string) => {
        const match = entityMentionAtStart(source)
        return match ? { type: 'entityMention', raw: match.raw, name: match.name, entityId: match.entityId, deltaId: match.deltaId } : undefined
      },
    },
    parseMarkdown: (token) => ({
      type: 'entityMention',
      attrs: { entityId: (token.entityId as number | null) ?? null, deltaId: (token.deltaId as string | null) ?? null, name: String(token.name ?? '') },
    }),
    renderMarkdown: (mention) =>
      entityMentionText(String(mention.attrs?.name ?? ''), { entityId: (mention.attrs?.entityId as number | null) ?? null, deltaId: (mention.attrs?.deltaId as string | null) ?? null }),
  })

  let failed = false

  const suggestion = Extension.create({
    name: 'entityMentionSuggestion',
    addProseMirrorPlugins() {
      const search = options.search
      if (!search) return []
      return [
        Suggestion<MentionItem, MentionItem>({
          editor: this.editor,
          pluginKey: new PluginKey('entityMentionSuggestion'),
          char: '[[',
          allowSpaces: true,
          allowedPrefixes: null,
          debounce: MENTION_DEBOUNCE_MS,
          allow: ({ state, range }) => !inRawBlock(state.doc, range.from),
          // a query that holds `]` or is longer than a name closes the list without a request
          items: async ({ query, signal }) => {
            failed = false
            if (query.includes(']') || query.length > ENTITY_MENTION_NAME.max) return []
            try {
              return await search(query, signal)
            } catch {
              failed = !signal.aborted
              return []
            }
          },
          command: ({ editor, range, props }) => insertMention(editor, range, props),
          render: () => {
            let selected = 0
            let items: MentionItem[] = []
            let loading = false
            let closed = false
            let choose: (item: MentionItem) => void = () => undefined
            let rect: (() => DOMRect | null) | null | undefined
            const publish = () => {
              const box = rect?.()
              const shows = !closed && (items.length > 0 || failed)
              onSuggestion(
                shows ? { items, selected, failed, rect: box ? { left: box.left, bottom: box.bottom } : undefined, choose } : undefined,
              )
            }
            const take = (props: { query: string; items: MentionItem[]; loading?: boolean; command: (item: MentionItem) => void; clientRect?: (() => DOMRect | null) | null }) => {
              // the list of the last query stays while the next one is searched, unless the query closes it
              closed = props.query.includes(']') || props.query.length > ENTITY_MENTION_NAME.max
              loading = props.loading === true
              if (!loading || closed) {
                items = props.items
                selected = 0
              }
              if (closed) failed = false
              choose = props.command
              rect = props.clientRect
              publish()
            }
            return {
              onStart: (props) => {
                items = []
                selected = 0
                take(props)
              },
              onUpdate: take,
              onExit: () => {
                items = []
                loading = false
                closed = false
                failed = false
                onSuggestion(undefined)
              },
              onKeyDown: ({ event }) => {
                if (closed || items.length === 0) return false
                if (event.key === 'ArrowDown' || event.key === 'ArrowUp') {
                  selected = (selected + (event.key === 'ArrowDown' ? 1 : items.length - 1)) % items.length
                  publish()
                  return true
                }
                if (event.key === 'Enter' || event.key === 'Tab') {
                  // the list still shows the answer to an older query: wait for the answer to the current one
                  if (loading) return true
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
