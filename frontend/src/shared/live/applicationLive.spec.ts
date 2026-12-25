import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { effectScope, nextTick } from 'vue'
import { clearLabels, labels } from '../../i18n/labels'
import { session } from '../state/session'
import { principalKey, useApplicationLive } from './applicationLive'
import { emitLive, stopLive } from './live'
import { routedFetch, type RecordedRequest } from '../../test/fetch'

const ME = { principal: { principalType: 'person', id: 7, displayName: 'Franz' }, permissions: [], roles: [], uiLanguage: 'de', spellChecking: {}, mfaSatisfied: true }

function header(request: RecordedRequest, name: string): string | undefined {
  return (request.init?.headers as Record<string, string> | undefined)?.[name]
}

beforeEach(() => {
  vi.useFakeTimers()
  clearLabels()
})

afterEach(() => {
  stopLive()
  clearLabels()
  session.me = undefined
  vi.useRealTimers()
})

describe('principalKey', () => {
  it('names type and ID, and the admin account without an ID', () => {
    expect(principalKey(ME as never)).toBe('person:7')
    expect(principalKey({ ...ME, principal: { principalType: 'system-admin-account', id: null, displayName: 'admin' } } as never)).toBe('system-admin-account:admin')
  })
})

describe('useApplicationLive', () => {
  it('reloads the labels in the background for i18n_invalidated of the current language, not of another', async () => {
    const recorded: RecordedRequest[] = []
    const fetchFn = routedFetch({ '/api/v1/i18n/de': { body: { a: 'b' }, headers: { ETag: 'W/"2"' } } }, recorded)
    labels.locale = 'de'
    labels.etag = 'W/"1"'
    const scope = effectScope()
    scope.run(() => useApplicationLive(fetchFn))
    emitLive({ type: 'i18n_invalidated', locale: 'en' })
    await vi.advanceTimersByTimeAsync(0)
    expect(recorded).toHaveLength(0)
    emitLive({ type: 'i18n_invalidated', locale: 'de' })
    await vi.advanceTimersByTimeAsync(0)
    expect(recorded).toHaveLength(1)
    expect(header(recorded[0]!, 'OEA-Background')).toBe('true')
    scope.stop()
  })

  it('reloads the labels in the background for metamodel_updated, so that an added or removed enumeration value shows (US-172, design D9)', async () => {
    const recorded: RecordedRequest[] = []
    const fetchFn = routedFetch({ '/api/v1/i18n/de': { body: { 'property-def.p.value.active': 'Aktiv' }, headers: { ETag: 'W/"2"' } } }, recorded)
    labels.locale = 'de'
    labels.etag = 'W/"1"'
    const scope = effectScope()
    scope.run(() => useApplicationLive(fetchFn))
    emitLive({ type: 'metamodel_updated' })
    await vi.advanceTimersByTimeAsync(0)
    expect(recorded).toHaveLength(1)
    expect(recorded[0]!.path).toBe('/api/v1/i18n/de')
    expect(header(recorded[0]!, 'OEA-Background')).toBe('true')
    expect(header(recorded[0]!, 'If-None-Match')).toBe('W/"1"')
    expect(labels.bundle['property-def.p.value.active']).toBe('Aktiv')
    scope.stop()
  })

  it('reads no labels for metamodel_updated before any were loaded', async () => {
    const recorded: RecordedRequest[] = []
    const fetchFn = routedFetch({ '/api/v1/i18n/de': { body: {} } }, recorded)
    const scope = effectScope()
    scope.run(() => useApplicationLive(fetchFn))
    emitLive({ type: 'metamodel_updated' })
    await vi.advanceTimersByTimeAsync(0)
    expect(recorded).toHaveLength(0)
    scope.stop()
  })

  it('reads the identity again in the background for access_changed', async () => {
    const recorded: RecordedRequest[] = []
    const fetchFn = routedFetch({ '/api/v1/me': { body: ME }, '/api/v1/i18n/de': { body: {}, headers: { ETag: 'W/"1"' } } }, recorded)
    session.me = undefined
    const scope = effectScope()
    scope.run(() => useApplicationLive(fetchFn))
    emitLive({ type: 'access_changed', purgeLocalData: false })
    await vi.advanceTimersByTimeAsync(0)
    expect(recorded[0]!.path).toBe('/api/v1/me')
    expect(header(recorded[0]!, 'OEA-Background')).toBe('true')
    scope.stop()
  })

  it('opens the stream when a person is signed in and closes it on logout', async () => {
    let signal: AbortSignal | undefined | null
    const opened = vi.fn(async (_url: RequestInfo | URL, init?: RequestInit) => {
      signal = init?.signal
      return new Response(new ReadableStream({ start() {} }), { status: 200 })
    }) as unknown as typeof fetch
    const scope = effectScope()
    scope.run(() => useApplicationLive(opened))
    expect(opened).toHaveBeenCalledTimes(0)
    session.me = ME as never
    await nextTick()
    await vi.advanceTimersByTimeAsync(0)
    expect(opened).toHaveBeenCalledTimes(1)
    expect(signal?.aborted).toBe(false)
    session.me = undefined
    await nextTick()
    expect(signal?.aborted).toBe(true)
    scope.stop()
  })

  it('reads the identity again when the stream ends with session_ended, and opens no second stream', async () => {
    const recorded: RecordedRequest[] = []
    const responses = routedFetch({ '/api/v1/me': { status: 401, body: { type: 'urn:oea:problem:unauthorized', title: 'x', status: 401 } } }, recorded)
    const fetchFn = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
      if (String(input).includes('/events/stream')) {
        return new Response('data: {"type":"session_ended","reason":"revoked","purgeLocalData":true}\n\n', { status: 200 })
      }
      return responses(input, init)
    }) as unknown as typeof fetch
    session.me = ME as never
    const scope = effectScope()
    scope.run(() => useApplicationLive(fetchFn))
    await vi.advanceTimersByTimeAsync(60_000)
    expect(vi.mocked(fetchFn).mock.calls.filter(([url]) => String(url).includes('/events/stream'))).toHaveLength(1)
    expect(recorded.some((request) => request.path === '/api/v1/me')).toBe(true)
    expect(session.me).toBeUndefined()
    scope.stop()
  })
})
