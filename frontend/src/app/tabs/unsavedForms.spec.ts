import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { createMemoryHistory, createRouter, RouterView } from 'vue-router'
import { session } from '../../shared/state/session'
import { TAB_CONTEXT, type UnsavedHandle } from '../../shared/workspace/tabContext'
import OverrideRolesPage from '../../features/access/pages/OverrideRolesPage.vue'
import SystemSettingsPage from '../../features/system/pages/SystemSettingsPage.vue'
import { backend, problem } from '../../test/systemSettings'
import { testRouter } from '../../test/router'
import { visibilityApi } from '../../test/visibility'

// design D6 of us-173-work-area-tabs, one behavior test per registered form: a change makes the tab dirty, the stored value set back
// makes it clean, and saved is clean. The tab is the real registry of the page; `dirty` is what the tab asks.
const mounted: VueWrapper[] = []
const handles: UnsavedHandle[] = []
const tab = { register: (handle: UnsavedHandle) => (handles.push(handle), () => handles.splice(handles.indexOf(handle), 1)), setTitle: () => undefined }
const dirty = () => handles.some((handle) => handle.dirty())
const names = () => handles.filter((handle) => handle.dirty()).flatMap((handle) => handle.names())

beforeEach(() => {
  handles.length = 0
  document.body.innerHTML = ''
  session.me = undefined
  session.loaded = false
})
afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  session.me = undefined
})

describe('the system settings, rendering section', () => {
  async function open() {
    const api = backend({ settings: { plantumlServerUrl: 'http://old:8080', allowedHosts: ['old'] } })
    const router = testRouter()
    await router.push('/')
    const wrapper = mount(SystemSettingsPage, { props: { fetchFn: api.fetch }, global: { plugins: [ui, router], provide: { [TAB_CONTEXT as symbol]: tab } }, attachTo: document.body })
    mounted.push(wrapper)
    await flushPromises()
    return { wrapper, api }
  }

  it('is clean at first, dirty after a change, clean when the stored value is set back, and clean after saving', async () => {
    const { wrapper, api } = await open()
    expect(dirty()).toBe(false)
    await wrapper.get('[data-testid="plantuml-url"]').setValue('http://typed:8080')
    expect(dirty()).toBe(true)
    expect(names()).toContain('Diagram rendering')
    await wrapper.get('[data-testid="plantuml-url"]').setValue('http://old:8080')
    expect(dirty()).toBe(false)
    await wrapper.get('[data-testid="plantuml-url"]').setValue('http://new:8080')
    expect(dirty()).toBe(true)
    await wrapper.get('[data-testid="settings-save"]').trigger('click')
    await flushPromises()
    expect(api.stored().plantumlServerUrl).toBe('http://new:8080')
    expect(dirty()).toBe(false)
  })

  it('stays dirty when the save is rejected', async () => {
    const api = backend({ settings: { plantumlServerUrl: 'http://old:8080', allowedHosts: ['old'] }, putProblem: problem(422, 'validation-failed', { invalidFields: ['plantumlServerUrl'] }) })
    const router = testRouter()
    await router.push('/')
    const wrapper = mount(SystemSettingsPage, { props: { fetchFn: api.fetch }, global: { plugins: [ui, router], provide: { [TAB_CONTEXT as symbol]: tab } }, attachTo: document.body })
    mounted.push(wrapper)
    await flushPromises()
    await wrapper.get('[data-testid="plantuml-url"]').setValue('http://bad')
    await wrapper.get('[data-testid="settings-save"]').trigger('click')
    await flushPromises()
    expect(dirty()).toBe(true)
  })
})

describe.each([
  {
    name: 'spell checking',
    names: 'Spell checking',
    options: { spell: { languageToolUrl: 'http://old:8010', allowedHosts: ['old'] } },
    change: async (wrapper: VueWrapper, value: string) => wrapper.get('[data-testid="spell-url"]').setValue(value),
    stored: 'http://old:8010',
    other: 'http://new:8010',
    save: 'spell-save',
    saved: (api: ReturnType<typeof backend>) => api.spellStored().languageToolUrl,
  },
  {
    name: 'collaboration versions',
    names: 'Collaboration versions',
    options: { versions: { idleMinutes: 2, maxMinutes: 15 } },
    change: async (wrapper: VueWrapper, value: string) => wrapper.get('[data-testid="collaboration-versions-idle"]').setValue(value),
    stored: '2',
    other: '3',
    save: 'collaboration-versions-save',
    saved: (api: ReturnType<typeof backend>) => String(api.versionsStored().idleMinutes),
  },
  {
    name: 'four-eyes approval',
    names: 'Four-eyes approval',
    options: { fourEyes: { enabled: false, timeoutDays: 7, pendingCount: 0 } },
    change: async (wrapper: VueWrapper, value: string) => wrapper.get('[data-testid="four-eyes-timeout"]').setValue(value),
    stored: '7',
    other: '9',
    save: 'four-eyes-save',
    saved: (api: ReturnType<typeof backend>) => String(api.fourEyesStored().timeoutDays),
  },
])('the system settings, section $name', (section) => {
  it('is dirty after a change, clean when the stored value is set back, and clean after saving', async () => {
    const api = backend(section.options as never)
    const router = testRouter()
    await router.push('/')
    const wrapper = mount(SystemSettingsPage, { props: { fetchFn: api.fetch }, global: { plugins: [ui, router], provide: { [TAB_CONTEXT as symbol]: tab } }, attachTo: document.body })
    mounted.push(wrapper)
    await flushPromises()
    expect(dirty()).toBe(false)
    await section.change(wrapper, section.other)
    expect(dirty()).toBe(true)
    expect(names()).toContain(section.names)
    await section.change(wrapper, section.stored)
    expect(dirty()).toBe(false)
    await section.change(wrapper, section.other)
    await wrapper.get(`[data-testid="${section.save}"]`).trigger('click')
    await flushPromises()
    expect(section.saved(api)).toBe(section.other)
    expect(dirty()).toBe(false)
  })
})

describe('the override roles', () => {
  it('is clean at first, dirty after choosing a role, clean when it is unchosen, and clean after saving', async () => {
    const api = visibilityApi({ customRoles: true })
    const placeholder = { template: '<div />' }
    const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/login', component: placeholder }, { path: '/admin/override-roles', component: OverrideRolesPage, props: { fetchFn: api.fetch } }] })
    await router.push('/admin/override-roles')
    const wrapper = mount(defineComponent({ render: () => h(RouterView) }), { global: { plugins: [ui, router], provide: { [TAB_CONTEXT as symbol]: tab } }, attachTo: document.body })
    mounted.push(wrapper)
    await flushPromises()
    const toggle = async () => {
      await wrapper.get('[data-testid="override-role-auditor"] button, button[data-testid="override-role-auditor"]').trigger('click')
      await flushPromises()
    }
    expect(dirty()).toBe(false)
    await toggle()
    expect(dirty()).toBe(true)
    expect(names()).toContain('Override roles')
    await toggle()
    expect(dirty()).toBe(false)
    await toggle()
    await wrapper.get('[data-testid="override-form"]').trigger('submit')
    await flushPromises()
    expect(dirty()).toBe(false)
  })
})
