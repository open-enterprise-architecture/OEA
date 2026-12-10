import type { Router } from 'vue-router'

/**
 * Writes parameters of a tab of SCR-051 into the URL (design D3, D4 of us-071-portal-entity-lineage-history): the other parameters of the route stay, a
 * value of `undefined` removes the parameter. The writes are chained and read the route when they run, so that two changes in a row,
 * e.g. the two days of a period, do not overwrite each other.
 */
export function tabQueryWriter(router: Router): (changes: Record<string, string | undefined>) => void {
  let chain: Promise<unknown> = Promise.resolve()
  return (changes) => {
    chain = chain
      .then(() => {
        const query = { ...router.currentRoute.value.query }
        for (const [key, value] of Object.entries(changes)) {
          if (value === undefined || value === '') delete query[key]
          else query[key] = value
        }
        return router.replace({ query })
      })
      .catch(() => undefined)
  }
}
