import type { components } from './generated/schema'
import { readRejection, type Rejection } from './problem'
import { currentCsrfToken, type Outcome } from './session'

// The diagram rendering (US-072, US-077; change us-078-plantuml-drawio): the settings of the PlantUML server and the
// Draw.io editor (SCR-038), the connection test of the PlantUML server, the capabilities that the documentation reads
// and the rendering of PlantUML source.

export type DiagramRenderingSettings = components['schemas']['DiagramRenderingSettings']
export type RenderingTestResult = components['schemas']['RenderingTestResult']
export type RenderingCapabilities = components['schemas']['RenderingCapabilities']
export type RenderingFailureReason = components['schemas']['RenderingFailureReason']

/** The limits of the contract (design D2 of us-078-plantuml-drawio). */
export const RENDERING_LIMITS = { url: 2000, hosts: 20, host: 253, source: 100_000 }

/** The settings with the version of their `ETag`. */
export interface VersionedSettings {
  settings: DiagramRenderingSettings
  version: number
}

const JSON_HEADERS = { Accept: 'application/json, application/problem+json' }
const SETTINGS = '/api/v1/admin/diagram-rendering'

function headers(options: { body?: boolean; version?: number } = {}): Record<string, string> {
  const csrfToken = currentCsrfToken()
  return {
    ...JSON_HEADERS,
    ...(options.body ? { 'Content-Type': 'application/json' } : {}),
    ...(options.version !== undefined ? { 'If-Match': `"${options.version}"` } : {}),
    ...(csrfToken ? { 'X-XSRF-TOKEN': csrfToken } : {}),
  }
}

/** The version of an `ETag` such as `"3"`. */
function versionOf(response: Response): number {
  const parsed = Number.parseInt((response.headers.get('ETag') ?? '').replaceAll('"', ''), 10)
  return Number.isFinite(parsed) ? parsed : 0
}

async function versioned(response: Response): Promise<Outcome<VersionedSettings>> {
  if (response.status === 200) {
    return { ok: true, value: { settings: (await response.json()) as DiagramRenderingSettings, version: versionOf(response) } }
  }
  return { ok: false, rejection: await readRejection(response) }
}

/** GET /admin/diagram-rendering (`settings:manage`). */
export async function fetchRenderingSettings(fetchFn: typeof fetch = fetch): Promise<Outcome<VersionedSettings>> {
  return versioned(await fetchFn(SETTINGS, { credentials: 'same-origin', headers: JSON_HEADERS }))
}

/** PUT /admin/diagram-rendering with `If-Match`; 412 for a stale version, 422 naming the field. */
export async function updateRenderingSettings(
  settings: DiagramRenderingSettings,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<VersionedSettings>> {
  return versioned(
    await fetchFn(SETTINGS, { method: 'PUT', credentials: 'same-origin', headers: headers({ body: true, version }), body: JSON.stringify(settings) }),
  )
}

/** POST /admin/diagram-rendering/plantuml-test: the connection test of an unsaved server URL. */
export async function testPlantumlServer(
  plantumlServerUrl: string,
  allowedHosts: string[],
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<RenderingTestResult>> {
  const response = await fetchFn(`${SETTINGS}/plantuml-test`, {
    method: 'POST',
    credentials: 'same-origin',
    headers: headers({ body: true }),
    body: JSON.stringify({ plantumlServerUrl, allowedHosts }),
  })
  if (response.status === 200) {
    return { ok: true, value: (await response.json()) as RenderingTestResult }
  }
  return { ok: false, rejection: await readRejection(response) }
}

/** GET /rendering/capabilities (`entity:read`). */
export async function fetchRenderingCapabilities(fetchFn: typeof fetch = fetch): Promise<Outcome<RenderingCapabilities>> {
  const response = await fetchFn('/api/v1/rendering/capabilities', { credentials: 'same-origin', headers: JSON_HEADERS })
  if (response.status === 200) {
    return { ok: true, value: (await response.json()) as RenderingCapabilities }
  }
  return { ok: false, rejection: await readRejection(response) }
}

/** The result of rendering: the SVG, or why not (`include` for a forbidden directive, `not-configured`, a reason of the server, or `failed`). */
export type PlantumlResult = { ok: true; svg: string } | { ok: false; reason: string; rejection?: Rejection }

/** POST /rendering/plantuml: the SVG of the source; the request is aborted with the signal. */
export async function renderPlantuml(source: string, fetchFn: typeof fetch = fetch, signal?: AbortSignal): Promise<PlantumlResult> {
  const response = await fetchFn('/api/v1/rendering/plantuml', {
    method: 'POST',
    credentials: 'same-origin',
    headers: { ...headers({ body: true }), Accept: 'image/svg+xml, application/problem+json' },
    body: JSON.stringify({ source }),
    ...(signal ? { signal } : {}),
  })
  if (response.status === 200) {
    return { ok: true, svg: await response.text() }
  }
  const rejection = await readRejection(response)
  if (rejection.status === 409) return { ok: false, reason: 'not-configured', rejection }
  if (rejection.status === 422) return { ok: false, reason: 'include', rejection }
  if (rejection.status === 502 && rejection.reason) return { ok: false, reason: rejection.reason, rejection }
  return { ok: false, reason: 'failed', rejection }
}
