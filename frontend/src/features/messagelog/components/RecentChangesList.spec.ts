import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { emitLive } from '../../../shared/live/live'
import { clearSelection, selectionState } from '../../../shared/state/selection'
import { change, messageLogApi } from '../../../test/messageLog'
import { testRouter } from '../../../test/router'
import RecentChangesList from './RecentChangesList.vue'

// spec platform/message-log "Recent changes" (US-172 AC6, design D4 and D6 of us-172-message-log)
enableAutoUnmount(afterEach)

async function mountList(backend: ReturnType<typeof messageLogApi>) {
  const router = testRouter()
  await router.push('/catalogs')
  const wrapper = mount(RecentChangesList, { props: { fetchFn: backend.fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  await flushPromises()
  return { wrapper, router }
}

const rows = (wrapper: ReturnType<typeof mount>) => wrapper.findAll('[data-testid^="recent-row-"]')
const cells = (wrapper: ReturnType<typeof mount>, index: number) => rows(wrapper)[index]!.findAll('td').map((cell) => cell.text())

beforeEach(() => {
  clearSelection()
  vi.spyOn(Math, 'random').mockReturnValue(0)
})
afterEach(() => vi.restoreAllMocks())

describe('the table', () => {
  it('lists time, entity, type, version, person and the changed fields without values', async () => {
    const { wrapper } = await mountList(messageLogApi({ changes: [change(1), change(0)] }))
    expect(wrapper.findAll('th').map((cell) => cell.text())).toEqual(['Time', 'Entity', 'Type', 'Version', 'Person', 'Changes'])
    const first = cells(wrapper, 0)
    expect(first.slice(1)).toEqual(['Changed 1', 'Application', '2', 'Anna Architect', 'Owner'])
    expect(first[0]).toMatch(/2026/)
  })

  it('shows version 1 as the creation, a restore as such, a restricted field as restricted and a deleted entity as deleted', async () => {
    const restricted = change(3, { changes: [{ field: 'p', label: 'Cost center', isSystemField: false, restricted: true }, { field: 'name', label: 'Name', isSystemField: true, restricted: false }] })
    const { wrapper } = await mountList(messageLogApi({ changes: [change(0), change(1, { kind: 'restored-version', restoredFromVersion: 1, version: 3 }), restricted, change(4, { deleted: true })] }))
    expect(cells(wrapper, 0)[5]).toBe('Created')
    expect(cells(wrapper, 1)[5]).toBe('Restored from version 1: Owner')
    expect(cells(wrapper, 2)[5]).toBe('Cost center (restricted), Name')
    expect(cells(wrapper, 3)[1]).toContain('(deleted)')
  })

  // owner decision of 2026-12-25: a deletion and a restore of a deleted entity are rows of their own
  it.each([
    ['deleted', 0, 'Deleted'],
    ['deleted', 1, 'Deleted, with one dependent object'],
    ['deleted', 7, 'Deleted, with 7 dependent objects'],
    ['undeleted', 0, 'Restored after deletion'],
    ['undeleted', 1, 'Restored after deletion, with one dependent object'],
    ['undeleted', 3, 'Restored after deletion, with 3 dependent objects'],
  ] as const)('shows %s with %s dependent objects as "%s", without a version and without fields', async (kind, count, text) => {
    const row = change(5, { kind, version: null, cascadedCount: count, changes: [], deleted: kind === 'deleted' })
    const { wrapper } = await mountList(messageLogApi({ changes: [row, change(1)] }))
    expect(cells(wrapper, 0).slice(1)).toEqual(['Changed 5' + (kind === 'deleted' ? ' (deleted)' : ''), 'Application', '-', 'Anna Architect', text])
    expect(rows(wrapper)[0]!.attributes('data-kind')).toBe(kind)
  })

  it('keeps a deletion, the restore and a second deletion of one entity as three rows of their own', async () => {
    const at = (value: string) => ({ changedAt: value, version: null as null, changes: [] as [] })
    const { wrapper } = await mountList(
      messageLogApi({
        changes: [
          change(5, { kind: 'deleted', cascadedCount: 2, deleted: true, ...at('2026-12-25T12:00:00Z') }),
          change(5, { kind: 'undeleted', cascadedCount: 2, ...at('2026-12-25T11:00:00Z') }),
          change(5, { kind: 'deleted', cascadedCount: 2, ...at('2026-12-25T10:00:00Z') }),
        ],
      }),
    )
    expect(rows(wrapper).map((row) => row.attributes('data-kind'))).toEqual(['deleted', 'undeleted', 'deleted'])
  })

  it('has an empty and a failed state, and tries again', async () => {
    const empty = await mountList(messageLogApi({ changes: [] }))
    expect(empty.wrapper.get('[data-testid="recent-empty"]').text()).toBe('There are no changes yet.')
    const failing: typeof fetch = async () => new Response(JSON.stringify({ type: 'urn:oea:problem:x', title: 'x', status: 500 }), { status: 500, headers: { 'Content-Type': 'application/problem+json' } })
    const router = testRouter()
    await router.push('/catalogs')
    const wrapper = mount(RecentChangesList, { props: { fetchFn: failing }, global: { plugins: [ui, router] }, attachTo: document.body })
    await flushPromises()
    expect(wrapper.get('[data-testid="recent-failed"]').text()).toContain('The recent changes could not be read.')
    expect(wrapper.find('[data-testid="recent-retry"]').exists()).toBe(true)
  })

  it('offers "Load more" only while the cursor leads on', async () => {
    const many = Array.from({ length: 101 }, (_, index) => change(index))
    const { wrapper } = await mountList(messageLogApi({ changes: many }))
    expect(rows(wrapper)).toHaveLength(100)
    await wrapper.get('[data-testid="recent-more"]').trigger('click')
    await flushPromises()
    expect(rows(wrapper)).toHaveLength(101)
    expect(wrapper.find('[data-testid="recent-more"]').exists()).toBe(false)
  })
})

describe('mouse and keyboard', () => {
  it('has one tab stop, moves with the arrow keys and selects with a click', async () => {
    const { wrapper } = await mountList(messageLogApi({ changes: [change(1), change(2), change(3)] }))
    expect(rows(wrapper).map((row) => row.attributes('tabindex'))).toEqual(['0', '-1', '-1'])
    await rows(wrapper)[0]!.trigger('focus')
    await rows(wrapper)[0]!.trigger('keydown', { key: 'ArrowDown' })
    await flushPromises()
    expect(document.activeElement).toBe(rows(wrapper)[1]!.element)
    await rows(wrapper)[2]!.trigger('click')
    expect(selectionState.current).toEqual({ kind: 'entity', entityId: 203, name: 'Changed 3' })
  })

  it.each([
    ['a double click', (row: ReturnType<typeof rows>[number]) => row.trigger('dblclick')],
    ['Enter', (row: ReturnType<typeof rows>[number]) => row.trigger('keydown', { key: 'Enter' })],
  ])('opens the history of the entity with %s and selects the entity', async (_name, act) => {
    const { wrapper, router } = await mountList(messageLogApi({ changes: [change(1), change(2)] }))
    await act(rows(wrapper)[1]!)
    await flushPromises()
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: 202 })
    expect(router.currentRoute.value.path).toBe('/entities/202/history')
    expect(router.currentRoute.value.query.from).toBe('/catalogs')
  })
})

describe('the row of a deletion', () => {
  it('opens the history of the deleted entity as the other rows do', async () => {
    const { wrapper, router } = await mountList(messageLogApi({ changes: [change(2, { kind: 'deleted', version: null, deleted: true, changes: [] })] }))
    await rows(wrapper)[0]!.trigger('dblclick')
    await flushPromises()
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: 202 })
    expect(router.currentRoute.value.path).toBe('/entities/202/history')
  })
})

describe('live update', () => {
  it('shows the deletion of an entity of an open tab at the top, for an entity and for a connection', async () => {
    const backend = messageLogApi({ changes: [change(1)] })
    const { wrapper } = await mountList(backend)
    backend.setChanges([
      change(8, { kind: 'deleted', version: null, deleted: true, cascadedCount: 0, changes: [], entityName: 'Flow A to B', changedAt: '2026-12-25T11:00:00Z' }),
      change(7, { kind: 'deleted', version: null, deleted: true, cascadedCount: 2, changes: [], changedAt: '2026-12-25T10:30:00Z' }),
      change(1),
    ])
    emitLive({ type: 'changes', entities: [{ id: 208, metatypeId: 'x' }, { id: 207, metatypeId: 'x' }], catalogs: [], dashboards: [], solutions: [], all: false })
    await new Promise((resolve) => setTimeout(resolve, 40))
    await flushPromises()
    expect(rows(wrapper).map((row) => row.attributes('data-kind'))).toEqual(['deleted', 'deleted', 'updated'])
    expect(cells(wrapper, 0)[1]).toBe('Flow A to B (deleted)')
    expect(cells(wrapper, 1)[5]).toBe('Deleted, with 2 dependent objects')
  })

  it('shows a new change at the top and says so politely', async () => {
    const backend = messageLogApi({ changes: [change(1)] })
    const { wrapper } = await mountList(backend)
    backend.setChanges([change(9), change(1)])
    emitLive({ type: 'changes', entities: [{ id: 209, metatypeId: 'x' }], catalogs: [], dashboards: [], solutions: [], all: false })
    await new Promise((resolve) => setTimeout(resolve, 40))
    await flushPromises()
    expect(rows(wrapper)).toHaveLength(2)
    expect(cells(wrapper, 0)[1]).toBe('Changed 9')
    expect(wrapper.get('[data-testid="recent-announcement"]').text()).toBe('The list of recent changes was updated.')
  })
})
