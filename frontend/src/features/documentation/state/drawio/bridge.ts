import { entityMentionAtStart, entityMentionText, mentionName, type MentionTarget } from '../../../../shared/state/entityMention'

// The Draw.io editor in its modal frame and the XML of a block (design D5 and D6 of us-078-plantuml-drawio; REQ-078,
// REQ-180 AC3): the URL of the embedded editor, the check of the XML before it goes into a block and the messages of the
// JSON protocol. The bridge accepts a message only from the origin of the editor and from the window of its frame.

/** An empty diagram, for a new block. */
export const EMPTY_MODEL = '<mxGraphModel/>'

/** The ID of the built-in Draw.io plugin whose file the shipped container replaces with the OEA plugin (design D1 of us-077-drawio-entity-search). */
export const PLUGIN_ID = 'rnd'

/** The time the plugin has to announce itself after `init`, in milliseconds (design D5 of us-077-drawio-entity-search). */
export const PLUGIN_READY_TIMEOUT_MS = 10_000

/** The longest search text the bridge passes on, like the name of an entity. */
export const SEARCH_QUERY_MAX = 255

/** The most names one answer carries. */
export const SEARCH_RESULTS_MAX = 10

/**
 * The URL of the embedded editor (design D6): the parameters of the embed documentation, `lang` the UI locale. With the
 * entity search on (`oeaOrigin` is the origin of OEA), the editor loads the OEA plugin and `offline=1`, which switches
 * plugins off, is left out (design D1 and D2 of us-077-drawio-entity-search).
 */
export function embedUrl(origin: string, locale: string, oeaOrigin?: string): string {
  const base = {
    embed: '1',
    proto: 'json',
    spin: '1',
    ui: 'min',
    stealth: '1',
    ...(oeaOrigin === undefined ? { offline: '1' } : { p: PLUGIN_ID, oeaOrigin }),
    noSaveBtn: '1',
    saveAndExit: '1',
    lang: locale,
  }
  return `${origin.replace(/\/$/, '')}/?${new URLSearchParams(base).toString()}`
}

/** The URL of the hidden frame of the connection test (design D9): without `lang`, the UI and the save button. */
export function testUrl(origin: string, oeaOrigin?: string): string {
  const base = origin.replace(/\/$/, '')
  return oeaOrigin === undefined
    ? `${base}/?embed=1&proto=json&stealth=1&offline=1`
    : `${base}/?${new URLSearchParams({ embed: '1', proto: 'json', stealth: '1', p: PLUGIN_ID, oeaOrigin }).toString()}`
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

/** What the plugin sends: that it is there, or a search text. */
export type PluginEvent = { kind: 'ready' } | { kind: 'search'; seq: number; q: string }

/**
 * A message of the OEA plugin in the editor (design D4 of us-077-drawio-entity-search): JSON text with the event
 * `oea-entity-search-ready`, or `oea-entity-search` with a numeric `seq` and a string `q` of at most 255 characters.
 * Anything else is ignored (`undefined`).
 */
export function pluginEvent(data: unknown): PluginEvent | undefined {
  if (typeof data !== 'string') return undefined
  try {
    const message = JSON.parse(data) as unknown
    if (typeof message !== 'object' || message === null) return undefined
    const { event, seq, q } = message as { event?: unknown; seq?: unknown; q?: unknown }
    if (event === 'oea-entity-search-ready') return { kind: 'ready' }
    if (event === 'oea-entity-search' && typeof seq === 'number' && Number.isFinite(seq) && typeof q === 'string' && q.length <= SEARCH_QUERY_MAX) {
      return { kind: 'search', seq, q }
    }
    return undefined
  } catch {
    return undefined
  }
}

/** The text of the mention an item carries, or `undefined` when its name or target gives no valid mention. */
export function itemMention(item: { name: string } & MentionTarget): string | undefined {
  const text = entityMentionText(mentionName(item.name), item)
  return entityMentionAtStart(text)?.raw === text ? text : undefined
}

/**
 * The answer to a search: names, metatypes and the mention of each item (design D2 of us-180-drawio-label-names), at most 10;
 * a failed search is an empty list with `error`.
 */
export function searchResults(seq: number, items: readonly ({ name: string; metatype: string } & MentionTarget)[], failed = false): object {
  return {
    action: 'oea-entity-results',
    seq,
    items: failed
      ? []
      : items.slice(0, SEARCH_RESULTS_MAX).map((item) => {
          const mention = itemMention(item)
          return { name: item.name, metatype: item.metatype, ...(mention !== undefined ? { mention } : {}) }
        }),
    ...(failed ? { error: true } : {}),
  }
}
