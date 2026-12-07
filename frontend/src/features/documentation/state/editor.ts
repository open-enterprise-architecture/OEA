import type { Extensions } from '@tiptap/core'
import { Table, TableCell, TableHeader, TableRow } from '@tiptap/extension-table'
import type { marked } from 'marked'
import { Marked } from 'marked'

// The configuration of the chapter editor (design D7 of us-071-entity-documentation; REQ-068, REQ-180): the editor of
// Nuxt UI (TipTap) edits the Markdown of a chapter. It offers headings H1 to H4, bullet and ordered lists, tables, links,
// bold, italic, inline code and code blocks with a language. Raw HTML in the Markdown stays text, like in the read view,
// and a link is active only for the schemes http, https and mailto.

/** The URL schemes of an active link. */
const ALLOWED_LINK = /^(?:https?:|mailto:)/i

/** Whether the URL may be a link target. */
export function isAllowedLink(url: string): boolean {
  return ALLOWED_LINK.test(url.trim())
}

/**
 * The options of the Markdown extension of the editor. `marked` of the editor reads no HTML, so that a tag in the source stays
 * text instead of becoming a node of the document. Every editor gets an instance of its own: the Markdown extension registers
 * the tokenizers of the nodes (the chapter reference) on it.
 */
export function markdownOptions() {
  const reader = new Marked({ gfm: true })
  reader.use({ tokenizer: { html: () => undefined, tag: () => undefined } })
  return { marked: reader as unknown as typeof marked, markedOptions: { gfm: true } }
}

/** The options of the starter kit of the editor: the formats of the requirement, links with the three schemes. */
export const starterKitOptions = {
  heading: { levels: [1, 2, 3, 4] as (1 | 2 | 3 | 4)[] },
  strike: false as const,
  underline: false as const,
  trailingNode: false as const,
  link: {
    openOnClick: false,
    autolink: true,
    protocols: [] as string[],
    isAllowedUri: (url: string) => isAllowedLink(url),
  },
}

/** The table extensions, which the starter kit of TipTap does not bring. */
export function tableExtensions(): Extensions {
  return [Table.configure({ resizable: false }), TableRow, TableHeader, TableCell]
}
