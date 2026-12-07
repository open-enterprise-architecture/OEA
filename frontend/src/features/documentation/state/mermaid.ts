import DOMPurify from 'dompurify'

// The rendering of a Mermaid block in the client (design D7 of us-071-entity-documentation; REQ-068 AC1, REQ-180 AC1):
// Mermaid is loaded lazily as its own chunk, on the first block, and runs with the security level `strict`, without
// HTML labels (so that no `foreignObject` is produced) and without init directives, which are removed from the source.
// The SVG then passes the SVG profile of DOMPurify without `foreignObject`, scripts and event attributes. Nothing leaves
// the instance: the diagram is rendered in the browser.

/** The longest source Mermaid renders (its default `maxTextSize`); a longer block shows the error mark. */
export const MERMAID_MAX_TEXT_SIZE = 50_000

/** The result of rendering a block: the sanitized SVG, or the message of the parser. */
export type MermaidResult = { svg: string; error?: undefined } | { svg?: undefined; error: string }

type MermaidApi = typeof import('mermaid').default

let loaded: Promise<MermaidApi> | undefined
let counter = 0

function load(): Promise<MermaidApi> {
  loaded ??= import('mermaid').then(({ default: mermaid }) => {
    mermaid.initialize({
      startOnLoad: false,
      securityLevel: 'strict',
      htmlLabels: false,
      flowchart: { htmlLabels: false },
      maxTextSize: MERMAID_MAX_TEXT_SIZE,
      theme: 'neutral',
    })
    return mermaid
  })
  return loaded
}

/** The source without `%%{ … }%%` directives, which could configure Mermaid (init, theme, security level). */
export function withoutDirectives(source: string): string {
  return source.replace(/%%\{[\s\S]*?\}%%/g, '')
}

/** The SVG of Mermaid reduced to what an SVG needs: no `foreignObject`, script or event attribute. */
export function sanitizeSvg(svg: string): string {
  return DOMPurify.sanitize(svg, {
    USE_PROFILES: { svg: true, svgFilters: true },
    FORBID_TAGS: ['foreignObject', 'script'],
    FORBID_ATTR: ['onload', 'onclick', 'onerror'],
  })
}

/** Renders the block; a block that fails shows its message, so that the rest of the chapter still renders. */
export async function renderMermaid(source: string): Promise<MermaidResult> {
  if (source.length > MERMAID_MAX_TEXT_SIZE) {
    return { error: `The diagram has more than ${MERMAID_MAX_TEXT_SIZE} characters.` }
  }
  try {
    const mermaid = await load()
    const text = withoutDirectives(source)
    await mermaid.parse(text)
    const { svg } = await mermaid.render(`oea-mermaid-${++counter}`, text)
    return { svg: sanitizeSvg(svg) }
  } catch (error) {
    document.getElementById(`doea-mermaid-${counter}`)?.remove()
    return { error: error instanceof Error ? error.message : String(error) }
  }
}
