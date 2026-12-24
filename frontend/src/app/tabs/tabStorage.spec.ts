import { describe, expect, it } from 'vitest'
import { router } from '../../router'
import { parse, serialize } from './tabStorage'
import { activateTab, emptyState, moveTab, openTab, tabKey, type TabsState } from './tabs'

// spec platform/work-area-tabs "Address and reload"; task 1.5 of us-173-work-area-tabs (the timing of the writes is in tabController.spec.ts)

const keyOf = (address: string) => {
  const resolved = router.resolve(address)
  return resolved.matched.length === 0 || ['/login', '/setup', '/me/password', '/me/second-factor'].includes(resolved.path) ? undefined : tabKey(resolved)
}
const open = (state: TabsState, path: string, now: number) => openTab(state, { key: tabKey({ path }), address: path, title: `T ${path}` }, now)

function three(): TabsState {
  let state = open(open(open(emptyState(), '/catalogs', 1), '/dashboards', 2), '/diagrams/9', 3)
  state = moveTab(state, state.tabs[2]!.id, 1, undefined, 4)
  return activateTab(state, state.tabs[1]!.id, 5)
}

describe('stored tabs', () => {
  it('restores order, side, active tab, ratio and titles', () => {
    const before = { ...three(), ratio: 0.4 }
    const after = parse(serialize(before, 'person:7'), 'person:7', keyOf)!
    expect(after.tabs.map((tab) => [tab.address, tab.title, tab.side])).toEqual(before.tabs.map((tab) => [tab.address, tab.title, tab.side]))
    expect(after.tabs.find((tab) => tab.id === after.active[0])?.address).toBe('/dashboards')
    expect(after.tabs.find((tab) => tab.id === after.active[1])?.address).toBe('/diagrams/9')
    expect(after.activeSide).toBe(before.activeSide)
    expect(after.ratio).toBe(0.4)
  })

  it.each([
    ['damaged JSON', '{"person":'],
    ['not an object', '42'],
    ['no tabs', JSON.stringify({ person: 'person:7', tabs: [], activeSide: 0, active: [null, null], ratio: 0.5 })],
    ['text', 'hello'],
  ])('drops %s', (_name, raw) => {
    expect(parse(raw, 'person:7', keyOf)).toBeUndefined()
  })

  it('drops the tabs of another person', () => {
    expect(parse(serialize(three(), 'person:7'), 'person:8', keyOf)).toBeUndefined()
  })

  it('drops an unknown route, /login, and a duplicate, and keeps the rest', () => {
    const raw = JSON.stringify({
      person: 'person:7',
      tabs: [
        { address: '/catalogs', title: 'A', side: 0 },
        { address: '/no/such/page', title: 'B', side: 0 },
        { address: '/login', title: 'C', side: 0 },
        { address: '/catalogs?x=1', title: 'D', side: 0 },
        { address: '/dashboards', title: 'E', side: 1 },
      ],
      activeSide: 1,
      active: [0, 4],
      ratio: 7,
    })
    const state = parse(raw, 'person:7', keyOf)!
    expect(state.tabs.map((tab) => tab.address)).toEqual(['/catalogs', '/dashboards'])
    expect(state.ratio).toBe(0.5)
    expect(state.activeSide).toBe(1)
  })
})
