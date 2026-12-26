import type { RecordedRequest } from './fetch'

/** Test and story data and a fake backend for the diagram rendering (us-078-plantuml-drawio). */

export const SVG = '<svg xmlns="http://www.w3.org/2000/svg" width="40" height="20"><rect width="40" height="20" fill="#cde"/><text x="2" y="14">Alice</text></svg>'

export const DRAWIO_URL = 'https://drawio.example.org'

/** A diagram with two shapes and an edge. */
export const TWO_SHAPES =
  '<mxGraphModel><root><mxCell id="0"/><mxCell id="1" parent="0"/>' +
  '<mxCell id="a" value="Alice" style="rounded=1;html=1" vertex="1" parent="1"><mxGeometry x="20" y="20" width="80" height="40" as="geometry"/></mxCell>' +
  '<mxCell id="b" value="Bob" style="html=1" vertex="1" parent="1"><mxGeometry x="200" y="20" width="80" height="40" as="geometry"/></mxCell>' +
  '<mxCell id="e" edge="1" source="a" target="b" parent="1"><mxGeometry relative="1" as="geometry"/></mxCell></root></mxGraphModel>'

const escapeAttribute = (value: string) => value.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/"/g, '&quot;').replace(/\n/g, '&#xa;')

/**
 * A diagram with one shape `a` stored as an `object` (custom data): its `label`, the `oeaMentions` of the names chosen with
 * `[[` and `html=1` in the style unless `html` is false (us-180-drawio-label-names).
 */
export function labelledShape(label: string, mentions: string, html = true): string {
  return (
    '<mxGraphModel><root><mxCell id="0"/><mxCell id="1" parent="0"/>' +
    `<object id="a" label="${escapeAttribute(label)}" oeaMentions="${escapeAttribute(mentions)}">` +
    `<mxCell style="${html ? 'html=1;' : ''}rounded=1" vertex="1" parent="1"><mxGeometry x="20" y="20" width="80" height="40" as="geometry"/></mxCell></object></root></mxGraphModel>`
  )
}

/** The label of the shape `a` of a diagram, whether it is stored as `object`, `UserObject` or `mxCell`. */
export function labelOf(xml: string): string | null {
  const shape = new DOMParser().parseFromString(xml, 'application/xml').querySelector('[id="a"]')
  return shape?.getAttribute('label') ?? shape?.getAttribute('value') ?? null
}

/** What a stub LanguageTool server finds: "Fehlr" is a spelling mistake, "gehen" a grammar mistake, "stilvoll" a style hint. */
export function stubSpellMatches(text: string) {
  const words = { Fehlr: ['spelling', 'Fehler', 'Possible spelling mistake found.'], gehen: ['grammar', 'geht', 'The verb does not agree with the subject.'], stilvoll: ['style', 'elegant', 'Consider a shorter word.'] } as const
  return Object.entries(words)
    .flatMap(([word, [category, suggestion, message]]) => [...text.matchAll(new RegExp(word, 'g'))].map((found) => ({ offset: found.index, length: word.length, category, message, suggestions: [suggestion] })))
    .sort((a, b) => a.offset - b.offset)
}

export interface RenderingApiOptions {
  recorded?: RecordedRequest[]
  plantuml?: boolean
  /** the instance's real-time collaboration: `false` (the default of these specs) is "Save"; `unreadable` fails the answer */
  documentCollaboration?: boolean | 'unreadable'
  drawioEditorUrl?: string | null
  drawioEntitySearch?: boolean
  /** a LanguageTool server is configured (us-082-spell-checking) */
  spellChecking?: boolean
  /** the answer to a check of a text: the matches of `stubSpellMatches` by default */
  spellCheck?: (text: string, language: string, signal?: AbortSignal | null) => Promise<Response> | Response
  /** the answer to the saving of the preferences (204 by default) */
  preferencesStatus?: number
  /** the answer to a rendering: the SVG by default */
  render?: (source: string, signal?: AbortSignal | null) => Promise<Response> | Response
}

/** The rendering endpoints a documentation page reads: the capabilities and the PlantUML rendering. */
export function renderingApi(options: RenderingApiOptions = {}): typeof fetch {
  return (async (input: RequestInfo | URL, init?: RequestInit) => {
    const path = typeof input === 'string' ? input : input instanceof URL ? input.pathname : input.url
    options.recorded?.push({ path, init })
    if (path === '/api/v1/rendering/capabilities') {
      if (options.documentCollaboration === 'unreadable') return new Response('{}', { status: 500 })
      return new Response(JSON.stringify({ documentCollaboration: options.documentCollaboration ?? false, plantuml: options.plantuml ?? false, drawioEditorUrl: options.drawioEditorUrl ?? null, drawioEntitySearch: options.drawioEntitySearch ?? false, spellChecking: options.spellChecking ?? false }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      })
    }
    if (path === '/api/v1/documentation/spell-check') {
      const request = JSON.parse(String(init?.body ?? '{}')) as { text?: string; language?: string }
      return options.spellCheck
        ? options.spellCheck(request.text ?? '', request.language ?? '', init?.signal)
        : new Response(JSON.stringify({ matches: stubSpellMatches(request.text ?? '') }), { status: 200, headers: { 'Content-Type': 'application/json' } })
    }
    if (path === '/api/v1/me/preferences/spell-checking') {
      return new Response(null, { status: options.preferencesStatus ?? 204 })
    }
    if (path === '/api/v1/rendering/plantuml') {
      const source = (JSON.parse(String(init?.body ?? '{}')) as { source?: string }).source ?? ''
      return options.render
        ? options.render(source, init?.signal)
        : new Response(SVG, { status: 200, headers: { 'Content-Type': 'image/svg+xml' } })
    }
    return new Response('{}', { status: 404, headers: { 'Content-Type': 'application/problem+json' } })
  }) as typeof fetch
}

/** A rejected rendering: 409, 422 or 502 with its reason. */
export function renderingProblem(status: number, type: string, reason?: string): Response {
  return new Response(JSON.stringify({ type: `urn:oea:problem:${type}`, title: type, status, ...(reason ? { reason } : {}) }), {
    status,
    headers: { 'Content-Type': 'application/problem+json' },
  })
}
