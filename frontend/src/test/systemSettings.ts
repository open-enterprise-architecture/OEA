import type { RecordedRequest } from './fetch'

/** Test and story data and a fake backend for the system settings (SCR-038, us-078-plantuml-drawio). */
export const me = (permissions: string[]) => ({
  principal: { principalType: 'person', id: 1, displayName: 'Kurt' },
  mfaSatisfied: true,
  roles: [],
  permissions: permissions.map((permission) => ({ permission, grantedBy: [] })),
  csrfToken: 'csrf-settings',
})
export const problem = (status: number, type: string, extra: object = {}) =>
  new Response(JSON.stringify({ type: `urn:oea:problem:${type}`, title: type, status, ...extra }), { status, headers: { 'Content-Type': 'application/problem+json' } })

export interface Backend {
  fetch: typeof fetch
  recorded: RecordedRequest[]
  stored: () => { plantumlServerUrl: string | null; allowedHosts: string[]; drawioEditorUrl: string | null; drawioEntitySearch: boolean }
}

export function backend(options: { permissions?: string[]; settings?: object; putStatus?: number; putProblem?: Response; test?: object } = {}): Backend {
  const recorded: RecordedRequest[] = []
  let stored = { plantumlServerUrl: null as string | null, allowedHosts: [] as string[], drawioEditorUrl: null as string | null, drawioEntitySearch: false, ...options.settings }
  let version = 1
  const json = (body: unknown, headers: Record<string, string> = {}) =>
    new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json', ...headers } })
  const handler = async (input: RequestInfo | URL, init?: RequestInit) => {
    const path = typeof input === 'string' ? input : input instanceof URL ? input.pathname : input.url
    recorded.push({ path, init })
    if (path === '/api/v1/me') return json(me(options.permissions ?? ['settings:manage']))
    if (path === '/api/v1/admin/diagram-rendering' && (init?.method ?? 'GET') === 'GET') return json(stored, { ETag: `"${version}"` })
    if (path === '/api/v1/admin/diagram-rendering' && init?.method === 'PUT') {
      if (options.putProblem) return options.putProblem.clone()
      stored = JSON.parse(String(init.body))
      stored = { ...stored, plantumlServerUrl: stored.plantumlServerUrl || null, drawioEditorUrl: stored.drawioEditorUrl || null }
      version += 1
      return json(stored, { ETag: `"${version}"` })
    }
    if (path === '/api/v1/admin/diagram-rendering/plantuml-test') return json(options.test ?? { ok: true })
    return problem(404, 'not-found')
  }
  return { fetch: handler as typeof fetch, recorded, stored: () => stored }
}

