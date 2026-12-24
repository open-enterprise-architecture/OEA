import { getCurrentInstance, inject, ref, type Ref } from 'vue'
import { PAGE_ACTIVE, PAGE_IN_VIEW } from './tabContext'

const ALWAYS = ref(true)

/**
 * Whether the page is shown on a side of the work area (design D7 of us-173-work-area-tabs); true outside a tab. A page
 * that is not in view reads nothing, reacts to no key and leaves presence and diagram session after 60 s.
 */
export function usePageInView(): Readonly<Ref<boolean>> {
  // a composable called outside a component (a spec, a module) has no tab
  return getCurrentInstance() ? inject(PAGE_IN_VIEW, ALWAYS) : ALWAYS
}

/** Whether the page is the one of the active side; true outside a tab. A key acts on a page that is in view and active. */
export function usePageActive(): Readonly<Ref<boolean>> {
  return getCurrentInstance() ? inject(PAGE_ACTIVE, ALWAYS) : ALWAYS
}
