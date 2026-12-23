// One stream for all tabs of a browser (design D6 of us-167-live-views): the tabs of one principal elect a leader with
// the Web Locks API; the leader holds the stream and forwards the events over a `BroadcastChannel`. Lock and channel carry
// the principal key, so tabs of another person never share events. A tab that hears nothing for 40 s takes the lock.
import { reactive } from 'vue'
import { connect, type Connection, type EndReason } from './connection'
import type { LiveEvent } from './sse'

/** The time without a heartbeat after which another tab takes the lock. */
export const HEARTBEAT_TIMEOUT_MS = 40_000
/** The time a lost stream is tolerated before the views say so. */
export const INTERRUPTED_AFTER_MS = 10_000

/** The state the views show: the stream is lost for more than 10 s. */
export const live = reactive({ interrupted: false })

type Message = { kind: 'event'; event: LiveEvent } | { kind: 'heartbeat' } | { kind: 'state'; interrupted: boolean }

export interface LiveOptions {
  /** ID of the person or admin account; names the lock and the channel */
  principalKey: string
  fetchFn?: typeof fetch
  /** the stream ended for good: the session is over (`session_ended`, 401) or the stream is off */
  onEnd?: (reason: EndReason) => void
  locks?: LockManager
  channelFactory?: (name: string) => BroadcastChannel
}

const listeners = new Set<(event: LiveEvent) => void>()

/** Calls the listener for every event; returns the function that removes it. */
export function onLive(listener: (event: LiveEvent) => void): () => void {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

/** Delivers an event to the listeners of this tab, e.g. the `resync` of a view that must read again. */
export function emitLive(event: LiveEvent): void {
  dispatch(event)
}

function dispatch(event: LiveEvent): void {
  for (const listener of [...listeners]) {
    try {
      listener(event)
    } catch {
      // one failing view must not keep the others from updating
    }
  }
}

let current: { key: string; stop: () => void } | undefined

/** Starts the stream of the principal for this tab; a start for the same principal is a no-op. */
export function startLive(options: LiveOptions): void {
  if (current?.key === options.principalKey) {
    return
  }
  stopLive()
  current = { key: options.principalKey, stop: run(options) }
}

/** Closes the stream of this tab and releases the lock, e.g. on logout. */
export function stopLive(): void {
  current?.stop()
  current = undefined
  live.interrupted = false
}

function run(options: LiveOptions): () => void {
  const name = `oea-live-${options.principalKey}`
  const locks = options.locks ?? (typeof navigator === 'undefined' ? undefined : navigator.locks)
  const factory = options.channelFactory ?? (typeof BroadcastChannel === 'undefined' ? undefined : (n: string) => new BroadcastChannel(n))
  if (!locks || !factory) {
    return runAlone(options)
  }
  const channel = factory(name)
  let stopped = false
  let connection: Connection | undefined
  let release: (() => void) | undefined
  let watchdog: ReturnType<typeof setTimeout> | undefined
  let interruptedTimer: ReturnType<typeof setTimeout> | undefined
  let queued: AbortController | undefined
  let leader = false
  let resync = false

  function post(message: Message) {
    try {
      channel.postMessage(message)
    } catch {
      // a closed channel: this tab is leaving
    }
  }

  function setInterrupted(value: boolean) {
    live.interrupted = value
    post({ kind: 'state', interrupted: value })
  }

  function arm() {
    clearTimeout(watchdog)
    if (stopped || leader) {
      return
    }
    watchdog = setTimeout(takeOver, HEARTBEAT_TIMEOUT_MS)
  }

  channel.onmessage = (message: MessageEvent<Message>) => {
    const data = message.data
    if (leader) {
      return
    }
    arm()
    if (data.kind === 'event') {
      dispatch(data.event)
    } else if (data.kind === 'state') {
      live.interrupted = data.interrupted
    }
  }

  function lead(): Promise<void> {
    leader = true
    clearTimeout(watchdog)
    return new Promise<void>((resolve) => {
      release = resolve
      connection = connect({
        fetchFn: options.fetchFn,
        onOpen() {
          clearTimeout(interruptedTimer)
          interruptedTimer = undefined
          if (live.interrupted) {
            setInterrupted(false)
          }
          // hints sent meanwhile are lost: every view reads once (the stream has no replay)
          if (resync) {
            const event: LiveEvent = { type: 'resync' }
            dispatch(event)
            post({ kind: 'event', event })
          }
          resync = true
        },
        onClose() {
          resync = true
          if (interruptedTimer === undefined) {
            interruptedTimer = setTimeout(() => setInterrupted(true), INTERRUPTED_AFTER_MS)
          }
        },
        onHeartbeat: () => post({ kind: 'heartbeat' }),
        onEvent(event) {
          dispatch(event)
          post({ kind: 'event', event })
        },
        onEnd(reason) {
          resolve()
          options.onEnd?.(reason)
        },
      })
    })
  }

  function stepDown() {
    leader = false
    release?.()
    connection?.stop()
    connection = undefined
    clearTimeout(interruptedTimer)
    interruptedTimer = undefined
    arm()
  }

  /** Waits in the queue of the lock, at most once per tab. */
  function enqueue() {
    queued?.abort()
    const waiting = new AbortController()
    queued = waiting
    locks!
      .request(name, { mode: 'exclusive', signal: waiting.signal }, async () => {
        if (stopped || waiting.signal.aborted) {
          return
        }
        queued = undefined
        resync = true
        await lead()
      })
      .catch((error: unknown) => {
        // an aborted wait is no lost lock
        if (!waiting.signal.aborted) {
          lost(error)
        }
      })
  }

  /** The lock is gone; a stolen one (AbortError) means another tab leads now, and this one queues up again. */
  function lost(error: unknown) {
    if (!stopped && leader) {
      stepDown()
      if ((error as { name?: string } | undefined)?.name === 'AbortError') {
        enqueue()
      }
    }
  }

  function takeOver() {
    if (stopped || leader) {
      return
    }
    queued?.abort()
    queued = undefined
    locks!
      .request(name, { mode: 'exclusive', steal: true }, async () => {
        if (stopped) {
          return
        }
        resync = true
        await lead()
      })
      .catch(lost)
  }

  // the first tab leads at once, every other one waits in the queue of the lock and watches the heartbeat
  locks
    .request(name, { mode: 'exclusive', ifAvailable: true }, async (lock) => {
      if (stopped) {
        return
      }
      if (!lock) {
        arm()
        enqueue()
        return
      }
      await lead()
    })
    .catch(lost)

  // a page that is frozen or kept for "back" gives the stream to another tab and queues up again when it returns
  let away = false
  const leave = () => {
    away = true
    queued?.abort()
    queued = undefined
    if (leader) {
      stepDown()
    }
    clearTimeout(watchdog)
  }
  const comeBack = () => {
    if (away && !stopped) {
      away = false
      // hints sent meanwhile are lost for this tab, whoever leads now
      dispatch({ type: 'resync' })
      arm()
      enqueue()
    }
  }
  window.addEventListener('pagehide', leave)
  window.addEventListener('pageshow', comeBack)
  document.addEventListener('freeze', leave)
  document.addEventListener('resume', comeBack)

  return () => {
    stopped = true
    clearTimeout(watchdog)
    clearTimeout(interruptedTimer)
    window.removeEventListener('pagehide', leave)
    window.removeEventListener('pageshow', comeBack)
    document.removeEventListener('freeze', leave)
    document.removeEventListener('resume', comeBack)
    queued?.abort()
    connection?.stop()
    release?.()
    channel.close()
  }
}

/** Without Web Locks or `BroadcastChannel`: a tab opens its own stream, and only while it is visible. */
function runAlone(options: LiveOptions): () => void {
  let connection: Connection | undefined
  let interruptedTimer: ReturnType<typeof setTimeout> | undefined
  let resync = false
  let ended = false

  function open() {
    if (connection || ended) {
      return
    }
    connection = connect({
      fetchFn: options.fetchFn,
      onOpen() {
        clearTimeout(interruptedTimer)
        interruptedTimer = undefined
        live.interrupted = false
        if (resync) {
          dispatch({ type: 'resync' })
        }
        resync = true
      },
      onClose() {
        resync = true
        if (interruptedTimer === undefined) {
          interruptedTimer = setTimeout(() => (live.interrupted = true), INTERRUPTED_AFTER_MS)
        }
      },
      onHeartbeat: () => undefined,
      onEvent: dispatch,
      onEnd(reason) {
        ended = true
        options.onEnd?.(reason)
      },
    })
  }

  function close() {
    connection?.stop()
    connection = undefined
    resync = true
  }

  function onVisibility() {
    if (document.visibilityState === 'visible') {
      open()
    } else {
      close()
    }
  }

  document.addEventListener('visibilitychange', onVisibility)
  onVisibility()
  return () => {
    document.removeEventListener('visibilitychange', onVisibility)
    clearTimeout(interruptedTimer)
    close()
  }
}
