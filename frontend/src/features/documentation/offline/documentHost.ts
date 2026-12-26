import { onBeforeUnmount, watch } from 'vue'
import { live, onLive } from '../../../shared/live/live'
import { onLogout } from '../../../shared/offline/logout'
import { session } from '../../../shared/state/session'
import { createDocumentKeeper, type DocumentKeeper } from './documentKeeper'
import { documentStore } from './documentStore'
import { createDocumentRunner, documentTransfer, resetDocumentTransfer, type DocumentRunner } from './runner'

// The kept chapters of this window (US-179, design D2 and D6 of us-179-offline-document-text): one keeper per person, shared by the page of
// a chapter and the runner, so that both hold the same key and the same locks. Dialogs, pages and the app shell reach it through
// `currentDocumentKeeper()`; the logout names the store through `documentLogoutStore()`.

let keeper: DocumentKeeper | undefined
let runner: DocumentRunner | undefined
let latestFetch: (() => typeof fetch | undefined) | undefined

/** The person of the session: undefined without a session or for an account that is no person. */
export function personOfSession(): number | undefined {
  const principal = session.me?.principal
  return principal?.principalType === 'person' && principal.id != null ? Number(principal.id) : undefined
}

/** Whether the permissions of the session hold the write permission of this kind of document. */
export function mayKeepDocument(kind: 'entity' | 'solution'): boolean {
  const permission = kind === 'entity' ? 'entity:write' : 'solution:write'
  return session.me?.permissions.some((entry) => entry.permission === permission) === true
}

/**
 * The keeper of the person of this window. After the session ended the last one stays (the person goes on typing and the key stays in
 * memory until the next login, AC4); another person or a logout gets a new one.
 */
export function currentDocumentKeeper(fetchFn?: () => typeof fetch | undefined): DocumentKeeper | undefined {
  if (fetchFn) latestFetch = fetchFn
  const person = personOfSession()
  if (person === undefined) return keeper && !keeper.state.stopped ? keeper : undefined
  if (keeper && (keeper.personId !== person || keeper.state.stopped)) {
    keeper.stop()
    runner?.stop()
    runner = undefined
    keeper = undefined
    resetDocumentTransfer()
  }
  keeper ??= createDocumentKeeper({ personId: person, fetchFn: () => latestFetch?.() })
  return keeper
}

/** Forgets the keeper of the window (the logout, and specs). */
export function resetDocumentOffline(): void {
  keeper?.stop()
  runner?.stop()
  keeper = undefined
  runner = undefined
  latestFetch = undefined
  resetDocumentTransfer()
}

/** The runner of the person; created with the first call. */
export function currentDocumentRunner(fetchFn?: () => typeof fetch | undefined): DocumentRunner | undefined {
  const current = currentDocumentKeeper(fetchFn)
  if (!current) return undefined
  if (!runner) {
    runner = createDocumentRunner({ keeper: current, fetchFn: () => latestFetch?.() })
    // a record that changes in this window moves the counts of the main window and arms a probe
    current.watch(() => void runner?.notify())
  }
  return runner
}

/** Whether the person holds a permission to write a document of either kind. */
function writer(): boolean {
  return mayKeepDocument('entity') || mayKeepDocument('solution')
}

onLogout(resetDocumentOffline)

/** What the logout asks about: the records of chapters on the device, listed ones included. */
export function documentLogoutStore() {
  return {
    // a write that is on its way ends first, so that the question counts it
    countOf: async (personId: number) => {
      await keeper?.flushed()
      return documentStore().countOf(personId).catch(() => 0)
    },
    removeAllOf: (personId: number) => documentStore().removeAllOf(personId),
  }
}

/**
 * The app shell starts the transfer: with a session, when the browser reports `online`, when the stream is back, when the tab is shown and
 * after the same person logged in again. `fetchFn` is for specs and stories.
 */
export function useDocumentOfflineHost(fetchFn?: typeof fetch) {
  const give = () => fetchFn
  let former: number | undefined
  // every successful read of `/me` sets a new object: it proves the session, also when the end of it was never reported here
  const stopSession = watch(
    () => session.me,
    () => {
      const person = personOfSession()
      const same = person === former
      former = person
      if (person === undefined || !writer()) return
      const wasEnded = documentTransfer.sessionEnded
      if (same && !wasEnded) return
      const current = currentDocumentRunner(give)
      if (!current) return
      // the key is fetched in the background for a person who may keep chapters (design D2)
      void currentDocumentKeeper(give)?.start()
      if (wasEnded) void current.resume()
      else void current.trigger()
    },
    { immediate: true },
  )
  const stopLive = watch(
    () => live.interrupted,
    (interrupted) => {
      if (!interrupted) void runner?.trigger()
    },
  )
  const offLive = onLive((event) => {
    if (event.type === 'session_ended') runner?.endSession()
  })
  const online = () => void runner?.trigger()
  const shown = () => {
    if (typeof document !== 'undefined' && document.visibilityState !== 'hidden') runner?.shown()
  }
  if (typeof window !== 'undefined') window.addEventListener('online', online)
  if (typeof document !== 'undefined') document.addEventListener('visibilitychange', shown)
  onBeforeUnmount(() => {
    stopSession()
    stopLive()
    offLive()
    if (typeof window !== 'undefined') window.removeEventListener('online', online)
    if (typeof document !== 'undefined') document.removeEventListener('visibilitychange', shown)
  })
}
