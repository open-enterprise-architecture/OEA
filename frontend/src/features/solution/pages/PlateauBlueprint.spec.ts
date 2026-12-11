import ui from '@nuxt/ui/vue-plugin'
import USelectMenu from '@nuxt/ui/components/SelectMenu.vue'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { beforeEach, describe, expect, it } from 'vitest'
import { session } from '../../../shared/state/session'
import { testRouter } from '../../../test/router'
import { BASELINE_ID, ME_PLATEAU_READER, plateau, plateauApi, PLATEAUS, TARGET, TARGET_2027_ID } from '../../../test/plateaus'
import type { Plateau, PlateauBlueprint } from '../api/plateaus'
import PlateausPage from './PlateausPage.vue'

// spec solution/plateau-blueprint "Blueprint on the screen \"Plateaus\"" (US-110 AC1; design D8 of us-109-patterns-reference-architectures)

const NO_ENTITY_READ = {
  principal: { principalType: 'person', id: 15, displayName: 'Paula' },
  mfaSatisfied: true,
  spellChecking: { enabled: false, styleHints: false, language: null },
  roles: [],
  permissions: ['portal:read', 'plateau:write'].map((permission) => ({ permission, grantedBy: [] })),
  csrfToken: 'csrf-no-entity-read',
}

async function mountPage(api = plateauApi()) {
  const router = testRouter()
  await router.push('/plateaus')
  const wrapper = mount(PlateausPage, { props: { fetchFn: api.fetch }, global: { plugins: [ui, router] }, attachTo: document.body })
  await flushPromises()
  return { wrapper, api }
}

const field = (testId: string) => document.querySelector<HTMLElement>(`[data-testid="${testId}"]`)

async function type(element: HTMLInputElement | HTMLTextAreaElement, value: string) {
  element.value = value
  element.dispatchEvent(new Event('input'))
  await flushPromises()
}

const withBlueprint = (overrides: Partial<Plateau>) => PLATEAUS.map((candidate) => (candidate.id === TARGET_2027_ID ? { ...candidate, ...overrides } : candidate))

describe('Blueprint of a plateau on SCR-065', () => {
  beforeEach(() => {
    session.me = undefined
    session.loaded = false
    document.body.innerHTML = ''
  })

  it('shows "Blueprint: <name>" without a badge for an approved blueprint and for one in the state unknown', async () => {
    for (const state of ['approved', 'unknown'] as const) {
      document.body.innerHTML = ''
      const { wrapper } = await mountPage(plateauApi({ plateaus: withBlueprint({ blueprint: { entityId: 701, name: 'Cloud-Native Platform', state } }) }))
      const item = wrapper.findAll('[data-testid="plateau-item"]')[1]!
      expect(item.get('[data-testid="plateau-blueprint"]').text()).toContain('Blueprint:')
      expect(item.get('[data-testid="plateau-blueprint-name"]').text()).toBe('Cloud-Native Platform')
      expect(item.find('[data-testid="plateau-blueprint-not-approved"]').exists()).toBe(false)
      expect(item.find('[data-testid="plateau-blueprint-deleted"]').exists()).toBe(false)
      wrapper.unmount()
    }
  })

  it('shows the badge "No longer approved" for a blueprint that is not approved', async () => {
    const { wrapper } = await mountPage(plateauApi({ plateaus: withBlueprint({ blueprint: { entityId: 701, name: 'Cloud-Native Platform', state: 'not-approved' } }) }))
    const item = wrapper.findAll('[data-testid="plateau-item"]')[1]!
    expect(item.get('[data-testid="plateau-blueprint-not-approved"]').text()).toBe('No longer approved')
    wrapper.unmount()
  })

  it('shows "Blueprint deleted" without name and without the disclosure for a deleted blueprint', async () => {
    const { wrapper } = await mountPage(plateauApi({ plateaus: withBlueprint({ blueprint: { entityId: 701, name: null, state: 'deleted' } }) }))
    const item = wrapper.findAll('[data-testid="plateau-item"]')[1]!
    expect(item.get('[data-testid="plateau-blueprint-deleted"]').text()).toBe('Blueprint deleted')
    expect(item.find('[data-testid="plateau-blueprint-name"]').exists()).toBe(false)
    expect(item.find('[data-testid="plateau-target-toggle"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('shows the blueprint of the baseline and of a realized plateau', async () => {
    const plateaus = PLATEAUS.map((candidate) =>
      candidate.id === BASELINE_ID || candidate.status === 'realized' ? { ...candidate, blueprint: { entityId: 702, name: 'Banking Core Platform', state: 'approved' as const } } : candidate,
    )
    const { wrapper } = await mountPage(plateauApi({ plateaus }))
    expect(wrapper.get('[data-testid="plateaus-baseline"] [data-testid="plateau-blueprint-name"]').text()).toBe('Banking Core Platform')
    await wrapper.find('[data-testid="plateaus-realized"] button').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-testid="plateau-realized-item"] [data-testid="plateau-blueprint-name"]').text()).toBe('Banking Core Platform')
    wrapper.unmount()
  })

  it('loads the target when the disclosure opens and lists 3 ABBs and 1 pattern', async () => {
    const { wrapper, api } = await mountPage(plateauApi({ plateaus: withBlueprint({ blueprint: { entityId: 701, name: 'Cloud-Native Platform', state: 'approved' } }) }))
    expect(api.lookups.filter((lookup) => lookup.endsWith('/blueprint'))).toEqual([])
    await wrapper.findAll('[data-testid="plateau-item"]')[1]!.get('[data-testid="plateau-target-toggle"]').trigger('click')
    await flushPromises()
    expect(api.lookups).toContain(`/api/v1/plateaus/${TARGET_2027_ID}/blueprint`)
    expect(wrapper.get('[data-testid="plateau-target-abbs"]').text()).toContain('ABBs (3)')
    expect(wrapper.get('[data-testid="plateau-target-abbs"]').text()).toContain('API Gateway')
    expect(wrapper.get('[data-testid="plateau-target-patterns"]').text()).toContain('Patterns (1)')
    expect(wrapper.get('[data-testid="plateau-target-patterns"]').text()).toContain('Sidecar')
    expect(wrapper.find('[data-testid="plateau-target-more"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it.each([
    { abbs: 200, abbCount: 200, more: false },
    { abbs: 200, abbCount: 201, more: true },
  ])('shows "+n more" only beyond 200 ($abbCount ABBs)', async ({ abbs, abbCount, more }) => {
    const target: PlateauBlueprint = {
      ...TARGET,
      abbs: Array.from({ length: abbs }, (_, index) => ({ entityId: 1000 + index, name: `ABB ${index}`, covered: true })),
      coveredAbbCount: abbCount,
      abbCount,
      patterns: [],
      patternCount: 0,
    }
    const { wrapper } = await mountPage(plateauApi({ target, plateaus: withBlueprint({ blueprint: { entityId: 701, name: 'Cloud-Native Platform', state: 'approved' } }) }))
    await wrapper.findAll('[data-testid="plateau-item"]')[1]!.get('[data-testid="plateau-target-toggle"]').trigger('click')
    await flushPromises()
    expect(wrapper.findAll('[data-testid="plateau-target-abbs"] li')).toHaveLength(200)
    expect(wrapper.find('[data-testid="plateau-target-more"]').exists()).toBe(more)
    if (more) expect(wrapper.get('[data-testid="plateau-target-more"]').text()).toContain('+1 more')
    wrapper.unmount()
  })

  // spec solution/plateau-blueprint "Blueprint on the screen \"Plateaus\"" (us-118-abb-coverage D8): coverage of the target ABBs
  async function openTarget(options: Parameters<typeof plateauApi>[0], index = 1) {
    const { wrapper } = await mountPage(plateauApi(options))
    await wrapper.findAll('[data-testid="plateau-item"]')[index]!.get('[data-testid="plateau-target-toggle"]').trigger('click')
    await flushPromises()
    return wrapper
  }

  it('shows "ABBs (3) – 2 covered" with the badges "Covered" and "Gap" per ABB', async () => {
    const wrapper = await openTarget({ plateaus: withBlueprint({ blueprint: { entityId: 701, name: 'Cloud-Native Platform', state: 'approved' } }) })
    expect(wrapper.get('[data-testid="plateau-target-abbs-heading"]').text()).toBe('ABBs (3) – 2 covered')
    const items = wrapper.findAll('[data-testid="plateau-target-abbs"] li')
    expect(items.map((item) => item.text())).toEqual(['API GatewayCovered', 'Event BusCovered', 'Identity ProviderGap'])
    expect(wrapper.findAll('[data-testid="plateau-target-covered"]')).toHaveLength(2)
    expect(wrapper.findAll('[data-testid="plateau-target-gap"]')).toHaveLength(1)
    wrapper.unmount()
  })

  it('shows no badge and no count while the coverage is null, and no link on a realized plateau', async () => {
    const target: PlateauBlueprint = { ...TARGET, abbs: TARGET.abbs.map((abb) => ({ ...abb, covered: null })), coveredAbbCount: null }
    const realized = PLATEAUS.map((candidate) =>
      candidate.status === 'realized' ? { ...candidate, blueprint: { entityId: 701, name: 'Cloud-Native Platform', state: 'approved' as const } } : candidate,
    )
    const { wrapper } = await mountPage(plateauApi({ target, plateaus: realized }))
    await wrapper.find('[data-testid="plateaus-realized"] button').trigger('click')
    await flushPromises()
    await wrapper.get('[data-testid="plateau-realized-item"] [data-testid="plateau-target-toggle"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-testid="plateau-target-abbs-heading"]').text()).toBe('ABBs (3)')
    expect(wrapper.find('[data-testid="plateau-target-covered"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="plateau-target-gap"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="plateau-target-analysis"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('offers "Open in conformance analysis" with the plateau as scope to a holder of entity:read', async () => {
    const wrapper = await openTarget({ plateaus: withBlueprint({ blueprint: { entityId: 701, name: 'Cloud-Native Platform', state: 'approved' } }) })
    const link = wrapper.get('[data-testid="plateau-target-analysis"]')
    expect(link.text()).toBe('Open in conformance analysis')
    expect(link.attributes('href')).toBe(`/continuum/analysis?plateau=${TARGET_2027_ID}`)
    wrapper.unmount()
  })

  it('keeps the badges and leaves the link out for a reader without entity:read', async () => {
    const wrapper = await openTarget({ me: NO_ENTITY_READ, plateaus: withBlueprint({ blueprint: { entityId: 701, name: 'Cloud-Native Platform', state: 'approved' } }) })
    expect(wrapper.findAll('[data-testid="plateau-target-covered"]')).toHaveLength(2)
    expect(wrapper.find('[data-testid="plateau-target-gap"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="plateau-target-analysis"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('shows a reader with solution:write and without entity:read the names of the blueprint and its building blocks', async () => {
    const { wrapper } = await mountPage(
      plateauApi({ me: ME_PLATEAU_READER, plateaus: withBlueprint({ blueprint: { entityId: 701, name: 'Cloud-Native Platform', state: 'approved' } }) }),
    )
    expect(wrapper.findAll('[data-testid="plateau-item"]')[1]!.get('[data-testid="plateau-blueprint-name"]').text()).toBe('Cloud-Native Platform')
    await wrapper.findAll('[data-testid="plateau-item"]')[1]!.get('[data-testid="plateau-target-toggle"]').trigger('click')
    await flushPromises()
    expect(wrapper.get('[data-testid="plateau-target-abbs"]').text()).toContain('Event Bus')
    wrapper.unmount()
  })
})

describe('Blueprint in the dialog of SCR-065', () => {
  beforeEach(() => {
    session.me = undefined
    session.loaded = false
    document.body.innerHTML = ''
  })

  it('searches the approved reference architectures, sends the chosen blueprintId and shows the new blueprint', async () => {
    const { wrapper, api } = await mountPage()
    await wrapper.find('[data-testid="plateau-new"]').trigger('click')
    await flushPromises()
    expect(api.lookups.some((lookup) => lookup.includes('kind=referenceArchitecture') && lookup.includes('approved=true'))).toBe(true)
    expect(field('plateau-blueprint-select')).not.toBeNull()
    await type(field('plateau-name') as HTMLInputElement, 'Target 2029')
    // choose "Cloud-Native Platform" in the menu
    const menu = wrapper.findComponent(USelectMenu) as unknown as VueWrapper
    expect(((menu.props() as unknown as { items: unknown }).items as { label: string }[]).map((item) => item.label)).toEqual(['Cloud-Native Platform', 'Banking Core Platform'])
    await menu.setValue('701')
    await flushPromises()
    field('plateau-save')!.click()
    await flushPromises()
    expect(api.posts[0]).toMatchObject({ name: 'Target 2029', blueprintId: 701 })
    expect(wrapper.text()).toContain('Cloud-Native Platform')
    wrapper.unmount()
  })

  it('sends null after "Clear" and keeps the plateau without blueprint', async () => {
    const { wrapper, api } = await mountPage(plateauApi({ plateaus: withBlueprint({ blueprint: { entityId: 701, name: 'Cloud-Native Platform', state: 'approved' } }) }))
    await wrapper.findAll('[data-testid="plateau-edit"]')[2]!.trigger('click')
    await flushPromises()
    field('plateau-blueprint-clear')!.click()
    await flushPromises()
    field('plateau-save')!.click()
    await flushPromises()
    expect(api.puts[0]!.body).toMatchObject({ blueprintId: null })
    expect(wrapper.findAll('[data-testid="plateau-item"]')[1]!.find('[data-testid="plateau-blueprint"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('offers the field in "Create initial baseline" and in "Edit" of the baseline', async () => {
    const empty = await mountPage(plateauApi({ plateaus: [] }))
    await empty.wrapper.find('[data-testid="plateaus-no-baseline"]').findAll('button').find((button) => button.text() === 'Create initial baseline')!.trigger('click')
    await flushPromises()
    expect(field('plateau-blueprint-select')).not.toBeNull()
    empty.wrapper.unmount()
    document.body.innerHTML = ''
    const { wrapper } = await mountPage()
    await wrapper.find('[data-testid="plateaus-baseline"] [data-testid="plateau-edit"]').trigger('click')
    await flushPromises()
    expect(field('plateau-blueprint-select')).not.toBeNull()
    wrapper.unmount()
  })

  it('offers no edit and so no field for a realized plateau', async () => {
    const { wrapper } = await mountPage()
    await wrapper.find('[data-testid="plateaus-realized"] button').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-testid="plateau-realized-item"] [data-testid="plateau-edit"]').exists()).toBe(false)
    wrapper.unmount()
  })

  it('shows a 422 naming blueprintId at the field and keeps the dialog open', async () => {
    const { wrapper } = await mountPage(plateauApi({ unapproved: [702] }))
    await wrapper.find('[data-testid="plateau-new"]').trigger('click')
    await flushPromises()
    await type(field('plateau-name') as HTMLInputElement, 'Target 2030')
    await (wrapper.findComponent(USelectMenu) as unknown as VueWrapper).setValue('702')
    await flushPromises()
    field('plateau-save')!.click()
    await flushPromises()
    expect(field('plateau-blueprint-field')!.textContent).toContain('The blueprint must be an approved reference architecture.')
    expect(field('plateau-dialog')).not.toBeNull()
    wrapper.unmount()
  })

  it.each([
    { why: 'the continuum model lacks a part', options: { noBlueprintParts: true } },
    { why: 'the person holds no entity:read', options: { me: NO_ENTITY_READ } },
  ])('shows the current blueprint read-only and sends it unchanged when $why', async ({ options }) => {
    const { wrapper, api } = await mountPage(
      plateauApi({ ...options, plateaus: withBlueprint({ blueprint: { entityId: 701, name: 'Cloud-Native Platform', state: 'approved' } }) }),
    )
    await wrapper.findAll('[data-testid="plateau-edit"]')[2]!.trigger('click')
    await flushPromises()
    expect(field('plateau-blueprint-select')).toBeNull()
    expect(field('plateau-blueprint-readonly')!.textContent).toBe('Cloud-Native Platform')
    field('plateau-save')!.click()
    await flushPromises()
    expect(api.puts[0]!.body).toMatchObject({ blueprintId: 701 })
    wrapper.unmount()
  })

  it('creates a plateau without blueprint for a holder of plateau:write without entity:read', async () => {
    const { wrapper, api } = await mountPage(plateauApi({ me: NO_ENTITY_READ }))
    await wrapper.find('[data-testid="plateau-new"]').trigger('click')
    await flushPromises()
    await type(field('plateau-name') as HTMLInputElement, 'Target 2031')
    field('plateau-save')!.click()
    await flushPromises()
    expect(api.posts[0]).toMatchObject({ name: 'Target 2031', blueprintId: null })
    wrapper.unmount()
  })
})

void plateau
