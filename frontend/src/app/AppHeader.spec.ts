import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { session } from '../shared/state/session'
import { ME_METAMODEL_ADMIN, ME_NO_ACCESS, ME_READER, ME_SECURITY_ADMIN, metamodelApi } from '../test/metamodel'
import { ME_PORTAL_READER } from '../test/portal'
import { testRouter } from '../test/router'
import AppHeader from './AppHeader.vue'
import { onLoggedOut, setInputsConfirmer } from '../shared/workspace/unsaved'
import * as offlineLogout from '../features/diagram/offline/logout'
import { closeOverlay, measureWindow, overlay } from '../shared/layout/panelLayout'

function setWindow(width: number) {
  Object.defineProperty(window, 'innerWidth', { value: width, configurable: true, writable: true })
  measureWindow()
}

async function header(me: unknown, path = '/') {
  const router = testRouter()
  await router.push(path)
  const wrapper = mount(AppHeader, { props: { fetchFn: metamodelApi({ me }).fetch }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  return wrapper
}

const mounted: VueWrapper[] = []

/** Opens every menu of the bar with the keyboard and returns the entries (test ID and path) it lists. */
async function entries(wrapper: VueWrapper): Promise<Record<string, string>> {
  const found: Record<string, string> = {}
  for (const trigger of wrapper.findAll('[data-testid^="menu-"]')) {
    await trigger.trigger('keydown', { key: 'Enter' })
    await flushPromises()
    for (const entry of document.querySelectorAll('[role="menuitem"] [data-testid^="header-"]')) {
      found[entry.getAttribute('data-testid')!] = entry.closest('a')?.getAttribute('href') ?? ''
    }
    await trigger.trigger('keydown', { key: 'Escape' })
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
    await flushPromises()
  }
  return found
}

const has = async (wrapper: VueWrapper, id: string) => id in (await entries(wrapper))

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

// spec metamodel/configuration-screen "Access to the metamodel configuration"; platform/main-window "Grouped menus"
describe('AppHeader', () => {
  beforeEach(() => {
    session.me = undefined
    session.loaded = false
    setWindow(1280)
  })

  it('links the property visibility for visibility:configure only', async () => {
    const admin = await header(ME_SECURITY_ADMIN)
    expect(await has(admin, 'header-visibility')).toBe(true)
    expect(await has(admin, 'header-metamodel')).toBe(false)
    session.me = undefined
    session.loaded = false
    expect(await has(await header(ME_READER), 'header-visibility')).toBe(false)
  })

  it('links the roles for role:assign and the override roles for visibility:configure only', async () => {
    const admin = await header(ME_SECURITY_ADMIN)
    expect(await has(admin, 'header-roles')).toBe(true)
    expect(await has(admin, 'header-override')).toBe(true)
    session.me = undefined
    session.loaded = false
    const kurt = await header(ME_METAMODEL_ADMIN)
    expect(await has(kurt, 'header-roles')).toBe(false)
    expect(await has(kurt, 'header-override')).toBe(false)
  })

  it('links the approval requests for role:assign only and shows the bell for persons', async () => {
    const admin = await header(ME_SECURITY_ADMIN)
    expect(await has(admin, 'header-approvals')).toBe(true)
    expect(admin.find('[data-testid="notification-bell"]').exists()).toBe(true)
    session.me = undefined
    session.loaded = false
    const kurt = await header(ME_METAMODEL_ADMIN)
    expect(await has(kurt, 'header-approvals')).toBe(false)
    expect(kurt.find('[data-testid="notification-bell"]').exists()).toBe(true)
  })

  it('shows no bell for the local system admin account', async () => {
    const account = { ...ME_SECURITY_ADMIN, principal: { principalType: 'system-admin-account', id: null, displayName: 'admin' } }
    expect((await header(account)).find('[data-testid="notification-bell"]').exists()).toBe(false)
  })

  it('offers the metamodel to readers and not without entity:read or metamodel:write', async () => {
    expect(await has(await header(ME_READER), 'header-metamodel')).toBe(true)
    session.me = undefined
    session.loaded = false
    expect(await has(await header(ME_NO_ACCESS), 'header-metamodel')).toBe(false)
  })

  it('offers the portal next to the catalogs to readers with entity:read, with the paths of today', async () => {
    expect(await entries(await header(ME_READER))).toMatchObject({ 'header-portal': '/portal', 'header-catalogs': '/catalogs', 'header-solutions': '/solutions', 'header-dashboards': '/dashboards', 'header-diagrams': '/diagrams' })
  })

  it('shows nothing of the menus without a permission, and no empty menu', async () => {
    // a portal reader holds only "portal:read": one menu with the portal as its only entry
    const wrapper = await header(ME_NO_ACCESS)
    expect(wrapper.findAll('[data-testid^="menu-"]').map((button) => button.attributes('data-testid'))).toEqual(['menu-repository'])
  })

  it('shows a reader of entity:read no "Administration" and no "Deleted entities"', async () => {
    const wrapper = await header(ME_READER)
    expect(wrapper.find('[data-testid="menu-repository"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="menu-administration"]').exists()).toBe(false)
    expect(await has(wrapper, 'header-deleted')).toBe(false)
  })

  it('links the Enterprise Continuum for entity:read and not for a portal reader', async () => {
    expect(await has(await header(ME_READER), 'header-continuum')).toBe(true)
    session.me = undefined
    session.loaded = false
    expect(await has(await header(ME_PORTAL_READER), 'header-continuum')).toBe(false)
  })

  it('shows the portal as the only entry to a portal reader', async () => {
    const found = await entries(await header(ME_PORTAL_READER))
    expect(Object.keys(found)).toEqual(['header-portal'])
  })

  it('opens "Repository" with Enter, moves to "Diagrams" with the arrow keys and follows it with Enter', async () => {
    const wrapper = await header(ME_READER)
    await wrapper.get('[data-testid="menu-repository"]').trigger('keydown', { key: 'Enter' })
    await flushPromises()
    const items = [...document.querySelectorAll<HTMLElement>('[role="menuitem"]')]
    expect(items.map((item) => item.textContent?.trim())).toEqual(['Catalogs', 'Dashboards', 'Diagrams', 'Portal'])
    // the first entry has the focus; two arrow keys down reach "Diagrams"
    expect(document.activeElement).toBe(items[0])
    for (let step = 0; step < 2; step += 1) {
      document.activeElement!.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true, cancelable: true }))
      await flushPromises()
    }
    expect(document.activeElement).toBe(items[2])
    document.activeElement!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true }))
    await flushPromises()
    const router = wrapper.vm.$router
    await vi.waitFor(() => expect(router.currentRoute.value.path).toBe('/diagrams'))
  })

  it('marks the entry of the current page with aria-current', async () => {
    const wrapper = await header(ME_READER, '/diagrams')
    await wrapper.get('[data-testid="menu-repository"]').trigger('keydown', { key: 'Enter' })
    await flushPromises()
    const current = [...document.querySelectorAll('[role="menuitem"]')].filter((item) => item.getAttribute('aria-current') === 'page')
    expect(current.map((item) => item.textContent?.trim())).toEqual(['Diagrams'])
  })

  it('keeps "OEA", the bell, the profile and "Log out"', async () => {
    const wrapper = await header(ME_READER)
    expect(wrapper.get('a[href="/"]').text()).toBe('OEA')
    expect(wrapper.find('[data-testid="notification-bell"]').exists()).toBe(true)
    expect(wrapper.get('[data-testid="header-profile"]').attributes('href')).toBe('/me')
    expect(wrapper.get('[data-testid="header-logout"]').text()).toBe('Log out')
  })

  it('shows "Log in" without a session', async () => {
    const router = testRouter()
    await router.push('/')
    const wrapper = mount(AppHeader, { props: { fetchFn: (async () => new Response(null, { status: 401 })) as typeof fetch }, global: { plugins: [ui, router] }, attachTo: document.body })
    mounted.push(wrapper)
    await vi.waitFor(() => expect(session.loaded).toBe(true))
    await flushPromises()
    expect(wrapper.find('[data-testid="header-login"]').exists()).toBe(true)
  })
})

// design D6 of us-173-work-area-tabs: the logout asks about the inputs of the tabs first, then about the changes kept offline (US-164 AC7)
describe('AppHeader logout order', () => {
  async function logOutWith(inputs: boolean, offline: boolean) {
    const order: string[] = []
    vi.spyOn(offlineLogout, 'confirmLogout').mockImplementation(async () => (order.push('offline'), offline))
    const loggedOut = vi.fn()
    const off = onLoggedOut(loggedOut)
    const wrapper = await header(ME_READER)
    // the work area of the window sets its own question when it is mounted; the test replaces it
    setInputsConfirmer(async () => (order.push('inputs'), inputs))
    await wrapper.get('[data-testid="header-logout"]').trigger('click')
    await flushPromises()
    off()
    return { order, loggedOut }
  }
  beforeEach(() => {
    session.me = undefined
    session.loaded = false
    setWindow(1280)
  })
  afterEach(() => {
    setInputsConfirmer(undefined)
    vi.restoreAllMocks()
  })

  it.each([
    ['both answered "go on"', true, true, ['inputs', 'offline'], 1],
    ['"Stay" with the inputs: the question about the offline changes is not asked', false, true, ['inputs'], 0],
    ['"Cancel" in the question about the offline changes: the inputs are kept (nothing is discarded)', true, false, ['inputs', 'offline'], 0],
  ])('%s', async (_name, inputs, offline, order, loggedOutCalls) => {
    const result = await logOutWith(inputs, offline)
    expect(result.order).toEqual(order)
    expect(result.loggedOut).toHaveBeenCalledTimes(loggedOutCalls)
  })
})

describe('AppHeader below 1,024 px', () => {
  beforeEach(() => {
    session.me = undefined
    session.loaded = false
    setWindow(1023)
  })
  afterEach(() => {
    closeOverlay()
    setWindow(1280)
  })

  it('holds all groups in the one menu "Menu", with their names as headings', async () => {
    const wrapper = await header(ME_SECURITY_ADMIN)
    expect(wrapper.findAll('[data-testid^="menu-"]').map((button) => button.attributes('data-testid'))).toEqual(['menu-all'])
    await wrapper.get('[data-testid="menu-all"]').trigger('keydown', { key: 'Enter' })
    await flushPromises()
    expect(document.body.textContent).not.toContain('Repository')
    expect(document.body.textContent).toContain('Administration')
    expect([...document.querySelectorAll('[role="menuitem"]')].length).toBe(4)
  })

  it('offers the buttons of the explorer and the properties panel, and opens one panel at a time', async () => {
    const wrapper = await header(ME_READER)
    await wrapper.get('[data-testid="header-navigation"]').trigger('click')
    expect(overlay.value).toBe('explorer')
    expect(wrapper.get('[data-testid="header-navigation"]').attributes('aria-expanded')).toBe('true')
    await wrapper.get('[data-testid="header-properties"]').trigger('click')
    expect(overlay.value).toBe('properties')
    await wrapper.get('[data-testid="header-properties"]').trigger('click')
    expect(overlay.value).toBeUndefined()
  })

  it('offers the button of the message log in a narrow window, which shares the one overlay (US-172)', async () => {
    const wrapper = await header(ME_READER)
    const button = wrapper.get('[data-testid="header-log"]')
    expect(button.attributes('aria-label')).toBe('Open the message log')
    expect(button.attributes('aria-expanded')).toBe('false')
    await button.trigger('click')
    expect(overlay.value).toBe('log')
    expect(wrapper.get('[data-testid="header-log"]').attributes('aria-expanded')).toBe('true')
    await wrapper.get('[data-testid="header-navigation"]').trigger('click')
    expect(overlay.value).toBe('explorer')
    await wrapper.get('[data-testid="header-log"]').trigger('click')
    await wrapper.get('[data-testid="header-log"]').trigger('click')
    expect(overlay.value).toBeUndefined()
  })

  // spec portal/portal-main-window "Frame of the portal" (US-175): the buttons of the panels follow the frame, the log needs entity:read
  it('has no buttons for the panels in a wide window and with neither permission, and the buttons of the portal frame in a narrow one', async () => {
    setWindow(1280)
    expect((await header(ME_READER)).find('[data-testid="header-navigation"]').exists()).toBe(false)
    setWindow(1023)
    session.me = undefined
    session.loaded = false
    const neither = await header({ ...ME_PORTAL_READER, permissions: [] })
    expect(neither.find('[data-testid="header-navigation"]').exists()).toBe(false)
    expect(neither.find('[data-testid="header-properties"]').exists()).toBe(false)
    session.me = undefined
    session.loaded = false
    const reader = await header(ME_PORTAL_READER, '/portal')
    expect(reader.find('[data-testid="header-navigation"]').exists()).toBe(true)
    expect(reader.find('[data-testid="header-properties"]').exists()).toBe(true)
    expect(reader.find('[data-testid="header-log"]').exists()).toBe(false)
    session.me = undefined
    session.loaded = false
    const portal = await header(ME_READER, '/portal')
    expect(portal.find('[data-testid="header-navigation"]').exists()).toBe(true)
    expect(portal.find('[data-testid="header-properties"]').exists()).toBe(true)
    expect(portal.find('[data-testid="header-log"]').exists()).toBe(true)
    setWindow(1280)
    session.me = undefined
    session.loaded = false
    expect((await header(ME_READER)).find('[data-testid="header-log"]').exists()).toBe(false)
  })
})
