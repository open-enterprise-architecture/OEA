import { describe, expect, it } from 'vitest'
import { router } from '../../router'
import {
  activateTab,
  activeTab,
  canSplit,
  clampRatio,
  closeTab,
  closeTabs,
  emptyState,
  isLastStart,
  mergedOrder,
  moveTab,
  namesOnlyKey,
  openTab,
  SIDE_MIN,
  tabKey,
  tabsOf,
  type TabsState,
} from './tabs'

// spec platform/work-area-tabs "A tab for every page", "Close a tab", "Two sides"; task 1.1 of us-173-work-area-tabs

const START = { key: '/', address: '/' }
let clock = 0
const open = (state: TabsState, path: string, options?: Parameters<typeof openTab>[3]) => openTab(state, { key: tabKey({ path }), address: path }, ++clock, options)
const addresses = (state: TabsState) => state.tabs.map((tab) => tab.address)

describe('tabKey: the identity of a page', () => {
  it.each([
    ['/catalogs/3', '/catalogs/3'],
    ['/catalogs/3/', '/catalogs/3'],
    ['/entities/5/history', '/entities/5/history'],
    ['/', '/'],
    ['/metamodel', '/metamodel'],
    ['/metamodel/', '/metamodel'],
    ['/metamodel/viewpoints', '/metamodel'],
    ['/metamodel/metatypes/12', '/metamodel'],
    ['/continuum', '/continuum'],
    ['/continuum/analysis', '/continuum'],
    ['/continuum/trm', '/continuum'],
    ['/continuum/import', '/continuum'],
    ['/solutions/7/diff', '/solutions/7/diff'],
    ['/admin/settings', '/admin/settings'],
    ['/lineage', '/lineage'],
  ])('%s is the key %s', (path, key) => {
    expect(tabKey({ path })).toBe(key)
  })

  it('ignores the query, except the start of the lineage', () => {
    expect(tabKey({ path: '/catalogs/3', query: { filter: 'a', from: '/x' } })).toBe('/catalogs/3')
    expect(tabKey({ path: '/lineage', query: { start: '12', depth: '2' } })).toBe('/lineage?start=12')
    expect(tabKey({ path: '/lineage', query: { depth: '2' } })).toBe('/lineage')
    expect(tabKey({ path: '/lineage', query: { start: '' } })).toBe('/lineage')
  })

  it('has a key for every route of the application, and the same key for the same address twice', () => {
    for (const route of router.getRoutes()) {
      const path = route.path.replace(/:[A-Za-z]+\??/g, '1').replace(/\/+$/, '') || '/'
      expect(tabKey({ path }), route.path).toBeTruthy()
      expect(tabKey({ path }), route.path).toBe(tabKey({ path: `${path}/` }))
    }
  })
})

describe('namesOnlyKey', () => {
  it.each([
    ['/catalogs/3', {}, true],
    ['/catalogs/3', { from: '/x' }, true],
    ['/catalogs/3', { filter: 'a' }, false],
    ['/metamodel', {}, true],
    ['/metamodel/viewpoints', {}, false],
    ['/lineage', { start: '4' }, true],
    ['/lineage', { start: '4', depth: '2' }, false],
  ])('%s %j is %s', (path, query, expected) => {
    expect(namesOnlyKey({ path, query })).toBe(expected)
  })
})

describe('opening', () => {
  it('opens the first page, a second one beside the active one, and activates an open page instead of a second tab', () => {
    let state = open(emptyState(), '/catalogs')
    expect(addresses(state)).toEqual(['/catalogs'])
    state = open(state, '/dashboards')
    state = open(state, '/diagrams')
    expect(addresses(state)).toEqual(['/catalogs', '/dashboards', '/diagrams'])
    state = open(state, '/dashboards')
    expect(addresses(state)).toEqual(['/catalogs', '/dashboards', '/diagrams'])
    expect(activeTab(state)?.address).toBe('/dashboards')
  })

  it('opens beside the active tab, not at the end', () => {
    let state = open(open(open(emptyState(), '/a'), '/b'), '/c')
    state = activateTab(state, state.tabs[0]!.id, ++clock)
    state = open(state, '/d')
    expect(addresses(state)).toEqual(['/a', '/d', '/b', '/c'])
  })

  it('takes the new address of an open page and keeps its place', () => {
    let state = open(open(emptyState(), '/catalogs/1'), '/catalogs/2')
    state = openTab(state, { key: '/catalogs/1', address: '/catalogs/1?filter=x' }, ++clock)
    expect(addresses(state)).toEqual(['/catalogs/1?filter=x', '/catalogs/2'])
  })

  it('does not activate when told so', () => {
    let state = open(emptyState(), '/a')
    state = open(state, '/b', { activate: false })
    expect(addresses(state)).toEqual(['/a', '/b'])
    expect(activeTab(state)?.address).toBe('/a')
  })

  it('keeps 200 tabs open and closes none by itself', () => {
    let state = emptyState()
    for (let at = 0; at < 200; at++) state = open(state, `/catalogs/${at}`)
    expect(state.tabs).toHaveLength(200)
    expect(activeTab(state)?.address).toBe('/catalogs/199')
  })
})

describe('closing', () => {
  it('activates the tab used last on the side', () => {
    let state = open(open(open(emptyState(), '/a'), '/b'), '/c')
    state = activateTab(state, state.tabs[0]!.id, ++clock)
    state = activateTab(state, state.tabs[2]!.id, ++clock)
    state = closeTab(state, state.tabs[2]!.id, ++clock, START)
    expect(activeTab(state)?.address).toBe('/a')
  })

  it('closing an inactive tab keeps the active one', () => {
    let state = open(open(emptyState(), '/a'), '/b')
    state = closeTab(state, state.tabs[0]!.id, ++clock, START)
    expect(addresses(state)).toEqual(['/b'])
    expect(activeTab(state)?.address).toBe('/b')
  })

  it('opens the start page when the last tab closes, and keeps the start page when it is the only one', () => {
    let state = open(emptyState(), '/a')
    state = closeTab(state, state.tabs[0]!.id, ++clock, START)
    expect(addresses(state)).toEqual(['/'])
    expect(isLastStart(state, state.tabs[0]!.id)).toBe(true)
    expect(closeTab(state, state.tabs[0]!.id, ++clock, START)).toBe(state)
  })

  it('the start page closes when it is not the only tab', () => {
    let state = open(open(emptyState(), '/'), '/a')
    state = closeTab(state, state.tabs[0]!.id, ++clock, START)
    expect(addresses(state)).toEqual(['/a'])
  })

  it('closes the given tabs and keeps the one named', () => {
    let state = open(open(open(emptyState(), '/a'), '/b'), '/c')
    const [a, b, c] = state.tabs.map((tab) => tab.id)
    state = closeTabs(state, new Set([a!, c!]), b!)
    expect(addresses(state)).toEqual(['/b'])
    expect(activeTab(state)?.address).toBe('/b')
  })

  it('a tab that is asked about stays: only the given ones close', () => {
    let state = open(open(open(emptyState(), '/a'), '/b'), '/c')
    const [a, b, c] = state.tabs.map((tab) => tab.id)
    state = closeTabs(state, new Set([a!]), c!)
    expect(addresses(state)).toEqual(['/b', '/c'])
    expect(b).toBeDefined()
  })
})

describe('two sides', () => {
  const three = () => open(open(open(emptyState(), '/a'), '/b'), '/c')

  it('moves a tab to the other side and back; the last tab of a side removes it', () => {
    let state = three()
    const b = state.tabs[1]!.id
    state = moveTab(state, b, 1, undefined, ++clock)
    expect(tabsOf(state, 1).map((tab) => tab.address)).toEqual(['/b'])
    expect(state.activeSide).toBe(1)
    state = moveTab(state, b, 0, undefined, ++clock)
    expect(tabsOf(state, 1)).toHaveLength(0)
    expect(state.activeSide).toBe(0)
  })

  it('opens pages on the active side', () => {
    let state = moveTab(three(), three().tabs[0]!.id, 1)
    state = three()
    state = moveTab(state, state.tabs[0]!.id, 1, undefined, ++clock)
    state = open(state, '/d')
    expect(tabsOf(state, 1).map((tab) => tab.address)).toContain('/d')
  })

  it('moves to an index among the tabs of the side', () => {
    let state = three()
    state = moveTab(state, state.tabs[0]!.id, 1, undefined, ++clock)
    state = moveTab(state, state.tabs.find((tab) => tab.address === '/b')!.id, 1, 0, ++clock)
    expect(tabsOf(state, 1).map((tab) => tab.address)).toEqual(['/b', '/a'])
  })

  // the marker of a drop says "before the tab at index N" in the bar as shown, with the dragged tab still in it
  it.each(
    ['/a', '/b', '/c'].flatMap((from) => [0, 1, 2, 3].map((index) => [from, index] as const)),
  )('drops %s at the position %i of a bar of three', (from, index) => {
    const state = three()
    const order = ['/a', '/b', '/c']
    const expected = order.filter((address) => address !== from)
    // "before position index" in the shown list = before the tab that stood there, or at the end
    const before = order[index]
    const at = before === undefined || before === from ? undefined : expected.indexOf(before)
    const wanted = before === from ? order : at === undefined ? [...expected, from] : [...expected.slice(0, at), from, ...expected.slice(at)]
    const moved = moveTab(state, state.tabs.find((tab) => tab.address === from)!.id, 0, index, ++clock)
    expect(addresses(moved)).toEqual(wanted)
  })

  it('A dropped before C leaves A between B and C', () => {
    const state = three()
    expect(addresses(moveTab(state, state.tabs[0]!.id, 0, 2, ++clock))).toEqual(['/b', '/a', '/c'])
  })

  it('moves nothing with one tab in all', () => {
    const state = open(emptyState(), '/a')
    expect(moveTab(state, state.tabs[0]!.id, 1)).toBe(state)
  })

  it('shows the tabs of both sides as one bar, left first', () => {
    let state = three()
    state = moveTab(state, state.tabs[0]!.id, 1, undefined, ++clock)
    expect(mergedOrder(state).map((tab) => tab.address)).toEqual(['/b', '/c', '/a'])
  })
})

describe('the border (design D5)', () => {
  it.each([
    [719, false],
    [720, true],
    [1000, true],
    [0, false],
  ])('a work area of %d px shows two sides: %s', (width, split) => {
    expect(canSplit(width)).toBe(split)
  })

  it.each([
    // [ratio, width, expected left width]
    [0.5, 1000, 500],
    [0.1, 1000, SIDE_MIN],
    [0.9, 1000, 1000 - SIDE_MIN],
    [360 / 1000, 1000, 360],
    [359 / 1000, 1000, 360],
    [641 / 1000, 1000, 640],
    [642 / 1000, 1000, 640],
  ])('ratio %f in 1000 px gives a left side of %d px (last valid value accepted, first invalid refused)', (ratio, width, left) => {
    expect(Math.round(clampRatio(ratio, width) * width)).toBe(left)
  })

  it('takes the default ratio in a narrow work area or for a value that is no number', () => {
    expect(clampRatio(0.9, 700)).toBe(0.5)
    expect(clampRatio(Number.NaN, 1000)).toBe(0.5)
  })
})
