import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import { createMemoryHistory, createRouter, type Router } from 'vue-router'
import DiagramPage from '../../features/diagram/pages/DiagramPage.vue'
import DiagramsPage from '../../features/diagram/pages/DiagramsPage.vue'
import type { Me } from '../../shared/api/session'
import { clearBrowser, clearTree } from '../../shared/state/navigation'
import { clearSelection } from '../../shared/state/selection'
import { session } from '../../shared/state/session'
import { editingSession } from '../../test/collaboration'
import { diagram, diagramApi, ME_DIAGRAM_WRITER, shape } from '../../test/diagrams'
import { navigationApi } from '../../test/navigation'
import MainWindow from '../MainWindow.vue'
import { tabsController } from './tabController'

// design D2 of us-173-work-area-tabs, "pages that have ended", with the real page of a diagram and a second diagram open beside it (task 2.4)
const FIRST = diagram().id
const SECOND = 'a1000000-0000-4000-8000-000000000002'
let router: Router
let wrapper: VueWrapper | undefined
const addresses = () => tabsController(router).state.value.tabs.map((tab) => tab.address)
const pageOf = (path: string) => {
  const id = tabsController(router).state.value.tabs.find((tab) => tab.address === path)!.id
  return document.getElementById(`tabpanel-${id}`)!
}

async function start(paths: string[]) {
  sessionStorage.clear()
  const api = diagramApi({ me: ME_DIAGRAM_WRITER, diagrams: [diagram(), diagram({ id: SECOND, name: 'Second Diagram' })], shapes: [shape()] })
  const component = { template: '<div />' }
  router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/', component },
      { path: '/diagrams', component: DiagramsPage, props: { fetchFn: api } },
      { path: '/diagrams/:id', component: DiagramPage, props: (route) => ({ id: route.params.id, fetchFn: api, startSession: () => editingSession() }) },
      { path: '/login', component },
    ],
  })
  session.me = ME_DIAGRAM_WRITER as unknown as Me
  session.loaded = true
  await router.push(paths[0]!)
  wrapper = mount(MainWindow, { props: { fetchFn: navigationApi({ fallback: api }) }, global: { plugins: [ui, router] }, attachTo: document.body })
  await flushPromises()
  for (const path of paths.slice(1)) {
    await router.push(path)
    await flushPromises()
  }
  await flushPromises()
}

afterEach(() => {
  tabsController(router).dispose()
  wrapper?.unmount()
  document.body.innerHTML = ''
  sessionStorage.clear()
  clearBrowser()
  clearTree()
  clearSelection()
  session.me = undefined
})

describe('a deleted diagram', () => {
  it.each([
    ['the list is not open: its tab shows the list', [`/diagrams/${SECOND}`, `/diagrams/${FIRST}`], [`/diagrams/${SECOND}`, '/diagrams']],
    ['the list is open: the ended tab closes', ['/diagrams', `/diagrams/${SECOND}`, `/diagrams/${FIRST}`], ['/diagrams', `/diagrams/${SECOND}`]],
  ])('leaves no tab of its own and the other diagram as it is; %s', async (_name, paths, left) => {
    await start(paths)
    const title = (path: string) => pageOf(path).querySelector('[data-testid="diagram-title"]')?.textContent
    expect(title(`/diagrams/${FIRST}`)).toBe('Order to Cash')
    expect(title(`/diagrams/${SECOND}`)).toBe('Second Diagram')
    pageOf(`/diagrams/${FIRST}`).querySelector<HTMLElement>('[data-testid="diagram-delete"]')!.click()
    await flushPromises()
    document.querySelector<HTMLElement>('[data-testid="diagram-delete-confirm"]')!.click()
    await vi.waitFor(() => expect(addresses()).toEqual(left))
    expect(router.currentRoute.value.path).toBe('/diagrams')
    expect(title(`/diagrams/${SECOND}`)).toBe('Second Diagram')
  })
})
