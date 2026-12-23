export const BACKGROUND_HEADER = 'OEA-Background'

/**
 * A fetch function that marks its requests as reads without user input (`OEA-Background: true`, design D5 of
 * us-167-live-views): they do not extend the idle timeout of the session.
 */
export function backgroundFetch(fetchFn: typeof fetch = fetch): typeof fetch {
  const call = fetchFn
  return (input, init) => {
    const given = init?.headers
    const headers: Record<string, string> =
      given instanceof Headers
        ? Object.fromEntries(given.entries())
        : Array.isArray(given)
          ? Object.fromEntries(given)
          : { ...(given as Record<string, string> | undefined) }
    headers[BACKGROUND_HEADER] = 'true'
    return call(input, { ...init, headers })
  }
}
