import { computed, ref, watch, type Ref } from 'vue'
import { useRoute, useRouter, type LocationQuery } from 'vue-router'
import {
  filterText,
  MAX_FILTERS,
  parseFilter,
  queryCatalog,
  type Catalog,
  type CatalogFilter,
  type CatalogFilterMode,
  type CatalogQueryResult,
  type CatalogSort,
  type JoinMode,
} from '../api/catalogs'
import { PageCursors, rejectsCursor } from '../../../shared/api/cursors'
import { queryTimeoutMessage, rateLimitMessage } from '../../../shared/api/problem'
import { backgroundFetch } from '../../../shared/live/backgroundFetch'
import { RetryLater } from '../../../shared/live/useLiveView'

// The query state of one catalog (UC-06, US-049, ADR-044): the view state in the URL (sort, page, join modes, filters,
// saved view, "Show deleted"), the page cursors and the loading of the rows. Moved out of `CatalogPage.vue`
// (design D3 of fe-feature-folders); the route query keeps exactly its parameters and formats.

// column keys are system fields (camel case) or storage names of properties (US-047), join
// columns `{joinId}.{key}` (US-048)
const UUID = '[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}'
const SORT = new RegExp(`^((?:${UUID}\\.|source\\.|target\\.)?[a-zA-Z][a-zA-Z0-9_]*):(asc|desc)$`)
const MODE = new RegExp(`^(${UUID}):(rows|aggregate)$`)
const PAGE = /^\d+$/
const VIEW_ID = new RegExp(`^${UUID}$`)

/** The parameters of the view state; without any of them the default view applies (US-049 AC6). */
export const VIEW_PARAMETERS = ['view', 'sort', 'page', 'mode', 'filter', 'filterMode', 'deleted']

export interface View {
  deleted: boolean
  sort?: CatalogSort
  page: number
  modes: Record<string, JoinMode>
  filters: CatalogFilter[]
  filterMode: CatalogFilterMode
  viewId?: string
  invalid: string[]
}

/** The view state of the URL; `invalid` lists the parameters that do not parse. */
export function viewOf(query: LocationQuery, canRestore: boolean): View {
  const invalid: string[] = []
  let deleted = false
  if (query.deleted !== undefined) {
    // only holders of entity:restore have the switch; any other value of the URL is dropped
    if (query.deleted === '1' && canRestore) {
      deleted = true
    } else {
      invalid.push('deleted')
    }
  }
  let sort: CatalogSort | undefined
  let page = 0
  const modes: Record<string, JoinMode> = {}
  const filters: CatalogFilter[] = []
  if (query.filter !== undefined) {
    const entries = Array.isArray(query.filter) ? query.filter : [query.filter]
    for (const entry of entries) {
      // the column check is the server's; an unknown column answers 400
      const filter = typeof entry === 'string' ? parseFilter(entry) : undefined
      if (filter && entries.length <= MAX_FILTERS) {
        filters.push(filter)
      } else {
        invalid.push('filter')
      }
    }
  }
  let filterMode: CatalogFilterMode = 'and'
  if (query.filterMode !== undefined) {
    if (query.filterMode === 'or' || query.filterMode === 'and') {
      filterMode = query.filterMode
    } else {
      invalid.push('filterMode')
    }
  }
  let viewId: string | undefined
  if (query.view !== undefined) {
    if (typeof query.view === 'string' && VIEW_ID.test(query.view)) {
      viewId = query.view
    } else {
      invalid.push('view')
    }
  }
  if (query.mode !== undefined) {
    for (const entry of Array.isArray(query.mode) ? query.mode : [query.mode]) {
      const match = typeof entry === 'string' ? MODE.exec(entry) : null
      if (match) {
        modes[match[1]!] = match[2] as JoinMode
      } else {
        invalid.push('mode')
      }
    }
  }
  if (query.sort !== undefined) {
    const match = typeof query.sort === 'string' ? SORT.exec(query.sort) : null
    if (match) {
      sort = { column: match[1]!, direction: match[2] as CatalogSort['direction'] }
    } else {
      invalid.push('sort')
    }
  }
  if (query.page !== undefined) {
    if (typeof query.page === 'string' && PAGE.test(query.page) && Number.isSafeInteger(Number(query.page))) {
      page = Number(query.page)
    } else {
      invalid.push('page')
    }
  }
  return { deleted, sort, page, modes, filters, filterMode, viewId, invalid }
}

export interface CatalogQueryOptions {
  catalogId: () => string
  /** The catalog, for the default join modes. */
  catalog: Ref<Catalog | undefined>
  /** Whether the reader may use `deleted=1` (entity:restore). */
  canRestore: Ref<boolean>
  /** Whether the route query is followed: the page has loaded the catalog. */
  active: () => boolean
  fetchFn?: typeof fetch
}

/** The view state of the URL of one catalog and the rows of that view. */
export function useCatalogQuery(options: CatalogQueryOptions) {
  const route = useRoute()
  const router = useRouter()
  // the path the page is shown at; query changes while navigating elsewhere are ignored
  const path = route.path
  let latestQuery = 0
  const cursors = new PageCursors()

  const result = ref<CatalogQueryResult>()
  const querying = ref(false)
  // the waiting time of a request above the rate limit (REQ-186), shown instead of the generic failure
  const failure = ref<string>()
  // the request failed (any reason) / the catalog does not exist (404)
  const failed = ref(false)
  const missing = ref(false)

  const view = computed(() => viewOf(route.query, options.canRestore.value))

  /** Writes the view to the URL without a history entry; defaults are omitted (ADR-044). */
  async function showView(
    sort: CatalogSort | undefined,
    page: number,
    modes: Record<string, JoinMode> = view.value.modes,
    filters: CatalogFilter[] = view.value.filters,
    filterMode: CatalogFilterMode = view.value.filterMode,
    // `null` leaves the view; an omitted argument keeps it
    viewId: string | null = view.value.viewId ?? null,
    deleted: boolean = view.value.deleted,
  ) {
    const query: LocationQuery = { ...route.query }
    delete query.deleted
    if (deleted) {
      query.deleted = '1'
    }
    delete query.view
    if (viewId) {
      query.view = viewId
    }
    delete query.sort
    delete query.page
    delete query.mode
    delete query.filter
    delete query.filterMode
    if (filters.length > 0) {
      query.filter = filters.map(filterText)
      if (filterMode === 'or') {
        query.filterMode = 'or'
      }
    }
    if (sort) {
      query.sort = `${sort.column}:${sort.direction}`
    }
    if (page > 0) {
      query.page = String(page)
    }
    const entries = Object.entries(modes).map(([joinId, mode]) => `${joinId}:${mode}`)
    if (entries.length > 0) {
      query.mode = entries
    }
    await router.replace({ query })
  }

  /** The stored mode of a join: its default, else the catalog's. */
  function defaultMode(joinId: string): JoinMode {
    const catalog = options.catalog.value
    const join = catalog?.joinDefinitions.find((candidate) => candidate.id === joinId)
    return join?.defaultJoinMode ?? catalog?.defaultJoinMode ?? 'aggregate'
  }

  /** Switches a join; a sort by one of its columns ends when it becomes compact (US-050). */
  async function switchMode(joinId: string, mode: JoinMode) {
    const modes = { ...view.value.modes }
    if (mode === defaultMode(joinId)) {
      delete modes[joinId]
    } else {
      modes[joinId] = mode
    }
    const sort = view.value.sort
    const keepSort = !(mode === 'aggregate' && sort?.column.startsWith(`${joinId}.`))
    await showView(keepSort ? sort : undefined, view.value.page, modes)
  }

  /** New filters show the first page; the sort stays (design D5 of us-051-catalog-filters). */
  async function changeFilters(filters: CatalogFilter[], filterMode: CatalogFilterMode) {
    await showView(view.value.sort, 0, view.value.modes, filters, filters.length > 1 ? filterMode : 'and')
  }

  /** The switch "Show deleted": the first page of the other mode, without a cursor. */
  async function switchDeleted(on: boolean) {
    await showView(view.value.sort, 0, view.value.modes, view.value.filters, view.value.filterMode, view.value.viewId ?? null, on)
  }

  /** A view replaces columns, filters, join modes and sort; overrides equal to the default are left out. */
  async function applyView(
    sort: CatalogSort | undefined,
    modes: Record<string, JoinMode>,
    filters: CatalogFilter[],
    // a saved view without a combination keeps the current one
    filterMode: CatalogFilterMode | undefined,
    viewId: string,
  ) {
    // a view does not keep "Show deleted": opening one shows only active rows
    await showView(sort, 0, modes, filters, filters.length > 1 ? filterMode : 'and', viewId, false)
  }

  /** "All columns" leaves the view and keeps filters, join modes and sort. */
  async function leaveView() {
    await showView(view.value.sort, 0, view.value.modes, view.value.filters, view.value.filterMode, null)
  }

  /** Whether the URL carries any view state; without it the default view applies. */
  function hasViewState(): boolean {
    return VIEW_PARAMETERS.some((name) => route.query[name] !== undefined)
  }

  /** Forgets the cursors and the shown rows, e.g. when the catalog is loaded again. */
  function reset() {
    result.value = undefined
    failure.value = undefined
    failed.value = false
    missing.value = false
    cursors.forget()
  }

  async function loadRows() {
    const { deleted, sort, page, modes, filters, filterMode, viewId, invalid } = view.value
    if (invalid.length > 0) {
      await showView(undefined, 0, {}, [], 'and', null, false)
      return
    }
    const current = ++latestQuery
    querying.value = true
    try {
      const query = { sort, joinModes: modes, filters: filters.map(filterText), filterMode, view: viewId, includeDeleted: deleted || undefined }
      const key = JSON.stringify(query)
      const cursor = cursors.cursorFor(key, page)
      const id = options.catalogId()
      let outcome = await queryCatalog(id, { ...query, page: page > 0 ? page : undefined, cursor }, options.fetchFn)
      if (cursor && !outcome.ok && rejectsCursor(outcome.rejection) && current === latestQuery) {
        // the cursor is no longer valid, e.g. after a restart of the backend: the page number applies
        outcome = await queryCatalog(id, { ...query, page }, options.fetchFn)
      }
      if (current !== latestQuery) {
        return
      }
      if (outcome.ok) {
        cursors.remember(key, outcome.value)
        const pageMeta = outcome.value.page
        if (pageMeta.page > 0 && outcome.value.rows.length === 0 && pageMeta.totalElements > 0) {
          // a page beyond the last one, e.g. from an old link
          await showView(sort, 0)
          return
        }
        result.value = outcome.value
      } else if (outcome.rejection.status === 400 && viewId && outcome.rejection.invalidFields?.includes('view')) {
        // a view that was removed or no longer fits the catalog
        await showView(sort, 0, modes, filters, filterMode, null)
      } else if (outcome.rejection.status === 400 && (sort || page > 0 || Object.keys(modes).length > 0 || filters.length > 0 || viewId)) {
        // e.g. a sort or filter column the catalog no longer returns or a removed join
        await showView(undefined, 0, {}, [], 'and', null, deleted)
      } else if (outcome.rejection.status === 404) {
        missing.value = true
      } else {
        failure.value = rateLimitMessage(outcome.rejection) ?? queryTimeoutMessage(outcome.rejection)
        failed.value = true
      }
    } catch {
      failed.value = true
    } finally {
      if (current === latestQuery) {
        querying.value = false
      }
    }
  }

  /**
   * Reads the current page again without a loading state (design D7 of us-167-live-views): by page number with the
   * same sort, filters and joins, never through `loadCatalog`, so the cursors stay; the shown rows stay when it
   * fails. A catalog that no longer exists is shown as missing. Returns the number of requests it sent.
   */
  async function reloadRows(): Promise<number> {
    const { deleted, sort, page, modes, filters, filterMode, viewId, invalid } = view.value
    if (invalid.length > 0) {
      return 0
    }
    const current = ++latestQuery
    const query = { sort, joinModes: modes, filters: filters.map(filterText), filterMode, view: viewId, includeDeleted: deleted || undefined }
    const outcome = await queryCatalog(options.catalogId(), { ...query, page }, backgroundFetch(options.fetchFn))
    if (current !== latestQuery) {
      return 1
    }
    if (outcome.ok) {
      cursors.remember(JSON.stringify(query), outcome.value)
      result.value = outcome.value
    } else if (outcome.rejection.status === 404) {
      missing.value = true
    } else if (outcome.rejection.status === 429) {
      throw new RetryLater(outcome.rejection.retryAfterSeconds ? outcome.rejection.retryAfterSeconds * 1000 : 30_000)
    } else {
      throw new Error('background read failed')
    }
    return 1
  }

  watch(
    () => [route.query.sort, route.query.page, route.query.mode, route.query.filter, route.query.filterMode, route.query.view, route.query.deleted],
    () => {
      if (options.active() && route.path === path) {
        void loadRows()
      }
    },
  )

  return {
    view,
    result,
    querying,
    failure,
    failed,
    missing,
    showView,
    switchMode,
    changeFilters,
    switchDeleted,
    applyView,
    leaveView,
    hasViewState,
    defaultMode,
    loadRows,
    reloadRows,
    reset,
  }
}
