import { afterEach, describe, expect, it } from 'vitest'
import type { BrowserItem } from '../api/navigation'
import { DASHBOARD_LIST, dashboardItem, folder, ROOT_ID } from '../../test/navigation'
import { browser, clearBrowser, clearTree, navigation, renameInNavigation, showTree } from './navigation'

// spec navigation/solution-browser "Rename in the properties panel" (US-174 AC7, US-176): the explorer shows a new name at once
const [IT_COSTS, RUN_COSTS] = DASHBOARD_LIST

const entry = (id: string, name: string, kind: BrowserItem['kind'] = 'dashboard'): BrowserItem => ({
  kind,
  id,
  name,
  metatypeAbbreviation: null,
  entityId: null,
  solutionId: null,
  deltaType: null,
  notation: null,
  childCount: 0,
  structuringAid: false,
  version: 0,
})

function show() {
  showTree(folder(ROOT_ID, 'Repository', null, [], [folder('f1000000-0000-4000-8000-000000000001', 'Finance', ROOT_ID, [dashboardItem('f2000000-0000-4000-8000-000000000001', IT_COSTS!), dashboardItem('f2000000-0000-4000-8000-000000000002', RUN_COSTS!)])]))
  browser.categories['current-state:dashboards'] = { items: [entry(IT_COSTS!.id, 'IT Costs'), entry(RUN_COSTS!.id, 'Run Costs')], total: 2, page: 0, loading: false, failed: false, loaded: true }
}

afterEach(() => {
  clearTree()
  clearBrowser()
})

describe('renameInNavigation', () => {
  it('renames the dashboard in the tree and in the browser, and only that one', () => {
    show()
    renameInNavigation('dashboard', IT_COSTS!.id, 'Costs of IT')
    expect(navigation.tree!.children[0]!.items.map((item) => item.name)).toEqual(['Costs of IT', 'Run Costs'])
    expect(browser.categories['current-state:dashboards']!.items.map((item) => item.name)).toEqual(['Costs of IT', 'Run Costs'])
  })

  it('does not rename an object of another kind that has the same ID', () => {
    show()
    browser.categories['current-state:diagrams'] = { items: [entry(IT_COSTS!.id, 'Diagram', 'diagram')], total: 1, page: 0, loading: false, failed: false, loaded: true }
    renameInNavigation('dashboard', IT_COSTS!.id, 'Costs of IT')
    expect(browser.categories['current-state:diagrams']!.items[0]!.name).toBe('Diagram')
  })

  it('does nothing without a tree and without a browser', () => {
    expect(() => renameInNavigation('dashboard', IT_COSTS!.id, 'Costs of IT')).not.toThrow()
  })
})
