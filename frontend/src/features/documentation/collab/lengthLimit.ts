import { Extension } from '@tiptap/core'
import { Plugin } from '@tiptap/pm/state'
import { ySyncPluginKey } from '@tiptap/y-tiptap'

/**
 * Above the limit of a chapter the text is not saved (design D5 of us-178-document-co-editing): the editor then takes only
 * changes of the person that do not make the text longer. The changes of others and undo always pass.
 */
export function lengthLimit(tooLong: () => boolean) {
  return Extension.create({
    name: 'oeaLengthLimit',
    addProseMirrorPlugins() {
      return [
        new Plugin({
          filterTransaction: (transaction, state) =>
            !transaction.docChanged || !tooLong() || transaction.getMeta(ySyncPluginKey) !== undefined || transaction.doc.content.size <= state.doc.content.size,
        }),
      ]
    },
  })
}
