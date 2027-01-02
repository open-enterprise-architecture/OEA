import { reactive } from 'vue'
import type { CatalogSummary } from '../../catalog/api/catalogs'
import type { DashboardSummary } from '../../dashboard/api/dashboards'
import { backgroundFetch } from '../../../shared/live/backgroundFetch'
import { RequestRejected } from '../../../shared/api/problem'
import { knownPrincipal } from '../../../shared/state/principal'
import { fetchPortalCatalogEntities, fetchPortalCatalogs, fetchPortalDashboards, fetchPortalDiagrams, fetchPortalTree, type PortalDiagramSummary, type PortalTreeFolder } from '../api/portal'

// The state of the explorer of the portal (US-175, design D4 of us-175-portal-frame): the shared catalogs and dashboards, the entities of
// the expanded catalogs page by page, and the tree. It lives while the person's session does: another person starts without any of it,
// and every name in it comes from an answer of the server. A read that is overtaken by a newer one is dropped.

/** The diagrams are read in pages of this size (US-187). */
export const DIAGRAM_PAGE_SIZE = 50

/** The diagrams read so far; `page` is the next page to read. */
export interface DiagramList {
  items: PortalDiagramSummary[]
  total: number
  page: number
}

/** The entities of a catalog are read in pages of this size. */
export const ENTITY_PAGE_SIZE = 50

/** The entities of one expanded catalog; `page` is the next page to read. */
export interface EntityList {
  items: { id: number; name: string }[]
  total: number
  page: number
  loading: boolean
  failed: boolean
  loaded: boolean
}

interface ExplorerState {
  person?: string
  catalogs?: CatalogSummary[]
  dashboards?: DashboardSummary[]
  diagrams?: DiagramList
  diagramsLoading: boolean
  diagramsFailed: boolean
  loading: boolean
  failed: boolean
  expanded: Set<string>
  lists: Record<string, EntityList>
  /** `undefined` while unread, `null` when nothing is visible */
  root?: PortalTreeFolder | null
  treeLoading: boolean
  treeFailed: boolean
  folders: Set<string>
}

export const portalExplorer = reactive<ExplorerState>({
  diagramsLoading: false,
  diagramsFailed: false,
  loading: false,
  failed: false,
  expanded: new Set<string>(),
  lists: {},
  treeLoading: false,
  treeFailed: false,
  folders: new Set<string>(),
})

let listsGeneration = 0
let treeGeneration = 0
const listGenerations = new Map<string, number>()

/** Forgets everything when another person's session starts; called by the components of the explorer when they mount. */
export function ownExplorer(): void {
  if (portalExplorer.person === knownPrincipal.key) return
  portalExplorer.person = knownPrincipal.key
  portalExplorer.catalogs = undefined
  portalExplorer.dashboards = undefined
  portalExplorer.diagrams = undefined
  portalExplorer.diagramsLoading = false
  portalExplorer.diagramsFailed = false
  portalExplorer.loading = false
  portalExplorer.failed = false
  portalExplorer.expanded = new Set<string>()
  portalExplorer.lists = {}
  portalExplorer.root = undefined
  portalExplorer.treeLoading = false
  portalExplorer.treeFailed = false
  portalExplorer.folders = new Set<string>()
  listsGeneration += 1
  treeGeneration += 1
  listGenerations.clear()
}

/**
 * Reads the shared catalogs, the dashboards and the diagrams, as many pages of them as are shown. A background read keeps what is shown when it fails; a first read that fails shows the
 * failure. Returns the number of requests.
 */
export async function loadLists(fetchFn?: typeof fetch, background = false): Promise<number> {
  const generation = (listsGeneration += 1)
  let requests = 3
  if (!background) portalExplorer.loading = true
  try {
    const read = background ? backgroundFetch(fetchFn) : fetchFn
    const [catalogs, dashboards, diagrams] = await Promise.all([fetchPortalCatalogs(read), fetchPortalDashboards(read), readDiagrams(portalExplorer.diagrams?.page ?? 1, read)])
    requests = 2 + diagrams.page
    if (generation !== listsGeneration) return requests
    portalExplorer.catalogs = catalogs
    portalExplorer.dashboards = dashboards
    portalExplorer.diagrams = diagrams
    // a "Load more" on its way is dropped with this read
    portalExplorer.diagramsLoading = false
    portalExplorer.diagramsFailed = false
    portalExplorer.failed = false
  } catch (error) {
    if (generation === listsGeneration) {
      if (portalExplorer.catalogs === undefined || !background) portalExplorer.failed = true
      if (background) throw error
    }
  } finally {
    if (generation === listsGeneration) portalExplorer.loading = false
  }
  return requests
}

/** The first `pages` pages of the diagrams, or fewer when there are no more. */
export async function readDiagrams(pages: number, fetchFn?: typeof fetch): Promise<DiagramList> {
  const list: DiagramList = { items: [], total: 0, page: 0 }
  do await appendDiagrams(list, fetchFn)
  while (list.page < pages && list.page * DIAGRAM_PAGE_SIZE < list.total)
  return list
}

/** Reads the next page into `list`; a diagram that moved to this page meanwhile is not added twice. */
export async function appendDiagrams(list: DiagramList, fetchFn?: typeof fetch): Promise<void> {
  const result = await fetchPortalDiagrams(list.page, DIAGRAM_PAGE_SIZE, fetchFn)
  const known = new Set(list.items.map((diagram) => diagram.id))
  list.items.push(...result.items.filter((diagram) => !known.has(diagram.id)))
  list.total = result.page.totalElements
  list.page += 1
}

/** "Load more" of the diagrams in the explorer. */
export async function moreDiagrams(fetchFn?: typeof fetch): Promise<void> {
  const list = portalExplorer.diagrams
  if (!list || portalExplorer.diagramsLoading) return
  portalExplorer.diagramsLoading = true
  portalExplorer.diagramsFailed = false
  try {
    await appendDiagrams(list, fetchFn)
  } catch {
    if (portalExplorer.diagrams === list) portalExplorer.diagramsFailed = true
  } finally {
    if (portalExplorer.diagrams === list) portalExplorer.diagramsLoading = false
  }
}

function listOf(id: string): EntityList {
  portalExplorer.lists[id] ??= { items: [], total: 0, page: 0, loading: false, failed: false, loaded: false }
  return portalExplorer.lists[id]!
}

/** Reads the next page of the entities of a catalog; the first one when none is read yet. */
export async function loadEntities(id: string, fetchFn?: typeof fetch): Promise<void> {
  const list = listOf(id)
  if (list.loading) return
  const generation = (listGenerations.get(id) ?? 0) + 1
  listGenerations.set(id, generation)
  list.loading = true
  list.failed = false
  try {
    const result = await fetchPortalCatalogEntities(id, list.page, ENTITY_PAGE_SIZE, fetchFn)
    if (listGenerations.get(id) !== generation) return
    // an entity created meanwhile moves others to the next page: what is shown already is not added twice
    const known = new Set(list.items.map((entity) => entity.id))
    list.items.push(...result.items.filter((entity) => !known.has(entity.id)))
    list.total = result.page.totalElements
    list.page += 1
    list.loaded = true
  } catch {
    if (listGenerations.get(id) === generation) list.failed = true
  } finally {
    if (listGenerations.get(id) === generation) list.loading = false
  }
}

/** Reads the pages an expanded catalog shows again; a catalog that is gone is forgotten. Returns the number of requests. */
export async function reloadEntities(id: string, fetchFn?: typeof fetch): Promise<number> {
  const list = portalExplorer.lists[id]
  if (!list?.loaded) return 0
  const generation = (listGenerations.get(id) ?? 0) + 1
  listGenerations.set(id, generation)
  // a "Load more" on its way is dropped with this read, so it no longer loads
  list.loading = false
  const pages = Math.max(list.page, 1)
  const read = backgroundFetch(fetchFn)
  const items: EntityList['items'] = []
  let total = list.total
  let requests = 0
  try {
    for (let page = 0; page < pages; page += 1) {
      requests += 1
      const result = await fetchPortalCatalogEntities(id, page, ENTITY_PAGE_SIZE, read)
      items.push(...result.items)
      total = result.page.totalElements
      if (items.length >= total) break
    }
  } catch (error) {
    if (listGenerations.get(id) !== generation) return requests
    // the catalog may be gone or no longer shared: the lists of the catalogs show it, and its entities are read when it is expanded again
    if (isNotFound(error)) {
      delete portalExplorer.lists[id]
      return requests
    }
    throw error
  }
  if (listGenerations.get(id) !== generation) return requests
  list.items = items
  list.total = total
  list.page = requests
  return requests
}

function isNotFound(error: unknown): boolean {
  return error instanceof RequestRejected && error.rejection.status === 404
}

/** Reads the tree of the portal; a background read keeps what is shown when it fails. */
export async function loadTree(fetchFn?: typeof fetch, background = false): Promise<void> {
  const generation = (treeGeneration += 1)
  if (!background) portalExplorer.treeLoading = true
  try {
    const result = await fetchPortalTree(background ? backgroundFetch(fetchFn) : fetchFn)
    if (generation !== treeGeneration) return
    const first = portalExplorer.root === undefined
    portalExplorer.root = result.root ?? null
    portalExplorer.treeFailed = false
    // the root starts expanded
    if (first && portalExplorer.root) portalExplorer.folders.add(portalExplorer.root.id)
  } catch (error) {
    if (generation === treeGeneration) {
      if (portalExplorer.root === undefined || !background) portalExplorer.treeFailed = true
      if (background) throw error
    }
  } finally {
    if (generation === treeGeneration) portalExplorer.treeLoading = false
  }
}
