import ui from '@nuxt/ui/vue-plugin'
import { mount } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { nextTick } from 'vue'
import { live } from './live'
import LiveStatus from './LiveStatus.vue'

afterEach(() => (live.interrupted = false))

describe('LiveStatus', () => {
  it('takes no space in the page until the notice is shown, and keeps the live region', async () => {
    const wrapper = mount(LiveStatus, { props: { announcement: 'Updated: one change' }, global: { plugins: [ui] } })
    expect(wrapper.classes()).toContain('sr-only')
    expect(wrapper.get('[data-testid="live-announcement"]').text()).toBe('Updated: one change')
    live.interrupted = true
    await nextTick()
    expect(wrapper.classes()).not.toContain('sr-only')
    expect(wrapper.find('[data-testid="live-interrupted"]').exists()).toBe(true)
  })
})
