import type { components } from './generated/schema'
import { ifMatch } from './ifMatch'
import { readRejection, RequestRejected } from './problem'
import { currentCsrfToken, type Outcome } from './session'

export type TreeNode = components['schemas']['TreeNode']
export type TreeNodeItem = components['schemas']['TreeNodeItem']
export type TreeItemType = TreeNodeItem['itemType']
export type Browser = components['schemas']['Browser']
export type BrowserPlateau = components['schemas']['BrowserPlateau']
export type BrowserSolution = components['schemas']['BrowserSolution']
export type BrowserItem = components['schemas']['BrowserItem']
export type BrowserItemPage = components['schemas']['BrowserItemPage']
export type BrowserCategory = 'components' | 'connections' | 'catalogs' | 'diagrams'
export type EntityParentResult = components['schemas']['EntityParentResult']
export type StructuringAid = components['schemas']['StructuringAid']

/** What "Place in navigation" places (US-054, US-095): a catalog, an element entity, a solution or a diagram. */
export type Placement =
  | { itemType: 'catalog'; referenceId: string; name: string }
  | { itemType: 'solution'; referenceId: string; name: string }
  | { itemType: 'diagram'; referenceId: string; name: string }
  | { itemType: 'entity'; entityId: number; name: string }

/** A folder with its path from the root, e.g. "Repository / IT Landscape". */
export interface FolderPath {
  id: string
  path: string
  depth: number
}

const JSON_HEADERS = { Accept: 'application/json, application/problem+json' }

/** GET /views/explorer: the navigation tree from the root as the caller sees it (US-054). */
export async function fetchTree(fetchFn: typeof fetch = fetch): Promise<TreeNode> {
  const response = await fetchFn('/api/v1/views/explorer', { credentials: 'same-origin', headers: JSON_HEADERS })
  if (!response.ok) {
    throw new RequestRejected(await readRejection(response))
  }
  return (await response.json()) as TreeNode
}

/** GET /views/browser: the top level of the solution browser with all counts (US-132, REQ-138). */
export async function fetchBrowser(fetchFn: typeof fetch = fetch): Promise<Browser> {
  const response = await fetchFn('/api/v1/views/browser', { credentials: 'same-origin', headers: JSON_HEADERS })
  if (!response.ok) {
    throw new RequestRejected(await readRejection(response))
  }
  return (await response.json()) as Browser
}

/** What a category of the browser lists: the current state or one solution, and a page of it. */
export interface BrowserItemsQuery {
  scope: 'current-state' | 'solution'
  solutionId?: string
  category: BrowserCategory
  /** the children of this element entity instead of the root level of the components (US-135) */
  parentEntityId?: number
  page?: number
  pageSize?: number
}

/** GET /views/browser/items: one page of one category of the current state or of a solution (US-133). */
export async function fetchBrowserItems(query: BrowserItemsQuery, fetchFn: typeof fetch = fetch): Promise<BrowserItemPage> {
  const params = new URLSearchParams({ scope: query.scope, category: query.category, page: String(query.page ?? 0), pageSize: String(query.pageSize ?? 50) })
  if (query.solutionId) {
    params.set('solutionId', query.solutionId)
  }
  if (query.parentEntityId !== undefined) {
    params.set('parentEntityId', String(query.parentEntityId))
  }
  const response = await fetchFn(`/api/v1/views/browser/items?${params}`, { credentials: 'same-origin', headers: JSON_HEADERS })
  if (!response.ok) {
    throw new RequestRejected(await readRejection(response))
  }
  return (await response.json()) as BrowserItemPage
}

/** A write of the hierarchy with the CSRF token and, where the contract requires it, `If-Match` with the version read. */
async function send<T>(method: 'POST' | 'PUT' | 'DELETE', path: string, body: unknown, version: number | undefined, fetchFn: typeof fetch): Promise<Outcome<T>> {
  const csrfToken = currentCsrfToken()
  const response = await fetchFn(path, {
    method,
    credentials: 'same-origin',
    headers: {
      ...JSON_HEADERS,
      ...(body !== undefined ? { 'Content-Type': 'application/json' } : {}),
      ...(version !== undefined ? { 'If-Match': `"${version}"` } : {}),
      ...(csrfToken ? { 'X-XSRF-TOKEN': csrfToken } : {}),
    },
    ...(body !== undefined ? { body: JSON.stringify(body) } : {}),
  })
  if (response.ok) {
    return { ok: true, value: (response.status === 204 ? undefined : await response.json()) as T }
  }
  return { ok: false, rejection: await readRejection(response) }
}

/**
 * PUT /entities/{id}/parent: places the element entity under another one, or at the root level with `null`
 * (US-135). `version` is the one the browser shows; a newer one is 412, a cycle or a depth above 10 is 422
 * naming `parentEntityId`, an entity with open issues is 409.
 */
export function setEntityParent(entityId: number, version: number, parentEntityId: number | null, fetchFn: typeof fetch = fetch): Promise<Outcome<EntityParentResult>> {
  return send('PUT', `/api/v1/entities/${entityId}/parent`, { parentEntityId }, version, fetchFn)
}

/** POST /structuring-aids: a structuring aid at the root level or under an element entity (US-136). */
export function createStructuringAid(
  input: { name: string; description?: string; parentEntityId?: number | null },
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<StructuringAid>> {
  return send('POST', '/api/v1/structuring-aids', input, undefined, fetchFn)
}

/** DELETE /structuring-aids/{id}: deletes the aid; its children move to the root level (US-136 AC3). */
export function deleteStructuringAid(id: number, version: number, fetchFn: typeof fetch = fetch): Promise<Outcome<void>> {
  return send('DELETE', `/api/v1/structuring-aids/${id}`, undefined, version, fetchFn)
}

/** The route of a browser object, built only from its kind and IDs: entity history, catalog page or the solution of a delta. */
export function browserItemRoute(item: BrowserItem): string | undefined {
  if (item.kind === 'entity') {
    return `/entities/${encodeURIComponent(item.id)}/history`
  }
  if (item.kind === 'catalog') {
    return `/catalogs/${encodeURIComponent(item.id)}`
  }
  if (item.kind === 'diagram') {
    return `/diagrams/${encodeURIComponent(item.id)}`
  }
  return item.solutionId ? `/solutions/${encodeURIComponent(item.solutionId)}` : undefined
}

/**
 * A write of the tree with the CSRF token and, except for the creation of a folder and an entry, `If-Match` of the folder
 * or entry written (ADR-052); every write answers with the whole tree.
 */
async function write(
  method: 'POST' | 'PATCH' | 'PUT' | 'DELETE',
  path: string,
  body: unknown,
  version: number | undefined,
  fetchFn: typeof fetch,
): Promise<Outcome<TreeNode>> {
  const csrfToken = currentCsrfToken()
  const response = await fetchFn(path, {
    method,
    credentials: 'same-origin',
    headers: {
      ...JSON_HEADERS,
      ...(body ? { 'Content-Type': 'application/json' } : {}),
      ...(version !== undefined ? { 'If-Match': ifMatch(version) } : {}),
      ...(csrfToken ? { 'X-XSRF-TOKEN': csrfToken } : {}),
    },
    ...(body ? { body: JSON.stringify(body) } : {}),
  })
  if (response.ok) {
    return { ok: true, value: (await response.json()) as TreeNode }
  }
  return { ok: false, rejection: await readRejection(response) }
}

/** POST /tree-nodes: a folder under the parent; a taken name is 422 naming `name` (REQ-094). */
export function createFolder(parentId: string, name: string, fetchFn: typeof fetch = fetch): Promise<Outcome<TreeNode>> {
  return write('POST', '/api/v1/tree-nodes', { name, parentId }, undefined, fetchFn)
}

/** PATCH /tree-nodes/{nodeId} with `If-Match` of the folder: renames the folder (REQ-094); 412 for a stale version. */
export function renameFolder(nodeId: string, name: string, version: number, fetchFn: typeof fetch = fetch): Promise<Outcome<TreeNode>> {
  return write('PATCH', `/api/v1/tree-nodes/${encodeURIComponent(nodeId)}`, { name }, version, fetchFn)
}

/** DELETE /tree-nodes/{nodeId} with `If-Match` of the folder: deletes the folder with its subfolders and entries, never a catalog (REQ-094). */
export function deleteFolder(nodeId: string, version: number, fetchFn: typeof fetch = fetch): Promise<Outcome<TreeNode>> {
  return write('DELETE', `/api/v1/tree-nodes/${encodeURIComponent(nodeId)}`, undefined, version, fetchFn)
}

/**
 * POST /tree-nodes/{nodeId}/items: places the catalog, entity or solution at the end of the folder
 * (US-054, US-095, US-097). A second entry of the same target in the folder, an unknown, deleted or
 * connection entity and a full folder are 422 naming `referenceId` or `entityId`.
 */
export function placeInTree(
  nodeId: string,
  placement: Placement,
  displayLabel: string | null,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<TreeNode>> {
  const target = placement.itemType === 'entity' ? { entityId: placement.entityId } : { referenceId: placement.referenceId }
  return write('POST', `/api/v1/tree-nodes/${encodeURIComponent(nodeId)}/items`, { itemType: placement.itemType, ...target, displayLabel }, undefined, fetchFn)
}

/**
 * PUT /tree-nodes/{nodeId}/position with `If-Match` of the folder: moves the folder under `parentId` at the 0-based
 * position among the new siblings (US-096). A stale version is 412; a cycle, a taken name or a depth above the limit
 * is 422 naming `parentId`.
 */
export function moveTreeNode(
  nodeId: string,
  parentId: string,
  position: number,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<TreeNode>> {
  return write('PUT', `/api/v1/tree-nodes/${encodeURIComponent(nodeId)}/position`, { parentId, position }, version, fetchFn)
}

/**
 * PUT /tree-nodes/{nodeId}/items/{itemId}/position with `If-Match` of the entry: moves the entry to the folder
 * `targetNodeId` at the 0-based position among the entries the caller sees (US-096). A stale version is 412; a target
 * folder that holds the entry's target already, or is full, is 422 naming `nodeId`.
 */
export function moveTreeNodeItem(
  nodeId: string,
  itemId: string,
  targetNodeId: string,
  position: number,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<TreeNode>> {
  return write(
    'PUT',
    `/api/v1/tree-nodes/${encodeURIComponent(nodeId)}/items/${encodeURIComponent(itemId)}/position`,
    { nodeId: targetNodeId, position },
    version,
    fetchFn,
  )
}

/** DELETE /tree-nodes/{nodeId}/items/{itemId} with `If-Match` of the entry: removes only this entry (US-054 AC4). */
export function removeTreeItem(nodeId: string, itemId: string, version: number, fetchFn: typeof fetch = fetch): Promise<Outcome<TreeNode>> {
  return write('DELETE', `/api/v1/tree-nodes/${encodeURIComponent(nodeId)}/items/${encodeURIComponent(itemId)}`, undefined, version, fetchFn)
}

/** The text the tree shows for an entry: its display label, else the current name of its target. */
export function itemLabel(item: TreeNodeItem): string {
  return item.displayLabel ?? item.name
}

/** The route of an entry, built only from its item type and target ID (design D7 of us-095). */
export function itemRoute(item: TreeNodeItem): string | undefined {
  if (item.itemType === 'entity') {
    return item.entityId === null ? undefined : `/entities/${item.entityId}/history`
  }
  if (!item.referenceId) {
    return undefined
  }
  if (item.itemType === 'diagram') {
    return `/diagrams/${encodeURIComponent(item.referenceId)}`
  }
  return item.itemType === 'solution' ? `/solutions/${encodeURIComponent(item.referenceId)}` : `/catalogs/${encodeURIComponent(item.referenceId)}`
}

/** Whether two entries point to the same target, which a folder holds at most once (tree-node BR-06). */
export function sameTarget(a: Pick<TreeNodeItem, 'itemType' | 'referenceId' | 'entityId'>, b: Pick<TreeNodeItem, 'itemType' | 'referenceId' | 'entityId'>): boolean {
  if (a.itemType !== b.itemType) {
    return false
  }
  return a.itemType === 'entity' ? a.entityId === b.entityId : a.referenceId === b.referenceId
}

/** Every folder of the tree with its path, in the order of the tree. */
export function folderPaths(root: TreeNode): FolderPath[] {
  const paths: FolderPath[] = []
  const visit = (node: TreeNode, prefix: string, depth: number) => {
    const path = prefix ? `${prefix} / ${node.name}` : node.name
    paths.push({ id: node.id, path, depth })
    node.children.forEach((child) => visit(child, path, depth + 1))
  }
  visit(root, '', 0)
  return paths
}

/** The number of subfolders and entries below the folder, which deleting it removes. */
export function contentsOf(node: TreeNode): { folders: number; items: number } {
  return node.children.reduce(
    (total, child) => {
      const below = contentsOf(child)
      return { folders: total.folders + 1 + below.folders, items: total.items + below.items }
    },
    { folders: 0, items: node.items.length },
  )
}
