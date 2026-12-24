import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { session } from '../shared/state/session'
import { ME_DELETED_RESTORER, ME_DELETED_WRITER } from '../test/deletedEntities'
import { testRouter } from '../test/router'
import AppHeader from './AppHeader.vue'

// spec repository/deleted-entities "Not offered": the header entry only for entity:restore
describe('AppHeader entry "Deleted entities"', () => {
  beforeEach(() => {
    session.me = undefined
    session.loaded = false
  })

  afterEach(() => {
    session.me = undefined
    session.loaded = false
    document.body.innerHTML = ''
  })

  async function header(me: unknown) {
    const fetchFn = (async () => new Response(JSON.stringify(me), { headers: { 'Content-Type': 'application/json' } })) as typeof fetch
    const router = testRouter()
    await router.push('/')
    const wrapper = mount(AppHeader, { props: { fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
    await flushPromises()
    await wrapper.get('[data-testid="menu-repository"]').trigger('keydown', { key: 'Enter' })
    await flushPromises()
    return wrapper
  }

  const entry = () => document.querySelector('[data-testid="header-deleted"]')

  it('is shown to a holder of entity:restore and links to the page', async () => {
    const wrapper = await header(ME_DELETED_RESTORER)
    expect(entry()?.textContent).toBe('Deleted entities')
    expect(entry()?.closest('a')?.getAttribute('href')).toBe('/entities/deleted')
    wrapper.unmount()
  })

  it('is not shown without entity:restore', async () => {
    const wrapper = await header(ME_DELETED_WRITER)
    expect(entry()).toBeNull()
    expect(document.querySelectorAll('[role="menuitem"]').length).toBeGreaterThan(0)
    wrapper.unmount()
  })
})
