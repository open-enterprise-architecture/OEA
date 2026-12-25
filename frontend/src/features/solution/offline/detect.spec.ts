import { describe, expect, it } from 'vitest'
import { RequestRejected, type Rejection } from '../../../shared/api/problem'
import { failedOffline, keepsOffline } from './detect'

// spec solution/solution-offline "Saving without connection" (gateway and application; US-169 AC1, AC5; design D1)

const rejection = (status: number, problemType = 'unknown'): Rejection => ({ status, problemType, invalidFields: [] })

describe('keepsOffline', () => {
  it.each([
    [401, 'unauthorized', true],
    [401, 'unknown', true],
    [502, 'unknown', true],
    [503, 'unknown', true],
    [504, 'unknown', true],
    [502, 'rendering-failed', false],
    [503, 'query-timeout', false],
    [504, 'upstream', false],
    [400, 'unknown', false],
    [403, 'forbidden', false],
    [404, 'unknown', false],
    [409, 'solution-completed', false],
    [412, 'stale-version', false],
    [422, 'validation-failed', false],
    [429, 'unknown', false],
    [500, 'unknown', false],
    [501, 'unknown', false],
    [505, 'unknown', false],
  ])('%i %s keeps: %s', (status, problemType, kept) => {
    expect(keepsOffline(rejection(status, problemType))).toBe(kept)
  })

  it('keeps nothing for no rejection', () => {
    expect(keepsOffline(undefined)).toBe(false)
  })
})

describe('failedOffline', () => {
  it.each([
    ['a rejected fetch', new TypeError('network'), true],
    ['a rejection of a gateway', new RequestRejected(rejection(502)), true],
    ['a rejection of the session', new RequestRejected(rejection(401)), true],
    ['a rejection of the application', new RequestRejected(rejection(422, 'validation-failed')), false],
    ['an error of the code', new RangeError('bug'), false],
    ['an aborted request', new DOMException('aborted', 'AbortError'), false],
  ])('%s keeps: %s', (_name, error, kept) => {
    expect(failedOffline(error)).toBe(kept)
  })
})
