import ui from '@nuxt/ui/vue-plugin'
import { mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import SpellSuggestionPanel from './SpellSuggestionPanel.vue'

// spec platform/spell-checking "Spell checking in text fields" (design D4 of us-082-spell-checking-text-fields): the panel

function panel(state: { message?: string; suggestions: string[] }, allowed?: (suggestion: string) => boolean) {
  const ignore = vi.fn()
  const wrapper = mount(SpellSuggestionPanel, {
    props: { state: { category: 'spelling', message: state.message ?? 'Tippfehler', suggestions: state.suggestions, ignore }, allowed },
    global: { plugins: [ui] },
    attachTo: document.body,
  })
  return { wrapper, ignore }
}

describe('SpellSuggestionPanel', () => {
  it('shows message and suggestion holding HTML as text', () => {
    const { wrapper } = panel({ message: '<b>x</b>', suggestions: ['<b>x</b>'] })
    expect(wrapper.get('[data-testid="spell-message"]').text()).toBe('<b>x</b>')
    expect(wrapper.get('[data-testid="spell-suggestion"]').text()).toBe('<b>x</b>')
    expect(wrapper.find('b').exists()).toBe(false)
    wrapper.unmount()
  })

  it('shows "No suggestions" for 0 and 5 buttons for 5 suggestions', () => {
    const none = panel({ suggestions: [] })
    expect(none.wrapper.find('[data-testid="spell-no-suggestion"]').exists()).toBe(true)
    expect(none.wrapper.findAll('[data-testid="spell-suggestion"]')).toHaveLength(0)
    none.wrapper.unmount()
    const five = panel({ suggestions: ['a', 'b', 'c', 'd', 'e'] })
    expect(five.wrapper.findAll('[data-testid="spell-suggestion"]')).toHaveLength(5)
    expect(five.wrapper.find('[data-testid="spell-no-suggestion"]').exists()).toBe(false)
    five.wrapper.unmount()
  })

  it('emits apply for a suggestion, ignores on "Ignore" and closes on Escape', async () => {
    const { wrapper, ignore } = panel({ suggestions: ['Fehler'] })
    await wrapper.get('[data-testid="spell-suggestion"]').trigger('click')
    expect(wrapper.emitted('apply')).toEqual([['Fehler']])
    await wrapper.get('[data-testid="spell-ignore"]').trigger('click')
    expect(ignore).toHaveBeenCalledOnce()
    await wrapper.get('[data-testid="spell-popover"]').trigger('keydown', { key: 'Escape' })
    expect(wrapper.emitted('close')).toHaveLength(1)
    wrapper.unmount()
  })

  it('disables a suggestion that is not allowed and moves the focus to the first button', async () => {
    const { wrapper } = panel({ suggestions: ['ok', 'zu lang'] }, (suggestion) => suggestion === 'ok')
    const buttons = wrapper.findAll('[data-testid="spell-suggestion"]')
    expect(buttons[0]!.attributes('disabled')).toBeUndefined()
    expect(buttons[1]!.attributes('disabled')).toBeDefined()
    wrapper.vm.focusFirst()
    expect(document.activeElement).toBe(buttons[0]!.element)
    wrapper.unmount()
  })
})
