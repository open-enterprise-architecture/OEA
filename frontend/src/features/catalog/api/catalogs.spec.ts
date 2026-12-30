import { describe, expect, it } from 'vitest'
import { routedFetch, type RecordedRequest } from '../../../test/fetch'
import {
  createCatalog,
  exportCatalog,
  expressionOf,
  fetchCatalog,
  filterOf,
  filterText,
  parseFilter,
  queryCatalog,
  type Catalog,
  type CatalogQueryResult,
} from './catalogs'

const CATALOG: Catalog = {
  id: '6f1c2d3e-0000-4000-8000-000000000001',
  name: 'Application Inventory',
  primaryMetatypeId: '6f1c2d3e-0000-4000-8000-0000000000aa',
  primaryMetatypeName: 'Application Component',
  version: 3,
  scope: 'instance',
  createdBy: { principalType: 'person', id: 7, displayName: 'Kurt' },
  createdAt: '2026-10-19T10:00:00Z',
  description: '',
  defaultJoinMode: 'aggregate',
  lastModifiedAt: '2026-10-19T10:00:00Z',
  columns: [],
  joinDefinitions: [],
  savedFilters: [],
  savedViews: [],
}

const REQUEST = {
  name: 'Application Inventory',
  primaryMetatypeId: CATALOG.primaryMetatypeId,
  scope: 'instance' as const,
  defaultJoinMode: 'aggregate' as const,
}

function problem(type: string, invalidFields: string[]) {
  return {
    status: 422,
    contentType: 'application/problem+json',
    body: { type: `urn:oea:problem:${type}`, title: 'Rejected', status: 422, invalidFields },
  }
}

describe('catalogs API', () => {
  it('returns the created catalog on 201 and sends the request as JSON', async () => {
    const recorded: RecordedRequest[] = []
    const outcome = await createCatalog(
      REQUEST,
      routedFetch({ '/api/v1/catalogs': { status: 201, body: CATALOG } }, recorded),
    )
    expect(outcome).toEqual({ ok: true, value: CATALOG })
    expect(recorded[0]?.init?.method).toBe('POST')
    expect(JSON.parse(String(recorded[0]?.init?.body))).toEqual(REQUEST)
  })

  it('reports a taken name as catalog-name-taken at the name field', async () => {
    const outcome = await createCatalog(
      REQUEST,
      routedFetch({ '/api/v1/catalogs': problem('catalog-name-taken', ['name']) }),
    )
    expect(outcome).toMatchObject({
      ok: false,
      rejection: { status: 422, problemType: 'catalog-name-taken', invalidFields: ['name'] },
    })
  })

  it('reports other invalid input as validation-failed with the fields', async () => {
    const outcome = await createCatalog(
      REQUEST,
      routedFetch({ '/api/v1/catalogs': problem('validation-failed', ['primaryMetatypeId']) }),
    )
    expect(outcome).toMatchObject({
      ok: false,
      rejection: { status: 422, problemType: 'validation-failed', invalidFields: ['primaryMetatypeId'] },
    })
  })

  it('reads a catalog and answers undefined for 404', async () => {
    const fetchFn = routedFetch({
      [`/api/v1/catalogs/${CATALOG.id}`]: { body: CATALOG },
      '/api/v1/catalogs/unknown': { status: 404, body: { type: 'urn:oea:problem:not-found', title: 'Not found', status: 404 } },
    })
    expect(await fetchCatalog(CATALOG.id, fetchFn)).toEqual(CATALOG)
    expect(await fetchCatalog('unknown', fetchFn)).toBeUndefined()
  })

  describe('queryCatalog', () => {
    const RESULT: CatalogQueryResult = {
      columns: [{ key: 'name', label: 'Name', customLabel: false, sortable: true, readable: true, filterType: 'text' }],
      rows: [{ entityId: 1, openIssues: false, prohibitedProductInUse: false, trmDeviation: false, values: { name: 'CRM System' } }],
      page: { page: 0, pageSize: 50, totalElements: 1, totalPages: 1 },
      sort: null,
    }
    const PATH = `/api/v1/catalogs/${CATALOG.id}/query`

    it('sends no parameters for the default view', async () => {
      const recorded: RecordedRequest[] = []
      const outcome = await queryCatalog(CATALOG.id, {}, routedFetch({ [PATH]: { body: RESULT } }, recorded))
      expect(outcome).toEqual({ ok: true, value: RESULT })
      expect(recorded[0]?.path).toBe(PATH)
    })

    it('sends page, page size and sort as query string', async () => {
      const recorded: RecordedRequest[] = []
      const path = `${PATH}?page=2&pageSize=20&sort=name%3Adesc`
      await queryCatalog(
        CATALOG.id,
        { page: 2, pageSize: 20, sort: { column: 'name', direction: 'desc' } },
        routedFetch({ [path]: { body: RESULT } }, recorded),
      )
      expect(recorded[0]?.path).toBe(path)
    })

    it('repeats the filter parameter and sends only the OR mode', async () => {
      const recorded: RecordedRequest[] = []
      const path = `${PATH}?filter=status%3Aeq%3Aactive&filter=vendor%3Ain%3ASAP%2COracle&filterMode=or`
      await queryCatalog(
        CATALOG.id,
        { filters: ['status:eq:active', 'vendor:in:SAP,Oracle'], filterMode: 'or' },
        routedFetch({ [path]: { body: RESULT } }, recorded),
      )
      expect(recorded[0]?.path).toBe(path)
      const andPath = `${PATH}?filter=name%3AisNotNull`
      await queryCatalog(CATALOG.id, { filters: ['name:isNotNull'], filterMode: 'and' }, routedFetch({ [andPath]: { body: RESULT } }, recorded))
      expect(recorded[1]?.path).toBe(andPath)
    })

    it('reports 404 for a catalog that is not visible', async () => {
      const outcome = await queryCatalog(
        'foreign',
        {},
        routedFetch({
          '/api/v1/catalogs/foreign/query': {
            status: 404,
            contentType: 'application/problem+json',
            body: { type: 'urn:oea:problem:not-found', title: 'Not found', status: 404 },
          },
        }),
      )
      expect(outcome).toMatchObject({ ok: false, rejection: { status: 404, problemType: 'not-found' } })
    })

    it('reports an invalid sort with the rejected parameter', async () => {
      const path = `${PATH}?sort=owner%3Aasc`
      const outcome = await queryCatalog(
        CATALOG.id,
        { sort: { column: 'owner', direction: 'asc' } },
        routedFetch({
          [path]: {
            status: 400,
            contentType: 'application/problem+json',
            body: { type: 'urn:oea:problem:validation-failed', title: 'Invalid query', status: 400, invalidFields: ['sort'] },
          },
        }),
      )
      expect(outcome).toMatchObject({ ok: false, rejection: { status: 400, invalidFields: ['sort'] } })
    })
  })

  describe('filters', () => {
    it('parses and writes the parameter form', () => {
      expect(parseFilter('status:eq:active')).toEqual({ key: 'status', operator: 'eq', values: ['active'] })
      expect(parseFilter('vendor:in:SAP, Oracle')).toEqual({ key: 'vendor', operator: 'in', values: ['SAP', 'Oracle'] })
      expect(parseFilter('name:contains:a:b')).toEqual({ key: 'name', operator: 'contains', values: ['a:b'] })
      expect(parseFilter('name:isNull')).toEqual({ key: 'name', operator: 'isNull', values: [] })
      expect(parseFilter('name:isNull:x')).toBeUndefined()
      expect(parseFilter('name:eq')).toBeUndefined()
      expect(parseFilter('name:like:x')).toBeUndefined()
      expect(filterText({ key: 'vendor', operator: 'notIn', values: ['SAP', 'Oracle'] })).toBe('vendor:notIn:SAP,Oracle')
      expect(filterText({ key: 'name', operator: 'isNotNull', values: [] })).toBe('name:isNotNull')
    })

    it('converts between filters and saved expressions', () => {
      expect(expressionOf({ key: 'vendor', operator: 'in', values: ['SAP'] })).toEqual({ attributePath: 'vendor', operator: 'in', value: ['SAP'] })
      expect(expressionOf({ key: 'name', operator: 'isNull', values: [] })).toEqual({ attributePath: 'name', operator: 'isNull' })
      expect(filterOf({ attributePath: 'status', operator: 'eq', value: 'active' })).toEqual({ key: 'status', operator: 'eq', values: ['active'] })
    })
  })
})

describe('exportCatalog', () => {
  const PATH = `/api/v1/catalogs/${CATALOG.id}/export`

  function csv(status = 200, headers: Record<string, string> = {}, recorded: string[] = []): typeof fetch {
    return async (input) => {
      recorded.push(typeof input === 'string' ? input : input instanceof URL ? input.pathname + input.search : input.url)
      return new Response(status === 200 ? 'a,b\r\n' : JSON.stringify({ type: 'urn:oea:problem:query-timeout', status }), {
        status,
        headers: { 'Content-Type': status === 200 ? 'text/csv' : 'application/problem+json', ...headers },
      })
    }
  }

  it('sends the full state of the view and the language, without paging', async () => {
    const recorded: string[] = []
    const outcome = await exportCatalog(
      CATALOG.id,
      {
        sort: { column: 'name', direction: 'desc' },
        joinModes: { 'j-1': 'rows' },
        filters: ['status:eq:active', 'name:isNotNull'],
        filterMode: 'or',
        view: 'v-1',
        includeDeleted: true,
        locale: 'de',
      },
      csv(200, {}, recorded),
    )
    expect(outcome.ok).toBe(true)
    const url = new URL(recorded[0]!, 'http://oea.test')
    expect(url.pathname).toBe(PATH)
    expect(url.searchParams.get('sort')).toBe('name:desc')
    expect(url.searchParams.get('joinMode[j-1]')).toBe('rows')
    expect(url.searchParams.getAll('filter')).toEqual(['status:eq:active', 'name:isNotNull'])
    expect(url.searchParams.get('filterMode')).toBe('or')
    expect(url.searchParams.get('view')).toBe('v-1')
    expect(url.searchParams.get('includeDeleted')).toBe('true')
    expect(url.searchParams.get('locale')).toBe('de')
    expect(url.searchParams.has('page')).toBe(false)
  })

  it('sends only the language for the default view', async () => {
    const recorded: string[] = []
    await exportCatalog(CATALOG.id, { locale: 'en' }, csv(200, {}, recorded))
    expect(recorded[0]).toBe(`${PATH}?locale=en`)
  })

  it('reads the file name and the cut from the headers', async () => {
    const cut = await exportCatalog(CATALOG.id, { locale: 'en' }, csv(200, { 'Content-Disposition': 'attachment; filename="apps-2026-12-30.csv"', 'X-OEA-Truncated': 'true' }))
    expect(cut.ok && cut.value.filename).toBe('apps-2026-12-30.csv')
    expect(cut.ok && cut.value.truncated).toBe(true)
    const whole = await exportCatalog(CATALOG.id, { locale: 'en' }, csv())
    expect(whole.ok && whole.value).toMatchObject({ filename: 'catalog.csv', truncated: false })
  })

  it('reports a rejection with its status and Retry-After', async () => {
    const outcome = await exportCatalog(CATALOG.id, { locale: 'en' }, csv(503))
    expect(outcome).toMatchObject({ ok: false, rejection: { status: 503, problemType: 'query-timeout' } })
    const throttled = await exportCatalog(CATALOG.id, { locale: 'en' }, csv(429, { 'Retry-After': '5' }))
    expect(throttled).toMatchObject({ ok: false, rejection: { status: 429, retryAfterSeconds: 5 } })
  })
})
