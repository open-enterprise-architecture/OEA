import { describe, expect, it } from 'vitest'
import {
  addCatalogFilter,
  addCatalogJoin,
  addCatalogView,
  removeCatalogFilter,
  removeCatalogJoin,
  removeCatalogView,
  deleteCatalog,
  updateCatalog,
  updateCatalogColumns,
  updateCatalogJoin,
  updateCatalogView,
} from '../features/catalog/api/catalogs'
import { etagVersion, ifMatch, isStale } from '../shared/api/ifMatch'
import { fetchMetamodelLabels, updateGlobalReimportSetting, updateMetamodelLabels } from '../features/metamodel/api/metamodel'
import { deleteFolder, moveTreeNode, moveTreeNodeItem, removeTreeItem, renameFolder } from '../shared/api/navigation'
import { updatePersonLinkMapping } from '../features/metamodel/api/organization'
import { goLivePlateau, updatePlateau } from '../features/solution/api/plateaus'
import { deactivateServiceAccount, updateServiceAccount } from '../features/access/api/service-accounts'
import { deleteSolutionDelta, resolveDeltaConflicts, updateSolutionDelta } from '../features/solution/api/solutions'
import { fetchHistoryVisibility, updateHistoryVisibility } from '../features/entity/api/history'
import {
  fetchOverrideRoles,
  fetchPropertyVisibility,
  updateOverrideRoles,
  updatePersonMetatype,
  updatePropertyVisibility,
} from '../features/access/api/visibility'

// The version round trip of the writes of shared resources (ADR-052, change api-2-if-match-shared-resources D6): every
// function sends the version it was given as one strong `If-Match`, and reads the new version from the body, or from the
// `ETag` for the resources that are arrays.

interface Call {
  url: string
  method: string
  ifMatch: string | null
}

/** A fake server that answers every request with the given body and ETag and records what it received. */
function server(body: unknown = {}, etag?: string, status = 200) {
  const calls: Call[] = []
  const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
    calls.push({
      url: String(input),
      method: init?.method ?? 'GET',
      ifMatch: new Headers(init?.headers).get('If-Match'),
    })
    return new Response(status === 204 ? null : JSON.stringify(body), {
      status,
      headers: { 'Content-Type': 'application/json', ...(etag ? { ETag: etag } : {}) },
    })
  }) as typeof fetch
  return { fetchFn, calls }
}

const ID = '11111111-1111-4111-8111-111111111111'
const OTHER = '22222222-2222-4222-8222-222222222222'

/** Every write of a shared resource: its name, the method and path it must use, and how to call it with a version. */
const WRITES: { name: string; method: string; path: string; call: (version: number, fetchFn: typeof fetch) => Promise<unknown> }[] = [
  { name: 'updatePlateau', method: 'PUT', path: `/api/v1/plateaus/${ID}`, call: (v, f) => updatePlateau(ID, {} as never, v, f) },
  { name: 'goLivePlateau', method: 'POST', path: `/api/v1/plateaus/${ID}/go-live`, call: (v, f) => goLivePlateau(ID, 'Target', v, f) },
  { name: 'updateSolutionDelta', method: 'PUT', path: `/api/v1/solutions/${ID}/deltas/${OTHER}`, call: (v, f) => updateSolutionDelta(ID, OTHER, {} as never, v, f) },
  { name: 'deleteSolutionDelta', method: 'DELETE', path: `/api/v1/solutions/${ID}/deltas/${OTHER}`, call: (v, f) => deleteSolutionDelta(ID, OTHER, v, f) },
  { name: 'resolveDeltaConflicts', method: 'POST', path: `/api/v1/solutions/${ID}/deltas/${OTHER}/resolution`, call: (v, f) => resolveDeltaConflicts(ID, OTHER, [], v, f) },
  { name: 'updateCatalog', method: 'PUT', path: `/api/v1/catalogs/${ID}`, call: (v, f) => updateCatalog(ID, {} as never, v, f) },
  { name: 'deleteCatalog', method: 'DELETE', path: `/api/v1/catalogs/${ID}`, call: (v, f) => deleteCatalog(ID, v, [], f) },
  { name: 'updateCatalogColumns', method: 'PUT', path: `/api/v1/catalogs/${ID}/columns`, call: (v, f) => updateCatalogColumns(ID, [], v, f) },
  { name: 'addCatalogJoin', method: 'POST', path: `/api/v1/catalogs/${ID}/joins`, call: (v, f) => addCatalogJoin(ID, {} as never, v, f) },
  { name: 'updateCatalogJoin', method: 'PUT', path: `/api/v1/catalogs/${ID}/joins/${OTHER}`, call: (v, f) => updateCatalogJoin(ID, OTHER, {} as never, v, f) },
  { name: 'removeCatalogJoin', method: 'DELETE', path: `/api/v1/catalogs/${ID}/joins/${OTHER}`, call: (v, f) => removeCatalogJoin(ID, OTHER, v, f) },
  { name: 'addCatalogFilter', method: 'POST', path: `/api/v1/catalogs/${ID}/filters`, call: (v, f) => addCatalogFilter(ID, {} as never, v, f) },
  { name: 'removeCatalogFilter', method: 'DELETE', path: `/api/v1/catalogs/${ID}/filters/${OTHER}`, call: (v, f) => removeCatalogFilter(ID, OTHER, v, f) },
  { name: 'addCatalogView', method: 'POST', path: `/api/v1/catalogs/${ID}/views`, call: (v, f) => addCatalogView(ID, {} as never, v, f) },
  { name: 'updateCatalogView', method: 'PUT', path: `/api/v1/catalogs/${ID}/views/${OTHER}`, call: (v, f) => updateCatalogView(ID, OTHER, {} as never, v, f) },
  { name: 'removeCatalogView', method: 'DELETE', path: `/api/v1/catalogs/${ID}/views/${OTHER}`, call: (v, f) => removeCatalogView(ID, OTHER, v, f) },
  { name: 'renameFolder', method: 'PATCH', path: `/api/v1/tree-nodes/${ID}`, call: (v, f) => renameFolder(ID, 'IT Landscape', v, f) },
  { name: 'deleteFolder', method: 'DELETE', path: `/api/v1/tree-nodes/${ID}`, call: (v, f) => deleteFolder(ID, v, f) },
  { name: 'moveTreeNode', method: 'PUT', path: `/api/v1/tree-nodes/${ID}/position`, call: (v, f) => moveTreeNode(ID, OTHER, 0, v, f) },
  { name: 'moveTreeNodeItem', method: 'PUT', path: `/api/v1/tree-nodes/${ID}/items/${OTHER}/position`, call: (v, f) => moveTreeNodeItem(ID, OTHER, ID, 0, v, f) },
  { name: 'removeTreeItem', method: 'DELETE', path: `/api/v1/tree-nodes/${ID}/items/${OTHER}`, call: (v, f) => removeTreeItem(ID, OTHER, v, f) },
  { name: 'updatePropertyVisibility', method: 'PUT', path: '/api/v1/admin/property-visibility', call: (v, f) => updatePropertyVisibility([], v, f) },
  { name: 'updatePersonMetatype', method: 'PUT', path: '/api/v1/admin/property-visibility/person-metatype', call: (v, f) => updatePersonMetatype(null, v, f) },
  { name: 'updateOverrideRoles', method: 'PUT', path: '/api/v1/admin/property-visibility/override-roles', call: (v, f) => updateOverrideRoles([], v, f) },
  { name: 'updatePersonLinkMapping', method: 'PUT', path: '/api/v1/admin/property-visibility/person-link-mapping', call: (v, f) => updatePersonLinkMapping(null, null, v, f) },
  { name: 'updateHistoryVisibility', method: 'PUT', path: '/api/v1/admin/history-visibility', call: (v, f) => updateHistoryVisibility([], v, f) },
  { name: 'updateServiceAccount', method: 'PUT', path: `/api/v1/admin/service-accounts/${ID}`, call: (v, f) => updateServiceAccount(ID, { name: 'ci' } as never, v, f) },
  { name: 'deactivateServiceAccount', method: 'DELETE', path: `/api/v1/admin/service-accounts/${ID}`, call: (v, f) => deactivateServiceAccount(ID, v, f) },
  { name: 'updateGlobalReimportSetting', method: 'PUT', path: '/api/v1/metamodel/settings/reimport-policy', call: (v, f) => updateGlobalReimportSetting('keep', v, f) },
  { name: 'updateMetamodelLabels', method: 'PUT', path: '/api/v1/metamodel/labels/de', call: (v, f) => updateMetamodelLabels('de', {}, v, f) },
]

describe('the writes of shared resources', () => {
  it.each(WRITES)('$name sends the version read as one strong If-Match with $method $path', async ({ method, path, call }) => {
    const { fetchFn, calls } = server([], '"9"')
    await call(7, fetchFn)
    expect(calls).toEqual([{ url: path, method, ifMatch: '"7"' }])
  })

  it.each([1, 2, 2147483647])('send the lowest, a small and the largest version as it is (%i)', async (version) => {
    const { fetchFn, calls } = server([], '"9"')
    await deleteFolder(ID, version, fetchFn)
    expect(calls[0]?.ifMatch).toBe(`"${version}"`)
  })

  it.each(WRITES)('$name returns a 412 as a rejection with the current version and changes nothing', async ({ call }) => {
    const { fetchFn } = server({ type: 'urn:oea:problem:stale-version', title: 'Changed meanwhile', status: 412, currentVersion: 8 }, undefined, 412)
    const outcome = (await call(7, fetchFn)) as { ok: boolean; rejection?: { status: number; problemType: string; currentVersion?: number } }
    expect(outcome.ok).toBe(false)
    expect(outcome.rejection).toEqual(expect.objectContaining({ status: 412, problemType: 'stale-version', currentVersion: 8 }))
    expect(isStale(outcome.rejection)).toBe(true)
  })
})

describe('the version of a resource that is an array', () => {
  it('is the ETag of the property visibility, on a read and after a write', async () => {
    const read = server([], '"4"')
    expect((await fetchPropertyVisibility(read.fetchFn)).version).toBe(4)
    const written = server([], '"5"')
    const outcome = await updatePropertyVisibility([], 4, written.fetchFn)
    expect(outcome).toEqual({ ok: true, value: [], version: 5 })
  })

  it('is the ETag of the labels of a language, on a read and after a write', async () => {
    const read = server([], '"2"')
    expect((await fetchMetamodelLabels('de', read.fetchFn)).version).toBe(2)
    const written = server([], '"3"')
    const outcome = await updateMetamodelLabels('de', {}, 2, written.fetchFn)
    expect(outcome).toEqual({ ok: true, value: { labels: [], version: 3 } })
  })

  it.each(['', 'W/"3"', '"0"', '"03"', '3'])('is not read from the ETag %j', async (etag) => {
    const { fetchFn } = server([], etag || undefined)
    await expect(fetchPropertyVisibility(fetchFn)).rejects.toThrow('ETag')
  })
})

describe('the version of a resource in the body', () => {
  it('is returned with the override roles and the history visibility', async () => {
    expect(await fetchOverrideRoles(server({ roles: ['auditor'], version: 3 }).fetchFn)).toEqual({ roles: ['auditor'], version: 3 })
    expect(await updateOverrideRoles([], 3, server({ roles: [], version: 4 }).fetchFn)).toEqual({ ok: true, value: { roles: [], version: 4 } })
    expect(await fetchHistoryVisibility(server({ entries: [], version: 6 }).fetchFn)).toEqual({ entries: [], version: 6 })
    expect(await updateHistoryVisibility([], 6, server({ entries: [], version: 7 }).fetchFn)).toEqual({
      ok: true,
      value: { entries: [], version: 7 },
    })
  })

  it('is the new version of a plateau after an update', async () => {
    const outcome = await updatePlateau(ID, {} as never, 2, server({ id: ID, version: 3 }).fetchFn)
    expect(outcome).toEqual({ ok: true, value: { id: ID, version: 3 } })
  })
})

describe('the helpers of the version round trip', () => {
  it.each([
    [1, '"1"'],
    [12, '"12"'],
  ])('ifMatch(%i) is %s', (version, header) => {
    expect(ifMatch(version)).toBe(header)
  })

  it.each([
    ['"3"', 3],
    ['"2147483647"', 2147483647],
    ['W/"3"', undefined],
    ['"0"', undefined],
    ['*', undefined],
    [null, undefined],
  ])('etagVersion(%j) is %j', (etag, version) => {
    const response = new Response('', { headers: etag === null ? {} : { ETag: etag } })
    expect(etagVersion(response)).toBe(version)
  })

  it.each([
    [412, true],
    [428, false],
    [409, false],
    [200, false],
  ])('isStale for HTTP %i is %s', (status, stale) => {
    expect(isStale({ status })).toBe(stale)
  })
})
