import { inject, toValue, watchEffect, type MaybeRefOrGetter } from 'vue'
import { TAB_CONTEXT } from './tabContext'

/** Names the tab of the page (design D3 of us-173-work-area-tabs); until the page knows its name the tab shows the stored one or the route's. */
export function usePageTitle(title: MaybeRefOrGetter<string | undefined>): void {
  const context = inject(TAB_CONTEXT, undefined)
  if (!context) return
  watchEffect(() => {
    const value = toValue(title)
    if (value) context.setTitle(value)
  })
}
