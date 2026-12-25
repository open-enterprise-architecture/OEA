import { fetchOfflineKey, type OfflineKey } from './offlineCrypto'

// The key of the person, fetched once and held in memory only (US-164, design D3 of us-164-offline-diagram-editing; US-169, design D2 of
// us-169-offline-solution-saving): the current key, and those of former key-encryption keys a record names.

export function createKeyHolder(fetchFn?: () => typeof fetch | undefined) {
  const keys = new Map<string, OfflineKey>()
  let current: OfflineKey | undefined
  let started: Promise<void> | undefined

  /** Fetches the key of the person; without one (503, 403, request failed) nothing is written. A failed fetch is tried again next time. */
  function start(): Promise<void> {
    started ??= (async () => {
      const outcome = await fetchOfflineKey(fetchFn?.())
      if (outcome.ok) {
        current = outcome.key
        keys.set(outcome.key.keyId, outcome.key)
      } else {
        started = undefined
      }
    })()
    return started
  }

  /** The key a record names: the held one, or one fetched by its ID; `gone` when the instance no longer holds it, `unavailable` when it could not be asked. */
  async function keyFor(keyId: string): Promise<OfflineKey | 'gone' | 'unavailable'> {
    const known = keys.get(keyId)
    if (known) return known
    const outcome = await fetchOfflineKey(fetchFn?.(), keyId)
    if (outcome.ok) {
      keys.set(keyId, outcome.key)
      return outcome.key
    }
    return outcome.status === 404 ? 'gone' : 'unavailable'
  }

  return { start, keyFor, current: () => current, forget: () => { keys.clear(); current = undefined; started = undefined } }
}

export type KeyHolder = ReturnType<typeof createKeyHolder>
