import ui from '@nuxt/ui/vue-plugin'
import { useToast } from '@nuxt/ui/composables/useToast'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h } from 'vue'
import { setLanguage } from '../../../i18n'
import { session } from '../../../shared/state/session'
import type { RecordedRequest } from '../../../test/fetch'
import { testRouter } from '../../../test/router'
import SpellTextarea from '../../documentation/components/SpellTextarea.vue'
import { resetCapabilities } from '../../documentation/state/rendering/capabilities'
import ProfilePage from './ProfilePage.vue'

// spec platform/spell-checking "Spell checking preferences" (scenarios "Profile page" and "System admin account on the
// profile page"; design D5 of us-082-spell-checking-text-fields): the section "Spell checking" of SCR-005
const mounted: VueWrapper[] = []

const me = (principalType: 'person' | 'system-admin-account') => ({
  principal: { principalType, id: 1, displayName: 'Michael' },
  mfaSatisfied: true,
  spellChecking: { enabled: true, styleHints: true, language: null as string | null },
  uiLanguage: null,
  roles: [{ role: { id: 'r', name: 'Role', privileged: false }, source: 'local', effective: true }],
  permissions: [],
  csrfToken: 'csrf-1',
})

function backend(options: { saveStatus?: number; principalType?: 'person' | 'system-admin-account' } = {}) {
  const recorded: RecordedRequest[] = []
  const fetchFn = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const path = typeof input === 'string' ? input : input instanceof URL ? input.pathname : input.url
    recorded.push({ path, init })
    const json = (body: unknown, status = 200) => new Response(status === 204 ? null : JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })
    if (path === '/api/v1/me') return json(me(options.principalType ?? 'person'))
    if (path === '/api/v1/me/second-factors') return json([])
    if (path === '/api/v1/me/preferences/spell-checking') return json(null, options.saveStatus ?? 204)
    if (path === '/api/v1/rendering/capabilities') return json({ plantuml: false, drawioEditorUrl: null, drawioEntitySearch: false, spellChecking: false })
    return json({ type: 'urn:oea:problem:not-found', title: 'x', status: 404 }, 404)
  }) as typeof fetch
  return { fetchFn, saved: () => recorded.filter((request) => request.path === '/api/v1/me/preferences/spell-checking').map((request) => JSON.parse(String(request.init?.body))) }
}

let toasts: ReturnType<typeof useToast>
const Probe = defineComponent({
  setup() {
    toasts = useToast()
    return () => null
  },
})

async function mountPage(api: ReturnType<typeof backend>) {
  const router = testRouter()
  await router.push('/me')
  // a text field next to the page shows that the state is shared
  const Host = defineComponent({ setup: () => () => h('div', [h(ProfilePage, { fetchFn: api.fetchFn }), h(SpellTextarea, { modelValue: 'Text', fetchFn: api.fetchFn })]) })
  const wrapper = mount(Host, { global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return wrapper
}

const section = () => document.querySelector('[data-testid="spell-section"]')!
const switchOf = (id: string) => section().querySelector<HTMLButtonElement>(`[data-testid="${id}"]`)!
const checked = (id: string) => switchOf(id).getAttribute('aria-checked')

beforeEach(() => {
  resetCapabilities()
  setLanguage('en')
  session.me = undefined
  session.loaded = false
  mounted.push(mount(Probe, { global: { plugins: [ui] } }))
  toasts.clear()
})

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  session.me = undefined
})

describe('the section "Spell checking" of the profile page', () => {
  it('shows the stored preferences and no note for a person', async () => {
    await mountPage(backend())
    expect(section().querySelector('h2')!.textContent).toBe('Spell checking')
    expect(checked('spell-enabled')).toBe('true')
    expect(checked('spell-style-hints')).toBe('true')
    expect(document.querySelector('[data-testid="spell-not-stored"]')).toBeNull()
  })

  it('switches the check off at once and saves the full preferences', async () => {
    const api = backend()
    await mountPage(api)
    switchOf('spell-enabled').click()
    await flushPromises()
    expect(checked('spell-enabled')).toBe('false')
    expect(api.saved()).toEqual([{ enabled: false, styleHints: true, language: null }])
    // a text field of the page follows the shared state
    expect(document.querySelector('textarea')!.getAttribute('spellcheck')).toBe('false')
  })

  it('hides the style hints and saves them', async () => {
    const api = backend()
    await mountPage(api)
    switchOf('spell-style-hints').click()
    await flushPromises()
    expect(checked('spell-style-hints')).toBe('false')
    expect(api.saved()).toEqual([{ enabled: true, styleHints: false, language: null }])
  })

  it('chooses a language and goes back to automatic', async () => {
    const api = backend()
    const wrapper = await mountPage(api)
    const select = wrapper.findAllComponents({ name: 'Select' }).find((candidate) => (candidate.props('items') as { value: string }[]).some((item) => item.value === 'automatic'))!
    select.vm.$emit('update:modelValue', 'de-CH')
    await flushPromises()
    expect(api.saved().at(-1)).toEqual({ enabled: true, styleHints: true, language: 'de-CH' })
    expect(document.querySelector('textarea')!.getAttribute('lang')).toBe('de-CH')
    select.vm.$emit('update:modelValue', 'automatic')
    await flushPromises()
    expect(api.saved().at(-1)).toEqual({ enabled: true, styleHints: true, language: null })
  })

  it('shows the error toast after a failed save and keeps the change for the session', async () => {
    const api = backend({ saveStatus: 500 })
    await mountPage(api)
    switchOf('spell-enabled').click()
    await flushPromises()
    expect(toasts.toasts.value.map((toast) => toast.title)).toEqual(['The spell checking setting could not be saved. It applies until you reload the page.'])
    expect(checked('spell-enabled')).toBe('false')
  })

  it('applies the change of the system admin account for the session, says it is not stored and sends nothing', async () => {
    const api = backend({ principalType: 'system-admin-account' })
    await mountPage(api)
    expect(document.querySelector('[data-testid="spell-not-stored"]')).not.toBeNull()
    switchOf('spell-enabled').click()
    await flushPromises()
    expect(checked('spell-enabled')).toBe('false')
    expect(api.saved()).toEqual([])
    expect(toasts.toasts.value).toHaveLength(0)
  })
})
