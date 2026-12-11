import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { CONTINUUM_IDS, ME_LIBRARY_ADMIN, ME_LIBRARY_READER, ME_LIBRARY_WRITER, continuumApi, type ContinuumApiOptions, type FakeBlock } from '../../../test/continuum'
import type { RecordedRequest } from '../../../test/fetch'
import { testRouter } from '../../../test/router'
import { detailsState } from '../../../shared/state/entityDetails'
import { session } from '../../../shared/state/session'
import ContinuumLibraryPage from './ContinuumLibraryPage.vue'

// spec continuum/continuum-library, requirement "Library page" (SCR-034; us-107-continuum-building-blocks D6)

const mounted: VueWrapper[] = []

async function open(query = '', options: ContinuumApiOptions = {}) {
  const recorded: RecordedRequest[] = options.recorded ?? []
  session.me = (options.me ?? ME_LIBRARY_READER) as never
  const fetchFn = continuumApi({ ...options, recorded })
  const router = testRouter()
  await router.push(`/continuum${query}`)
  const wrapper = mount(ContinuumLibraryPage, { props: { fetchFn }, global: { plugins: [ui, router] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  await flushPromises()
  return { wrapper, router, recorded }
}

const byId = (testid: string) => document.querySelector<HTMLElement>(`[data-testid="${testid}"]`)
const lists = (recorded: RecordedRequest[]) => recorded.filter((request) => request.path.startsWith('/api/v1/continuum/building-blocks') && (request.init?.method ?? 'GET') === 'GET')

beforeEach(() => {
  detailsState.stack = []
})

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('the library page', () => {
  it('shows one column per continuum level in order and "No level"', async () => {
    await open()
    const headings = [...document.querySelectorAll('[data-testid^="continuum-column-"] h2')].map((heading) => heading.textContent?.trim())
    expect(headings).toEqual(['foundation', 'common-systems', 'industry', 'organization', 'No level'])
  })

  it('lists the building blocks in the column of their level', async () => {
    await open()
    expect(byId(`continuum-column-${CONTINUUM_IDS.organization}`)!.textContent).toContain('Enterprise IAM')
    expect(byId(`continuum-column-${CONTINUUM_IDS.common}`)!.textContent).toContain('Identity Provider')
    expect(byId(`continuum-column-${CONTINUUM_IDS.industryLevel}`)!.textContent).toContain('Core Banking')
    expect(byId('continuum-column-none')!.textContent).toContain('Keycloak')
  })

  it('shows the kind, the refined ABB, the implemented ABBs and the governance status on a card', async () => {
    await open()
    const abb = byId('continuum-card-602')!
    expect(abb.textContent).toContain('ABB')
    expect(abb.querySelector('[data-testid="continuum-refines"]')!.textContent?.trim()).toBe('Refines Identity Provider')
    const sbb = byId('continuum-card-604')!
    expect(sbb.textContent).toContain('SBB')
    expect(sbb.querySelector('[data-testid="continuum-implements"]')!.textContent?.trim()).toBe('Implements Enterprise IAM, Identity Provider')
    expect(sbb.querySelector('[data-testid="continuum-status"]')!.textContent).toContain('approved')
  })

  it('writes "+1" behind the listed ABBs of an SBB that implements 21', async () => {
    const listed = Array.from({ length: 20 }, (_, index) => ({ entityId: 700 + index, name: `ABB ${String(index).padStart(2, '0')}` }))
    const wide: FakeBlock = { entityId: 650, name: 'Wide', kind: 'sbb', implements: listed, implementsCount: 21, governanceStatus: 'approved' }
    await open('', { blocks: [wide] })
    const text = byId('continuum-card-650')!.querySelector('[data-testid="continuum-implements"]')!.textContent!.trim()
    expect(text.endsWith('ABB 19 +1')).toBe(true)
  })

  it('opens the details of a building block with "Show details"', async () => {
    await open()
    byId('continuum-card-602')!.querySelector<HTMLElement>('[data-testid="continuum-details"]')!.click()
    await flushPromises()
    expect(detailsState.stack.at(-1)).toMatchObject({ entityId: 602, name: 'Enterprise IAM' })
  })

  it('marks a level and a status the reader may not read as restricted', async () => {
    await open('', { restricted: true })
    expect(byId('continuum-column-none')!.textContent).toContain('Enterprise IAM')
    expect(byId('continuum-card-604')!.querySelector('[data-testid="continuum-status"]')!.textContent).toContain('Restricted')
    expect(byId('continuum-card-602')!.querySelector('[data-testid="continuum-level-restricted"]')!.textContent).toContain('Restricted')
    expect(byId(`continuum-column-${CONTINUUM_IDS.organization}`)!.textContent).not.toContain('Enterprise IAM')
  })

  it('loads the next page of a column with "Load more"', async () => {
    const many: FakeBlock[] = Array.from({ length: 51 }, (_, index) => ({ entityId: 1000 + index, name: `Block ${String(index).padStart(2, '0')}`, kind: 'abb', level: 'organization' }))
    const { recorded } = await open('', { blocks: many })
    const column = byId(`continuum-column-${CONTINUUM_IDS.organization}`)!
    expect(column.querySelectorAll('[data-testid^="continuum-card-"]')).toHaveLength(50)
    expect(byId(`continuum-more-${CONTINUUM_IDS.organization}`)).not.toBeNull()
    expect(byId(`continuum-more-${CONTINUUM_IDS.foundation}`)).toBeNull()
    byId(`continuum-more-${CONTINUUM_IDS.organization}`)!.click()
    await flushPromises()
    expect(column.querySelectorAll('[data-testid^="continuum-card-"]')).toHaveLength(51)
    expect(byId(`continuum-more-${CONTINUUM_IDS.organization}`)).toBeNull()
    expect(lists(recorded).at(-1)!.path).toContain('cursor=50')
    expect(lists(recorded).at(-1)!.path).toContain(`level=${CONTINUUM_IDS.organization}`)
  })

  it('asks for a column with its level and for "No level" with none', async () => {
    const { recorded } = await open()
    const paths = lists(recorded).map((request) => request.path)
    expect(paths.some((path) => path.includes(`level=${CONTINUUM_IDS.foundation}`) && path.includes('pageSize=50'))).toBe(true)
    expect(paths.some((path) => path.includes('level=none'))).toBe(true)
  })

  it('restores kind and name from the URL and keeps a change in the URL', async () => {
    const { recorded, router, wrapper } = await open('?kind=sbb&q=Key')
    expect(lists(recorded).every((request) => request.path.includes('kind=sbb') && request.path.includes('q=Key'))).toBe(true)
    expect((byId('continuum-name') as HTMLInputElement).value).toBe('Key')
    expect(byId('continuum-column-none')!.textContent).toContain('Keycloak')
    const input = byId('continuum-name') as HTMLInputElement
    input.value = 'Keyc'
    input.dispatchEvent(new Event('input', { bubbles: true }))
    await flushPromises()
    expect(router.currentRoute.value.query).toEqual({ kind: 'sbb', q: 'Keyc' })
    expect(wrapper.exists()).toBe(true)
  })

  it('filters by name after a pause and refuses a 101st character', async () => {
    const { recorded } = await open()
    const input = byId('continuum-name') as HTMLInputElement
    expect(input.getAttribute('maxlength')).toBe('100')
    input.value = 'x'.repeat(100)
    input.dispatchEvent(new Event('input', { bubbles: true }))
    await flushPromises()
    expect(input.value).toHaveLength(100)
    input.value = 'x'.repeat(101)
    input.dispatchEvent(new Event('input', { bubbles: true }))
    await flushPromises()
    expect((byId('continuum-name') as HTMLInputElement).value).toHaveLength(100)
    await new Promise((resolve) => setTimeout(resolve, 400))
    await flushPromises()
    expect(lists(recorded).at(-1)!.path).toContain(`q=${'x'.repeat(100)}`)
    expect(lists(recorded).some((request) => request.path.includes('x'.repeat(101)))).toBe(false)
  })

  it('says that the model is incomplete, with the link for metamodel:write only', async () => {
    await open('', { incomplete: true, me: ME_LIBRARY_ADMIN })
    expect(byId('continuum-incomplete')!.textContent).toContain('The continuum model is incomplete')
    expect(byId('continuum-incomplete-link')).not.toBeNull()
    expect(byId('continuum-columns')).toBeNull()
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    await open('', { incomplete: true, me: ME_LIBRARY_READER })
    expect(byId('continuum-incomplete')!.textContent).toContain('The continuum model is incomplete')
    expect(byId('continuum-incomplete-link')).toBeNull()
  })

  it('says "No building blocks yet." with the button for a writer', async () => {
    await open('', { blocks: [], me: ME_LIBRARY_WRITER })
    expect(byId('continuum-empty')!.textContent).toContain('No building blocks yet.')
    expect(byId('block-new-empty')).not.toBeNull()
    mounted.splice(0).forEach((wrapper) => wrapper.unmount())
    await open('', { blocks: [], me: ME_LIBRARY_READER })
    expect(byId('continuum-empty')!.textContent).toContain('No building blocks yet.')
    expect(byId('block-new-empty')).toBeNull()
  })

  it('offers "New building block" and no edit or delete action to a holder of entity:write and entity:delete', async () => {
    await open('', { me: ME_LIBRARY_WRITER })
    expect(byId('block-new')).not.toBeNull()
    const labels = [...document.querySelectorAll('button')].map((button) => button.textContent?.trim())
    expect(labels.filter((text) => /edit|delete|remove/i.test(text ?? ''))).toEqual([])
    expect(document.querySelectorAll('[data-testid^="continuum-card-"] button')).toHaveLength(document.querySelectorAll('[data-testid="continuum-details"]').length)
  })

  it('offers no "New building block" to a reader', async () => {
    await open('', { me: ME_LIBRARY_READER })
    expect(byId('block-new')).toBeNull()
  })

  it('shows a failure when the library cannot be loaded', async () => {
    await open('', { failList: true })
    expect(document.body.textContent).toContain('This column could not be loaded.')
  })
})
