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

export interface RenderingApiOptions {
  recorded?: RecordedRequest[]
  plantuml?: boolean
  drawioEditorUrl?: string | null
  drawioEntitySearch?: boolean
  /** the answer to a rendering: the SVG by default */
  render?: (source: string, signal?: AbortSignal | null) => Promise<Response> | Response
}

/** The rendering endpoints a documentation page reads: the capabilities and the PlantUML rendering. */
export function renderingApi(options: RenderingApiOptions = {}): typeof fetch {
  return (async (input: RequestInfo | URL, init?: RequestInit) => {
    const path = typeof input === 'string' ? input : input instanceof URL ? input.pathname : input.url
    options.recorded?.push({ path, init })
    if (path === '/api/v1/rendering/capabilities') {
      return new Response(JSON.stringify({ plantuml: options.plantuml ?? false, drawioEditorUrl: options.drawioEditorUrl ?? null, drawioEntitySearch: options.drawioEntitySearch ?? false }), {
        status: 200,
        headers: { 'Content-Type': 'application/json' },
      })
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
