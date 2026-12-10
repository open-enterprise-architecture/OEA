// The scheduling of the spell checking that needs no editor (design D3 of us-082-spell-checking-text-fields): the request
// with its timeout, the cache of the matches, the limit of concurrent requests, the pause after a failure and the cutting of
// long texts. There is one scheduler per page, shared by the chapter editor and the text fields (US-082, REQ-080).

/** The idle pause after the last change before a changed text is sent. */
export const SPELL_PAUSE_MS = 500
/** A request that is still open after this time is aborted and counts as a failure (the backend gives up after 10 s). */
export const SPELL_REQUEST_TIMEOUT_MS = 15_000
/** After a failure the next request goes out no earlier than this time later. */
export const SPELL_RETRY_MS = 30_000
/** A request holds at most this many UTF-16 code units (the limit of the contract). */
export const SPELL_REQUEST_MAX = 20_000
/** At most this many requests of the page run at the same time. */
export const SPELL_CONCURRENCY = 2
/** The cache holds the matches of at most this many texts, the least recently used one leaves first. */
export const SPELL_CACHE_MAX = 500

export type SpellCategory = 'spelling' | 'grammar' | 'style'

/** A match of the check; offset and length are UTF-16 code units of the checked text. */
export interface SpellMatch {
  offset: number
  length: number
  category: SpellCategory
  message: string
  suggestions: string[]
}

/** The answer of one check: the matches, or a failure of any kind (409, 429, 502, a network error). */
export type SpellOutcome = { ok: true; matches: SpellMatch[] } | { ok: false }

/** One request of a client: it must end when the signal aborts. */
export type SpellCheckFn = (text: string, language: string, signal: AbortSignal) => Promise<SpellOutcome>

/** A text, or the piece of one, that is cached and sent as a whole. */
export interface SpellUnit {
  key: string
  text: string
  /** the offset of the unit in the text it was cut from */
  offset: number
}

/** Units joined into one request. */
export interface SpellBatch<U extends SpellUnit = SpellUnit> {
  /** the units with their offset in the joined text */
  units: { unit: U; start: number }[]
  text: string
}

/** The cache key of a text. */
export function spellKey(language: string, text: string): string {
  return `${language}\u0000${text}`
}

function isHighSurrogate(code: number): boolean {
  return code >= 0xd800 && code <= 0xdbff
}

/** Cuts a text longer than the request limit at the last whitespace before it, never inside a surrogate pair; blank pieces are dropped. */
export function splitText(value: string): { text: string; offset: number }[] {
  const pieces: { text: string; offset: number }[] = []
  let offset = 0
  while (offset < value.length) {
    let end = Math.min(value.length, offset + SPELL_REQUEST_MAX)
    if (end < value.length) {
      const slice = value.slice(offset, end)
      const space = Math.max(slice.lastIndexOf(' '), slice.lastIndexOf('\n'), slice.lastIndexOf('\t'))
      if (space > 0) end = offset + space + 1
      else if (isHighSurrogate(value.charCodeAt(end - 1))) end--
    }
    const text = value.slice(offset, end)
    if (text.trim() !== '') pieces.push({ text, offset })
    offset = end
  }
  return pieces
}

/** The units of a text: one per piece. */
export function textUnits(value: string, language: string): SpellUnit[] {
  return splitText(value).map((piece) => ({ key: spellKey(language, piece.text), ...piece }))
}

/** Joins units into requests of at most the request limit, separated by a blank line. */
export function batchesOf<U extends { text: string }>(units: U[]): SpellBatch<U & SpellUnit>[] {
  const batches: SpellBatch<U & SpellUnit>[] = []
  let current: SpellBatch<U & SpellUnit> | undefined
  for (const unit of units as (U & SpellUnit)[]) {
    if (current && current.text.length + 2 + unit.text.length <= SPELL_REQUEST_MAX) {
      current.units.push({ unit, start: current.text.length + 2 })
      current.text += `\n\n${unit.text}`
    } else {
      current = { units: [{ unit, start: 0 }], text: unit.text }
      batches.push(current)
    }
  }
  return batches
}

/** A cache of the matches by language and text; the least recently used entry leaves first. */
export class MatchCache {
  private readonly entries = new Map<string, SpellMatch[]>()

  get(key: string): SpellMatch[] | undefined {
    const matches = this.entries.get(key)
    if (matches !== undefined) {
      this.entries.delete(key)
      this.entries.set(key, matches)
    }
    return matches
  }

  has(key: string): boolean {
    return this.entries.has(key)
  }

  set(key: string, matches: SpellMatch[]) {
    this.entries.delete(key)
    this.entries.set(key, matches)
    if (this.entries.size > SPELL_CACHE_MAX) {
      this.entries.delete(this.entries.keys().next().value as string)
    }
  }

  clear() {
    this.entries.clear()
  }

  get size(): number {
    return this.entries.size
  }
}

interface Waiter {
  resolve: (acquired: boolean) => void
}

/** The state shared by all clients of the page. */
export class SpellScheduler {
  readonly cache = new MatchCache()
  private running = 0
  private waiting: Waiter[] = []
  private lastFailure: number | undefined
  private failed = false
  private readonly clients = new Set<SpellClient>()

  /** A client with its own pause and passes; the failure state is shared. */
  client(check: SpellCheckFn, onFailure: (failed: boolean) => void): SpellClient {
    const client = new SpellClient(this, check, onFailure)
    this.clients.add(client)
    if (this.failed) onFailure(true)
    return client
  }

  /** @internal */
  release(client: SpellClient) {
    this.clients.delete(client)
  }

  /** The time until the next request may go out after a failure; 0 when it may go out now. */
  retryIn(): number {
    if (this.lastFailure === undefined) return 0
    return Math.max(0, SPELL_RETRY_MS - (Date.now() - this.lastFailure))
  }

  get hasFailed(): boolean {
    return this.failed
  }

  /** @internal */
  fail() {
    this.lastFailure = Date.now()
    this.setFailed(true)
  }

  /** @internal */
  succeed() {
    this.setFailed(false)
  }

  private setFailed(value: boolean) {
    if (this.failed === value) return
    this.failed = value
    for (const client of this.clients) client.onFailure(value)
  }

  /** @internal waits for a free slot; `false` when the signal aborted first. */
  acquire(signal: AbortSignal): Promise<boolean> {
    if (signal.aborted) return Promise.resolve(false)
    if (this.running < SPELL_CONCURRENCY) {
      this.running++
      return Promise.resolve(true)
    }
    return new Promise<boolean>((resolve) => {
      const waiter: Waiter = { resolve }
      this.waiting.push(waiter)
      signal.addEventListener(
        'abort',
        () => {
          const index = this.waiting.indexOf(waiter)
          if (index >= 0) {
            this.waiting.splice(index, 1)
            resolve(false)
          }
        },
        { once: true },
      )
    })
  }

  /** @internal */
  free() {
    const next = this.waiting.shift()
    if (next) next.resolve(true)
    else this.running = Math.max(0, this.running - 1)
  }

  /** Forgets the cache, the queue and the failure state (a test, or a new session). */
  reset() {
    this.cache.clear()
    for (const waiter of this.waiting.splice(0)) waiter.resolve(false)
    this.running = 0
    this.lastFailure = undefined
    this.failed = false
  }
}

/** One user of the scheduler: the chapter editor or a field. A newer pass of a client aborts its older one only. */
export class SpellClient {
  private controller: AbortController | undefined

  private readonly scheduler: SpellScheduler
  private readonly check: SpellCheckFn
  readonly onFailure: (failed: boolean) => void

  constructor(scheduler: SpellScheduler, check: SpellCheckFn, onFailure: (failed: boolean) => void) {
    this.scheduler = scheduler
    this.check = check
    this.onFailure = onFailure
  }

  /** Aborts the open pass of this client. */
  abort() {
    this.controller?.abort()
    this.controller = undefined
  }

  /** Aborts the pass and leaves the scheduler. */
  dispose() {
    this.abort()
    this.scheduler.release(this)
  }

  /** Runs the batches with at most the shared number of requests, caching the answers; `onAnswer` runs after each cached batch. */
  async run(batches: SpellBatch[], language: string, onAnswer: () => void): Promise<void> {
    this.abort()
    const current = new AbortController()
    this.controller = current
    let next = 0
    let stop = false
    const worker = async () => {
      while (!stop && !current.signal.aborted) {
        const batch = batches[next++]
        if (!batch) return
        if (!(await this.send(batch, language, current, onAnswer))) stop = true
      }
    }
    await Promise.all(Array.from({ length: SPELL_CONCURRENCY }, worker))
  }

  /** One request; `false` after a failure of any kind. */
  private async send(batch: SpellBatch, language: string, pass: AbortController, onAnswer: () => void): Promise<boolean> {
    if (!(await this.scheduler.acquire(pass.signal))) return true
    const request = new AbortController()
    const abort = () => request.abort()
    pass.signal.addEventListener('abort', abort)
    let timedOut = false
    const timeout = setTimeout(() => {
      timedOut = true
      request.abort()
    }, SPELL_REQUEST_TIMEOUT_MS)
    let outcome: SpellOutcome
    try {
      outcome = await Promise.race([
        this.check(batch.text, language, request.signal),
        new Promise<SpellOutcome>((resolve) => request.signal.addEventListener('abort', () => resolve({ ok: false }))),
      ])
    } catch {
      outcome = { ok: false }
    } finally {
      clearTimeout(timeout)
      pass.signal.removeEventListener('abort', abort)
      this.scheduler.free()
    }
    // a newer pass replaced this one: its answer and its abort say nothing about the server
    if (pass.signal.aborted && !timedOut) return true
    if (!outcome.ok) {
      this.scheduler.fail()
      return false
    }
    this.scheduler.succeed()
    for (const { unit, start } of batch.units) {
      const end = start + unit.text.length
      this.scheduler.cache.set(
        unit.key,
        outcome.matches
          .filter((match) => match.offset >= start && match.offset + match.length <= end)
          .map((match) => ({ ...match, offset: match.offset - start })),
      )
    }
    onAnswer()
    return true
  }
}

/** The scheduler of the page. */
export const spellScheduler = new SpellScheduler()

/** Clears cache, queue and failure state of the page scheduler. */
export function resetSpellScheduler(): void {
  spellScheduler.reset()
}
