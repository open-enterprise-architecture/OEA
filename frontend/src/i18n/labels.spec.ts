import { afterEach, describe, expect, it, vi } from 'vitest'
import { routedFetch, type RecordedRequest } from '../test/fetch'
import { clearLabels, enumLabel, label, labelKeys, labels, loadLabels, REFRESH_INTERVAL_MS, reloadLabelsInBackground, startLabels } from './labels'

const KEY = 'metatype.5a000000-0000-4000-8000-000000000001.name'

function header(request: RecordedRequest, name: string): string | undefined {
  return (request.init?.headers as Record<string, string> | undefined)?.[name]
}

// US-140 AC1 and AC2; design D7 of us-140-dynamic-labels
describe('label store', () => {
  afterEach(() => {
    clearLabels()
    vi.useRealTimers()
  })

  it('loads the bundle of the locale and falls back to the name', async () => {
    const recorded: RecordedRequest[] = []
    const fetchFn = routedFetch({ '/api/v1/i18n/de': { body: { [KEY]: 'Anwendungskomponente' }, headers: { ETag: 'W/"1"' } } }, recorded)
    await loadLabels('de', fetchFn)
    expect(recorded[0]!.path).toBe('/api/v1/i18n/de')
    expect(header(recorded[0]!, 'If-None-Match')).toBeUndefined()
    expect(label(KEY, 'Application Component')).toBe('Anwendungskomponente')
    expect(label('metatype.unknown.name', 'Zone')).toBe('Zone')
    expect(labels.etag).toBe('W/"1"')
  })

  it('sends the known ETag and keeps the labels on 304', async () => {
    await loadLabels('de', routedFetch({ '/api/v1/i18n/de': { body: { [KEY]: 'Anwendungskomponente' }, headers: { ETag: 'W/"1"' } } }))
    const recorded: RecordedRequest[] = []
    const notModified: typeof fetch = async (input, init) => {
      recorded.push({ path: String(input), init })
      return new Response(null, { status: 304 })
    }
    await loadLabels('de', notModified)
    expect(header(recorded[0]!, 'If-None-Match')).toBe('W/"1"')
    expect(label(KEY, 'Application Component')).toBe('Anwendungskomponente')
  })

  it('replaces the labels when the ETag changed', async () => {
    await loadLabels('de', routedFetch({ '/api/v1/i18n/de': { body: { [KEY]: 'Anwendungskomponente' }, headers: { ETag: 'W/"1"' } } }))
    await loadLabels('de', routedFetch({ '/api/v1/i18n/de': { body: { [KEY]: 'Applikation' }, headers: { ETag: 'W/"2"' } } }))
    expect(label(KEY, 'Application Component')).toBe('Applikation')
    expect(labels.etag).toBe('W/"2"')
  })

  it('checks the bundle again every five minutes', async () => {
    vi.useFakeTimers()
    const recorded: RecordedRequest[] = []
    const fetchFn = routedFetch({ '/api/v1/i18n/de': { body: { [KEY]: 'Anwendungskomponente' }, headers: { ETag: 'W/"1"' } } }, recorded)
    await startLabels('de', fetchFn)
    expect(REFRESH_INTERVAL_MS).toBe(300_000)
    await vi.advanceTimersByTimeAsync(REFRESH_INTERVAL_MS - 1)
    expect(recorded).toHaveLength(1)
    await vi.advanceTimersByTimeAsync(1)
    expect(recorded).toHaveLength(2)
    expect(header(recorded[1]!, 'If-None-Match')).toBe('W/"1"')
    clearLabels()
    await vi.advanceTimersByTimeAsync(REFRESH_INTERVAL_MS)
    expect(recorded).toHaveLength(2)
  })

  // spec identity/sessions "Background reads" (US-167, design D5): the periodic check is no activity of the session
  it('sends OEA-Background on the periodic check and on the reload for an event, not on the first load', async () => {
    vi.useFakeTimers()
    const recorded: RecordedRequest[] = []
    const fetchFn = routedFetch({ '/api/v1/i18n/de': { body: { [KEY]: 'Anwendungskomponente' }, headers: { ETag: 'W/"1"' } } }, recorded)
    await startLabels('de', fetchFn)
    expect(header(recorded[0]!, 'OEA-Background')).toBeUndefined()
    await vi.advanceTimersByTimeAsync(REFRESH_INTERVAL_MS)
    expect(header(recorded[1]!, 'OEA-Background')).toBe('true')
    await reloadLabelsInBackground('de', fetchFn)
    expect(header(recorded[2]!, 'OEA-Background')).toBe('true')
  })
})

// US-172, issue #475, design D9 of us-172-message-log: the text of a value of an enumeration
describe('enumLabel', () => {
  const PROPERTY = 'a1000000-0000-4000-8000-0000000000c3'

  afterEach(() => clearLabels())

  it('builds the key from the property and the stored value', () => {
    expect(labelKeys.enumValueOf(PROPERTY, 'active')).toBe(`property-def.${PROPERTY}.value.active`)
  })

  it('returns the translated text of the stored value', async () => {
    await loadLabels('de', routedFetch({ '/api/v1/i18n/de': { body: { [`property-def.${PROPERTY}.value.active`]: 'Aktiv' }, headers: { ETag: 'W/"1"' } } }))
    expect(enumLabel(PROPERTY, 'active')).toBe('Aktiv')
  })

  it.each([
    ['a value without a key, e.g. one removed from the metamodel', PROPERTY, 'retired'],
    ['a value of another property', 'a1000000-0000-4000-8000-0000000000ff', 'active'],
    ['no property', undefined, 'active'],
    ['no property (null)', null, 'active'],
  ])('returns the stored value for %s', async (_name, property, value) => {
    await loadLabels('de', routedFetch({ '/api/v1/i18n/de': { body: { [`property-def.${PROPERTY}.value.active`]: 'Aktiv' }, headers: { ETag: 'W/"1"' } } }))
    expect(enumLabel(property, value)).toBe(value)
  })

  it('returns the stored value while no bundle is read', () => {
    expect(enumLabel(PROPERTY, 'active')).toBe('active')
  })

  it('takes any character of a stored value, the key being exact', async () => {
    const value = 'In "Review" / 2. Stufe .. ü'
    await loadLabels('de', routedFetch({ '/api/v1/i18n/de': { body: { [`property-def.${PROPERTY}.value.${value}`]: 'Prüfung' } } }))
    expect(enumLabel(PROPERTY, value)).toBe('Prüfung')
    expect(enumLabel(PROPERTY, 'in "review" / 2. stufe .. ü')).toBe('in "review" / 2. stufe .. ü')
  })

  it('shows a changed text and an added value at once after the bundle was read again', async () => {
    await loadLabels('de', routedFetch({ '/api/v1/i18n/de': { body: { [`property-def.${PROPERTY}.value.active`]: 'Aktiv' }, headers: { ETag: 'W/"1"' } } }))
    expect(enumLabel(PROPERTY, 'planned')).toBe('planned')
    await reloadLabelsInBackground('de', routedFetch({ '/api/v1/i18n/de': { body: { [`property-def.${PROPERTY}.value.active`]: 'In Betrieb', [`property-def.${PROPERTY}.value.planned`]: 'Geplant' }, headers: { ETag: 'W/"2"' } } }))
    expect(enumLabel(PROPERTY, 'active')).toBe('In Betrieb')
    expect(enumLabel(PROPERTY, 'planned')).toBe('Geplant')
  })
})
