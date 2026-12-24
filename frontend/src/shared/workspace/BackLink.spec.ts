import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import BackLink from './BackLink.vue'
import { TAB_CONTEXT } from './tabContext'

// design D2 of us-173-work-area-tabs, spec repository/entity-history "the back link activates the tab"

function link(to: string, isOpen?: (address: string) => boolean) {
  const router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/catalogs/:id', component: { template: '<div />' } }, { path: '/', component: { template: '<div />' } }] })
  const provide = isOpen ? { [TAB_CONTEXT as symbol]: { register: () => () => undefined, setTitle: () => undefined, isOpen } } : {}
  return mount(BackLink, { props: { to }, slots: { default: 'Back' }, global: { plugins: [router], provide } })
}

describe('BackLink', () => {
  it('names the page without its view state when its tab is open, so that the tab is activated as it is', () => {
    expect(link('/catalogs/3?filter=a', () => true).get('a').attributes('href')).toBe('/catalogs/3')
  })

  it('names the address with its view state when the tab was closed, so that it opens as it was', () => {
    expect(link('/catalogs/3?filter=a', () => false).get('a').attributes('href')).toBe('/catalogs/3?filter=a')
  })

  it('is a plain link outside a tab', () => {
    expect(link('/catalogs/3?filter=a').get('a').attributes('href')).toBe('/catalogs/3?filter=a')
  })

  it('keeps an address without view state as it is, also with a hash', () => {
    expect(link('/catalogs/3', () => true).get('a').attributes('href')).toBe('/catalogs/3')
    expect(link('/catalogs/3#row', () => true).get('a').attributes('href')).toBe('/catalogs/3')
  })
})
