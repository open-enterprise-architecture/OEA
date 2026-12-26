import { currentDocumentKeeper, resetDocumentOffline } from '../features/documentation/offline/documentHost'
import type { DocumentRef, KeptListed } from '../features/documentation/offline/keptContent'
import { createDocumentStore, useDocumentStore } from '../features/documentation/offline/documentStore'
import { chapterId, DOC_COLLECTION, DOC_ENTITY } from './documentation'

/** Stories and specs of the list of kept texts (SCR-073, US-179): the key of the device, and records on a store of their own. */
const KEY = btoa(String.fromCharCode(...new Uint8Array(32).fill(7))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
let counter = 0

export const ENTITY_REF: DocumentRef = { kind: 'entity', entityId: DOC_ENTITY, collectionId: DOC_COLLECTION }

/** Answers the key of the device and leaves everything else to `inner`. */
export function withDeviceKey(inner: typeof fetch): typeof fetch {
  return ((input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    if (url.pathname === '/api/v1/me/offline-key') {
      return Promise.resolve(new Response(JSON.stringify({ keyId: url.searchParams.get('keyId') ?? 'aaaaaaaaaaaaaaaa', key: KEY }), { status: 200, headers: { 'Content-Type': 'application/json' } }))
    }
    return inner(input, init)
  }) as typeof fetch
}

/** A listed record of a chapter of the document of "CRM". */
export function listedText(reason: KeptListed['reason'], chapter: number, name: string, extra: Partial<KeptListed> = {}): KeptListed {
  return {
    version: 1,
    kind: 'listed',
    reason,
    recordId: '',
    chapterId: chapterId(chapter),
    document: ENTITY_REF,
    names: { document: 'Arc42 Architecture', chapter: name, subject: 'CRM' },
    own: 'The CRM serves **all** sales teams.\nA second paragraph written offline.',
    base: 'The CRM serves **all** sales teams.',
    ...extra,
  }
}

/** Starts a story with an empty device store of its own holding the given listed records (call after `session.me` is set). */
export async function presetKeptTexts(fetchFn: typeof fetch, records: KeptListed[]): Promise<void> {
  resetDocumentOffline()
  useDocumentStore(createDocumentStore({ database: `oea-offline-document-story-${++counter}-${Date.now()}` }))
  const keeper = currentDocumentKeeper(() => fetchFn)
  if (!keeper) throw new Error('set session.me before presetting kept texts')
  await keeper.start()
  for (const record of records) {
    const id = keeper.newRecordId()
    await keeper.hold(id)
    await keeper.leave(id, { ...record, recordId: id })
  }
}
