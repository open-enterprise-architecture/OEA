import { api } from '../../../shared/api/client'

// The encryption of the changes kept offline (US-164, design D2 and D3 of us-164-offline-diagram-editing): AES-GCM with a random
// 96-bit IV per write and the additional data `oea-offline-v1|<personId>|<diagramId>`, so that a record moved to another diagram or
// person fails to open. The key comes from `GET /me/offline-key`, is imported as a non-extractable `CryptoKey` and lives in memory only.

/** The key of the person with the ID of the key-encryption key it was derived from. */
export interface OfflineKey {
  keyId: string
  key: CryptoKey
}

/** The answer of the key endpoint: the key, or the HTTP status that refused it (0 when the request failed). */
export type KeyOutcome = { ok: true; key: OfflineKey } | { ok: false; status: number }

const AAD_PREFIX = 'oea-offline-v1'
const IV_BYTES = 12

function fromBase64Url(text: string): Uint8Array<ArrayBuffer> {
  const padded = text.replace(/-/g, '+').replace(/_/g, '/').padEnd(Math.ceil(text.length / 4) * 4, '=')
  const binary = atob(padded)
  const bytes = new Uint8Array(binary.length)
  for (let index = 0; index < binary.length; index++) bytes[index] = binary.charCodeAt(index)
  return bytes
}

/** Fetches the key of the current key-encryption key, or of the one `keyId` names; a request that fails answers status 0. */
export async function fetchOfflineKey(fetchFn?: typeof fetch, keyId?: string): Promise<KeyOutcome> {
  try {
    const outcome = await api(fetchFn ?? fetch).get('/me/offline-key', { query: keyId ? { keyId } : undefined, cache: 'no-store' })
    if (!outcome.ok) return { ok: false, status: outcome.rejection.status }
    const raw = fromBase64Url(outcome.value.key)
    const key = await crypto.subtle.importKey('raw', raw, 'AES-GCM', false, ['encrypt', 'decrypt'])
    return { ok: true, key: { keyId: outcome.value.keyId, key } }
  } catch {
    return { ok: false, status: 0 }
  }
}

function additionalData(personId: number, diagramId: string): Uint8Array<ArrayBuffer> {
  return new TextEncoder().encode(`${AAD_PREFIX}|${personId}|${diagramId}`)
}

/** The encrypted form of a record's content. */
export interface Sealed {
  iv: Uint8Array<ArrayBuffer>
  ciphertext: Uint8Array<ArrayBuffer>
}

/** Encrypts the plaintext with a new random IV, bound to the person and the diagram. */
export async function seal(key: OfflineKey, personId: number, diagramId: string, plaintext: string): Promise<Sealed> {
  const iv = crypto.getRandomValues(new Uint8Array(IV_BYTES))
  const encrypted = await crypto.subtle.encrypt({ name: 'AES-GCM', iv, additionalData: additionalData(personId, diagramId) }, key.key, new TextEncoder().encode(plaintext))
  return { iv, ciphertext: new Uint8Array(encrypted) }
}

/** Decrypts a record; `undefined` when a byte changed, the key is another one, or the record belongs to another person or diagram. */
export async function open(key: OfflineKey, personId: number, diagramId: string, sealed: Sealed): Promise<string | undefined> {
  try {
    const plain = await crypto.subtle.decrypt({ name: 'AES-GCM', iv: sealed.iv, additionalData: additionalData(personId, diagramId) }, key.key, sealed.ciphertext)
    return new TextDecoder().decode(plain)
  } catch {
    return undefined
  }
}
