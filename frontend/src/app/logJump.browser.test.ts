import UApp from '@nuxt/ui/components/App.vue'
import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { page } from 'vitest/browser'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter } from 'vue-router'
import DiagramCanvas from '../features/diagram/components/DiagramCanvas.vue'
import { i18n, setLanguage } from '../i18n'
import type { Me } from '../shared/api/session'
import { measureWindow, reloadLayout, setLogCollapsed } from '../shared/layout/panelLayout'
import { clearSelection } from '../shared/state/selection'
import { session } from '../shared/state/session'
import '../style.css'
import { editingSession } from '../test/collaboration'
import { diagramApi, diagramView, ME_DIAGRAM_WRITER, METATYPE_COMPONENT, PROP_INVESTMENT, shape } from '../test/diagrams'
import { messageLogApi, problem } from '../test/messageLog'
import MainWindow from './MainWindow.vue'

// The jump from a row of the log to a diagram beside it with the real mouse (task 3.4 of us-172-message-log, REQ-223): the shape is
// selected and moved into view, the page stays, and the cursor is in the field of the details panel, in Chromium and in Firefox.
const FAR = 'd1000000-0000-4000-8000-000000000002'
const entity = (id: number, name: string) => ({ id, name, metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false })
let wrapper: VueWrapper | undefined

beforeEach(async () => {
  document.body.innerHTML = ''
  await page.viewport(1400, 900)
  localStorage.clear()
  measureWindow()
  reloadLayout()
  clearSelection()
  setLanguage('en')
  setLogCollapsed(false)
  session.me = ME_DIAGRAM_WRITER as unknown as Me
  session.loaded = true
})
afterEach(() => {
  wrapper?.unmount()
  wrapper = undefined
  clearSelection()
  document.body.innerHTML = ''
})

const inside = (selector: string, frame: string) => {
  const box = document.querySelector(selector)?.getBoundingClientRect()
  const around = document.querySelector(frame)!.getBoundingClientRect()
  return !!box && box.left >= around.left && box.right <= around.right && box.top >= around.top && box.bottom <= around.bottom
}

describe('a double click on a problem of an entity that a diagram beside the log draws', () => {
  it('moves the shape into view and puts the cursor in the field', async () => {
    const shapes = [shape({ entity: entity(12, 'SAP ERP'), x: 20, y: 20 }), shape({ id: FAR, entity: entity(13, 'Salesforce'), x: 3000, y: 2000 })]
    const view = diagramView(shapes)
    const { fetchFn } = messageLogApi({
      problems: [problem(0, { entityId: 13, entityName: 'Salesforce', field: PROP_INVESTMENT, label: 'Investment' })],
      metatypes: [{ id: METATYPE_COMPONENT, name: 'Application Component' }],
      fallback: diagramApi({ me: ME_DIAGRAM_WRITER, relaxed: true, shapes }),
    })
    const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/:all(.*)*', component: { render: () => h('div') } }] })
    await router.push('/diagrams/open')
    wrapper = mount(
      defineComponent({
        render: () =>
          h(UApp, null, () =>
            h(MainWindow, { fetchFn }, () => h(DiagramCanvas, { view, version: view.diagram.version, editable: true, fetchFn, presence: editingSession(), panelsInProperties: true })),
          ),
      }),
      { global: { plugins: [ui, i18n, router] }, attachTo: document.body },
    )
    await flushPromises()
    await expect.element(page.getByTestId('log-row-0')).toBeVisible()
    await expect.poll(() => document.querySelector(`[data-id="${FAR}"]`)).not.toBeNull()

    await page.getByTestId('log-row-0').dblClick()

    await expect.poll(() => document.activeElement?.closest('[data-field]')?.getAttribute('data-field')).toBe(PROP_INVESTMENT)
    expect(document.activeElement!.tagName).toBe('INPUT')
    await expect.poll(() => inside(`[data-id="${FAR}"]`, '[data-testid="canvas-surface"]')).toBe(true)
    expect(router.currentRoute.value.fullPath).toBe('/diagrams/open')
  })
})
