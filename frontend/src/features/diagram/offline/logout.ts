import { reactive } from 'vue'
import { setPendingDeletions } from '../../../shared/state/pendingDeletion'
import { offlineStore, type OfflineStore } from './offlineStore'

// The logout with changes kept on the device (US-164 AC7, design D7 of us-164-offline-diagram-editing): before the request ends the session, the
// plaintext `count` of the person's records is summed (it needs no key); when it is at least one, a dialog asks, and "Log out" deletes the
// records before the request. A session that ends on the server deletes nothing, because the store survives a new login.

/** The state of the dialog: the page shows it while `open` is set. */
export const logoutAsk = reactive({ open: false, count: 0 })

let decide: ((proceed: boolean) => void) | undefined

/** Resolves with whether the logout goes on; the records of the person are deleted first when it does. */
export async function confirmLogout(personId: number | undefined, store: OfflineStore = offlineStore()): Promise<boolean> {
  if (personId === undefined) return true
  let count = 0
  try {
    count = await store.countOf(personId)
  } catch {
    // the store cannot be read (private mode): nothing is kept
    return true
  }
  if (count < 1) return true
  logoutAsk.count = count
  logoutAsk.open = true
  const proceed = await new Promise<boolean>((resolve) => (decide = resolve))
  logoutAsk.open = false
  if (!proceed) return false
  try {
    await store.removeAllOf(personId)
  } catch {
    // the logout goes on: the records are unreadable without a login anyway
  }
  setPendingDeletions([])
  return true
}

/** The answer of the dialog. */
export function answerLogout(proceed: boolean): void {
  decide?.(proceed)
  decide = undefined
}
