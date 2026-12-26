import { TextSelection } from '@tiptap/pm/state'
import type { EditorView } from '@tiptap/pm/view'

/**
 * Takes the text cursor the browser shows into the state of the editor. The browser reports a moved cursor a moment after
 * the key or the click; a change of another person that arrives in between would put the cursor back to where it was, and
 * the person would go on writing at the wrong place. During a composition (IME) the browser owns the text, and a selection of
 * cells or of a node is no text cursor: both stay as they are.
 */
export function adoptCaret(view: EditorView): void {
  if (view.isDestroyed || view.composing || !view.hasFocus() || !(view.state.selection instanceof TextSelection)) return
  const shown = view.dom.ownerDocument.getSelection()
  if (!shown?.anchorNode || !shown.focusNode || !view.dom.contains(shown.anchorNode) || !view.dom.contains(shown.focusNode)) return
  const { doc, selection, tr } = view.state
  const size = doc.content.size
  const anchor = view.posAtDOM(shown.anchorNode, shown.anchorOffset)
  const head = view.posAtDOM(shown.focusNode, shown.focusOffset)
  if (anchor < 0 || head < 0 || anchor > size || head > size) return
  const next = TextSelection.between(doc.resolve(anchor), doc.resolve(head))
  if (!next.eq(selection)) view.dispatch(tr.setSelection(next))
}
