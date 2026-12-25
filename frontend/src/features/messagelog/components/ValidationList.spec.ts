import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { emitLive } from '../../../shared/live/live'
import { clearSelection, selectionState } from '../../../shared/state/selection'
import { messageLogApi, problem, problems, SOLUTION_CRM, TYPE_SERVER } from '../../../test/messageLog'
import { testRouter } from '../../../test/router'
import ValidationList from './ValidationList.vue'

// spec platform/message-log "Validation" (US-172 AC1 to AC5, design D6 and D7 of us-172-message-log)
enableAutoUnmount(afterEach)

async function mountList(backend: ReturnType<typeof messageLogApi>, path = '/catalogs') {
  const router = testRouter()
  await router.push(path)
  const wrapper = mount(ValidationList, { props: { fetchFn: backend.fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  await flushPromises()
  return { wrapper, router }
}

const rows = (wrapper: ReturnType<typeof mount>) => wrapper.findAll('[data-testid^="log-row-"]')
/** The filter selects are the first two of the list: severity and type. */
function choose(wrapper: ReturnType<typeof mount>, index: number, value: string) {
  wrapper.findAllComponents({ name: 'Select' })[index]!.vm.$emit('update:modelValue', value)
}
const settle = () => new Promise((resolve) => setTimeout(resolve, 30))

beforeEach(() => {
  clearSelection()
  vi.spyOn(Math, 'random').mockReturnValue(0)
})
afterEach(() => vi.restoreAllMocks())

describe('the table', () => {
  it('lists severity (icon and text), entity, type, field, message and solution, and the number', async () => {
    const backend = messageLogApi({
      problems: [
        problem(0),
        problem(1, { entityId: null, deltaId: '7d000000-0000-4000-8000-000000000001', entityName: 'New thing', solution: { id: SOLUTION_CRM, name: 'CRM' } }),
        problem(2, { kind: 'invalid-value', solution: { id: SOLUTION_CRM, name: 'CRM' }, issueId: '9d000000-0000-4000-8000-000000000001' }),
      ],
    })
    const { wrapper } = await mountList(backend)
    expect(wrapper.get('[data-testid="log-count"]').text()).toBe('3 problems')
    expect(wrapper.findAll('th').map((cell) => cell.text())).toEqual(['Severity', 'Entity', 'Type', 'Field', 'Message', 'Solution'])
    const first = rows(wrapper)[0]!.findAll('td').map((cell) => cell.text())
    expect(first).toEqual(['Error', 'Entity 0000', 'Server', 'Owner', 'Mandatory value missing', ''])
    expect(rows(wrapper)[0]!.find('svg, [class*="i-lucide"]').exists()).toBe(true)
    expect(rows(wrapper)[1]!.findAll('td').map((cell) => cell.text())).toEqual(['Warning', 'New thing', 'Application', 'Owner', 'Recommended value missing', 'Proposed in CRM'])
    expect(rows(wrapper)[2]!.findAll('td').map((cell) => cell.text())[4]).toBe('Invalid value')
    expect(rows(wrapper)[2]!.findAll('td').map((cell) => cell.text())[5]).toBe('CRM')
  })

  it('says that there are no problems, and no problems for a filter', async () => {
    const { wrapper } = await mountList(messageLogApi({ problems: [] }))
    expect(wrapper.get('[data-testid="log-empty"]').text()).toBe('There are no data problems.')
    const filtered = await mountList(messageLogApi({ problems: [problem(1)] }))
    choose(filtered.wrapper, 0, 'error')
    await flushPromises()
    expect(filtered.wrapper.get('[data-testid="log-empty"]').text()).toBe('There are no data problems for this filter.')
    expect(rows(filtered.wrapper)).toHaveLength(0)
  })

  it('says that the read failed, and reads again with "Try again"', async () => {
    const backend = messageLogApi({ problems: problems(3) })
    backend.failWith(500)
    const { wrapper } = await mountList(backend)
    expect(wrapper.get('[data-testid="log-failed"]').text()).toContain('The data problems could not be read.')
    backend.failWith(undefined)
    await wrapper.get('[data-testid="log-retry"]').trigger('click')
    await flushPromises()
    expect(rows(wrapper)).toHaveLength(3)
    expect(wrapper.find('[data-testid="log-failed"]').exists()).toBe(false)
  })

  it('names the wait of a 429', async () => {
    const backend = messageLogApi({ problems: problems(3) })
    backend.failWith(429)
    const { wrapper } = await mountList(backend)
    expect(wrapper.get('[data-testid="log-failed"]').text()).toContain('Too many requests. Try again in 7 seconds.')
  })
})

describe('filters', () => {
  it('filters by severity and by type, and reads from the first page again', async () => {
    const backend = messageLogApi({ problems: problems(60) })
    const { wrapper } = await mountList(backend)
    expect(rows(wrapper)).toHaveLength(50)
    choose(wrapper, 0, 'warning')
    await flushPromises()
    expect(wrapper.get('[data-testid="log-count"]').text()).toBe('30 problems')
    expect(rows(wrapper).every((row) => row.attributes('data-severity') === 'warning')).toBe(true)
    choose(wrapper, 1, TYPE_SERVER)
    await flushPromises()
    expect(backend.recorded.at(-1)!.path).toContain(`metatypeId=${TYPE_SERVER}`)
    expect(backend.recorded.at(-1)!.path).toContain('severity=warning')
    expect(backend.recorded.at(-1)!.path).toContain('page=0')
    choose(wrapper, 0, 'all')
    choose(wrapper, 1, 'all')
    await flushPromises()
    expect(wrapper.get('[data-testid="log-count"]').text()).toBe('60 problems')
  })

  it('disables "Only this view" on a page without an object of its own, and says why', async () => {
    const { wrapper } = await mountList(messageLogApi({ problems: problems(3) }), '/solutions')
    expect(wrapper.get('[data-testid="log-filter-view"]').attributes('disabled')).toBeDefined()
    expect(wrapper.get('[data-testid="log-scope-help"]').text()).toContain('Only this view needs a page with a diagram')
  })

  it.each([
    ['/diagrams/5d000000-0000-4000-8000-000000000002', 'diagramId=5d000000-0000-4000-8000-000000000002'],
    ['/solutions/5d000000-0000-4000-8000-000000000002', 'solutionId=5d000000-0000-4000-8000-000000000002'],
    ['/catalogs/5d000000-0000-4000-8000-000000000002', 'catalogId=5d000000-0000-4000-8000-000000000002'],
    ['/entities/105/history', 'entityId=105'],
  ])('on %s "Only this view" sends %s, and follows the page when it changes', async (path, parameter) => {
    const backend = messageLogApi({ problems: problems(10) })
    const { wrapper, router } = await mountList(backend, path)
    expect(wrapper.get('[data-testid="log-filter-view"]').attributes('disabled')).toBeUndefined()
    expect(backend.recorded.at(-1)!.path).not.toContain(parameter)
    await wrapper.getComponent({ name: 'Checkbox' }).vm.$emit('update:modelValue', true)
    await flushPromises()
    expect(backend.recorded.at(-1)!.path).toContain(parameter)
    await router.push('/entities/101/history')
    await flushPromises()
    expect(backend.recorded.at(-1)!.path).toContain('entityId=101')
    expect(rows(wrapper)).toHaveLength(1)
  })
})

describe('paging', () => {
  it('shows "Load more" until all rows are there', async () => {
    const { wrapper } = await mountList(messageLogApi({ problems: problems(120) }))
    expect(rows(wrapper)).toHaveLength(50)
    await wrapper.get('[data-testid="log-more"]').trigger('click')
    await flushPromises()
    expect(rows(wrapper)).toHaveLength(100)
    await wrapper.get('[data-testid="log-more"]').trigger('click')
    await flushPromises()
    expect(rows(wrapper)).toHaveLength(120)
    expect(wrapper.find('[data-testid="log-more"]').exists()).toBe(false)
  })

  it.each([
    [1000, false],
    [1001, true],
  ])('with %i problems the log asks to filter: %s', async (count, asks) => {
    const { wrapper } = await mountList(messageLogApi({ problems: problems(count) }))
    for (let i = 0; i < 20 && wrapper.find('[data-testid="log-more"]').exists(); i += 1) {
      await wrapper.get('[data-testid="log-more"]').trigger('click')
      await flushPromises()
    }
    expect(rows(wrapper)).toHaveLength(1000)
    expect(wrapper.find('[data-testid="log-more"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="log-filter-ask"]').exists()).toBe(asks)
    if (asks) expect(wrapper.get('[data-testid="log-filter-ask"]').text()).toBe('The log lists the first 1000 problems. Filter to see the others.')
  })
})

describe('mouse and keyboard', () => {
  it('has one tab stop for the rows', async () => {
    const { wrapper } = await mountList(messageLogApi({ problems: problems(5) }))
    expect(rows(wrapper).map((row) => row.attributes('tabindex'))).toEqual(['0', '-1', '-1', '-1', '-1'])
  })

  it('moves with the arrow keys, Home and End, and keeps the stop on the row last focused', async () => {
    const { wrapper } = await mountList(messageLogApi({ problems: problems(5) }))
    await rows(wrapper)[0]!.trigger('focus')
    await rows(wrapper)[0]!.trigger('keydown', { key: 'ArrowDown' })
    await flushPromises()
    expect(document.activeElement).toBe(rows(wrapper)[1]!.element)
    await rows(wrapper)[1]!.trigger('keydown', { key: 'End' })
    await flushPromises()
    expect(document.activeElement).toBe(rows(wrapper)[4]!.element)
    expect(rows(wrapper).map((row) => row.attributes('tabindex'))).toEqual(['-1', '-1', '-1', '-1', '0'])
    await rows(wrapper)[4]!.trigger('keydown', { key: 'ArrowDown' })
    await flushPromises()
    expect(document.activeElement).toBe(rows(wrapper)[4]!.element)
    await rows(wrapper)[4]!.trigger('keydown', { key: 'Home' })
    await flushPromises()
    expect(document.activeElement).toBe(rows(wrapper)[0]!.element)
    await rows(wrapper)[0]!.trigger('keydown', { key: 'ArrowUp' })
    await flushPromises()
    expect(document.activeElement).toBe(rows(wrapper)[0]!.element)
  })

  it('selects the entity with a click, as every click on an entity does', async () => {
    const { wrapper } = await mountList(messageLogApi({ problems: problems(3) }))
    await rows(wrapper)[1]!.trigger('click')
    expect(selectionState.current).toEqual({ kind: 'entity', entityId: 101, name: 'Entity 0001' })
  })

  it('selects a proposed entity in the state of its solution', async () => {
    const proposed = problem(0, { entityId: null, deltaId: '7d000000-0000-4000-8000-000000000001', entityName: 'New thing', solution: { id: SOLUTION_CRM, name: 'CRM' } })
    const { wrapper } = await mountList(messageLogApi({ problems: [proposed] }))
    await rows(wrapper)[0]!.trigger('click')
    expect(selectionState.current).toEqual({ kind: 'entity', deltaId: '7d000000-0000-4000-8000-000000000001', name: 'New thing', solution: { id: SOLUTION_CRM, name: 'CRM' } })
  })
})

describe('live update', () => {
  it('shows a solved problem as gone and announces the new number politely, without a new read of the first page', async () => {
    const backend = messageLogApi({ problems: problems(10) })
    const { wrapper } = await mountList(backend)
    backend.set(problems(10).slice(1))
    backend.recorded.length = 0
    emitLive({ type: 'changes', entities: [{ id: 100, metatypeId: 'x' }], catalogs: [], dashboards: [], solutions: [], all: false })
    await settle()
    await flushPromises()
    expect(backend.recorded.map((entry) => entry.path)).toEqual(['/api/v1/data-problems?page=0&pageSize=200'])
    expect(rows(wrapper)).toHaveLength(9)
    expect(wrapper.get('[data-testid="log-count"]').text()).toBe('9 problems')
    expect(wrapper.get('[data-testid="log-announcement"]').text()).toBe('9 problems')
    expect(wrapper.get('[data-testid="log-announcement"]').attributes('role')).toBe('status')
  })

  it.each([
    ['solutions', { entities: [], solutions: [SOLUTION_CRM], all: false }],
    ['anything may have changed', { entities: [], solutions: [], all: true }],
  ])('reads again for a hint of %s, on metamodel_updated and on access_changed', async (_name, hint) => {
    const backend = messageLogApi({ problems: problems(5) })
    await mountList(backend)
    for (const event of [{ type: 'changes', catalogs: [], dashboards: [], ...hint }, { type: 'metamodel_updated' }, { type: 'access_changed' }] as never[]) {
      backend.recorded.length = 0
      emitLive(event)
      await new Promise((resolve) => setTimeout(resolve, 2100))
      expect(backend.recorded.filter((entry) => entry.path.includes('data-problems'))).toHaveLength(1)
    }
  }, 15_000)

  it('keeps the filter, the rows wanted and the focus on its row; a focused row that is gone gives the focus to the next', async () => {
    const backend = messageLogApi({ problems: problems(120) })
    const { wrapper } = await mountList(backend)
    choose(wrapper, 0, 'error')
    await flushPromises()
    await wrapper.get('[data-testid="log-more"]').trigger('click')
    await flushPromises()
    expect(rows(wrapper)).toHaveLength(60)
    const focused = rows(wrapper)[2]!
    ;(focused.element as HTMLElement).focus()
    await focused.trigger('focus')
    const goneName = focused.findAll('td')[1]!.text()
    backend.set(problems(120).filter((row) => row.entityName !== goneName))
    backend.recorded.length = 0
    emitLive({ type: 'changes', entities: [], catalogs: [], dashboards: [], solutions: [], all: true })
    await settle()
    await flushPromises()
    expect(backend.recorded[0]!.path).toContain('severity=error')
    expect(rows(wrapper)).toHaveLength(59)
    expect(rows(wrapper).some((row) => row.text().includes(goneName))).toBe(false)
    expect(document.activeElement).toBe(rows(wrapper)[2]!.element)
    // all 59 are shown: the number of rows asked for stays, and nothing more is offered
    expect(wrapper.find('[data-testid="log-more"]').exists()).toBe(false)
  })

  it('keeps the rows when a live read fails', async () => {
    const backend = messageLogApi({ problems: problems(5) })
    const { wrapper } = await mountList(backend)
    backend.failWith(500)
    emitLive({ type: 'changes', entities: [], catalogs: [], dashboards: [], solutions: [], all: true })
    await settle()
    await flushPromises()
    expect(rows(wrapper)).toHaveLength(5)
    expect(wrapper.find('[data-testid="log-failed"]').exists()).toBe(false)
  })
})
