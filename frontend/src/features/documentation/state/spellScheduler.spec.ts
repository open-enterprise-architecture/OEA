import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import {
  MatchCache,
  SPELL_CACHE_MAX,
  SPELL_REQUEST_MAX,
  SPELL_REQUEST_TIMEOUT_MS,
  SPELL_RETRY_MS,
  SpellScheduler,
  batchesOf,
  splitText,
  textUnits,
  type SpellCheckFn,
  type SpellOutcome,
} from './spellScheduler'

// spec platform/spell-checking "Spell checking in text fields" (design D3 of us-082-spell-checking-text-fields): the
// scheduler shared by the chapter editor and the fields

beforeEach(() => vi.useFakeTimers())
afterEach(() => vi.useRealTimers())

const advance = (ms: number) => vi.advanceTimersByTimeAsync(ms)
const ok = (): SpellOutcome => ({ ok: true, matches: [] })

interface Pending {
  text: string
  signal: AbortSignal
  resolve: (outcome: SpellOutcome) => void
}

/** A check that stays open until the test answers it. */
function hanging() {
  const pending: Pending[] = []
  const check = vi.fn<SpellCheckFn>((text, _language, signal) => new Promise<SpellOutcome>((resolve) => pending.push({ text, signal, resolve })))
  return { pending, check }
}

/** Runs one text as a client would. */
function run(client: ReturnType<SpellScheduler['client']>, ...texts: string[]) {
  const units = texts.flatMap((text) => textUnits(text, 'de-DE'))
  return client.run(
    units.map((unit) => ({ units: [{ unit, start: 0 }], text: unit.text })),
    'de-DE',
    () => undefined,
  )
}

describe('the concurrency', () => {
  it('runs 2 requests of two fields at the same time and lets the third wait', async () => {
    const scheduler = new SpellScheduler()
    const { pending, check } = hanging()
    const one = scheduler.client(check, () => undefined)
    const two = scheduler.client(check, () => undefined)
    const three = scheduler.client(check, () => undefined)
    void run(one, 'eins')
    void run(two, 'zwei')
    void run(three, 'drei')
    await advance(0)
    expect(check).toHaveBeenCalledTimes(2)
    pending[0]!.resolve(ok())
    await advance(0)
    expect(check).toHaveBeenCalledTimes(3)
    expect(pending.map((request) => request.text)).toEqual(['eins', 'zwei', 'drei'])
  })

  it('aborts the older request of a client, also one that waits, but not the request of another client', async () => {
    const scheduler = new SpellScheduler()
    const { pending, check } = hanging()
    const field = scheduler.client(check, () => undefined)
    const other = scheduler.client(check, () => undefined)
    const editor = scheduler.client(check, () => undefined)
    void run(other, 'andere')
    void run(editor, 'editor')
    void run(field, 'alt')
    await advance(0)
    expect(check).toHaveBeenCalledTimes(2)
    // the older pass of the field waits for a slot; the newer pass replaces it
    void run(field, 'neu')
    await advance(0)
    pending[0]!.resolve(ok())
    await advance(0)
    expect(check).toHaveBeenCalledTimes(3)
    expect(pending[2]!.text).toBe('neu')
    expect(pending[0]!.signal.aborted).toBe(false)
    expect(pending[1]!.signal.aborted).toBe(false)
    // a running request of the field is aborted by its next pass, the others stay
    pending[1]!.resolve(ok())
    await advance(0)
    void run(field, 'neuer')
    await advance(0)
    expect(pending[2]!.signal.aborted).toBe(true)
  })
})

describe('the cache', () => {
  it('holds 500 entries and the 501st evicts the least recently used one', () => {
    const cache = new MatchCache()
    for (let index = 0; index < SPELL_CACHE_MAX; index++) cache.set(`k${index}`, [])
    expect(cache.size).toBe(500)
    cache.get('k0')
    cache.set('k500', [])
    expect(cache.size).toBe(500)
    expect(cache.has('k0')).toBe(true)
    expect(cache.has('k1')).toBe(false)
  })

  it('stores the answer once, so the same text is not sent again by the caller', async () => {
    const scheduler = new SpellScheduler()
    const check = vi.fn<SpellCheckFn>(async () => ok())
    const client = scheduler.client(check, () => undefined)
    await run(client, 'Fehlr')
    expect(scheduler.cache.has(textUnits('Fehlr', 'de-DE')[0]!.key)).toBe(true)
  })
})

describe('the texts', () => {
  const word = (length: number) => 'a'.repeat(length)

  it.each([
    [SPELL_REQUEST_MAX, 1],
    [SPELL_REQUEST_MAX + 1, 2],
  ])('cuts a text of %i code units into %i request(s)', (length, requests) => {
    const text = `${word(100)} ${word(length - 101)}`
    expect(text.length).toBe(length)
    expect(splitText(text)).toHaveLength(requests)
    expect(batchesOf(textUnits(text, 'de-DE'))).toHaveLength(requests)
  })

  it('cuts at the last whitespace before the limit', () => {
    const text = `${word(19_000)} ${word(900)} ${word(500)}`
    const pieces = splitText(text)
    expect(pieces).toHaveLength(2)
    expect(pieces[0]!.text).toHaveLength(19_902)
    expect(pieces[0]!.text.endsWith(' ')).toBe(true)
    expect(pieces[1]!.offset).toBe(pieces[0]!.text.length)
  })

  it('never cuts inside a surrogate pair', () => {
    const text = `${word(SPELL_REQUEST_MAX - 1)}\u{1F600}${word(10)}`
    const pieces = splitText(text)
    expect(pieces).toHaveLength(2)
    expect(pieces[0]!.text.length).toBe(SPELL_REQUEST_MAX - 1)
    expect(pieces[1]!.text.startsWith('\u{1F600}')).toBe(true)
  })

  it.each([
    ['', 0],
    ['   \n\t', 0],
    ['a', 1],
  ])('has %j as %i unit(s): nothing blank is sent, one character is', (text, count) => {
    expect(textUnits(text, 'de-DE')).toHaveLength(count)
  })
})

describe('the timeout and the failures', () => {
  it('keeps a request open at 14999 ms and aborts it at 15000 ms as a failure', async () => {
    const scheduler = new SpellScheduler()
    const { pending, check } = hanging()
    const failures: boolean[] = []
    const client = scheduler.client(check, (failed) => failures.push(failed))
    void run(client, 'Fehlr')
    await advance(SPELL_REQUEST_TIMEOUT_MS - 1)
    expect(pending[0]!.signal.aborted).toBe(false)
    expect(failures).toEqual([])
    await advance(1)
    expect(pending[0]!.signal.aborted).toBe(true)
    expect(failures).toEqual([true])
  })

  it('allows no retry at 29999 ms after a failure and one at 30000 ms', async () => {
    const scheduler = new SpellScheduler()
    const client = scheduler.client(async () => ({ ok: false }), () => undefined)
    expect(scheduler.retryIn()).toBe(0)
    await run(client, 'Fehlr')
    await advance(SPELL_RETRY_MS - 1)
    expect(scheduler.retryIn()).toBe(1)
    await advance(1)
    expect(scheduler.retryIn()).toBe(0)
  })

  it('reports a failure seen by one client to all and clears it with the next answer', async () => {
    const scheduler = new SpellScheduler()
    let answer: SpellOutcome = { ok: false }
    const check: SpellCheckFn = async () => answer
    const first: boolean[] = []
    const second: boolean[] = []
    const one = scheduler.client(check, (failed) => first.push(failed))
    scheduler.client(check, (failed) => second.push(failed))
    await run(one, 'Fehlr')
    expect(first).toEqual([true])
    expect(second).toEqual([true])
    answer = ok()
    await run(one, 'noch')
    expect(first).toEqual([true, false])
    expect(second).toEqual([true, false])
    // a client that starts during a failure learns of it at once
    answer = { ok: false }
    await run(one, 'wieder')
    const late: boolean[] = []
    scheduler.client(check, (failed) => late.push(failed))
    expect(late).toEqual([true])
  })

  it('counts a network error as a failure', async () => {
    const scheduler = new SpellScheduler()
    const failures: boolean[] = []
    const client = scheduler.client(() => Promise.reject(new TypeError('network')), (failed) => failures.push(failed))
    await run(client, 'Fehlr')
    expect(failures).toEqual([true])
  })
})
