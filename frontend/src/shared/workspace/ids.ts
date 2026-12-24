import { useId } from 'vue'

/**
 * Document-unique IDs for a page (design D7 of us-173-work-area-tabs): two pages of a kind can be in the document, so a fixed
 * `id` would be duplicated. `ids['name']` is stable for the component and differs between instances.
 */
export function useIds<const N extends string>(names: readonly N[]): Record<N, string> {
  const prefix = useId()
  return Object.fromEntries(names.map((name) => [name, `${prefix}-${name}`])) as Record<N, string>
}
