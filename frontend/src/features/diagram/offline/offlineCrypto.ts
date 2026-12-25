import { openWith, sealWith, type OfflineKey, type Sealed } from '../../../shared/offline/offlineCrypto'

// The diagram side of the encryption of US-164 (design D2 and D3 of us-164-offline-diagram-editing): the additional data of a record are
// `oea-offline-v1|<personId>|<diagramId>`; the cipher, the key and its fetch are in `shared/offline` (US-169, design D7).
export { fetchOfflineKey, type KeyOutcome, type OfflineKey, type Sealed } from '../../../shared/offline/offlineCrypto'

const AAD_PREFIX = 'oea-offline-v1'

function additionalData(personId: number, diagramId: string): string {
  return `${AAD_PREFIX}|${personId}|${diagramId}`
}

/** Encrypts the plaintext with a new random IV, bound to the person and the diagram. */
export function seal(key: OfflineKey, personId: number, diagramId: string, plaintext: string): Promise<Sealed> {
  return sealWith(key, additionalData(personId, diagramId), plaintext)
}

/** Decrypts a record; `undefined` when a byte changed, the key is another one, or the record belongs to another person or diagram. */
export function open(key: OfflineKey, personId: number, diagramId: string, sealed: Sealed): Promise<string | undefined> {
  return openWith(key, additionalData(personId, diagramId), sealed)
}
