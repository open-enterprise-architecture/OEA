import { ME_DOC_WRITER } from './documentation'
import type { DocumentationConflict } from '../features/documentation/api/solutionDocumentation'
import { SOLUTION_DOCUMENT, SOLUTION_ID } from './solutionDocumentation'

interface Sent {
  path: string
  method: string
  body: Record<string, unknown> | undefined
  ifMatch: string | undefined
}

/** A fake backend of the conflicts: they leave the list when resolved; `rejectWith` answers the next resolution with a status. */
export function conflictsApi(conflicts: DocumentationConflict[], options: { me?: unknown; rejectWith?: { status: number; fields?: string[]; refresh?: DocumentationConflict } } = {}) {
  const sent: Sent[] = []
  const list = [...conflicts]
  const respond = (status: number, body: unknown) =>
    new Response(status === 204 ? null : JSON.stringify(body), { status, headers: { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' } })
  const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    const method = (init?.method ?? 'GET').toUpperCase()
    const headers = (init?.headers ?? {}) as Record<string, string>
    if (url.pathname === '/api/v1/me') return respond(200, options.me ?? { ...ME_DOC_WRITER, permissions: [{ permission: 'solution:write', grantedBy: [] }] })
    if (url.pathname === `/api/v1/solutions/${SOLUTION_ID}`) {
      return respond(200, { id: SOLUTION_ID, name: 'CRM Renewal', status: 'draft', ownerId: 12, ownerName: 'Michael', createdAt: '2026-11-10T09:30:00Z', description: null, fromPlateauId: null, toPlateauId: null, createdBy: { principalType: 'person', id: 12, displayName: 'Michael' }, openIssueCount: 0 })
    }
    if (url.pathname === `/api/v1/solutions/${SOLUTION_ID}/documentation-conflicts`) return respond(200, list)
    if (url.pathname === `/api/v1/solutions/${SOLUTION_ID}/documents/${SOLUTION_DOCUMENT}` && method === 'GET') return respond(200, { id: SOLUTION_DOCUMENT, version: 7 })
    if (method !== 'GET') {
      const body = init?.body ? (JSON.parse(String(init.body)) as Record<string, unknown>) : undefined
      sent.push({ path: url.pathname, method, body, ifMatch: headers['If-Match'] })
      if (options.rejectWith) {
        const { status, fields = [], refresh } = options.rejectWith
        options.rejectWith = undefined
        if (refresh) list.splice(0, list.length, refresh)
        return respond(status, { type: `urn:oea:problem:${status === 412 ? 'stale-version' : 'conflict'}`, title: 'x', status, invalidFields: fields })
      }
      const resolved = /\/conflicts\/([^/]+)$/.exec(url.pathname)?.[1] ?? /chapters\/([^/]+)$/.exec(url.pathname)?.[1]
      const index = list.findIndex((candidate) => candidate.chapterId === resolved)
      if (index >= 0) list.splice(index, 1)
      return respond(200, { id: SOLUTION_DOCUMENT, version: 8, content: '' })
    }
    return respond(404, { type: 'urn:oea:problem:not-found', title: 'x', status: 404 })
  }) as typeof fetch
  return { fetch: fetchFn, sent, list }
}

