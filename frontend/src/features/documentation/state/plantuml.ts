import DOMPurify from 'dompurify'

// The SVG of the PlantUML server in the client (design D4 of us-078-plantuml-drawio; REQ-180 AC5): the SVG profile of the
// Mermaid path (no `foreignObject`, script or event attribute) and no reference to another resource: a link or image
// reference is kept only as `#fragment`, and a style does not load anything (`url(...)` only to a `#fragment`).

/** The debounce of the request in the editor preview, in milliseconds (design D4). */
export const PLANTUML_DEBOUNCE_MS = 800

const purifier = DOMPurify(window)

purifier.addHook('afterSanitizeAttributes', (node) => {
  for (const name of ['href', 'xlink:href']) {
    const value = node.getAttribute(name)
    if (value !== null && !value.trim().startsWith('#')) {
      node.removeAttribute(name)
    }
  }
  const style = node.getAttribute('style')
  if (style !== null && /url\s*\(\s*(?!['"]?#)/i.test(style)) {
    node.removeAttribute('style')
  }
})

/** The SVG reduced to what a diagram needs. */
export function sanitizePlantumlSvg(svg: string): string {
  return purifier.sanitize(svg, {
    USE_PROFILES: { svg: true, svgFilters: true },
    FORBID_TAGS: ['foreignObject', 'script'],
    FORBID_ATTR: ['onload', 'onclick', 'onerror'],
  })
}

/** Whether the text is an SVG document, which is what the server answers. */
export function looksLikeSvg(text: string): boolean {
  return /<svg[\s>]/i.test(text)
}
