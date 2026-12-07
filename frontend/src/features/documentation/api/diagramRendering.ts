import type { components } from '../../../shared/api/generated/schema'
import { api, type Outcome } from '../../../shared/api/client'
import { readRejection, type Rejection } from '../../../shared/api/problem'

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
  return versioned(await api(fetchFn).raw('get', '/admin/diagram-rendering'))
}

/** PUT /admin/diagram-rendering with `If-Match`; 412 for a stale version, 422 naming the field. */
export async function updateRenderingSettings(
  settings: DiagramRenderingSettings,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<VersionedSettings>> {
  return versioned(await api(fetchFn).raw('put', '/admin/diagram-rendering', { body: settings, version }))
}

/** POST /admin/diagram-rendering/plantuml-test: the connection test of an unsaved server URL. */
export function testPlantumlServer(
  plantumlServerUrl: string,
  allowedHosts: string[],
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<RenderingTestResult>> {
  return api(fetchFn).post('/admin/diagram-rendering/plantuml-test', { body: { plantumlServerUrl, allowedHosts } })
}

/** GET /rendering/capabilities (`entity:read`). */
export function fetchRenderingCapabilities(fetchFn: typeof fetch = fetch): Promise<Outcome<RenderingCapabilities>> {
  return api(fetchFn).get('/rendering/capabilities')
}

/** The result of rendering: the SVG, or why not (`include` for a forbidden directive, `not-configured`, a reason of the server, or `failed`). */
export type PlantumlResult = { ok: true; svg: string } | { ok: false; reason: string; rejection?: Rejection }

/** POST /rendering/plantuml: the SVG of the source; the request is aborted with the signal. */
export async function renderPlantuml(source: string, fetchFn: typeof fetch = fetch, signal?: AbortSignal): Promise<PlantumlResult> {
  const response = await api(fetchFn).raw('post', '/rendering/plantuml', {
    body: { source },
    accept: 'image/svg+xml, application/problem+json',
    signal,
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
