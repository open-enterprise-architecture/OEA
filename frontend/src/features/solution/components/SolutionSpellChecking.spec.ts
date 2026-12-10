import ui from '@nuxt/ui/vue-plugin'
import UModal from '@nuxt/ui/components/Modal.vue'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { defineComponent, h, ref } from 'vue'
import { setLanguage } from '../../../i18n'
import { session } from '../../../shared/state/session'
import type { RecordedRequest } from '../../../test/fetch'
import { APPLICATION, solutionApi } from '../../../test/solutions'
import { resetCapabilities } from '../../documentation/state/rendering/capabilities'
import SpellTextarea from '../../documentation/components/SpellTextarea.vue'
import SolutionDeltaDialog from './SolutionDeltaDialog.vue'
import SolutionModifyDialog from './SolutionModifyDialog.vue'

// spec platform/spell-checking "Spell checking in text fields" (design D2 of us-082-spell-checking-text-fields): the
// description and the free-text properties of the dialogs "New entity" and "Modify entity" (SCR-061)
const ERP = '5d000000-0000-4000-8000-000000000002'
const ERP_CORE = 102
const mounted: VueWrapper[] = []

function recording(options: Parameters<typeof solutionApi>[0] = {}) {
  const recorded: RecordedRequest[] = []
  const api = solutionApi({ spellChecking: true, ...options })
  const fetchFn: typeof fetch = (input, init) => {
    recorded.push({ path: typeof input === 'string' ? input : input instanceof URL ? input.pathname : input.url, init })
    return api.fetch(input, init)
  }
  return { fetchFn, checks: () => recorded.filter((request) => request.path === '/api/v1/documentation/spell-check').map((request) => JSON.parse(String(request.init?.body)) as { text: string }) }
}

const settle = async () => {
  await flushPromises()
  await vi.advanceTimersByTimeAsync(600)
  await flushPromises()
}

beforeEach(() => {
  vi.useFakeTimers()
  resetCapabilities()
  setLanguage('en')
  session.me = { principal: { principalType: 'person', id: 1, displayName: 'Michael' }, spellChecking: { enabled: true, styleHints: true, language: null }, permissions: [], roles: [], csrfToken: 'c' } as never
})

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  session.me = undefined
  vi.useRealTimers()
})

describe('SolutionDeltaDialog', () => {
  async function mountDelta() {
    const { fetchFn, checks } = recording({ textProperty: true })
    const wrapper = mount(SolutionDeltaDialog, { props: { solutionId: ERP, fetchFn }, global: { plugins: [ui] }, attachTo: document.body })
    mounted.push(wrapper)
    await flushPromises()
    wrapper.findAllComponents({ name: 'Select' })[0]!.vm.$emit('update:modelValue', APPLICATION)
    await flushPromises()
    return { wrapper, checks }
  }

  it('checks the description and a free-text property, underlining what the server finds', async () => {
    const { wrapper, checks } = await mountDelta()
    expect(wrapper.findAllComponents(SpellTextarea)).toHaveLength(2)
    await wrapper.get('[data-testid="delta-description"]').setValue('Ein Fehlr')
    await wrapper.get(`[data-testid="delta-property-Notes"] textarea`).setValue('Noch ein Fehlr hier')
    await settle()
    expect(checks().map((request) => request.text).sort()).toEqual(['Ein Fehlr', 'Noch ein Fehlr hier'])
    expect([...document.querySelectorAll('.oea-spell-spelling')].map((element) => element.textContent)).toEqual(['Fehlr', 'Fehlr'])
  })

  it('keeps the description at 2000 characters', async () => {
    const { wrapper } = await mountDelta()
    expect(wrapper.get('[data-testid="delta-description"]').attributes('maxlength')).toBe('2000')
  })

  it('does not check a string property', async () => {
    const { wrapper, checks } = await mountDelta()
    await wrapper.get('[data-testid="delta-property-Owner"] input').setValue('Fehlr')
    await settle()
    expect(checks()).toEqual([])
  })
})

describe('SolutionModifyDialog', () => {
  async function mountModify() {
    const { fetchFn, checks } = recording({ textProperty: true })
    const open = ref(true)
    const Host = defineComponent({
      setup: () => () =>
        h(UModal, { open: open.value, 'onUpdate:open': (value: boolean) => (open.value = value), title: 'Modify entity' }, { body: () => h(SolutionModifyDialog, { solutionId: ERP, entityId: ERP_CORE, fetchFn }) }),
    })
    const wrapper = mount(Host, { global: { plugins: [ui] }, attachTo: document.body })
    mounted.push(wrapper)
    await flushPromises()
    await vi.advanceTimersByTimeAsync(50)
    await flushPromises()
    return { wrapper, checks, open }
  }

  const description = () => document.querySelector<HTMLTextAreaElement>('[data-testid="modify-description"]')!

  it('checks the description and a free-text property', async () => {
    const { checks } = await mountModify()
    expect(document.querySelectorAll('[data-testid="spell-textarea"]')).toHaveLength(2)
    description().value = 'Ein Fehlr'
    description().dispatchEvent(new Event('input', { bubbles: true }))
    document.querySelector<HTMLTextAreaElement>('[data-testid="modify-property-Notes"] textarea')!.value = 'Noch ein Fehlr'
    document.querySelector<HTMLTextAreaElement>('[data-testid="modify-property-Notes"] textarea')!.dispatchEvent(new Event('input', { bubbles: true }))
    await settle()
    expect(checks().map((request) => request.text).sort()).toEqual(['Ein Fehlr', 'Noch ein Fehlr'])
  })

  it('keeps the description at 2000 characters', async () => {
    await mountModify()
    expect(description().getAttribute('maxlength')).toBe('2000')
  })

  it('closes only the suggestions with Escape and keeps the dialog open', async () => {
    const { open } = await mountModify()
    description().value = 'Ein Fehlr'
    description().dispatchEvent(new Event('input', { bubbles: true }))
    await settle()
    description().focus()
    description().setSelectionRange(5, 5)
    description().click()
    await flushPromises()
    const panel = document.querySelector<HTMLElement>('[data-testid="spell-popover"]')
    expect(panel).not.toBeNull()
    panel!.querySelector('button')!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
    await flushPromises()
    expect(document.querySelector('[data-testid="spell-popover"]')).toBeNull()
    expect(open.value).toBe(true)
    expect(document.activeElement).toBe(description())
    // a second Escape, with no suggestions open, closes the dialog as before
    description().dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
    await flushPromises()
    expect(open.value).toBe(false)
  })
})
