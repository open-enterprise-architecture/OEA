import { flushPromises, mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import { defineComponent, ref, type Ref } from 'vue'
import type { Router } from 'vue-router'
import { testRouter } from '../../../test/router'
import { MAX_FILTERS, type Catalog } from '../api/catalogs'
import { useCatalogQuery } from './useCatalogQuery'

const JOIN = '5a000000-0000-4000-8000-0000000000aa'
const VIEW = '5a000000-0000-4000-8000-0000000000bb'

interface Sent {
  url: URL
}

type Reply = { status?: number; body?: unknown; headers?: Record<string, string> }
type Responder = (request: Sent) => Reply | Promise<Reply>

function page(number: number, total = 100, rows = 1, nextCursor?: string) {
  return {
    columns: [],
    rows: Array.from({ length: rows }, (_, i) => ({ entityId: i + 1, values: {} })),
    page: { page: number, pageSize: 25, totalElements: total, totalPages: 4 },
    nextCursor: nextCursor ?? null,
  }
}

function problem(status: number, extra: Record<string, unknown> = {}, headers: Record<string, string> = {}): Reply {
  return { status, body: { type: 'about:blank', title: 'x', status, ...extra }, headers: { 'Content-Type': 'application/problem+json', ...headers } }
}

function setup(options: { canRestore?: boolean; respond?: Responder; catalog?: Partial<Catalog> } = {}) {
  const sent: Sent[] = []
  let respond: Responder = options.respond ?? (() => ({ body: page(0) }))
  const fetchFn = (async (input: string) => {
    const request = { url: new URL(String(input), 'http://localhost') }
    sent.push(request)
    const reply = await respond(request)
    const headers = { 'Content-Type': 'application/json', ...reply.headers }
    return new Response(JSON.stringify(reply.body), { status: reply.status ?? 200, headers })
  }) as typeof fetch
  const canRestore = ref(options.canRestore ?? false)
  const catalog = ref({ id: 'c', defaultJoinMode: 'aggregate', joinDefinitions: [{ id: JOIN, defaultJoinMode: 'rows' }], ...options.catalog }) as Ref<Catalog | undefined>
  const active = ref(true)
  let query!: ReturnType<typeof useCatalogQuery>
  const router: Router = testRouter()
  const component = defineComponent({
    setup() {
      query = useCatalogQuery({ catalogId: () => 'c', catalog, canRestore, active: () => active.value, fetchFn })
      return () => null
    },
  })
  return {
    sent,
    active,
    canRestore,
    router,
    setRespond: (next: Responder) => (respond = next),
    query: () => query,
    async mountAt(search: string) {
      await router.push(`/catalogs/c${search}`)
      await router.isReady()
      mount(component, { global: { plugins: [router] } })
      await flushPromises()
    },
    urlQuery: () => router.currentRoute.value.query,
  }
}

describe('view parsing', () => {
  it('parses every parameter of the URL', async () => {
    const t = setup({ canRestore: true })
    await t.mountAt(`?view=${VIEW}&sort=name:desc&page=2&mode=${JOIN}:aggregate&mode=${JOIN.replace('aa', 'ab')}:rows&filter=status:eq:active&filter=name:isNull&filterMode=or&deleted=1`)
    expect(t.query().view.value).toEqual({
      deleted: true,
      sort: { column: 'name', direction: 'desc' },
      page: 2,
      modes: { [JOIN]: 'aggregate', [JOIN.replace('aa', 'ab')]: 'rows' },
      filters: [
        { key: 'status', operator: 'eq', values: ['active'] },
        { key: 'name', operator: 'isNull', values: [] },
      ],
      filterMode: 'or',
      viewId: VIEW,
      invalid: [],
    })
  })

  it('has the default view without parameters', async () => {
    const t = setup()
    await t.mountAt('')
    expect(t.query().view.value).toEqual({ deleted: false, sort: undefined, page: 0, modes: {}, filters: [], filterMode: 'and', viewId: undefined, invalid: [] })
    expect(t.query().hasViewState()).toBe(false)
  })

  it.each([
    ['sort=name', 'sort', true],
    ['sort=name:up', 'sort', true],
    ['sort=name:asc', 'sort', false],
    ['page=-1', 'page', true],
    ['page=x', 'page', true],
    ['page=9007199254740992', 'page', true],
    ['page=9007199254740991', 'page', false],
    ['page=0', 'page', false],
    [`mode=${JOIN}:flat`, 'mode', true],
    ['mode=abc:rows', 'mode', true],
    [`mode=${JOIN}:rows`, 'mode', false],
    ['view=not-a-uuid', 'view', true],
    [`view=${VIEW}`, 'view', false],
    ['filterMode=xor', 'filterMode', true],
    ['filterMode=and', 'filterMode', false],
    ['deleted=1', 'deleted', true],
    ['deleted=true', 'deleted', true],
  ])('%s: invalid parameter %s listed = %s (without canRestore)', async (search, name, invalid) => {
    const t = setup()
    await t.mountAt(`?${search}`)
    expect(t.query().view.value.invalid.includes(name)).toBe(invalid)
  })

  it('accepts deleted=1 with canRestore, but not deleted=true', async () => {
    const t = setup({ canRestore: true })
    await t.mountAt('?deleted=1')
    expect(t.query().view.value.invalid).toEqual([])
    expect(t.query().view.value.deleted).toBe(true)
    await t.router.replace({ query: { deleted: 'true' } })
    expect(t.query().view.value.invalid).toEqual(['deleted'])
  })

  it.each([
    [MAX_FILTERS, MAX_FILTERS, 0],
    [MAX_FILTERS + 1, 0, MAX_FILTERS + 1],
  ])('%i filters: %i accepted, %i invalid', async (count, accepted, invalid) => {
    const t = setup()
    await t.router.push({ path: '/catalogs/c', query: { filter: Array.from({ length: count }, (_, i) => `c${i}:isNull`) } })
    await t.router.isReady()
    mount(
      defineComponent({
        setup() {
          const q = useCatalogQuery({ catalogId: () => 'c', catalog: ref(undefined), canRestore: ref(false), active: () => false })
          expect(q.view.value.filters).toHaveLength(accepted)
          expect(q.view.value.invalid).toHaveLength(invalid)
          return () => null
        },
      }),
      { global: { plugins: [t.router] } },
    )
  })

  it.each(['sort=name', 'sort=name:up', 'page=-1', 'page=x', 'page=9007199254740992', `mode=${JOIN}:flat`, 'mode=abc:rows', 'view=not-a-uuid', 'filterMode=xor', 'deleted=1', 'deleted=true'])(
    'replaces %s by the default view on load, without asking the server for the invalid one',
    async (bad) => {
      const t = setup()
      await t.mountAt(`?${bad}&sort=status:asc`)
      await t.query().loadRows()
      await flushPromises()
      expect(t.urlQuery()).toEqual({})
      // only the default view is requested, once, by the route watcher after the replacement
      expect(t.sent).toHaveLength(1)
      expect([...t.sent[0]!.url.searchParams.keys()]).toEqual([])
    },
  )

  it('accepts page 0 and the largest safe page without invalid parameters', async () => {
    const t = setup()
    await t.mountAt('?page=0')
    expect(t.query().view.value.invalid).toEqual([])
    await t.router.replace({ query: { page: '9007199254740991' } })
    expect(t.query().view.value.page).toBe(Number.MAX_SAFE_INTEGER)
    expect(t.query().view.value.invalid).toEqual([])
  })
})

describe('writing the URL', () => {
  it('writes no parameter for the default view', async () => {
    const t = setup()
    await t.mountAt('?page=3&sort=name:asc')
    await t.query().showView(undefined, 0, {}, [], 'and', null, false)
    expect(t.urlQuery()).toEqual({})
  })

  it('omits page 0 and the "and" mode, keeps one filter', async () => {
    const t = setup()
    await t.mountAt('')
    await t.query().showView(undefined, 0, {}, [{ key: 'status', operator: 'eq', values: ['x'] }], 'and')
    expect(t.urlQuery()).toEqual({ filter: ['status:eq:x'] })
    await t.query().showView(undefined, 2, {}, [{ key: 'status', operator: 'eq', values: ['x'] }], 'or')
    expect(t.urlQuery()).toEqual({ filter: ['status:eq:x'], filterMode: 'or', page: '2' })
  })

  it('writes the sort, the page and the join modes', async () => {
    const t = setup()
    await t.mountAt('')
    await t.query().showView({ column: 'name', direction: 'desc' }, 1, { [JOIN]: 'aggregate' })
    expect(t.urlQuery()).toEqual({ sort: 'name:desc', page: '1', mode: [`${JOIN}:aggregate`] })
  })

  it('switchMode to the default of the join removes its entry; a sort on an aggregated join ends', async () => {
    const t = setup()
    await t.mountAt(`?mode=${JOIN}:aggregate&sort=${JOIN}.name:asc&page=2`)
    await t.query().switchMode(JOIN, 'rows')
    expect(t.urlQuery()).toEqual({ sort: `${JOIN}.name:asc`, page: '2' })
    await t.query().switchMode(JOIN, 'aggregate')
    expect(t.urlQuery()).toEqual({ mode: [`${JOIN}:aggregate`], page: '2' })
  })

  it('leaveView drops only the view', async () => {
    const t = setup()
    await t.mountAt(`?view=${VIEW}&sort=name:asc&filter=a:isNull&page=1`)
    await t.query().leaveView()
    expect(t.urlQuery()).toEqual({ sort: 'name:asc', filter: ['a:isNull'] })
  })

  it('applyView drops deleted and sets the view', async () => {
    const t = setup({ canRestore: true })
    await t.mountAt('?deleted=1&page=3')
    await t.query().applyView({ column: 'name', direction: 'asc' }, {}, [], 'or', VIEW)
    expect(t.urlQuery()).toEqual({ view: VIEW, sort: 'name:asc' })
  })

  it('changeFilters writes "and" (omitted) for one filter even if "or" is passed, "or" for several', async () => {
    const t = setup()
    await t.mountAt('?page=2')
    const one = { key: 'a', operator: 'isNull' as const, values: [] }
    await t.query().changeFilters([one], 'or')
    expect(t.urlQuery()).toEqual({ filter: ['a:isNull'] })
    await t.query().changeFilters([one, { ...one, key: 'b' }], 'or')
    expect(t.urlQuery()).toEqual({ filter: ['a:isNull', 'b:isNull'], filterMode: 'or' })
  })

  it('switchDeleted writes deleted=1 and the first page', async () => {
    const t = setup({ canRestore: true })
    await t.mountAt('?page=2')
    await t.query().switchDeleted(true)
    expect(t.urlQuery()).toEqual({ deleted: '1' })
    await t.query().switchDeleted(false)
    expect(t.urlQuery()).toEqual({})
  })
})

describe('loading the rows', () => {
  it('loads the rows of the URL and follows the query while active', async () => {
    const t = setup()
    await t.mountAt('')
    await t.query().loadRows()
    expect(t.query().result.value?.rows).toHaveLength(1)
    await t.query().showView({ column: 'name', direction: 'asc' }, 0)
    await flushPromises()
    expect(t.sent.at(-1)!.url.searchParams.get('sort')).toBe('name:asc')
    expect(t.query().querying.value).toBe(false)
  })

  it('does not follow the query while inactive or on another path', async () => {
    const t = setup()
    await t.mountAt('')
    t.active.value = false
    await t.query().showView({ column: 'name', direction: 'asc' }, 0)
    await flushPromises()
    expect(t.sent).toHaveLength(0)
    t.active.value = true
    await t.router.push('/catalogs')
    await t.router.push({ path: '/catalogs', query: { page: '1' } })
    await flushPromises()
    expect(t.sent).toHaveLength(0)
  })

  it('requests page 2 with the cursor of page 1', async () => {
    const t = setup({ respond: ({ url }) => ({ body: page(Number(url.searchParams.get('page') ?? 0), 100, 1, 'next-1') }) })
    await t.mountAt('')
    await t.query().loadRows()
    await t.query().showView(undefined, 1)
    await flushPromises()
    expect(t.sent.at(-1)!.url.searchParams.get('cursor')).toBe('next-1')
  })

  it('retries a rejected cursor once with the page number', async () => {
    let calls = 0
    const t = setup({
      respond: ({ url }) => {
        calls++
        if (url.searchParams.get('cursor')) {
          return problem(400, { invalidFields: ['cursor'] })
        }
        return { body: page(Number(url.searchParams.get('page') ?? 0), 100, 1, 'n') }
      },
    })
    await t.mountAt('')
    await t.query().loadRows()
    await t.query().showView(undefined, 1)
    await flushPromises()
    expect(calls).toBe(3)
    const last = t.sent.at(-1)!.url.searchParams
    expect(last.get('cursor')).toBeNull()
    expect(last.get('page')).toBe('1')
    expect(t.query().result.value?.page.page).toBe(1)
    expect(t.query().failed.value).toBe(false)
  })

  it('shows page 0 when the page is beyond the last one', async () => {
    const t = setup({
      respond: ({ url }) => (url.searchParams.get('page') === '9' ? { body: page(9, 3, 0) } : { body: page(0, 3, 3) }),
    })
    await t.mountAt('?page=9')
    await t.query().loadRows()
    await flushPromises()
    expect(t.urlQuery()).toEqual({})
    expect(t.query().result.value?.page.page).toBe(0)
  })

  it('keeps the page for an empty result without rows in total', async () => {
    const t = setup({ respond: () => ({ body: page(2, 0, 0) }) })
    await t.mountAt('?page=2')
    await t.query().loadRows()
    expect(t.urlQuery()).toEqual({ page: '2' })
    expect(t.query().result.value?.rows).toHaveLength(0)
  })

  it('leaves a view the server rejects and keeps sort and filters', async () => {
    const t = setup({
      respond: ({ url }) => (url.searchParams.get('view') ? problem(400, { invalidFields: ['view'] }) : { body: page(0) }),
    })
    await t.mountAt(`?view=${VIEW}&sort=name:asc&filter=a:isNull`)
    await t.query().loadRows()
    await flushPromises()
    expect(t.urlQuery()).toEqual({ sort: 'name:asc', filter: ['a:isNull'] })
    expect(t.query().result.value).toBeDefined()
  })

  it('falls back to the default view on another 400 with view state, fails without', async () => {
    const t = setup({ respond: ({ url }) => (url.searchParams.get('sort') ? problem(400) : { body: page(0) }) })
    await t.mountAt('?sort=gone:asc')
    await t.query().loadRows()
    await flushPromises()
    expect(t.urlQuery()).toEqual({})
    const plain = setup({ respond: () => problem(400) })
    await plain.mountAt('')
    await plain.query().loadRows()
    expect(plain.query().failed.value).toBe(true)
  })

  it('sets missing on 404', async () => {
    const t = setup({ respond: () => problem(404) })
    await t.mountAt('')
    await t.query().loadRows()
    expect(t.query().missing.value).toBe(true)
    expect(t.query().failed.value).toBe(false)
  })

  it('sets failure on 429 with the waiting time', async () => {
    const t = setup({ respond: () => problem(429, {}, { 'Retry-After': '17' }) })
    await t.mountAt('')
    await t.query().loadRows()
    expect(t.query().failed.value).toBe(true)
    expect(t.query().failure.value).toContain('17')
  })

  it('ignores an older answer arriving after a newer request', async () => {
    const releases: ((reply: Reply) => void)[] = []
    const t = setup({ respond: () => new Promise<Reply>((resolve) => releases.push(resolve)) })
    await t.mountAt('')
    const first = t.query().loadRows()
    const second = t.query().loadRows()
    await flushPromises()
    releases[1]!({ body: page(0, 1, 2) })
    await second
    releases[0]!({ body: page(0, 1, 5) })
    await first
    expect(t.query().result.value?.rows).toHaveLength(2)
    expect(t.query().querying.value).toBe(false)
  })

  it('reset forgets rows, failure and cursors', async () => {
    const t = setup({ respond: () => problem(429) })
    await t.mountAt('')
    await t.query().loadRows()
    expect(t.query().failed.value).toBe(true)
    t.query().reset()
    expect(t.query().failed.value).toBe(false)
    expect(t.query().failure.value).toBeUndefined()
    expect(t.query().result.value).toBeUndefined()
  })
})
