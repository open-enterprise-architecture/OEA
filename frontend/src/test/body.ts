import { DOMWrapper } from '@vue/test-utils'

/** Test helper: queries the whole document, for what a component teleports to the body (a menu or a list placed at window coordinates). */
export const inBody = () => new DOMWrapper(document.body)
