import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it } from 'vitest'
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { setLanguage } from '../../../i18n'
import type { Participant, SessionStatus } from '../collab/session'
import DiagramParticipants from './DiagramParticipants.vue'

const mounted: VueWrapper[] = []

function people(count: number): Participant[] {
  return Array.from({ length: count }, (_, index) => ({
    participantId: `p-${index}`,
    personId: index + 1,
    displayName: index === 0 ? 'Kurt Keller' : `Person ${index}`,
    colour: index % 12,
  }))
}

async function participants(list: Participant[], status: SessionStatus = 'live', offline?: boolean) {
  const wrapper = mount(DiagramParticipants, { props: { participants: list, status, offline }, global: { plugins: [ui] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return wrapper
}

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  setLanguage('en')
})

// spec diagram/collaboration-session, "Display of presence" (US-161; design D8 of us-161-collaboration-presence)
describe('the participants in the header', () => {
  it.each([
    [1, 1, false],
    [5, 5, false],
    [6, 5, true],
    [7, 5, true],
  ])('with %i participants shows %i avatars and "+N" is %s', async (count, avatars, more) => {
    const wrapper = await participants(people(count))
    expect(wrapper.findAll('[role="img"]')).toHaveLength(avatars)
    expect(wrapper.find('[data-testid="participants-more"]').exists()).toBe(more)
    if (more) {
      expect(wrapper.get('[data-testid="participants-more"]').text()).toBe(`+${count - 5}`)
    }
  })

  it('shows no list without participants', async () => {
    const wrapper = await participants([])
    expect(wrapper.find('[data-testid="diagram-participants"]').exists()).toBe(false)
  })

  it('names the list with the number of participants and every avatar with the display name, the own one first with "(you)"', async () => {
    const wrapper = await participants(people(3))
    expect(wrapper.get('[role="list"]').attributes('aria-label')).toBe('Participants (3)')
    const names = wrapper.findAll('[role="img"]').map((avatar) => avatar.attributes('aria-label'))
    expect(names).toEqual(['Kurt Keller (you)', 'Person 1', 'Person 2'])
    expect(wrapper.findAll('[role="img"]')[0].attributes('title')).toBe('Kurt Keller (you)')
    expect(wrapper.findAll('[role="img"]')[0].text()).toBe('KK')
  })

  it('draws the avatar in the color of the participant', async () => {
    const wrapper = await participants(people(2))
    expect(wrapper.get('[data-testid="participant-p-1"]').attributes('style')).toContain('var(--oea-collab-2)')
  })

  it('opens the list of all names behind "+N" with the keyboard', async () => {
    const wrapper = await participants(people(7))
    const more = wrapper.get('[data-testid="participants-more"]')
    expect(more.attributes('aria-label')).toBe('+2 more participants')
    await more.trigger('keydown', { key: 'Enter' })
    await more.trigger('click')
    await flushPromises()
    const all = document.body.querySelector('[data-testid="participants-all"]')
    expect(all).not.toBeNull()
    const names = Array.from(all!.querySelectorAll('li')).map((item) => item.textContent?.replace(/\s+/g, ' ').trim())
    expect(names).toHaveLength(7)
    expect(names[0]).toContain('Kurt Keller (you)')
    expect(names[6]).toContain('Person 6')
    expect((more.element as HTMLButtonElement).tagName).toBe('BUTTON')
  })

  it.each([
    ['connecting', ''],
    ['live', 'Live'],
    ['reconnecting', 'Reconnecting…'],
    ['session-ended', 'Your session has ended.'],
    ['withdrawn', 'Access to this diagram was withdrawn.'],
    ['deleted', 'This diagram was deleted.'],
    ['full', 'This diagram is full (50 participants).'],
    ['unavailable', 'Live collaboration is not available.'],
  ] as [SessionStatus, string][])('shows the state %s in the status region as "%s"', async (status, text) => {
    const wrapper = await participants(people(2), status)
    expect(wrapper.get('[role="status"]').text()).toBe(text)
  })

  it('shows the status in German', async () => {
    setLanguage('de')
    const wrapper = await participants(people(2), 'withdrawn')
    expect(wrapper.get('[role="status"]').text()).toBe('Der Zugriff auf dieses Diagramm wurde entzogen.')
    expect(wrapper.get('[role="list"]').attributes('aria-label')).toBe('Teilnehmende (2)')
  })
})

// WCAG 1.4.11 (3:1 for pointers and outlines against the canvas) and 1.4.3 (4.5:1 for the name on the color)
describe('the participant colors', () => {
  // vitest does not process CSS imports: read the token file from the project root (npm runs the specs there)
  const css = readFileSync(resolve(process.cwd(), 'src/design-tokens/colors.css'), 'utf8')
  // Nuxt UI: --ui-bg and --ui-text-inverted (white in light mode, neutral-900 = slate-900 in dark mode)
  const modes = {
    light: { block: /:root:not\(\.dark\)\s*\{([^}]*--oea-collab-1:[^}]*)\}/, canvas: '#ffffff', label: '#ffffff' },
    dark: { block: /\.dark\s*\{([^}]*--oea-collab-1:[^}]*)\}/, canvas: '#0f172a', label: '#0f172a' },
  }

  function luminance(hex: string): number {
    const channel = (offset: number) => {
      const value = Number.parseInt(hex.slice(offset, offset + 2), 16) / 255
      return value <= 0.03928 ? value / 12.92 : ((value + 0.055) / 1.055) ** 2.4
    }
    return 0.2126 * channel(1) + 0.7152 * channel(3) + 0.0722 * channel(5)
  }

  function contrast(a: string, b: string): number {
    const [high, low] = [luminance(a), luminance(b)].sort((x, y) => y - x)
    return (high + 0.05) / (low + 0.05)
  }

  function tokens(mode: keyof typeof modes): string[] {
    const body = css.match(modes[mode].block)?.[1] ?? ''
    return Array.from({ length: 12 }, (_, index) => body.match(new RegExp(`--oea-collab-${index + 1}:\\s*(#[0-9a-fA-F]{6})`))?.[1] ?? '')
  }

  it.each(['light', 'dark'] as const)('defines 12 distinct colors for %s mode', (mode) => {
    const colours = tokens(mode)
    expect(colours.every((colour) => /^#[0-9a-f]{6}$/i.test(colour))).toBe(true)
    expect(new Set(colours).size).toBe(12)
  })

  it.each(['light', 'dark'] as const)('reach 3:1 against the canvas and 4.5:1 for the label text in %s mode', (mode) => {
    for (const [index, colour] of tokens(mode).entries()) {
      expect(contrast(colour, modes[mode].canvas), `--oea-collab-${index + 1} on the canvas`).toBeGreaterThanOrEqual(3)
      expect(contrast(colour, modes[mode].label), `label on --oea-collab-${index + 1}`).toBeGreaterThanOrEqual(4.5)
    }
  })

  // US-164: an editor keeps editing while the connection is lost; a reader keeps "Reconnecting…"
  it.each([
    ['reconnecting', true, 'Offline'],
    ['unavailable', true, 'Offline'],
    ['full', true, 'Offline'],
    ['reconnecting', false, 'Reconnecting…'],
    ['unavailable', false, 'Live collaboration is not available.'],
    ['live', true, 'Live'],
    ['withdrawn', true, 'Access to this diagram was withdrawn.'],
    ['deleted', true, 'This diagram was deleted.'],
  ] as [SessionStatus, boolean, string][])('shows %s with offline=%s as "%s"', async (status, offline, text) => {
    const wrapper = await participants(people(2), status, offline)
    expect(wrapper.get('[role="status"]').text()).toBe(text)
  })

  it('shows "Offline" in German as "Offline"', async () => {
    setLanguage('de')
    const wrapper = await participants(people(2), 'reconnecting', true)
    expect(wrapper.get('[role="status"]').text()).toBe('Offline')
  })
})
