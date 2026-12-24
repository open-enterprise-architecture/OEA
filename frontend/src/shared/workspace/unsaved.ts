// Unsaved inputs of a page (US-173 AC5, design D6 of us-173-work-area-tabs): a page registers what is not saved, the
// tab asks before it closes. `beforeunload` and the question on leaving belong to `app/tabs/`, not to the pages.
import { inject, onBeforeUnmount } from 'vue'
import { TAB_CONTEXT, type UnsavedHandle } from './tabContext'

/** Registers the unsaved inputs of the page with its tab until the page unmounts; outside a tab it does nothing. */
export function useUnsavedInputs(handle: UnsavedHandle): void {
  const context = inject(TAB_CONTEXT, undefined)
  if (!context) return
  const off = context.register(handle)
  onBeforeUnmount(off)
}

let confirmer: (() => Promise<boolean>) | undefined

/** `app/tabs/` sets the question that asks about all tabs; null removes it (tests). */
export function setInputsConfirmer(next: (() => Promise<boolean>) | undefined): void {
  confirmer = next
}

/**
 * Asks before a logout or a page without the frame would lose unsaved inputs of any tab (design D6); true when nothing is
 * unsaved or the person chose "Discard". The discarding itself happens when the logout goes ahead.
 */
export function confirmInputsLost(): Promise<boolean> {
  return confirmer ? confirmer() : Promise.resolve(true)
}

const loggedOut = new Set<() => void>()

/** Calls back when a person logs out (not when a session merely ends), so that the tabs are forgotten (design D4). */
export function onLoggedOut(callback: () => void): () => void {
  loggedOut.add(callback)
  return () => loggedOut.delete(callback)
}

/** `endSession` announces the logout. */
export function announceLoggedOut(): void {
  loggedOut.forEach((callback) => callback())
}
