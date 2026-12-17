import { describe, expect, it } from 'vitest'
import { problemBody, recorder } from '../../../test/recorder'
import { APPROVAL_TIMEOUT, fetchPrivilegedChangeApproval, updatePrivilegedChangeApproval } from './privilegedChangeApproval'

// the client of the setting "Four-eyes approval" (us-150-four-eyes-approval task 3.1): the version as If-Match and the error mapping

describe('Client of the four-eyes approval setting', () => {
  it('has the limits of the contract', () => {
    expect(APPROVAL_TIMEOUT).toEqual({ min: 1, max: 30 })
  })

  it('reads the setting', async () => {
    const { requests, fetchFn } = recorder(200, { enabled: false, timeoutDays: 7, version: 1 })
    const outcome = await fetchPrivilegedChangeApproval(fetchFn)
    expect(requests[0]!.method).toBe('GET')
    expect(requests[0]!.path).toBe('/api/v1/admin/settings/privileged-change-approval')
    expect(outcome.ok && outcome.value.timeoutDays).toBe(7)
  })

  it('writes the setting with the version as If-Match', async () => {
    const { requests, fetchFn } = recorder(200, { enabled: true, timeoutDays: 14, version: 4 })
    await updatePrivilegedChangeApproval({ enabled: true, timeoutDays: 14 }, 3, fetchFn)
    expect(requests[0]!.method).toBe('PUT')
    expect(requests[0]!.headers.get('If-Match')).toBe('"3"')
    expect(requests[0]!.body).toEqual({ enabled: true, timeoutDays: 14 })
  })

  it.each([
    [400, 'validation-failed'],
    [412, 'stale-version'],
    [422, 'approval-needs-two-administrators'],
    [403, 'forbidden'],
  ])('maps %i %s to a rejection', async (status, type) => {
    const { fetchFn } = recorder(status, problemBody(status, type), true)
    const outcome = await updatePrivilegedChangeApproval({ enabled: true, timeoutDays: 7 }, 1, fetchFn)
    expect(outcome.ok).toBe(false)
    if (!outcome.ok) {
      expect(outcome.rejection.status).toBe(status)
      expect(outcome.rejection.problemType).toBe(type)
    }
  })
})
