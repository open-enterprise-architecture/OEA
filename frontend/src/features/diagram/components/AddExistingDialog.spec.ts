import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { setPendingDeletions } from '../../../shared/state/pendingDeletion'
import type { DiagramEntity } from '../api/diagramView'
import AddExistingDialog from './AddExistingDialog.vue'

// spec diagram/collaboration-editing "Add existing offline" (US-164 AC9, design D10 of us-164-offline-diagram-editing)

const entity = (id: number, name: string): DiagramEntity => ({ id, name, metatype: { id: 'm1', name: 'Application Component', abbreviation: 'AC' }, childCount: 0, parentEntityId: null }) as DiagramEntity
const KNOWN = [entity(12, 'SAP ERP'), entity(13, 'Salesforce')]
const mounted: VueWrapper[] = []

const answer = (items: DiagramEntity[]) => async () => new Response(JSON.stringify({ items, page: { page: 0, pageSize: 20, totalElements: items.length, totalPages: 1 } }), { status: 200, headers: { 'Content-Type': 'application/json' } })
const noNetwork = (async () => {
  throw new TypeError('Failed to fetch')
}) as unknown as typeof fetch

async function dialog(fetchFn: typeof fetch, known = KNOWN) {
  const wrapper = mount(AddExistingDialog, { props: { diagramId: 'd1', fetchFn, known, open: false, 'onUpdate:open': (value: boolean) => wrapper.setProps({ open: value }) }, global: { plugins: [ui] }, attachTo: document.body })
  mounted.push(wrapper)
  await wrapper.setProps({ open: true })
  await flushPromises()
  return wrapper
}

const body = () => document.body
async function search(text: string) {
  const input = body().querySelector<HTMLInputElement>('[data-testid="add-existing-query"]')!
  input.value = text
  input.dispatchEvent(new Event('input', { bubbles: true }))
  await new Promise((resolve) => setTimeout(resolve, 400))
  await flushPromises()
}
const names = () => [...body().querySelectorAll('[data-testid="add-existing-results"] li')].map((item) => item.textContent!.trim())

beforeEach(() => setPendingDeletions([]))
afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
  setPendingDeletions([])
})

describe('Add existing with a reachable server', () => {
  it('uses the API search and shows no offline notice', async () => {
    await dialog(answer([entity(20, 'Billing')]) as unknown as typeof fetch)
    await search('bil')
    expect(names().join()).toContain('Billing')
    expect(body().querySelector('[data-testid="add-existing-offline"]')).toBeNull()
  })
})

describe('Add existing without a network', () => {
  it('lists the known entities that contain the text, with the hint', async () => {
    await dialog(noNetwork)
    expect(body().querySelector('[data-testid="add-existing-offline"]')!.textContent).toContain('Offline: only entities known on this page are listed')
    await search('sap')
    expect(names()).toHaveLength(1)
    expect(names()[0]).toContain('SAP ERP')
    await search('zzz')
    expect(names()).toEqual([])
    expect(body().querySelector('[data-testid="add-existing-empty"]')).not.toBeNull()
  })

  it('also finds the results of an earlier search of the page', async () => {
    let online = true
    const fetchFn = (async (...args: Parameters<typeof fetch>) => (online ? (answer([entity(20, 'Billing')]) as unknown as typeof fetch)(...args) : noNetwork(...args))) as typeof fetch
    await dialog(fetchFn)
    await search('bil')
    online = false
    await search('bill')
    expect(names().join()).toContain('Billing')
  })

  it.each([
    [255, true],
    [256, false],
  ])('accepts a search text of %i characters: %s', async (length, accepted) => {
    await dialog(noNetwork, [entity(30, 'a'.repeat(length)), ...KNOWN])
    await search('a'.repeat(length))
    if (accepted) {
      expect(names()).toHaveLength(1)
      expect(body().querySelector('[data-testid="add-existing-failure"]')).toBeNull()
    } else {
      expect(names()).toEqual([])
      expect(body().querySelector('[data-testid="add-existing-failure"]')!.textContent).toBe('The entities could not be searched.')
    }
  })

  it('lists an entity with a pending deletion greyed out with "Deletion pending", and it cannot be chosen', async () => {
    setPendingDeletions([12])
    const wrapper = await dialog(noNetwork)
    await search('s')
    const button = body().querySelector<HTMLButtonElement>('[data-testid="add-existing-12"]')!
    expect(button.disabled).toBe(true)
    expect(body().querySelector('[data-testid="add-existing-pending-12"]')!.textContent).toBe('Deletion pending')
    button.click()
    await flushPromises()
    expect(wrapper.emitted('pick')).toBeUndefined()
    // another entity can be chosen
    const other = body().querySelector<HTMLButtonElement>('[data-testid="add-existing-13"]')!
    expect(other.disabled).toBe(false)
    other.click()
    await flushPromises()
    expect(wrapper.emitted('pick')).toHaveLength(1)
  })
})
