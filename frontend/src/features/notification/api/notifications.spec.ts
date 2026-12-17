import { describe, expect, it } from 'vitest'
import { RequestRejected } from '../../../shared/api/problem'
import { problemBody, recorder } from '../../../test/recorder'
import { fetchNotifications, markAllNotificationsRead, markNotificationsRead } from './notifications'

// the client of the notifications (us-150-four-eyes-approval task 3.1): paths, query, bodies and the error mapping

describe('Client of the notifications', () => {
  it('lists with the filter and the cursor only when given', async () => {
    const { requests, fetchFn } = recorder(200, { items: [], unreadCount: 0, nextCursor: null })
    await fetchNotifications({}, fetchFn)
    await fetchNotifications({ unreadOnly: true, cursor: '1-2' }, fetchFn)
    expect(requests[0]!.path).toBe('/api/v1/me/notifications')
    expect(Array.from(requests[0]!.query)).toEqual([])
    expect(Object.fromEntries(requests[1]!.query)).toEqual({ unreadOnly: 'true', cursor: '1-2' })
  })

  it('marks the IDs as read, or all', async () => {
    const { requests, fetchFn } = recorder(204, undefined)
    const one = await markNotificationsRead([3], fetchFn)
    const all = await markAllNotificationsRead(fetchFn)
    expect(requests.map((request) => `${request.method} ${request.path}`)).toEqual([
      'POST /api/v1/me/notifications/read',
      'POST /api/v1/me/notifications/read',
    ])
    expect(requests.map((request) => request.body)).toEqual([{ ids: [3] }, { all: true }])
    expect(one.ok && all.ok).toBe(true)
  })

  it('maps 400 of the marking to a rejection', async () => {
    const { fetchFn } = recorder(400, problemBody(400, 'validation-failed'), true)
    const outcome = await markNotificationsRead([], fetchFn)
    expect(outcome.ok).toBe(false)
    if (!outcome.ok) expect(outcome.rejection.status).toBe(400)
  })

  it('throws the rejection of a failed list', async () => {
    const { fetchFn } = recorder(401, problemBody(401, 'unauthorized'), true)
    await expect(fetchNotifications({}, fetchFn)).rejects.toBeInstanceOf(RequestRejected)
  })
})
