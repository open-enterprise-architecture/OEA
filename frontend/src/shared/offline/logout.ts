import { reactive } from 'vue'
import { setPendingDeletions } from '../state/pendingDeletion'

// The logout with changes kept on the device (US-164 AC7, design D7 of us-164-offline-diagram-editing; moved to `shared/offline` by US-169,
// design D7 of us-169-offline-solution-saving, where it serves the stores of diagrams and of solutions, which the app shell registers): before the request ends the session, the
// plaintext `count` of the person's records is summed (it needs no key); when it is at least one, a dialog asks, and "Log out" deletes the
// records before the request. A session that ends on the server deletes nothing, because the store survives a new login.

/** What the logout needs of a device store: the number of the person's changes (no key) and their deletion. */
export interface LogoutStore {
  countOf(personId: number): Promise<number>
  removeAllOf(personId: number): Promise<void>
}

let registered: (() => LogoutStore)[] = []

/** The app shell names the stores of the features, so that `shared` knows no feature. */
export function registerLogoutStores(stores: (() => LogoutStore)[]): void {
  registered = stores
}

const afterLogout: (() => void)[] = []

/** The channel on which a tab tells the others of the same browser that a person logged out (carries the ID of the person only). */
const LOGOUT_CHANNEL = 'oea-offline-logout'
const anywhere = new Set<(personId: number | undefined) => void>()
let listening: BroadcastChannel | undefined
/** Names this tab, so that it does not hear its own announcement a second time. */
const tabId = Math.random().toString(36).slice(2)

/**
 * Calls back when a person logs out in this tab or in another one of the same browser: a tab that holds the key of the person forgets it
 * and stops writing (US-179, design D1 and D2 of us-179-offline-document-text). `personId` is undefined when the tab did not know it.
 */
export function onLogoutAnywhere(listener: (personId: number | undefined) => void): () => void {
  anywhere.add(listener)
  if (!listening && typeof BroadcastChannel !== 'undefined') {
    try {
      listening = new BroadcastChannel(LOGOUT_CHANNEL)
      listening.onmessage = (event: MessageEvent) => {
        const data = event.data as { personId?: unknown; from?: unknown } | undefined
        if (data?.from === tabId) return
        const personId = data?.personId
        for (const each of [...anywhere]) each(typeof personId === 'number' ? personId : undefined)
      }
    } catch {
      listening = undefined
    }
  }
  return () => anywhere.delete(listener)
}

function tellOtherTabs(personId: number | undefined): void {
  if (typeof BroadcastChannel === 'undefined') return
  try {
    const channel = new BroadcastChannel(LOGOUT_CHANNEL)
    channel.postMessage({ personId, from: tabId })
    channel.close()
  } catch {
    // the other tabs end with their session
  }
}

/** A feature that keeps something in memory for the person (a cache) clears it when the person logs out. */
export function onLogout(listener: () => void): void {
  afterLogout.push(listener)
}

function loggedOut(personId: number | undefined) {
  for (const listener of afterLogout) listener()
  for (const listener of [...anywhere]) listener(personId)
  tellOtherTabs(personId)
}

/** The state of the dialog: the page shows it while `open` is set. */
export const logoutAsk = reactive({ open: false, count: 0 })

let decide: ((proceed: boolean) => void) | undefined

/** Resolves with whether the logout goes on; the records of the person are deleted first when it does. */
export async function confirmLogout(personId: number | undefined, stores: LogoutStore[] = registered.map((store) => store())): Promise<boolean> {
  if (personId === undefined) {
    loggedOut(undefined)
    return true
  }
  let count = 0
  for (const store of stores) {
    try {
      count += await store.countOf(personId)
    } catch {
      // the store cannot be read (private mode): nothing is kept in it
    }
  }
  if (count < 1) {
    loggedOut(personId)
    return true
  }
  logoutAsk.count = count
  logoutAsk.open = true
  const proceed = await new Promise<boolean>((resolve) => (decide = resolve))
  logoutAsk.open = false
  if (!proceed) return false
  for (const store of stores) {
    try {
      await store.removeAllOf(personId)
    } catch {
      // the logout goes on: the records are unreadable without a login anyway
    }
  }
  setPendingDeletions([])
  loggedOut(personId)
  return true
}

/** The answer of the dialog. */
export function answerLogout(proceed: boolean): void {
  decide?.(proceed)
  decide = undefined
}
