// The connection to the event stream of one browser (design D6 of us-167-live-views): `fetch` with a stream reader,
// because `EventSource` shows neither the status nor the headers. It reconnects with a growing wait and stops where the
// server says that retrying is pointless.
import { SseParser, type LiveEvent } from './sse'

export const STREAM_PATH = '/api/v1/events/stream'

/** Waits before the reconnects: 1, 2, 4, 8, 16 s, then 30 s. */
export function backoffMs(attempt: number, random: number = Math.random()): number {
  const base = Math.min(30_000, 1000 * 2 ** Math.min(attempt, 5))
  // up to 20 % shorter, so that many clients do not return at the same moment
  return Math.round(base * (1 - 0.2 * random))
}

/** The server writes at least every 15 s; a stream silent for this long is broken, even if no error says so. */
export const SILENCE_TIMEOUT_MS = 35_000

export type EndReason = 'unauthorized' | 'unavailable' | 'session-ended' | 'stopped'

export interface ConnectionOptions {
  fetchFn?: typeof fetch
  onOpen: () => void
  /** no stream: the server closed it, the connection broke or an attempt to open it failed */
  onClose: () => void
  onEvent: (event: LiveEvent) => void
  onHeartbeat: () => void
  /** the connection ends for good: 401, 403, 404, or the event `session_ended` */
  onEnd: (reason: EndReason) => void
  random?: () => number
}

export interface Connection {
  stop: () => void
}

function sleep(ms: number, signal: AbortSignal): Promise<void> {
  return new Promise((resolve) => {
    const timer = setTimeout(done, ms)
    function done() {
      signal.removeEventListener('abort', done)
      clearTimeout(timer)
      resolve()
    }
    signal.addEventListener('abort', done)
  })
}

/** The seconds of `Retry-After`, in milliseconds; none for anything else (a date is not used by the server). */
function retryAfter(response: Response): number | undefined {
  const seconds = Number(response.headers.get('Retry-After'))
  return Number.isFinite(seconds) && seconds > 0 ? seconds * 1000 : undefined
}

export function connect(options: ConnectionOptions): Connection {
  const controller = new AbortController()
  const { signal } = controller
  const random = options.random ?? Math.random
  const call = options.fetchFn ?? fetch
  let attempt = 0

  async function run() {
    while (!signal.aborted) {
      let wait = backoffMs(attempt, random())
      try {
        const response = await call(STREAM_PATH, {
          credentials: 'same-origin',
          headers: { Accept: 'text/event-stream', 'OEA-Background': 'true' },
          signal,
        })
        if (response.status === 401) {
          return options.onEnd('unauthorized')
        }
        if (response.status === 403 || response.status === 404) {
          return options.onEnd('unavailable')
        }
        if (response.status === 429 || response.status === 503) {
          wait = retryAfter(response) ?? wait
          options.onClose()
        } else if (response.ok && response.body) {
          attempt = 0
          options.onOpen()
          if ((await read(response.body)) || signal.aborted) {
            return
          }
          options.onClose()
          wait = backoffMs(attempt, random())
        } else {
          options.onClose()
        }
      } catch {
        if (signal.aborted) {
          return
        }
        options.onClose()
      }
      attempt += 1
      await sleep(wait, signal)
    }
  }

  /** Reads until the stream ends; true if the session ended. */
  async function read(body: ReadableStream<Uint8Array>): Promise<boolean> {
    const reader = body.getReader()
    const parser = new SseParser()
    let silence: ReturnType<typeof setTimeout> | undefined
    try {
      for (;;) {
        // cancelling the reader ends the pending read as if the server had closed the stream
        silence = setTimeout(() => void reader.cancel().catch(() => undefined), SILENCE_TIMEOUT_MS)
        const { done, value } = await reader.read()
        clearTimeout(silence)
        if (done || signal.aborted) {
          return false
        }
        const parsed = parser.feed(value)
        for (let i = 0; i < parsed.comments; i++) {
          options.onHeartbeat()
        }
        for (const event of parsed.events) {
          options.onEvent(event)
          if (event.type === 'session_ended') {
            options.onEnd('session-ended')
            return true
          }
        }
      }
    } finally {
      clearTimeout(silence)
      reader.cancel().catch(() => undefined)
    }
  }

  void run()
  return {
    stop() {
      controller.abort()
    },
  }
}
