import type { components } from '../../../shared/api/generated/schema'
import { api, orThrow, type Outcome } from '../../../shared/api/client'

// The in-app notifications of the person (design D7 of us-150-four-eyes-approval): the latest ones with the number of
// unread ones, and marking as read. The server stores no text; the client localizes `kind` and `payload`.

export type AppNotification = components['schemas']['Notification']
export type NotificationPage = components['schemas']['NotificationPage']

export type { Outcome }

/** GET /me/notifications: 50 per page, newest first; `cursor` continues after an earlier page. */
export async function fetchNotifications(
  options: { unreadOnly?: boolean; cursor?: string | null } = {},
  fetchFn: typeof fetch = fetch,
): Promise<NotificationPage> {
  return orThrow(
    await api(fetchFn).get('/me/notifications', {
      query: { unreadOnly: options.unreadOnly ? true : undefined, cursor: options.cursor ?? undefined },
    }),
  )
}

/** POST /me/notifications/read: marks the given IDs (1 to 100) as read. */
export function markNotificationsRead(ids: number[], fetchFn: typeof fetch = fetch): Promise<Outcome<void>> {
  return api(fetchFn).post('/me/notifications/read', { body: { ids } })
}

/** POST /me/notifications/read: marks every own notification as read. */
export function markAllNotificationsRead(fetchFn: typeof fetch = fetch): Promise<Outcome<void>> {
  return api(fetchFn).post('/me/notifications/read', { body: { all: true } })
}
