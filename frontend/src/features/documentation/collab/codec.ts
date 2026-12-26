import type * as Y from 'yjs'

/** The name of the shared fragment of the editor's document (the default of the TipTap extension). */
export const FRAGMENT = 'default'

/**
 * What the session needs to know about the text: its Markdown and how Markdown is applied to a shared document. The
 * editor provides it with its schema (`editorCodec`); tests provide a plain one. Neither needs an editor view.
 */
export interface TextCodec {
  toMarkdown(doc: Y.Doc): string
  /** Changes the document so that it holds the Markdown, touching only what differs (like `updateYFragment`). */
  applyMarkdown(doc: Y.Doc, markdown: string): void
  /** Removes tables, rows and lists that lost their last child when several people deleted at once; true when it did. */
  removeEmptied?(doc: Y.Doc): boolean
}
