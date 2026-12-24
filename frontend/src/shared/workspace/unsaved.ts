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

/**
 * The inputs of the properties panel (US-174 AC6, design D7 of us-174-edit-in-properties-panel): the panel registers one handle while it
 * is mounted. The selection asks it before another subject is shown, and the question about all unsaved inputs of a logout or of a
 * page without the frame lists it as "Properties panel" with the name of its subject.
 */
export interface PanelInputsHandle {
  /** the key of the subject the inputs belong to */
  key: () => string | undefined
  /** the name of the subject, for the question */
  label: () => string
  /** whether the person changed something that is not stored */
  dirty: () => boolean
  /** saves it; true when it succeeded, false when it was rejected or could not be sent */
  save: () => Promise<boolean>
  /** drops the inputs */
  discard: () => void
}

let panelInputs: PanelInputsHandle | undefined

/** The panel announces itself; the returned function removes the handle if it is still the registered one. */
export function registerPanelInputs(handle: PanelInputsHandle): () => void {
  panelInputs = handle
  return () => {
    if (panelInputs === handle) panelInputs = undefined
  }
}

/** The registered handle of the panel, if it is mounted. */
export function panelInputsHandle(): PanelInputsHandle | undefined {
  return panelInputs
}
