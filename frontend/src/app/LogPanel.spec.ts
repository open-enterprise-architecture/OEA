import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { closeOverlay, layout, measureWindow, openOverlay, overlay, setBodyHeight, setLogCollapsed, setLogHeight, STORAGE_KEY } from '../shared/layout/panelLayout'
import { clearSelection } from '../shared/state/selection'
import { change, messageLogApi, problems } from '../test/messageLog'
import { testRouter } from '../test/router'
import LogPanel from './LogPanel.vue'

// spec platform/message-log "The log panel" (US-172 AC1, design D5 of us-172-message-log)
const mounted: VueWrapper[] = []

function setWindow(width: number) {
  Object.defineProperty(window, 'innerWidth', { value: width, configurable: true, writable: true })
  window.dispatchEvent(new Event('resize'))
  measureWindow()
}

async function mountLog(backend = messageLogApi({ problems: problems(60), changes: [change(0), change(1)] })) {
  const router = testRouter()
  await router.push('/catalogs')
  const wrapper = mount(LogPanel, { props: { fetchFn: backend.fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, backend }
}

const logRequests = (backend: ReturnType<typeof messageLogApi>) => backend.recorded.filter((entry) => /data-problems|recent-changes|metatypes/.test(entry.path))

beforeEach(() => {
  localStorage.clear()
  clearSelection()
  setLogHeight(200)
  setLogCollapsed(true)
  setBodyHeight(900)
  closeOverlay()
  setWindow(1280)
})

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  setWindow(1280)
})

describe('the log under the work area', () => {
  it('is collapsed at first: a strip of 36 px with the button to expand it, and nothing is read', async () => {
    const { wrapper, backend } = await mountLog()
    const panel = wrapper.get('[data-testid="panel-log"]')
    expect(panel.attributes('data-state')).toBe('collapsed')
    expect(panel.attributes('style')).toContain('height: 36px')
    const expand = wrapper.get('[data-testid="expand-log"]')
    expect(expand.attributes('aria-expanded')).toBe('false')
    expect(wrapper.find('[data-testid="resizer-log"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="validation-list"]').exists()).toBe(false)
    expect(logRequests(backend)).toEqual([])
  })

  it('opens at 200 px with the edge, reads the first page, and keeps its state on the device', async () => {
    const { wrapper, backend } = await mountLog()
    await wrapper.get('[data-testid="expand-log"]').trigger('click')
    await flushPromises()
    const panel = wrapper.get('[data-testid="panel-log"]')
    expect(panel.attributes('data-state')).toBe('open')
    expect(panel.attributes('style')).toContain('height: 200px')
    expect(wrapper.get('[data-testid="resizer-log"]').attributes('aria-orientation')).toBe('horizontal')
    expect(wrapper.findAll('[data-testid^="log-row-"]')).toHaveLength(50)
    expect(logRequests(backend).some((entry) => entry.path.startsWith('/api/v1/data-problems'))).toBe(true)
    expect(JSON.parse(localStorage.getItem(STORAGE_KEY)!).log).toEqual({ height: 200, collapsed: false })
    expect(document.activeElement).toBe(wrapper.get('[data-testid="collapse-log"]').element)
  })

  it('collapses again, keeps the height and reads nothing while collapsed', async () => {
    const { wrapper, backend } = await mountLog()
    await wrapper.get('[data-testid="expand-log"]').trigger('click')
    await flushPromises()
    setLogHeight(320)
    await wrapper.get('[data-testid="collapse-log"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-testid="panel-log"]').attributes('data-state')).toBe('collapsed')
    expect(layout.log.height).toBe(320)
    expect(wrapper.find('[data-testid="validation-list"]').exists()).toBe(false)
    const before = backend.recorded.length
    await flushPromises()
    expect(backend.recorded.length).toBe(before)
  })

  it('shows the height of the body minus the 240 px of the work area when the body is low, and the chosen one again after', async () => {
    setLogCollapsed(false)
    setLogHeight(300)
    setBodyHeight(480)
    const { wrapper } = await mountLog()
    expect(wrapper.get('[data-testid="panel-log"]').attributes('style')).toContain('height: 240px')
    setBodyHeight(900)
    await flushPromises()
    expect(wrapper.get('[data-testid="panel-log"]').attributes('style')).toContain('height: 300px')
    expect(layout.log.height).toBe(300)
  })

  it('switches between its two tabs with the arrow keys and reads the recent changes when they are shown', async () => {
    setLogCollapsed(false)
    const { wrapper, backend } = await mountLog()
    const tabs = wrapper.findAll('[role=tab]')
    expect(tabs.map((tab) => tab.text())).toEqual(['Validation', 'Recent changes'])
    expect(tabs.map((tab) => tab.attributes('tabindex'))).toEqual(['0', '-1'])
    await tabs[0]!.trigger('keydown', { key: 'ArrowRight' })
    await flushPromises()
    expect(wrapper.findAll('[role=tab]')[1]!.attributes('aria-selected')).toBe('true')
    expect(wrapper.findAll('[data-testid^="recent-row-"]')).toHaveLength(2)
    expect(backend.recorded.some((entry) => entry.path.startsWith('/api/v1/recent-changes'))).toBe(true)
  })
})

describe('the narrow window', () => {
  it.each([
    [1024, 'docked'],
    [1023, 'overlay'],
  ])('at %i px the log is %s', async (width, mode) => {
    setWindow(width)
    setLogCollapsed(false)
    openOverlay('log')
    const { wrapper } = await mountLog()
    expect(wrapper.get('[data-testid="panel-log"]').attributes('data-mode')).toBe(mode)
    expect(wrapper.find('[data-testid="resizer-log"]').exists()).toBe(mode === 'docked')
  })

  it('is closed until the overlay is opened, reads nothing meanwhile, and shares the overlay with the other panels', async () => {
    setWindow(900)
    setLogCollapsed(false)
    const { wrapper, backend } = await mountLog()
    expect(wrapper.get('[data-testid="log-frame"]').attributes('style')).toContain('display: none')
    expect(logRequests(backend)).toEqual([])
    openOverlay('log')
    await flushPromises()
    expect(wrapper.get('[data-testid="log-frame"]').attributes('style') ?? '').not.toContain('display: none')
    expect(wrapper.find('[data-testid="validation-list"]').exists()).toBe(true)
    openOverlay('explorer')
    await flushPromises()
    expect(overlay.value).toBe('explorer')
    expect(wrapper.get('[data-testid="log-frame"]').attributes('style')).toContain('display: none')
    expect(wrapper.find('[data-testid="validation-list"]').exists()).toBe(false)
  })

  it('closes with Escape and the button, and returns the focus to the menu bar button', async () => {
    setWindow(900)
    const button = document.createElement('button')
    button.dataset.testid = 'header-log'
    document.body.appendChild(button)
    const { wrapper } = await mountLog()
    openOverlay('log')
    await flushPromises()
    expect(document.activeElement).toBe(wrapper.get('[data-testid="close-log"]').element)
    await wrapper.get('[data-testid="panel-log"]').trigger('keydown', { key: 'Escape' })
    await flushPromises()
    expect(overlay.value).toBeUndefined()
    expect(document.activeElement).toBe(button)
    openOverlay('log')
    await flushPromises()
    await wrapper.get('[data-testid="close-log"]').trigger('click')
    expect(overlay.value).toBeUndefined()
  })

  it('ignores Escape while the log is docked', async () => {
    setLogCollapsed(false)
    const { wrapper } = await mountLog()
    openOverlay('log')
    await wrapper.get('[data-testid="panel-log"]').trigger('keydown', { key: 'Escape' })
    expect(overlay.value).toBe('log')
  })
})
