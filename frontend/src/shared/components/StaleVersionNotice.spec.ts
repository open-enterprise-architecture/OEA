import ui from '@nuxt/ui/vue-plugin'
import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import { i18n } from '../../i18n'
import StaleVersionNotice from './StaleVersionNotice.vue'

// spec platform/optimistic-locking "Conflict on the screen": the notice says that someone else changed the resource and
// offers to reload it; the page decides what "Reload" does.
describe('StaleVersionNotice', () => {
  it('says that someone else changed the resource and offers "Reload"', () => {
    const wrapper = mount(StaleVersionNotice, { global: { plugins: [ui, i18n] } })
    expect(wrapper.get('[data-testid="stale-version-notice"]').text()).toContain('Changed by someone else meanwhile')
    expect(wrapper.get('[data-testid="stale-version-reload"]').text()).toBe('Reload')
  })

  it('announces itself as an alert', () => {
    const wrapper = mount(StaleVersionNotice, { global: { plugins: [ui, i18n] } })
    expect(wrapper.get('[data-testid="stale-version-notice"]').attributes('role')).toBe('alert')
  })

  it('emits "reload" once per click of the button, and nothing else', async () => {
    const wrapper = mount(StaleVersionNotice, { global: { plugins: [ui, i18n] } })
    expect(wrapper.emitted('reload')).toBeUndefined()
    await wrapper.get('[data-testid="stale-version-reload"]').trigger('click')
    expect(wrapper.emitted('reload')).toHaveLength(1)
    await wrapper.get('[data-testid="stale-version-reload"]').trigger('click')
    expect(wrapper.emitted('reload')).toHaveLength(2)
    expect(Object.keys(wrapper.emitted())).not.toContain('close')
  })
})
