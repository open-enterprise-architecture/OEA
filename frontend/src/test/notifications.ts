import type { components } from '../shared/api/generated/schema'
import type { RecordedRequest } from './fetch'
import { me } from './approvals'

/** A fake backend for the notification bell (us-150-four-eyes-approval): the list with its unread count and marking as read. */
export type Notification = components['schemas']['Notification']

export const ME_PERSON = me(['role:assign'], 7, 'Paul')
export const ME_SYSTEM_ADMIN = {
  ...me(['role:assign'], 1, 'admin'),
  principal: { principalType: 'system-admin-account', id: null, displayName: 'admin' },
}

export function notification(id: number, kind: Notification['kind'], payload: Record<string, unknown>, read = false): Notification {
  return { id, kind, createdAt: '2026-12-17T09:00:00Z', read, payload, approvalRequestId: 'a1000000-0000-4000-8000-000000000001' }
}

export const REQUESTED = notification(3, 'approval-requested', { actor: 'Max', assignee: 'Erika', role: 'System Admin', requestKind: 'role-assignment' })
export const APPROVED = notification(2, 'approval-approved', { actor: 'Paul', assignee: 'Erika', role: 'System Admin', requestKind: 'role-assignment', reason: 'Checked' })
export const CANCELLED = notification(1, 'approval-cancelled', { role: 'Security Admin', group: 'g-1', requestKind: 'idp-group-mapping', cause: 'mapping-deleted' }, true)

export interface Backend {
  fetch: typeof fetch
  recorded: RecordedRequest[]
  /** the bodies of the marking requests */
  marked: unknown[]
  /** the queries of the list requests */
  lists: URLSearchParams[]
}

export function backend(options: { me?: object; items?: Notification[]; failList?: boolean } = {}): Backend {
  const recorded: RecordedRequest[] = []
  const marked: unknown[] = []
  const lists: URLSearchParams[] = []
  const items = (options.items ?? [REQUESTED, APPROVED, CANCELLED]).map((entry) => ({ ...entry }))
  const json = (body: unknown, status = 200) =>
    new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
  const handler = async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    recorded.push({ path: url.pathname, init })
    if (url.pathname === '/api/v1/me') return json(options.me ?? ME_PERSON)
    if (url.pathname === '/api/v1/me/notifications' && (init?.method ?? 'GET') === 'GET') {
      if (options.failList) return json({ type: 'urn:oea:problem:internal', title: 'x', status: 500 }, 500)
      lists.push(url.searchParams)
      const unreadOnly = url.searchParams.get('unreadOnly') === 'true'
      return json({
        items: items.filter((entry) => !unreadOnly || !entry.read),
        unreadCount: items.filter((entry) => !entry.read).length,
        nextCursor: null,
      })
    }
    if (url.pathname === '/api/v1/me/notifications/read' && init?.method === 'POST') {
      const body = JSON.parse(String(init.body)) as { ids?: number[]; all?: boolean }
      marked.push(body)
      items.forEach((entry) => {
        if (body.all || body.ids?.includes(entry.id)) entry.read = true
      })
      return new Response(null, { status: 204 })
    }
    return json({ type: 'urn:oea:problem:not-found', title: 'x', status: 404 }, 404)
  }
  return { fetch: handler as typeof fetch, recorded, marked, lists }
}
