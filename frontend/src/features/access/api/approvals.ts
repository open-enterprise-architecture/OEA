import type { components } from '../../../shared/api/generated/schema'
import { api, orThrow, type Outcome } from '../../../shared/api/client'

// Four-eyes approval requests (SCR-071, US-150; design D2, D4, D5 and D8 of us-150-four-eyes-approval): the list with its
// filters, the approval with an optional comment, and the rejection with a required reason, which is also the withdrawal
// of the own request.

export type ApprovalRequest = components['schemas']['ApprovalRequest']
export type ApprovalStatus = ApprovalRequest['status']
export type ApprovalKind = ApprovalRequest['kind']

export type { Outcome }

/** The statuses of the filter, in the order of the screen; `pending` is the default. */
export const APPROVAL_STATUSES: ApprovalStatus[] = ['pending', 'approved', 'rejected', 'expired', 'cancelled']
export const APPROVAL_KINDS: ApprovalKind[] = ['role-assignment', 'idp-group-mapping', 'role-permission']

/** The longest comment of an approval and the longest reason of a rejection. */
export const APPROVAL_REASON_LIMIT = 500

/** The page size of the list (the screen loads further pages with "Load more"). */
export const APPROVAL_PAGE_SIZE = 20

export interface ApprovalPage {
  items: ApprovalRequest[]
  page: { page: number; pageSize: number; totalElements: number; totalPages: number }
}

/** GET /admin/approval-requests: the requests by status (default `pending`) and kind, newest first. */
export async function fetchApprovalRequests(
  filter: { status: ApprovalStatus; kind?: ApprovalKind; page?: number },
  fetchFn: typeof fetch = fetch,
): Promise<ApprovalPage> {
  return orThrow(
    await api(fetchFn).get('/admin/approval-requests', {
      query: { status: filter.status, kind: filter.kind, page: filter.page ?? 0, pageSize: APPROVAL_PAGE_SIZE },
    }),
  ) as ApprovalPage
}

/** POST .../approve with an optional comment: 403 `self-approval` or `approver-not-person`, 409 for a decided, expired or no longer valid request. */
export function approveRequest(id: string, reason: string | null, fetchFn: typeof fetch = fetch): Promise<Outcome<ApprovalRequest>> {
  return api(fetchFn).post('/admin/approval-requests/{requestId}/approve', {
    path: { requestId: id },
    body: reason ? { reason } : {},
  })
}

/** POST .../reject with the required reason; for the own request this is the withdrawal. */
export function rejectRequest(id: string, reason: string, fetchFn: typeof fetch = fetch): Promise<Outcome<ApprovalRequest>> {
  return api(fetchFn).post('/admin/approval-requests/{requestId}/reject', { path: { requestId: id }, body: { reason } })
}
