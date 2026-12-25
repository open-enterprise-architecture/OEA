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

/** A feature that keeps something in memory for the person (a cache) clears it when the person logs out. */
export function onLogout(listener: () => void): void {
  afterLogout.push(listener)
}

function loggedOut() {
  for (const listener of afterLogout) listener()
}

/** The state of the dialog: the page shows it while `open` is set. */
export const logoutAsk = reactive({ open: false, count: 0 })

let decide: ((proceed: boolean) => void) | undefined

/** Resolves with whether the logout goes on; the records of the person are deleted first when it does. */
export async function confirmLogout(personId: number | undefined, stores: LogoutStore[] = registered.map((store) => store())): Promise<boolean> {
  if (personId === undefined) {
    loggedOut()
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
    loggedOut()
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
  loggedOut()
  return true
}

/** The answer of the dialog. */
export function answerLogout(proceed: boolean): void {
  decide?.(proceed)
  decide = undefined
}
