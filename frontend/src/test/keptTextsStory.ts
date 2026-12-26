import { currentDocumentKeeper, resetDocumentOffline } from '../features/documentation/offline/documentHost'
import type { DocumentRef, KeptListed } from '../features/documentation/offline/keptContent'
import { createDocumentStore, useDocumentStore, type DocumentStore } from '../features/documentation/offline/documentStore'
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

/**
 * The time of the first record of a story, in the time zone of the device: the list shows "Dec 18, 2026, 10:00 AM" whenever and wherever
 * it is rendered, so that the images of the screen do not change with every run (US-180, task 4.2). The next records follow a minute
 * apart, the first one being the oldest. Only the stories and specs set it; the keeper stamps the time of its clock as ever.
 */
export const KEPT_AT = new Date(2026, 11, 18, 10, 0).getTime()

/**
 * Starts a story with an empty device store holding the given listed records (call after `session.me` is set), each stamped with
 * `KEPT_AT` plus a minute for each record before it. `store` is for a spec that gives the store its own database.
 */
export async function presetKeptTexts(
  fetchFn: typeof fetch,
  records: KeptListed[],
  store: DocumentStore = createDocumentStore({ database: `oea-offline-document-story-${++counter}-${Date.now()}` }),
): Promise<void> {
  resetDocumentOffline()
  useDocumentStore(store)
  const keeper = currentDocumentKeeper(() => fetchFn)
  if (!keeper) throw new Error('set session.me before presetting kept texts')
  await keeper.start()
  const ids: string[] = []
  for (const record of records) {
    const id = keeper.newRecordId()
    await keeper.hold(id)
    await keeper.leave(id, { ...record, recordId: id })
    ids.push(id)
  }
  for (const stored of await store.allOf(keeper.personId)) {
    await store.put({ ...stored, updatedAt: KEPT_AT + ids.indexOf(stored.recordId) * 60_000 })
  }
}
