import { onBeforeUnmount, reactive, watch } from 'vue'
import { backgroundFetch } from '../../../shared/live/backgroundFetch'
import { live, onLive } from '../../../shared/live/live'
import { fetchMetatype, fetchMetatypes } from '../../metamodel/api/metamodel'
import { onLogout } from '../../../shared/offline/logout'
import { session } from '../../../shared/state/session'
import { createReadCache } from './readCache'
import { createRunner, mergeStatus, type Runner } from './runner'
import { createSolutionOffline, type SolutionOffline } from './solutionOffline'
import { solutionStore } from './solutionStore'

// The person's kept changes of this window (US-169, design D2, D3, D4 and D7 of us-169-offline-solution-saving): one `SolutionOffline` per
// person, the cache of reads, and the runner that merges. Dialogs, panel and pages reach them through `currentOffline()`; the app shell
// starts the runner with `useSolutionOfflineHost` (the main window), so a change is transferred also when the solution is not open.

/** The cache of reads of the dialogs and the panel: in memory, cleared by logout, another person and `access_changed`. */
export const readCache = createReadCache()

/** At most this many metatypes are read ahead per window: with the list that is 21 reads, far below the rate limit (design D3). */
export const READ_AHEAD_LIMIT = 20
const readAheadIds = new Set<string>()
let readAheadList = false

/** Clears what was read: logout, another person and changed permissions. */
export function clearReads(): void {
  readCache.clear()
  readAheadIds.clear()
  readAheadList = false
}

/**
 * Reads the list of metatypes and the details of these metatypes ahead, in the background and once per window, so that the dialogs open
 * without a connection (design D3). What was not read before cannot be opened offline.
 */
export async function readAhead(metatypeIds: string[], fetchFn?: typeof fetch): Promise<void> {
  if (!mayKeep()) return
  const f = cachedFetch(backgroundFetch(fetchFn))
  if (!readAheadList) {
    readAheadList = true
    await fetchMetatypes(f).catch(() => undefined)
  }
  for (const id of metatypeIds) {
    if (readAheadIds.has(id) || readAheadIds.size >= READ_AHEAD_LIMIT) continue
    readAheadIds.add(id)
    await fetchMetatype(id, f).catch(() => undefined)
  }
}

/** The fetch function of a dialog or the panel: its own one, with the cache of reads laid over it. */
export function cachedFetch(fetchFn?: typeof fetch): typeof fetch {
  // the cache belongs to a person: it is handed over before the first read, not by a later call that would clear it
  currentOffline()
  return readCache.wrap(fetchFn)
}

/** The solutions this window read (name and state), in memory only: the status links them, and a completed solution keeps nothing. */
export const knownSolutions = reactive<Record<string, { name: string; completed: boolean }>>({})

let offline: SolutionOffline | undefined
let runner: Runner | undefined
let writer = false

/** The person of the session; undefined after the session ended or for an account that is no person. */
function personOf(): number | undefined {
  const principal = session.me?.principal
  return principal?.principalType === 'person' && principal.id != null ? Number(principal.id) : undefined
}

/** Whether the last known permissions of the person hold `solution:write`; the end of the session does not change it. */
function rememberPermissions() {
  if (session.me) writer = session.me.permissions.some((entry) => entry.permission === 'solution:write')
}

/** The kept changes of the person of this window: after the session ended those of the last person. */
export function currentOffline(fetchFn?: () => typeof fetch | undefined): SolutionOffline | undefined {
  rememberPermissions()
  const person = personOf()
  if (person !== undefined && offline?.personId !== person) {
    offline?.close()
    runner?.stop()
    runner = undefined
    if (offline) forgetPerson()
    readCache.forPerson(person)
    offline = createSolutionOffline({ personId: person, fetchFn, store: solutionStore })
  }
  return offline
}

/** Whether a change may be kept: the last known permissions hold `solution:write` (design D1). */
export function mayKeep(): boolean {
  rememberPermissions()
  return writer && currentOffline() !== undefined
}

/** The runner of the person; created with the first call. */
export function currentRunner(fetchFn?: () => typeof fetch | undefined): Runner | undefined {
  const current = currentOffline(fetchFn)
  if (!current) return undefined
  runner ??= createRunner({ offline: current, fetchFn })
  return runner
}

/** A save succeeded: the connection is there, so the kept changes are tried. */
export function notifySaved(): void {
  runner?.trigger()
}

/** Forgets everything of the person in memory (the logout); the records on the device are deleted by the logout itself. */
export function resetSolutionOffline(): void {
  offline?.close()
  runner?.stop()
  offline = undefined
  runner = undefined
  writer = false
  forgetPerson()
  readCache.forPerson(undefined)
}

/** What the window knows of a person: the reads, the names of solutions and the result of the merge. */
function forgetPerson(): void {
  clearReads()
  for (const id of Object.keys(knownSolutions)) delete knownSolutions[id]
  mergeStatus.merging = false
  mergeStatus.saved = 0
  mergeStatus.listed = 0
  mergeStatus.sessionEnded = false
  mergeStatus.withdrawn = undefined
}

onLogout(resetSolutionOffline)

/** What the logout asks about: the records on the device and the changes only this window holds. */
export function solutionLogoutStore() {
  return {
    async countOf(personId: number): Promise<number> {
      const memory = offline?.personId === personId ? offline.memoryCount() : 0
      return memory + (await solutionStore().countOf(personId).catch(() => 0))
    },
    removeAllOf: (personId: number) => solutionStore().removeAllOf(personId),
  }
}

/**
 * The app shell starts the merge: with a session, when the browser reports `online`, when the stream is back, and after the same person
 * logged in again. `fetchFn` is for specs and stories.
 */
export function useSolutionOfflineHost(fetchFn?: typeof fetch) {
  const give = () => fetchFn
  let former: number | undefined
  // every successful read of `/me` sets a new object: it proves the session, also when the end of it was never reported here
  const stopSession = watch(
    () => session.me,
    () => {
      const person = personOf()
      const same = person === former
      former = person
      if (person === undefined || (same && !mergeStatus.sessionEnded)) return
      const wasEnded = mergeStatus.sessionEnded
      const current = currentRunner(give)
      if (!current) return
      // the key is fetched in the background for a person who may keep changes (design D2)
      if (writer) void currentOffline(give)?.start()
      if (wasEnded) current.resume()
      else current.trigger()
    },
    { immediate: true },
  )
  const stopLive = watch(
    () => live.interrupted,
    (interrupted) => {
      if (!interrupted) runner?.trigger()
    },
  )
  const offLive = onLive((event) => {
    if (event.type === 'access_changed') clearReads()
  })
  const online = () => runner?.trigger()
  if (typeof window !== 'undefined') window.addEventListener('online', online)
  onBeforeUnmount(() => {
    stopSession()
    stopLive()
    offLive()
    if (typeof window !== 'undefined') window.removeEventListener('online', online)
  })
}
