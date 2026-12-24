import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { ROLES, VISIBILITY_IDS, visibilityApi } from '../../../test/visibility'
import { unsavedTab } from '../../../test/unsavedTab'
import HistoryVisibilitySection from './HistoryVisibilitySection.vue'

// spec metamodel/history-visibility "Section \"Change history\" on the page \"Property
// visibility\"" (design D5 of us-098-entity-history)

const METATYPES = [
  { id: VISIBILITY_IDS.application, name: 'Application Component' },
  { id: VISIBILITY_IDS.actor, name: 'Business Actor' },
]

const mounted: VueWrapper[] = []

let tab = unsavedTab()

async function mountSection(options: Parameters<typeof visibilityApi>[0] = {}) {
  tab = unsavedTab()
  const api = visibilityApi(options)
  const wrapper = mount(HistoryVisibilitySection, {
    props: { roles: ROLES, metatypes: METATYPES, fetchFn: api.fetch },
    global: { plugins: [ui], provide: tab.provide },
    attachTo: document.body,
  })
  mounted.push(wrapper)
  await flushPromises()
  return { wrapper, api }
}

function mode(wrapper: VueWrapper, role: string): string | undefined {
  const checked = wrapper.find(`[data-testid="history-visibility-mode-${role}"] [aria-checked="true"], [data-testid="history-visibility-mode-${role}"] [data-state="checked"]`)
  return checked.exists() ? (checked.attributes('value') ?? checked.element.closest('[value]')?.getAttribute('value') ?? undefined) : undefined
}

async function choose(wrapper: VueWrapper, role: string, value: string) {
  ;(wrapper.element.querySelector(`[data-testid="history-visibility-mode-${role}"] [value="${value}"]`) as HTMLElement).click()
  await flushPromises()
}

describe('HistoryVisibilitySection', () => {
  afterEach(() => {
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  })

  // design D6 of us-173-work-area-tabs: the tab asks before it closes while the section holds an unsaved choice
  it('is dirty after a change, clean when the stored value is set back, and clean after saving', async () => {
    const { wrapper, api } = await mountSection()
    const role = ROLES[0]!.id
    const stored = mode(wrapper, role)!
    expect(tab.dirty()).toBe(false)
    await choose(wrapper, role, stored === 'hide' ? 'show' : 'hide')
    expect(tab.dirty()).toBe(true)
    expect(tab.names()).toEqual(['History visibility'])
    await choose(wrapper, role, stored)
    expect(tab.dirty()).toBe(false)
    await choose(wrapper, role, stored === 'hide' ? 'show' : 'hide')
    await wrapper.get('[data-testid="history-visibility-save"]').trigger('click')
    await flushPromises()
    expect(api.historyPuts.length).toBe(1)
    expect(tab.dirty()).toBe(false)
  })

  // spec platform/optimistic-locking "Version after a change", "Conflict on the screen"
  it('sends the version read, shows the notice for a 412, keeps the draft and sends the current version after "Reload"', async () => {
    const { wrapper, api } = await mountSection({ staleOn: 'history' })
    await choose(wrapper, ROLES[0]!.id, 'hide')
    await wrapper.get('[data-testid="history-visibility-save"]').trigger('click')
    await flushPromises()
    expect(api.ifMatches).toEqual([{ resource: 'history', header: '"6"' }])
    expect(wrapper.find('[data-testid="stale-version-notice"]').exists()).toBe(true)
    expect(api.historyPuts).toEqual([])
    expect(mode(wrapper, ROLES[0]!.id)).toBe('hide')

    await wrapper.get('[data-testid="stale-version-reload"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-testid="stale-version-notice"]').exists()).toBe(false)
    await choose(wrapper, ROLES[0]!.id, 'hide')
    await wrapper.get('[data-testid="history-visibility-save"]').trigger('click')
    await flushPromises()
    expect(api.ifMatches.at(-1)).toEqual({ resource: 'history', header: '"7"' })
    expect(api.historyPuts).toHaveLength(1)
  })

  it('shows the generic error for a 428', async () => {
    const { wrapper } = await mountSection({ answer428: true })
    await choose(wrapper, ROLES[0]!.id, 'hide')
    await wrapper.get('[data-testid="history-visibility-save"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-testid="stale-version-notice"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="history-visibility-failure"]').exists()).toBe(true)
  })

  it('shows every role as "Restricted" for a metatype without entries', async () => {
    const { wrapper } = await mountSection()
    for (const role of ROLES) {
      expect(mode(wrapper, role.id)).toBe('show-restricted')
    }
    expect(wrapper.text()).toContain('the more open setting applies')
    expect(wrapper.text()).toContain('Values are never shown')
  })

  it('shows a stored entry as "Hidden" for its metatype only', async () => {
    const { wrapper } = await mountSection({ historyVisibility: [{ roleId: 'viewer', metatypeId: VISIBILITY_IDS.actor, mode: 'hide' }] })
    expect(mode(wrapper, 'viewer')).toBe('show-restricted')
    wrapper.getComponent({ name: 'Select' }).vm.$emit('update:modelValue', VISIBILITY_IDS.actor)
    await flushPromises()
    expect(mode(wrapper, 'viewer')).toBe('hide')
  })

  it('saves only the changed role with one PUT', async () => {
    const { wrapper, api } = await mountSection()
    expect(wrapper.get('[data-testid="history-visibility-save"]').attributes('disabled')).toBeDefined()
    await choose(wrapper, 'viewer', 'hide')
    expect(wrapper.get('[data-testid="history-visibility-save"]').attributes('disabled')).toBeUndefined()
    await wrapper.get('[data-testid="history-visibility-save"]').trigger('click')
    await flushPromises()
    expect(api.historyPuts).toEqual([[{ roleId: 'viewer', metatypeId: VISIBILITY_IDS.application, mode: 'hide' }]])
    expect(wrapper.find('[data-testid="history-visibility-saved"]').exists()).toBe(true)
    expect(mode(wrapper, 'viewer')).toBe('hide')
    // nothing changed since saving
    expect(wrapper.get('[data-testid="history-visibility-save"]').attributes('disabled')).toBeDefined()
  })

  it('shows a rejected entry at its row', async () => {
    const { wrapper } = await mountSection({ rejectHistory: ['entries[0].roleId'] })
    await choose(wrapper, 'auditor', 'hide')
    await wrapper.get('[data-testid="history-visibility-save"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-testid="history-visibility-auditor"]').text()).toContain('This entry was rejected.')
    expect(wrapper.get('[data-testid="history-visibility-viewer"]').text()).not.toContain('This entry was rejected.')
    expect(wrapper.find('[data-testid="history-visibility-failure"]').exists()).toBe(true)
  })
})
