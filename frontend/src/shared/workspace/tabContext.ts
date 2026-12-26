// What a tab gives the page it holds (US-173, design D1, D6 and D7 of us-173-work-area-tabs): whether the page is in view,
// the registry of its unsaved inputs and its title. `shared/` only declares the keys; `app/tabs/` provides them, so that no
// feature imports `app/` (design D8 of us-170-main-window). Outside a tab (stories, panel, modal, portal) nothing is
// provided and the page is in view.
import type { InjectionKey, Ref } from 'vue'

/** An input of a page that is not saved yet (design D6). */
export interface UnsavedHandle {
  /** whether the person changed something that is not stored */
  dirty: () => boolean
  /** what is not saved, for the question */
  names: () => string[]
  /** saves it; true when it succeeded. Absent when the page cannot save without more input. */
  save?: () => Promise<boolean> | boolean
  /** saves without a question where the page saves by itself; what stays unsaved after it is asked about */
  settle?: () => Promise<unknown>
}

export interface TabContext {
  register: (handle: UnsavedHandle) => () => void
  setTitle: (title: string) => void
  /** whether the page of this address is open in a tab */
  isOpen?: (address: string) => boolean
  /** whether this tab holds an input that is not saved: a page does not read again meanwhile (design D8) */
  hasUnsavedInputs?: () => boolean
}

export const TAB_CONTEXT: InjectionKey<TabContext> = Symbol('tab-context')
/** Whether the page is shown on a side; a page outside a tab provides nothing and is in view (design D7). */
export const PAGE_IN_VIEW: InjectionKey<Readonly<Ref<boolean>>> = Symbol('page-in-view')
/** Whether the page holds the active side; with two sides both are in view, but the keys belong to the active one (design D7). */
export const PAGE_ACTIVE: InjectionKey<Readonly<Ref<boolean>>> = Symbol('page-active')
