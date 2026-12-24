import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, enableAutoUnmount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { setPendingDeletions } from '../../../shared/state/pendingDeletion'
import { CANVAS_LIMITS, type DiagramEntity } from '../api/diagramView'
import StencilPopup from './StencilPopup.vue'

// spec diagram/stencil-list "Pop-up for the name", "Existing entities in the pop-up", "Create a new entity in the pop-up", "Entity already on the
// diagram" and "Pop-up without connection" (US-171, design D4, D5, D7 and D8 of us-171-stencil-list)
enableAutoUnmount(afterEach)

const TYPE = { id: 'c1000000-0000-4000-8000-000000000001', name: 'Application' }
const entity = (id: number, name: string, typeId = TYPE.id): DiagramEntity =>
  ({ id, name, metatype: { id: typeId, name: 'Application', abbreviation: 'AP' }, childCount: 0, parentEntityId: null }) as unknown as DiagramEntity

interface Call {
  q: string | null
  match: string | null
  metatypeId: string | null
  pageSize: string | null
}

/** A fake of the entity search: `answer` decides per call, the calls are recorded. */
function searchApi(answer: (call: Call) => Response | Promise<Response> | 'fail') {
  const calls: Call[] = []
  const fetchFn = (async (input: RequestInfo | URL) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    const call = { q: url.searchParams.get('q'), match: url.searchParams.get('match'), metatypeId: url.searchParams.get('metatypeId'), pageSize: url.searchParams.get('pageSize') }
    calls.push(call)
    const result = answer(call)
    if (result === 'fail') throw new TypeError('network')
    return result
  }) as unknown as typeof fetch
  return { fetchFn, calls }
}

const page = (items: DiagramEntity[], total = items.length) =>
  new Response(JSON.stringify({ items, page: { page: 0, pageSize: 8, totalElements: total, totalPages: Math.ceil(total / 8) } }), { status: 200, headers: { 'Content-Type': 'application/json' } })
const problem = (status: number, extra: Record<string, string> = {}) =>
  new Response(JSON.stringify({ type: 'urn:oea:problem:x', title: 'x', status }), { status, headers: { 'Content-Type': 'application/problem+json', ...extra } })

interface Setup {
  fetchFn: typeof fetch
  known?: DiagramEntity[]
  onDiagram?: Record<number, string[]>
  unconfirmed?: { shapeId: string; name: string; metatypeId: string }[]
  disabled?: boolean
}
function mountPopup(setup: Setup) {
  return mount(StencilPopup, {
    props: {
      diagramId: 'd1',
      fetchFn: setup.fetchFn,
      type: TYPE,
      anchor: { x: 20, y: 30 },
      bounds: { width: 800, height: 600 },
      disabled: setup.disabled,
      known: setup.known ?? [],
      shapesOf: (id: number) => setup.onDiagram?.[id] ?? [],
      unconfirmed: setup.unconfirmed ?? [],
    },
    global: { plugins: [ui] },
    attachTo: document.body,
  })
}
const input = (wrapper: VueWrapper) => wrapper.get('[data-testid="stencil-popup-name"]')
async function type(wrapper: VueWrapper, text: string) {
  await input(wrapper).setValue(text)
}
const enter = async (wrapper: VueWrapper) => {
  await input(wrapper).trigger('keydown', { key: 'Enter' })
  await flushPromises()
}
const matchNames = (wrapper: VueWrapper) => wrapper.findAll('[data-testid^="stencil-popup-match-"]').map((entry) => entry.find('span').text())

beforeEach(() => {
  vi.useFakeTimers()
  setPendingDeletions([])
})
afterEach(() => {
  vi.useRealTimers()
  setPendingDeletions([])
})

describe('the field of the pop-up', () => {
  it('has the cursor in the name field, the type as heading and a combobox', async () => {
    const wrapper = mountPopup(searchApi(() => page([])))
    await flushPromises()
    expect(wrapper.get('h2').text()).toBe('New Application')
    expect(document.activeElement).toBe(input(wrapper).element)
    expect(input(wrapper).attributes('role')).toBe('combobox')
    expect(input(wrapper).attributes('aria-expanded')).toBe('false')
    expect(wrapper.get('[data-testid="stencil-popup"]').attributes('role')).toBe('dialog')
    expect(wrapper.get('[data-testid="stencil-popup"]').attributes('aria-modal')).toBe('false')
  })

  it.each([
    ['', 0],
    ['   ', 0],
    ['a', 1],
    ['a'.repeat(255), 255],
  ])('allows "Create" for the name %j only when it is not blank', async (text, length) => {
    const wrapper = mountPopup(searchApi(() => page([])))
    await type(wrapper, text)
    expect(wrapper.get('[data-testid="stencil-popup-create"]').attributes('disabled') !== undefined).toBe(length === 0)
  })

  it('takes at most 255 characters in the field', () => {
    const wrapper = mountPopup(searchApi(() => page([])))
    expect(input(wrapper).attributes('maxlength')).toBe(String(CANVAS_LIMITS.entityName))
  })

  it('creates a name of 255 characters and the shortest one, trimmed', async () => {
    const wrapper = mountPopup(searchApi(() => page([])))
    await type(wrapper, `  ${'a'.repeat(255)}  `)
    await enter(wrapper)
    expect(wrapper.emitted('create')).toEqual([['a'.repeat(255)]])
    await type(wrapper, ' b ')
    await enter(wrapper)
    expect(wrapper.emitted('create')![1]).toEqual(['b'])
  })

  it('stays within the surface: moved so far that it lies completely in it', async () => {
    const wrapper = mountPopup(searchApi(() => page([])))
    await wrapper.setProps({ anchor: { x: 780, y: 590 } })
    const style = (wrapper.get('[data-testid="stencil-popup"]').element as HTMLElement).style
    // jsdom has no layout: a width of 320 px and no height are assumed
    expect(parseInt(style.left)).toBeLessThanOrEqual(800 - 8)
    expect(parseInt(style.top)).toBeLessThanOrEqual(600 - 8)
    await wrapper.setProps({ anchor: { x: -50, y: -20 } })
    expect(style.left).toBe('8px')
    expect(style.top).toBe('8px')
  })

  it('is no wider than the surface less 16 px, also beside a canvas of 280 px', () => {
    const wrapper = mountPopup(searchApi(() => page([])))
    expect(wrapper.get('[data-testid="stencil-popup"]').classes()).toContain('max-w-[calc(100%-1rem)]')
  })
})

describe('the search while typing', () => {
  it.each([
    [199, 0],
    [200, 1],
  ])('searches after %i ms without a key: %i request', async (wait, requests) => {
    const api = searchApi(() => page([]))
    const wrapper = mountPopup(api)
    await type(wrapper, 'sap')
    await vi.advanceTimersByTimeAsync(wait)
    expect(api.calls).toHaveLength(requests)
  })

  it('asks for the trimmed text, the type and a page of 8, and starts over on the next key', async () => {
    const api = searchApi(() => page([]))
    const wrapper = mountPopup(api)
    await type(wrapper, ' sa ')
    await vi.advanceTimersByTimeAsync(150)
    await type(wrapper, ' sap ')
    await vi.advanceTimersByTimeAsync(199)
    expect(api.calls).toHaveLength(0)
    await vi.advanceTimersByTimeAsync(1)
    expect(api.calls).toEqual([{ q: 'sap', match: null, metatypeId: TYPE.id, pageSize: '8' }])
  })

  it('searches nothing for an empty or blank field', async () => {
    const api = searchApi(() => page([]))
    const wrapper = mountPopup(api)
    await type(wrapper, '   ')
    await vi.advanceTimersByTimeAsync(500)
    expect(api.calls).toHaveLength(0)
    expect(wrapper.find('[data-testid="stencil-popup-matches"]').isVisible()).toBe(false)
  })

  it.each([
    [8, 0],
    [9, 1],
  ])('lists %i matches with %i more', async (total, more) => {
    const items = Array.from({ length: Math.min(8, total) }, (_, index) => entity(100 + index, `SAP ${index}`))
    const wrapper = mountPopup(searchApi(() => page(items, total)))
    await type(wrapper, 'sap')
    await vi.advanceTimersByTimeAsync(200)
    expect(wrapper.findAll('[role="option"]')).toHaveLength(Math.min(8, total))
    expect(wrapper.find('[data-testid="stencil-popup-more"]').exists()).toBe(more > 0)
    if (more > 0) expect(wrapper.get('[data-testid="stencil-popup-more"]').text()).toBe('1 more – type more of the name')
    expect(wrapper.get('[data-testid="stencil-popup-count"]').text()).toBe(`${total} existing entities match.`)
    expect(wrapper.findAll('[role="option"]')[0]!.text()).toContain('existing')
  })

  it('announces that no entity matches', async () => {
    const wrapper = mountPopup(searchApi(() => page([])))
    await type(wrapper, 'zzz')
    await vi.advanceTimersByTimeAsync(200)
    expect(wrapper.get('[data-testid="stencil-popup-count"]').text()).toBe('No existing entity matches.')
  })

  it('ignores an answer that is no longer the latest', async () => {
    let release: ((response: Response) => void) | undefined
    const api = searchApi((call) => (call.q === 'sa' ? new Promise<Response>((resolve) => (release = resolve)) : page([entity(2, 'SAP ERP')])))
    const wrapper = mountPopup(api)
    await type(wrapper, 'sa')
    await vi.advanceTimersByTimeAsync(200)
    await type(wrapper, 'sap')
    await vi.advanceTimersByTimeAsync(200)
    expect(matchNames(wrapper)).toEqual(['SAP ERP'])
    release!(page([entity(1, 'Stale')]))
    await flushPromises()
    expect(matchNames(wrapper)).toEqual(['SAP ERP'])
  })

  it('shows the message of a refused search and offers no match', async () => {
    const wrapper = mountPopup(searchApi(() => problem(429, { 'Retry-After': '7' })))
    await type(wrapper, 'sap')
    await vi.advanceTimersByTimeAsync(200)
    expect(wrapper.get('[data-testid="stencil-popup-failure"]').text()).toContain('Too many requests')
    expect(wrapper.find('[data-testid="stencil-popup-offline"]').exists()).toBe(false)
    expect(wrapper.findAll('[role="option"]')).toHaveLength(0)
  })
})

describe('choosing an entity', () => {
  const found = () => searchApi(() => page([entity(1, 'SAP BW'), entity(2, 'SAP ERP')]))

  it('chooses with the arrow keys and takes the chosen one with Enter, without creating', async () => {
    const wrapper = mountPopup(found())
    await type(wrapper, 'sap')
    await vi.advanceTimersByTimeAsync(200)
    await input(wrapper).trigger('keydown', { key: 'ArrowDown' })
    await input(wrapper).trigger('keydown', { key: 'ArrowDown' })
    expect(input(wrapper).attributes('aria-activedescendant')).toMatch(/-1$/)
    expect(wrapper.findAll('[role="option"]')[1]!.attributes('aria-selected')).toBe('true')
    await enter(wrapper)
    expect(wrapper.emitted('existing')).toEqual([[entity(2, 'SAP ERP')]])
    expect(wrapper.emitted('create')).toBeUndefined()
  })

  it('preselects nothing: Enter without a chosen entity creates a new one', async () => {
    const api = searchApi((call) => (call.match === 'exact' ? page([]) : page([entity(1, 'SAP BW')])))
    const wrapper = mountPopup(api)
    await type(wrapper, 'sap')
    await vi.advanceTimersByTimeAsync(200)
    expect(wrapper.findAll('[role="option"]').every((option) => option.attributes('aria-selected') === 'false')).toBe(true)
    await enter(wrapper)
    expect(wrapper.emitted('existing')).toBeUndefined()
    expect(wrapper.emitted('create')).toEqual([['sap']])
  })

  it('wraps around with the arrow keys and takes an entity by click', async () => {
    const wrapper = mountPopup(found())
    await type(wrapper, 'sap')
    await vi.advanceTimersByTimeAsync(200)
    await input(wrapper).trigger('keydown', { key: 'ArrowUp' })
    expect(wrapper.findAll('[role="option"]')[1]!.attributes('aria-selected')).toBe('true')
    await input(wrapper).trigger('keydown', { key: 'ArrowDown' })
    expect(wrapper.findAll('[role="option"]')[0]!.attributes('aria-selected')).toBe('true')
    await wrapper.get('[data-testid="stencil-popup-match-1"]').trigger('click')
    expect(wrapper.emitted('existing')![0]![0]).toMatchObject({ id: 1 })
  })

  it('lists an entity with a pending deletion greyed out and cannot choose it', async () => {
    setPendingDeletions([1])
    const wrapper = mountPopup(found())
    await type(wrapper, 'sap')
    await vi.advanceTimersByTimeAsync(200)
    expect(wrapper.get('[data-testid="stencil-popup-match-1"]').attributes('aria-disabled')).toBe('true')
    expect(wrapper.get('[data-testid="stencil-popup-pending-1"]').text()).toBe('Deletion pending')
    await wrapper.get('[data-testid="stencil-popup-match-1"]').trigger('click')
    expect(wrapper.emitted('existing')).toBeUndefined()
    // the arrow keys skip it
    await input(wrapper).trigger('keydown', { key: 'ArrowDown' })
    expect(wrapper.findAll('[role="option"]')[1]!.attributes('aria-selected')).toBe('true')
  })
})

describe('the same name', () => {
  it('asks with the whole name of the type and names the entity before creating', async () => {
    const api = searchApi((call) => (call.match === 'exact' ? page([entity(2, 'SAP ERP')]) : page([])))
    const wrapper = mountPopup(api)
    await type(wrapper, ' sap erp ')
    await enter(wrapper)
    expect(api.calls.at(-1)).toEqual({ q: 'sap erp', match: 'exact', metatypeId: TYPE.id, pageSize: '8' })
    expect(wrapper.emitted('create')).toBeUndefined()
    expect(wrapper.get('[data-testid="stencil-popup-same"]').text()).toContain('“sap erp” exists already.')
    expect(wrapper.get('[data-testid="stencil-popup-same"]').text()).toContain('SAP ERP')
    // "Use existing" has the focus
    expect(document.activeElement).toBe(wrapper.get('[data-testid="stencil-popup-use-2"]').element)
  })

  it('checks although the search did not answer yet: Enter right after typing', async () => {
    const api = searchApi((call) => (call.match === 'exact' ? page([entity(2, 'SAP ERP')]) : page([])))
    const wrapper = mountPopup(api)
    await type(wrapper, 'SAP ERP')
    await enter(wrapper)
    expect(api.calls.filter((call) => call.match === null)).toHaveLength(0)
    expect(wrapper.find('[data-testid="stencil-popup-same"]').exists()).toBe(true)
  })

  it('uses the existing entity', async () => {
    const wrapper = mountPopup(searchApi(() => page([entity(2, 'SAP ERP')])))
    await type(wrapper, 'sap erp')
    await enter(wrapper)
    await wrapper.get('[data-testid="stencil-popup-use-2"]').trigger('click')
    expect(wrapper.emitted('existing')).toEqual([[entity(2, 'SAP ERP')]])
    expect(wrapper.emitted('create')).toBeUndefined()
  })

  it('creates anyway the typed name', async () => {
    const wrapper = mountPopup(searchApi(() => page([entity(2, 'SAP ERP')])))
    await type(wrapper, ' sap erp ')
    await enter(wrapper)
    await wrapper.get('[data-testid="stencil-popup-create-anyway"]').trigger('click')
    expect(wrapper.emitted('create')).toEqual([['sap erp']])
  })

  it('lists the first 8 of several and starts over when the name changes', async () => {
    const many = Array.from({ length: 8 }, (_, index) => entity(10 + index, 'SAP'))
    const api = searchApi((call) => (call.match === 'exact' ? page(many, 12) : page([])))
    const wrapper = mountPopup(api)
    await type(wrapper, 'sap')
    await enter(wrapper)
    expect(wrapper.get('[data-testid="stencil-popup-same"]').text()).toContain('8 entities are named “sap”.')
    expect(wrapper.findAll('[data-testid^="stencil-popup-use-"]')).toHaveLength(8)
    await type(wrapper, 'sap 2')
    expect(wrapper.find('[data-testid="stencil-popup-same"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="stencil-popup-create"]').exists()).toBe(true)
  })

  it('offers only "Create anyway" for an entity of the name whose deletion is pending', async () => {
    setPendingDeletions([2])
    const wrapper = mountPopup(searchApi(() => page([entity(2, 'SAP ERP')])))
    await type(wrapper, 'sap erp')
    await enter(wrapper)
    expect(wrapper.find('[data-testid="stencil-popup-use-2"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="stencil-popup-pending-2"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="stencil-popup-create-anyway"]').exists()).toBe(true)
  })

  it('names a new shape of the canvas that is not confirmed yet and shows that shape', async () => {
    const wrapper = mountPopup({ ...searchApi(() => page([])), unconfirmed: [{ shapeId: 's1', name: 'crm cloud', metatypeId: TYPE.id }, { shapeId: 's2', name: 'CRM Cloud', metatypeId: 'other' }] })
    await type(wrapper, 'CRM Cloud')
    await enter(wrapper)
    expect(wrapper.findAll('[data-testid^="stencil-popup-show-"]')).toHaveLength(1)
    expect(document.activeElement).toBe(wrapper.get('[data-testid="stencil-popup-show-s1"]').element)
    await wrapper.get('[data-testid="stencil-popup-show-s1"]').trigger('click')
    expect(wrapper.emitted('show')).toEqual([[{ shapeId: 's1' }]])
    expect(wrapper.emitted('create')).toBeUndefined()
  })

  it.each([[429], [500], [503], [403]])('says that the name could not be checked when the answer is %i', async (status) => {
    const wrapper = mountPopup(searchApi((call) => (call.match === 'exact' ? problem(status) : page([]))))
    await type(wrapper, 'CRM Cloud')
    await enter(wrapper)
    expect(wrapper.emitted('create')).toBeUndefined()
    expect(wrapper.get('[data-testid="stencil-popup-unchecked"]').text()).toContain('The name could not be checked.')
    expect(document.activeElement).toBe(wrapper.get('[data-testid="stencil-popup-check-again"]').element)
  })

  it('checks again after a refusal, and creates anyway without a check', async () => {
    let refuse = true
    const api = searchApi((call) => (call.match === 'exact' && refuse ? problem(429) : page([])))
    const wrapper = mountPopup(api)
    await type(wrapper, 'CRM Cloud')
    await enter(wrapper)
    refuse = false
    await wrapper.get('[data-testid="stencil-popup-check-again"]').trigger('click')
    await flushPromises()
    expect(wrapper.emitted('create')).toEqual([['CRM Cloud']])
    const other = mountPopup(searchApi((call) => (call.match === 'exact' ? problem(500) : page([]))))
    await type(other, 'X')
    await enter(other)
    await other.get('[data-testid="stencil-popup-create-anyway"]').trigger('click')
    expect(other.emitted('create')).toEqual([['X']])
  })

  it('drops a check in flight when the name changes', async () => {
    let release: ((response: Response) => void) | undefined
    const api = searchApi((call) => (call.match === 'exact' ? new Promise<Response>((resolve) => (release = resolve)) : page([])))
    const wrapper = mountPopup(api)
    await type(wrapper, 'one')
    await enter(wrapper)
    await type(wrapper, 'two')
    release!(page([entity(2, 'one')]))
    await flushPromises()
    expect(wrapper.find('[data-testid="stencil-popup-same"]').exists()).toBe(false)
    expect(wrapper.emitted('create')).toBeUndefined()
  })
})

describe('an entity that is on the diagram already', () => {
  const setup = () => ({ ...searchApi(() => page([entity(2, 'SAP ERP')])), onDiagram: { 2: ['shape-a', 'shape-b'] } })

  it('says so and offers to show it or to place a second one, adding nothing before', async () => {
    const wrapper = mountPopup(setup())
    await type(wrapper, 'sap')
    await vi.advanceTimersByTimeAsync(200)
    await wrapper.get('[data-testid="stencil-popup-match-2"]').trigger('click')
    expect(wrapper.get('[data-testid="stencil-popup-on-diagram"]').text()).toContain('“SAP ERP” is on the diagram already.')
    expect(wrapper.emitted('existing')).toBeUndefined()
    expect(document.activeElement).toBe(wrapper.get('[data-testid="stencil-popup-show"]').element)
  })

  it('shows the entity', async () => {
    const wrapper = mountPopup(setup())
    await type(wrapper, 'sap')
    await vi.advanceTimersByTimeAsync(200)
    await wrapper.get('[data-testid="stencil-popup-match-2"]').trigger('click')
    await wrapper.get('[data-testid="stencil-popup-show"]').trigger('click')
    expect(wrapper.emitted('show')).toEqual([[{ entityId: 2 }]])
  })

  it('places a second time', async () => {
    const wrapper = mountPopup(setup())
    await type(wrapper, 'sap')
    await vi.advanceTimersByTimeAsync(200)
    await wrapper.get('[data-testid="stencil-popup-match-2"]').trigger('click')
    await wrapper.get('[data-testid="stencil-popup-second"]').trigger('click')
    expect(wrapper.emitted('existing')).toEqual([[entity(2, 'SAP ERP')]])
  })

  it('goes back to the list', async () => {
    const wrapper = mountPopup(setup())
    await type(wrapper, 'sap')
    await vi.advanceTimersByTimeAsync(200)
    await wrapper.get('[data-testid="stencil-popup-match-2"]').trigger('click')
    await wrapper.get('[data-testid="stencil-popup-back"]').trigger('click')
    expect(wrapper.find('[data-testid="stencil-popup-on-diagram"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="stencil-popup-match-2"]').exists()).toBe(true)
  })

  it('leads "Use existing" of the same-name question to the same choice', async () => {
    const wrapper = mountPopup(setup())
    await type(wrapper, 'sap erp')
    await enter(wrapper)
    await wrapper.get('[data-testid="stencil-popup-use-2"]').trigger('click')
    expect(wrapper.find('[data-testid="stencil-popup-on-diagram"]').exists()).toBe(true)
    expect(wrapper.emitted('existing')).toBeUndefined()
  })
})

describe('a choice and another text', () => {
  it('forgets the entity chosen with the arrow keys when the text changes: Enter does not take it', async () => {
    const wrapper = mountPopup(searchApi((call) => page(call.match === 'exact' ? [] : [entity(1, 'SAP ERP')])))
    await type(wrapper, 'sap')
    await vi.advanceTimersByTimeAsync(200)
    await input(wrapper).trigger('keydown', { key: 'ArrowDown' })
    await type(wrapper, 'sap new')
    await enter(wrapper)
    expect(wrapper.emitted('existing')).toBeUndefined()
    expect(wrapper.emitted('create')).toEqual([['sap new']])
  })
})

describe('without a connection', () => {
  const known = [entity(5, 'SAP ERP'), entity(6, 'Billing'), entity(7, 'SAP Host', 'other-type')]

  it.each([['a request without an answer', 'fail'], ['an ended login session (401)', 'unauthorized']])('says that the repository cannot be searched after %s and lists the known entities of the type', async (_name, mode) => {
    const wrapper = mountPopup({ ...searchApi(() => (mode === 'fail' ? 'fail' : problem(401))), known })
    await type(wrapper, 'sap')
    await vi.advanceTimersByTimeAsync(200)
    expect(wrapper.get('[data-testid="stencil-popup-offline"]').text()).toContain('cannot be searched')
    expect(matchNames(wrapper)).toEqual(['SAP ERP'])
    expect(wrapper.find('[data-testid="stencil-popup-failure"]').exists()).toBe(false)
  })

  it('creates a new entity without the server, comparing with the known entities first', async () => {
    const wrapper = mountPopup({ ...searchApi(() => 'fail'), known })
    await type(wrapper, 'CRM Cloud')
    // Enter is faster than the search: the text about the connection comes first, nothing is created before the person has seen it
    await enter(wrapper)
    expect(wrapper.get('[data-testid="stencil-popup-offline"]').text()).toContain('cannot be searched')
    expect(wrapper.emitted('create')).toBeUndefined()
    await enter(wrapper)
    expect(wrapper.emitted('create')).toEqual([['CRM Cloud']])
    await type(wrapper, 'sap erp')
    await enter(wrapper)
    expect(wrapper.get('[data-testid="stencil-popup-same"]').text()).toContain('SAP ERP')
    expect(wrapper.emitted('create')).toHaveLength(1)
  })

  it('greys out a known entity with a pending deletion', async () => {
    setPendingDeletions([5])
    const wrapper = mountPopup({ ...searchApi(() => 'fail'), known })
    await type(wrapper, 'sap')
    await vi.advanceTimersByTimeAsync(200)
    expect(wrapper.find('[data-testid="stencil-popup-pending-5"]').exists()).toBe(true)
  })

  it('asks the server again with the next key: the connection is back', async () => {
    let up = false
    const wrapper = mountPopup({ ...searchApi(() => (up ? page([entity(9, 'SAP Cloud')]) : 'fail')), known })
    await type(wrapper, 'sap')
    await vi.advanceTimersByTimeAsync(200)
    expect(wrapper.find('[data-testid="stencil-popup-offline"]').exists()).toBe(true)
    up = true
    await type(wrapper, 'sap c')
    await vi.advanceTimersByTimeAsync(200)
    expect(wrapper.find('[data-testid="stencil-popup-offline"]').exists()).toBe(false)
    expect(matchNames(wrapper)).toEqual(['SAP Cloud'])
  })

  it('searches normally when only the live session is lost: the server answers', async () => {
    const wrapper = mountPopup({ ...searchApi(() => page([entity(9, 'SAP Cloud')])), known })
    await type(wrapper, 'sap')
    await vi.advanceTimersByTimeAsync(200)
    expect(wrapper.find('[data-testid="stencil-popup-offline"]').exists()).toBe(false)
    expect(matchNames(wrapper)).toEqual(['SAP Cloud'])
  })
})

describe('keys and buttons', () => {
  it('stops every key at the pop-up and closes only itself with Escape', async () => {
    const outside = vi.fn()
    document.addEventListener('keydown', outside)
    const wrapper = mountPopup(searchApi(() => page([])))
    for (const key of ['a', 'ArrowDown', 'Delete', 'Enter', 'F10', 'z']) {
      await input(wrapper).trigger('keydown', { key, ctrlKey: key === 'z', shiftKey: key === 'F10' })
    }
    await wrapper.get('[data-testid="stencil-popup-cancel"]').trigger('keydown', { key: 'Delete' })
    await input(wrapper).trigger('keydown', { key: 'Escape' })
    expect(outside).not.toHaveBeenCalled()
    expect(wrapper.emitted('cancel')).toHaveLength(1)
    document.removeEventListener('keydown', outside)
  })

  it('cancels with the button and leaves nothing', async () => {
    const wrapper = mountPopup(searchApi(() => page([])))
    await type(wrapper, 'CRM')
    await wrapper.get('[data-testid="stencil-popup-cancel"]').trigger('click')
    expect(wrapper.emitted('cancel')).toHaveLength(1)
    expect(wrapper.emitted('create')).toBeUndefined()
    expect(wrapper.emitted('existing')).toBeUndefined()
  })

  it('disables its buttons while editing is impossible, and creates nothing', async () => {
    const wrapper = mountPopup({ ...searchApi(() => page([entity(2, 'SAP ERP')])), disabled: true })
    await type(wrapper, 'CRM')
    expect(wrapper.get('[data-testid="stencil-popup-create"]').attributes('disabled')).toBeDefined()
    await enter(wrapper)
    expect(wrapper.emitted('create')).toBeUndefined()
    await wrapper.setProps({ disabled: false })
    expect(wrapper.get('[data-testid="stencil-popup-create"]').attributes('disabled')).toBeUndefined()
    expect(wrapper.get('[data-testid="stencil-popup-cancel"]').attributes('disabled')).toBeUndefined()
  })
})
