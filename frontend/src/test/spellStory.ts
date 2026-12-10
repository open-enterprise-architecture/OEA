/**
 * How far, in pixels, the left edge of an underline in the mirror of a `SpellTextarea` lies from where the word starts in
 * the textarea (us-082-spell-checking-text-fields, D1). A probe with the font of the textarea measures the text in front
 * of the word, so the check does not depend on the browser's layout of the textarea. Only for a text on one line.
 */
export function underlineOffset(textarea: HTMLTextAreaElement, underline: Element, textBefore: string): number {
  const style = getComputedStyle(textarea)
  const probe = document.createElement('span')
  probe.style.cssText = 'position:absolute;visibility:hidden;white-space:pre'
  for (const property of ['fontFamily', 'fontSize', 'fontWeight', 'fontStyle', 'letterSpacing', 'wordSpacing'] as const) {
    probe.style[property] = style[property]
  }
  probe.textContent = textBefore
  document.body.append(probe)
  const width = probe.getBoundingClientRect().width
  probe.remove()
  const box = textarea.getBoundingClientRect()
  const expected = box.left + Number.parseFloat(style.borderLeftWidth) + Number.parseFloat(style.paddingLeft) + width
  return Math.abs(underline.getBoundingClientRect().left - expected)
}

/** Whether the underline lies on the first line of the textarea. */
export function underlineOnFirstLine(textarea: HTMLTextAreaElement, underline: Element): boolean {
  const style = getComputedStyle(textarea)
  const box = textarea.getBoundingClientRect()
  const top = box.top + Number.parseFloat(style.borderTopWidth) + Number.parseFloat(style.paddingTop)
  const rect = underline.getBoundingClientRect()
  const line = Number.parseFloat(style.lineHeight) || rect.height
  return rect.top >= top - 1 && rect.bottom <= top + line + 1
}
