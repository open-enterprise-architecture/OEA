import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { setLanguage } from '../../i18n'
import PresenceParticipants from './PresenceParticipants.vue'
import type { PresencePerson } from './presenceClient'

const mounted: VueWrapper[] = []

function people(others: number): PresencePerson[] {
  return [
    { key: 'person:0', personId: 0, displayName: 'Kurt Keller', colour: 0, focus: null, self: true },
    ...Array.from({ length: others }, (_, index) => ({
      key: `person:${index + 1}`,
      personId: index + 1,
      displayName: `Person ${index + 1}`,
      colour: (index + 1) % 12,
      focus: null,
      self: false,
    })),
  ]
}

async function show(list: PresencePerson[]) {
  const wrapper = mount(PresenceParticipants, { props: { people: list }, global: { plugins: [ui] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return wrapper
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  setLanguage('en')
})

// spec platform/presence, "Display of presence" (US-168 AC1; design D8)
describe('the participants of an object', () => {
  it('shows nothing alone, so an empty list changes no layout', async () => {
    const wrapper = await show(people(0))
    expect(wrapper.html()).toBe('<!--v-if-->')
    expect((await show([])).html()).toBe('<!--v-if-->')
  })

  it.each([
    [1, 1, false],
    [5, 5, false],
    [6, 5, true],
    [7, 5, true],
  ])('shows %i others as %i avatars and "+N" is %s', async (others, avatars, more) => {
    const wrapper = await show(people(others))
    expect(wrapper.findAll('[data-testid^="presence-person"]')).toHaveLength(avatars)
    expect(wrapper.find('[data-testid="presence-more"]').exists()).toBe(more)
    if (more) expect(wrapper.find('[data-testid="presence-more"]').text()).toBe(`+${others - 5}`)
  })

  it('names every avatar so color is not the only carrier, in English and German', async () => {
    const wrapper = await show(people(2))
    expect(wrapper.find('[data-testid="presence-person:1"]').attributes('aria-label')).toBe('Person 1')
    expect(wrapper.find('ul').attributes('aria-label')).toBe('2 others are viewing this')
    setLanguage('de')
    await flushPromises()
    expect(wrapper.find('ul').attributes('aria-label')).toBe('2 weitere sehen sich dies an')
  })
})
