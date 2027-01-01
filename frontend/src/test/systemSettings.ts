import type { RecordedRequest } from './fetch'

/** Test and story data and a fake backend for the system settings (SCR-038, us-078-plantuml-drawio). */
export const me = (permissions: string[]) => ({
  principal: { principalType: 'person', id: 1, displayName: 'Kurt' },
  mfaSatisfied: true,
  spellChecking: { enabled: true, styleHints: true, language: null },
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
  /** the stored settings of the spell checking (us-082-spell-checking) */
  spellStored: () => { languageToolUrl: string | null; allowedHosts: string[] }
  /** the stored setting of the four-eyes approval (us-150-four-eyes-approval) */
  fourEyesStored: () => { enabled: boolean; timeoutDays: number }
  versionsStored: () => { idleMinutes: number; maxMinutes: number }
  /** the stored release for the web portal (us-186-portal-release) */
  portalReleaseStored: () => { repositoryReleased: boolean; notesReleased: boolean }
}

export function backend(
  options: {
    permissions?: string[]
    settings?: object
    putStatus?: number
    putProblem?: Response
    test?: object
    spell?: object
    spellPutProblem?: Response
    spellTest?: object
    spellTestProblem?: Response
    /** the setting of the four-eyes approval at the start, with the number of pending requests */
    fourEyes?: { enabled?: boolean; timeoutDays?: number; pendingCount?: number }
    fourEyesPutProblem?: Response
    versions?: { idleMinutes?: number; maxMinutes?: number }
    versionsPutProblem?: Response
    portalRelease?: { repositoryReleased?: boolean; notesReleased?: boolean }
    portalReleasePutProblem?: Response
  } = {},
): Backend {
  const recorded: RecordedRequest[] = []
  let stored = { plantumlServerUrl: null as string | null, allowedHosts: [] as string[], drawioEditorUrl: null as string | null, drawioEntitySearch: false, ...options.settings }
  let version = 1
  let spellStored = { languageToolUrl: null as string | null, allowedHosts: [] as string[], ...options.spell }
  let spellVersion = 1
  let fourEyes = { enabled: false, timeoutDays: 7, ...options.fourEyes }
  let fourEyesVersion = 1
  let versions = { idleMinutes: 2, maxMinutes: 15, ...options.versions }
  let versionsVersion = 1
  let portalRelease = { repositoryReleased: true, notesReleased: false, ...options.portalRelease }
  let portalReleaseVersion = 1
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
    if (path === '/api/v1/admin/spell-checking' && (init?.method ?? 'GET') === 'GET') return json(spellStored, { ETag: `"${spellVersion}"` })
    if (path === '/api/v1/admin/spell-checking' && init?.method === 'PUT') {
      if (options.spellPutProblem) return options.spellPutProblem.clone()
      const body = JSON.parse(String(init.body)) as { languageToolUrl: string | null; allowedHosts: string[] }
      spellStored = { ...body, languageToolUrl: body.languageToolUrl || null }
      spellVersion += 1
      return json(spellStored, { ETag: `"${spellVersion}"` })
    }
    if (path === '/api/v1/admin/spell-checking/test') return options.spellTestProblem ? options.spellTestProblem.clone() : json(options.spellTest ?? { ok: true })
    if (path === '/api/v1/admin/settings/privileged-change-approval' && (init?.method ?? 'GET') === 'GET') {
      return json({ ...fourEyes, version: fourEyesVersion }, { ETag: `"${fourEyesVersion}"` })
    }
    if (path === '/api/v1/admin/settings/privileged-change-approval' && init?.method === 'PUT') {
      if (options.fourEyesPutProblem) return options.fourEyesPutProblem.clone()
      const body = JSON.parse(String(init.body)) as { enabled: boolean; timeoutDays: number }
      const cancelledCount = fourEyes.enabled && !body.enabled ? (fourEyes.pendingCount ?? 0) : 0
      fourEyes = { enabled: body.enabled, timeoutDays: body.timeoutDays, pendingCount: cancelledCount > 0 ? 0 : fourEyes.pendingCount }
      fourEyesVersion += 1
      return json({ ...fourEyes, version: fourEyesVersion, cancelledCount }, { ETag: `"${fourEyesVersion}"` })
    }
    if (path === '/api/v1/admin/settings/collaboration-versions' && (init?.method ?? 'GET') === 'GET') {
      return json({ ...versions, version: versionsVersion }, { ETag: `"${versionsVersion}"` })
    }
    if (path === '/api/v1/admin/settings/collaboration-versions' && init?.method === 'PUT') {
      if (options.versionsPutProblem) return options.versionsPutProblem.clone()
      versions = JSON.parse(String(init.body)) as { idleMinutes: number; maxMinutes: number }
      versionsVersion += 1
      return json({ ...versions, version: versionsVersion }, { ETag: `"${versionsVersion}"` })
    }
    if (path === '/api/v1/admin/settings/portal-release' && (init?.method ?? 'GET') === 'GET') {
      return json({ ...portalRelease, version: portalReleaseVersion }, { ETag: `"${portalReleaseVersion}"` })
    }
    if (path === '/api/v1/admin/settings/portal-release' && init?.method === 'PUT') {
      if (options.portalReleasePutProblem) return options.portalReleasePutProblem.clone()
      portalRelease = JSON.parse(String(init.body)) as typeof portalRelease
      portalReleaseVersion += 1
      return json({ ...portalRelease, version: portalReleaseVersion }, { ETag: `"${portalReleaseVersion}"` })
    }
    return problem(404, 'not-found')
  }
  return {
    fetch: handler as typeof fetch,
    recorded,
    stored: () => stored,
    spellStored: () => spellStored,
    fourEyesStored: () => ({ enabled: fourEyes.enabled, timeoutDays: fourEyes.timeoutDays }),
    versionsStored: () => ({ idleMinutes: versions.idleMinutes, maxMinutes: versions.maxMinutes }),
    portalReleaseStored: () => ({ ...portalRelease }),
  }
}

