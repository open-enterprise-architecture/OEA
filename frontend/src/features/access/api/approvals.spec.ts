import { describe, expect, it } from 'vitest'
import { RequestRejected } from '../../../shared/api/problem'
import { problemBody, recorder } from '../../../test/recorder'
import { APPROVAL_PAGE_SIZE, approveRequest, fetchApprovalRequests, rejectRequest } from './approvals'

// the client of the approval requests (us-150-four-eyes-approval task 3.1): paths, query, bodies and the error mapping

const PAGE = { items: [], page: { page: 0, pageSize: 20, totalElements: 0, totalPages: 0 } }

describe('Client of the approval requests', () => {
  it('lists with the status, the kind, the page and the page size', async () => {
    const { requests, fetchFn } = recorder(200, PAGE)
    await fetchApprovalRequests({ status: 'rejected', kind: 'role-permission', page: 2 }, fetchFn)
    expect(requests[0]!.method).toBe('GET')
    expect(requests[0]!.path).toBe('/api/v1/admin/approval-requests')
    expect(Object.fromEntries(requests[0]!.query)).toEqual({ status: 'rejected', kind: 'role-permission', page: '2', pageSize: String(APPROVAL_PAGE_SIZE) })
  })

  it('lists without a kind and from the first page by default', async () => {
    const { requests, fetchFn } = recorder(200, PAGE)
    await fetchApprovalRequests({ status: 'pending' }, fetchFn)
    expect(requests[0]!.query.has('kind')).toBe(false)
    expect(requests[0]!.query.get('page')).toBe('0')
  })

  it('approves with the comment, or with an empty body without one', async () => {
    const { requests, fetchFn } = recorder(200, {})
    await approveRequest('r1', 'Checked', fetchFn)
    await approveRequest('r2', null, fetchFn)
    await approveRequest('r3', '', fetchFn)
    expect(requests.map((request) => `${request.method} ${request.path}`)).toEqual([
      'POST /api/v1/admin/approval-requests/r1/approve',
      'POST /api/v1/admin/approval-requests/r2/approve',
      'POST /api/v1/admin/approval-requests/r3/approve',
    ])
    expect(requests.map((request) => request.body)).toEqual([{ reason: 'Checked' }, {}, {}])
  })

  it('rejects with the reason', async () => {
    const { requests, fetchFn } = recorder(200, {})
    await rejectRequest('r1', 'Not needed', fetchFn)
    expect(requests[0]!.path).toBe('/api/v1/admin/approval-requests/r1/reject')
    expect(requests[0]!.body).toEqual({ reason: 'Not needed' })
  })

  it.each([
    [403, 'forbidden', { reason: 'self-approval' }],
    [403, 'forbidden', { reason: 'approver-not-person' }],
    [409, 'approval-no-longer-valid', {}],
    [409, 'last-admin-path', {}],
    [400, 'validation-failed', {}],
  ])('maps %i %s to a rejection of the decision', async (status, type, extra) => {
    const { fetchFn } = recorder(status, problemBody(status, type, extra), true)
    const outcome = await approveRequest('r1', null, fetchFn)
    expect(outcome.ok).toBe(false)
    if (!outcome.ok) {
      expect(outcome.rejection.status).toBe(status)
      expect(outcome.rejection.problemType).toBe(type)
      expect(outcome.rejection.reason).toBe((extra as { reason?: string }).reason)
    }
  })

  it('throws the rejection of a failed list', async () => {
    const { fetchFn } = recorder(403, problemBody(403, 'forbidden'), true)
    await expect(fetchApprovalRequests({ status: 'pending' }, fetchFn)).rejects.toBeInstanceOf(RequestRejected)
  })
})
