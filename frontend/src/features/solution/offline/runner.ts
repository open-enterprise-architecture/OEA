import { reactive } from 'vue'
import { api } from '../../../shared/api/client'
import { RequestRejected } from '../../../shared/api/problem'
import { backgroundFetch } from '../../../shared/live/backgroundFetch'
import { emitLive } from '../../../shared/live/live'
import { fetchSolution } from '../api/solutions'
import type { KeptChange, NotAppliedReason, Values } from './changes'
import { failedOffline } from './detect'
import { mergeChange, type MergeOutcome } from './mergeChange'
import type { SolutionOffline } from './solutionOffline'

// The merge of the kept changes (US-169, design D4 of us-169-offline-solution-saving): a runner in the application, started by the app
// shell once the session is known, so a change is transferred also when the solution is not open. One tab at a time (Web Lock
// `oea-offline-solution-merge:<personId>`, taken with `ifAvailable`), the solutions one after another, the changes of each in the order they
// were made, one request at a time and at most 5 per second. Every request carries `OEA-Background`: none of them is user input, so the
// idle timeout of the session stays.

/** The pauses between the probes while changes are kept, in seconds; the last one repeats. */
export const PROBE_SECONDS = [5, 10, 20, 40, 60]
/** The requests of the runner per second. */
export const REQUESTS_PER_SECOND = 5

/** What the main window shows of the merge. */
export const mergeStatus = reactive({
  merging: false,
  /** changes saved in the runs since the person last looked, and those listed */
  saved: 0,
  listed: 0,
  /** the session ended: the changes are kept until the next login of the same person */
  sessionEnded: false,
  /** changes deleted for a withdrawn permission or a solution that does not exist any more */
  withdrawn: undefined as { count: number; reason: 'permission' | 'gone' } | undefined,
})

export interface RunnerOptions {
  offline: SolutionOffline
  fetchFn?: () => typeof fetch | undefined
  /** replaced by specs */
  now?: () => number
  sleep?: (ms: number) => Promise<void>
  setTimer?: (callback: () => void, ms: number) => unknown
  clearTimer?: (handle: unknown) => void
  hidden?: () => boolean
  locks?: { request(name: string, options: { ifAvailable: true }, callback: (lock: object | null) => Promise<void>): Promise<void> }
}

/** Moves a change to the list; with `conflicts` only those attributes stay, with the current values as the new base. */
export function entryOf(change: KeptChange, outcome: Extract<MergeOutcome, { kind: 'listed' }>): KeptChange {
  const keys = outcome.conflicts?.map((conflict) => conflict.key)
  const own = keys ? Object.fromEntries(Object.entries(change.own).filter(([key]) => keys.includes(key))) : change.own
  const base = outcome.current ? Object.fromEntries(Object.entries(outcome.current).filter(([key]) => change.action === 'remove' || !keys || keys.includes(key))) : change.base
  return {
    ...change,
    state: 'not-applied',
    reason: outcome.reason,
    person: outcome.person,
    message: outcome.message,
    conflicts: outcome.conflicts,
    own,
    base,
    baseVersion: outcome.baseVersion ?? change.baseVersion,
    deltaId: outcome.deltaId ?? change.deltaId,
  }
}

/**
 * The record the person saved again while it was sent: what was written is its new base, so only the later input is sent next. An attribute
 * in conflict keeps its old base: the next pass finds the conflict again. A proposal that exists now is edited, not proposed again.
 */
function rebased(current: KeptChange, written: { base?: Values; baseVersion?: number; deltaId?: string }, conflicts: string[] = []): KeptChange {
  const base = Object.fromEntries(Object.entries(written.base ?? {}).filter(([key]) => !conflicts.includes(key)))
  return {
    ...current,
    action: current.action === 'propose' && written.deltaId ? 'edit-proposal' : current.action,
    base: { ...current.base, ...base },
    baseVersion: written.baseVersion ?? current.baseVersion,
    deltaId: written.deltaId ?? current.deltaId,
  }
}

export function createRunner(options: RunnerOptions) {
  const { offline } = options
  const personId = offline.personId
  const now = options.now ?? (() => Date.now())
  const sleep = options.sleep ?? ((ms: number) => new Promise<void>((resolve) => setTimeout(resolve, ms)))
  const setTimer = options.setTimer ?? ((callback, ms) => setTimeout(callback, ms))
  const clearTimer = options.clearTimer ?? ((handle) => clearTimeout(handle as ReturnType<typeof setTimeout>))
  const hidden = options.hidden ?? (() => typeof document !== 'undefined' && document.visibilityState === 'hidden')
  const sent: number[] = []
  let running = false
  let stopped = false
  let timer: unknown
  let probe = 0
  // whether the merge of the current solution changed anything the views show
  let touched = false

  /** At most 5 requests in any second: the 5th is sent at once, the 6th waits for the first to be a second old. */
  async function limit(): Promise<void> {
    for (;;) {
      const t = now()
      while (sent.length > 0 && t - sent[0]! >= 1000) sent.shift()
      if (sent.length < REQUESTS_PER_SECOND) {
        sent.push(t)
        return
      }
      await sleep(1000 - (t - sent[0]!))
    }
  }

  const fetchFn = (): typeof fetch => {
    const base = backgroundFetch(options.fetchFn?.())
    return async (input, init) => {
      await limit()
      return base(input, init)
    }
  }

  function locked(work: () => Promise<void>): Promise<void> {
    const locks = options.locks ?? (typeof navigator !== 'undefined' ? (navigator.locks as unknown as RunnerOptions['locks']) : undefined)
    if (!locks) return work()
    return locks.request(`oea-offline-solution-merge:${personId}`, { ifAvailable: true }, async (lock) => {
      if (lock) await work()
    })
  }

  const kept = (solutionId: string) => offline.changesOf(solutionId).filter((change) => change.state === 'kept')

  async function listAll(solutionId: string, reason: NotAppliedReason) {
    touched = true
    for (const change of kept(solutionId)) {
      await offline.update(solutionId, change.id, (current) => ({ ...current, state: 'not-applied', reason, conflicts: undefined }))
      mergeStatus.listed++
    }
  }

  /** A 403 of a read or write: the permissions tell a lost permission from a value the person may not write. */
  async function permissionLost(f: typeof fetch): Promise<boolean | undefined> {
    try {
      const outcome = await api(f).get('/me')
      if (!outcome.ok) return undefined
      const granted = outcome.value.permissions.map((entry) => entry.permission)
      return !(granted.includes('solution:write') && granted.includes('entity:read'))
    } catch {
      return undefined
    }
  }

  /** Handles the outcome of one change; returns what the loop does next. */
  async function handle(solutionId: string, change: KeptChange, outcome: MergeOutcome, f: typeof fetch): Promise<'next' | 'again' | 'stop' | 'solution-done'> {
    switch (outcome.kind) {
      case 'done': {
        touched = true
        // saved again meanwhile: the record stays with the state just written as its base, and is handled again in this run
        const result = await offline.update(solutionId, change.id, (current) => (current.revision === change.revision ? null : rebased(current, outcome)))
        if (result === 'updated') return 'again'
        mergeStatus.saved++
        return 'next'
      }
      case 'listed': {
        touched = true
        let again = false
        await offline.update(solutionId, change.id, (current) => {
          if (!outcome.conflicts || current.revision === change.revision) return entryOf(current, outcome)
          // saved again meanwhile: the later input must not be lost with the attributes that are no conflict
          again = true
          const conflicts = outcome.conflicts.map((conflict) => conflict.key)
          return outcome.wrote ? rebased(current, { base: outcome.current, baseVersion: outcome.baseVersion, deltaId: outcome.deltaId }, conflicts) : current
        })
        if (again) return 'again'
        mergeStatus.listed++
        if (outcome.wrote) mergeStatus.saved++
        return 'next'
      }
      case 'completed':
        await listAll(solutionId, 'completed')
        return 'solution-done'
      case 'again':
        return 'next'
      case 'wait':
        await sleep(outcome.seconds * 1000)
        return 'again'
      case 'offline':
        if (outcome.status === 401) mergeStatus.sessionEnded = true
        return 'stop'
      case 'forbidden': {
        const lost = await permissionLost(f)
        if (lost === undefined) return 'stop'
        if (lost) {
          mergeStatus.withdrawn = { count: await offline.discardAll(), reason: 'permission' }
          return 'stop'
        }
        touched = true
        await offline.update(solutionId, change.id, (current) => ({ ...current, state: 'not-applied', reason: 'rejected', message: outcome.message, conflicts: undefined }))
        mergeStatus.listed++
        return 'next'
      }
    }
  }

  /** Merges the kept changes of one solution; false when the run ends (no connection, the session ended, a permission lost). */
  async function mergeSolution(solutionId: string, f: typeof fetch): Promise<boolean> {
    let solution
    try {
      solution = await fetchSolution(solutionId, f)
    } catch (error) {
      if (error instanceof RequestRejected) {
        const status = error.rejection.status
        if (status === 404) {
          mergeStatus.withdrawn = { count: await offline.discardSolution(solutionId), reason: 'gone' }
          return true
        }
        if (status === 403) {
          const lost = await permissionLost(f)
          if (lost) {
            mergeStatus.withdrawn = { count: await offline.discardAll(), reason: 'permission' }
            return false
          }
          if (lost === undefined) return false
          await listAll(solutionId, 'rejected')
          return true
        }
        if (status === 401) mergeStatus.sessionEnded = true
        if (status === 429) await sleep((error.rejection.retryAfterSeconds ?? 60) * 1000)
        return status === 429 ? true : false
      }
      if (failedOffline(error)) return false
      throw error
    }
    if (solution.status === 'implemented' || solution.status === 'archived') {
      await listAll(solutionId, 'completed')
      return true
    }
    // the server answers: only now something is merged, a probe without a connection announces nothing
    mergeStatus.merging = true
    for (;;) {
      const next = kept(solutionId)[0]
      // changes that stay kept for the next run (`again`) are skipped within this run
      const change = next && !skipped.has(next.id + ':' + next.revision) ? next : kept(solutionId).find((entry) => !skipped.has(entry.id + ':' + entry.revision))
      if (!change) return true
      let outcome: MergeOutcome
      try {
        outcome = await mergeChange(change, { solutionId, personId, fetchFn: f })
      } catch (error) {
        if (failedOffline(error)) return false
        throw error
      }
      if (outcome.kind === 'again') skipped.add(change.id + ':' + change.revision)
      const step = await handle(solutionId, change, outcome, f)
      if (step === 'stop') return false
      if (step === 'solution-done') return true
    }
  }

  const skipped = new Set<string>()

  /** One run: every solution with kept changes, in turn. */
  async function run(): Promise<void> {
    if (running || stopped || mergeStatus.sessionEnded) return
    running = true
    skipped.clear()
    try {
      await offline.storeMemory()
      await locked(async () => {
        await offline.loadAll()
        const ids = (await offline.solutionIds()).filter((id) => kept(id).length > 0)
        if (ids.length === 0) return
        const f = fetchFn()
        for (const id of ids) {
          touched = false
          const ok = await mergeSolution(id, f)
          if (touched) emitLive({ type: 'changes', entities: [], catalogs: [], dashboards: [], solutions: [id], all: false })
          if (!ok) break
        }
        // what is left waits longer each time, also when the server answers with errors
        probe = ids.some((id) => kept(id).length > 0) ? Math.min(probe + 1, PROBE_SECONDS.length - 1) : 0
      })
    } finally {
      mergeStatus.merging = false
      running = false
      schedule()
    }
  }

  /** The next probe while changes are kept: not while the tab is hidden, not after the session ended. */
  function schedule() {
    if (timer !== undefined) clearTimer(timer)
    timer = undefined
    if (stopped || mergeStatus.sessionEnded) return
    const pending = offline.state.changes && Object.values(offline.state.changes).some((list) => list.some((change) => change.state === 'kept'))
    if (!pending) return
    timer = setTimer(() => {
      timer = undefined
      if (hidden()) return schedule()
      void run().catch(() => undefined)
    }, PROBE_SECONDS[Math.min(probe, PROBE_SECONDS.length - 1)]! * 1000)
  }

  return {
    run,
    /** a trigger: the application opened, the browser is online, the stream is back, a save succeeded */
    trigger: () => {
      probe = 0
      void run().catch(() => undefined)
    },
    schedule,
    /** the same person logged in again */
    resume: () => {
      mergeStatus.sessionEnded = false
      probe = 0
      void run().catch(() => undefined)
    },
    stop() {
      stopped = true
      if (timer !== undefined) clearTimer(timer)
    },
  }
}

export type Runner = ReturnType<typeof createRunner>
