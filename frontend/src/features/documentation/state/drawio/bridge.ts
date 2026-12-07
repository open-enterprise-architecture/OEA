// The Draw.io editor in its modal frame and the XML of a block (design D5 and D6 of us-078-plantuml-drawio; REQ-078,
// REQ-180 AC3): the URL of the embedded editor, the check of the XML before it goes into a block and the messages of the
// JSON protocol. The bridge accepts a message only from the origin of the editor and from the window of its frame.

/** An empty diagram, for a new block. */
export const EMPTY_MODEL = '<mxGraphModel/>'

/** The URL of the embedded editor (design D6): the parameters of the embed documentation, `lang` the UI locale. */
export function embedUrl(origin: string, locale: string): string {
  const parameters = new URLSearchParams({
    embed: '1',
    proto: 'json',
    spin: '1',
    ui: 'min',
    stealth: '1',
    offline: '1',
    noSaveBtn: '1',
    saveAndExit: '1',
    lang: locale,
  })
  return `${origin.replace(/\/$/, '')}/?${parameters.toString()}`
}

/** The URL of the hidden frame of the connection test (design D9): without `lang`, the UI and the save button. */
export function testUrl(origin: string): string {
  return `${origin.replace(/\/$/, '')}/?embed=1&proto=json&stealth=1&offline=1`
}

/** The origin of a URL, or `undefined` for text that is no absolute URL. */
export function originOf(url: string): string | undefined {
  try {
    const origin = new URL(url).origin
    return origin === 'null' ? undefined : origin
  } catch {
    return undefined
  }
}

/** Whether the XML is well formed and its root is `mxGraphModel`. */
export function isGraphModel(xml: string): boolean {
  const document = new DOMParser().parseFromString(xml, 'application/xml')
  return document.getElementsByTagName('parsererror').length === 0 && document.documentElement.localName === 'mxGraphModel'
}

/** What the editor saved, as the model for the block, or why it cannot be taken. */
export type Saved = { ok: true; xml: string } | { ok: false; reason: 'invalid' | 'compressed' }

/**
 * The `mxGraphModel` of the XML a `save` event carries: the model itself, or the first `diagram` of an `mxfile` when it
 * holds an uncompressed model. A compressed `diagram` (text) is refused.
 */
export function savedModel(xml: string): Saved {
  const document = new DOMParser().parseFromString(xml, 'application/xml')
  if (document.getElementsByTagName('parsererror').length > 0) return { ok: false, reason: 'invalid' }
  const root = document.documentElement
  if (root.localName === 'mxGraphModel') return { ok: true, xml: new XMLSerializer().serializeToString(root) }
  if (root.localName === 'mxfile') {
    const diagram = root.getElementsByTagName('diagram')[0]
    const model = diagram ? Array.from(diagram.children).find((child) => child.localName === 'mxGraphModel') : undefined
    if (model) return { ok: true, xml: new XMLSerializer().serializeToString(model) }
    return { ok: false, reason: diagram && (diagram.textContent ?? '').trim() !== '' ? 'compressed' : 'invalid' }
  }
  return { ok: false, reason: 'invalid' }
}

/** A message of the editor: JSON text with an `event`; anything else is ignored (`undefined`). */
export function editorEvent(data: unknown): { event: string; xml?: string; exit?: boolean } | undefined {
  if (typeof data !== 'string') return undefined
  try {
    const message = JSON.parse(data) as unknown
    if (typeof message !== 'object' || message === null) return undefined
    const { event, xml, exit } = message as { event?: unknown; xml?: unknown; exit?: unknown }
    if (typeof event !== 'string') return undefined
    return { event, ...(typeof xml === 'string' ? { xml } : {}), ...(typeof exit === 'boolean' ? { exit } : {}) }
  } catch {
    return undefined
  }
}
