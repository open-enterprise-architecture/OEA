import { editorCodec, schemaExtensions } from '../collab/editorCodec'
import type { TextCodec } from '../collab/codec'
import { chapterReferenceExtensions } from './chapterReference'
import { entityMentionExtensions } from './entityMention'

// The codec of the shared text of a chapter (design D3 of us-178-document-co-editing): the schema is that of the page's
// editor, including the nodes of mentions and chapter references. `ChapterEditor.schema.spec.ts` checks that both are one.

/** The nodes only the editor of a chapter knows; their views and lists are not needed to read or write Markdown. */
export function schemaNodes() {
  const reference = chapterReferenceExtensions({ targets: () => [], deleted: () => '' }, () => undefined)
  const mention = entityMentionExtensions({ resolve: () => ({ status: 'pending' }), deleted: () => '' }, () => undefined)
  return [reference.extensions[0], mention.extensions[0]]
}

let shared: TextCodec | undefined

/** The codec of all sessions of the page: created once, as building the schema is not cheap. */
export function sharedCodec(): TextCodec {
  shared ??= editorCodec(schemaExtensions(schemaNodes()))
  return shared
}
