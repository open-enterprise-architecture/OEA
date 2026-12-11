import ui from '@nuxt/ui/vue-plugin'
import USelect from '@nuxt/ui/components/Select.vue'
import USelectMenu from '@nuxt/ui/components/SelectMenu.vue'
import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { CONTINUUM_IDS, ME_LIBRARY_READER, ME_LIBRARY_WRITER, continuumApi, continuumModel, type ContinuumApiOptions } from '../../../test/continuum'
import type { RecordedRequest } from '../../../test/fetch'
import { testRouter } from '../../../test/router'
import { session } from '../../../shared/state/session'
import ContinuumLibraryPage from '../pages/ContinuumLibraryPage.vue'
import NewBuildingBlockDialog from './NewBuildingBlockDialog.vue'

// spec continuum/continuum-library, requirement "Form New building block" (SCR-034; us-107-continuum-building-blocks D9)

const mounted: VueWrapper[] = []

async function dialog(options: ContinuumApiOptions = {}) {
  const recorded: RecordedRequest[] = options.recorded ?? []
  const fetchFn = continuumApi({ ...options, recorded })
  const wrapper = mount(NewBuildingBlockDialog, { props: { model: continuumModel(), fetchFn }, global: { plugins: [ui] }, attachTo: document.body })
  mounted.push(wrapper)
  await flushPromises()
  await flushPromises()
  return { wrapper, recorded }
}

const byId = (testid: string) => document.querySelector<HTMLElement>(`[data-testid="${testid}"]`)
const posts = (recorded: RecordedRequest[]) =>
  recorded.filter((request) => request.init?.method === 'POST').map((request) => JSON.parse(String(request.init?.body)) as Record<string, unknown>)

/** The first (and in a kind the only) search menu of the form. */
function menuOf(wrapper: VueWrapper): VueWrapper {
  return wrapper.findAllComponents(USelectMenu)[0] as unknown as VueWrapper
}

/** The select of a property field by the label of the field. */
function propertySelect(wrapper: VueWrapper, name: string): VueWrapper {
  const field = wrapper.findAllComponents(USelect).find((select) => select.element.closest(`[data-testid="block-property-${name}"]`) !== null)
  if (!field) throw new Error(`no select for ${name}`)
  return field as unknown as VueWrapper
}

async function type(testid: string, value: string) {
  const input = byId(testid) as HTMLInputElement
  input.value = value
  input.dispatchEvent(new Event('input', { bubbles: true }))
  await flushPromises()
}

async function fillAbb(wrapper: VueWrapper, level: string) {
  await propertySelect(wrapper, 'Continuum Level').setValue(level)
  await propertySelect(wrapper, 'Maturity Level').setValue('established')
  await propertySelect(wrapper, 'ABB Governance Status').setValue('proposed')
}

beforeEach(() => {
  session.me = ME_LIBRARY_WRITER as never
})

afterEach(() => {
  mounted.splice(0).forEach((wrapper) => wrapper.unmount())
  document.body.innerHTML = ''
})

describe('the form "New building block"', () => {
  it('offers the refined ABB and the properties of an ABB', async () => {
    const { wrapper } = await dialog()
    expect(byId('block-refines')).not.toBeNull()
    expect(byId('block-implements')).toBeNull()
    for (const name of ['Continuum Level', 'Maturity Level', 'ABB Governance Status', 'Industry']) {
      expect(byId(`block-property-${name}`), name).not.toBeNull()
    }
    expect(byId('block-property-Vendor')).toBeNull()
    expect(wrapper.findAllComponents(USelectMenu)).toHaveLength(1)
  })

  it('offers the implemented ABBs, the vendor, the product version and the evaluation notes of an SBB', async () => {
    const { wrapper } = await dialog()
    await (wrapper.findAllComponents(USelect)[0] as unknown as VueWrapper).setValue('sbb')
    await flushPromises()
    expect(byId('block-implements')).not.toBeNull()
    expect(byId('block-refines')).toBeNull()
    for (const name of ['SBB Governance Status', 'Vendor', 'Product Version', 'Evaluation Notes']) {
      expect(byId(`block-property-${name}`), name).not.toBeNull()
    }
    expect(byId('block-property-Industry')).toBeNull()
  })

  it('marks "Industry" required while the level is "industry"', async () => {
    const { wrapper } = await dialog()
    const star = () => byId('block-property-Industry')!.innerHTML.includes("after:content-['*']")
    expect(star()).toBe(false)
    await propertySelect(wrapper, 'Continuum Level').setValue('industry')
    await flushPromises()
    expect(star()).toBe(true)
    await propertySelect(wrapper, 'Continuum Level').setValue('organization')
    await flushPromises()
    expect(star()).toBe(false)
  })

  it('takes a name of 255 characters and a description of 2000 and refuses one more', async () => {
    await dialog()
    expect((byId('block-name') as HTMLInputElement).getAttribute('maxlength')).toBe('255')
    expect(document.querySelector('[data-testid="block-description"]')!.getAttribute('maxlength') ?? document.querySelector('[data-testid="block-description"] textarea')?.getAttribute('maxlength')).toBe('2000')
  })

  it('takes 50 implemented ABBs and refuses a 51st with a message', async () => {
    const { wrapper } = await dialog()
    await (wrapper.findAllComponents(USelect)[0] as unknown as VueWrapper).setValue('sbb')
    await flushPromises()
    const menu = menuOf(wrapper)
    const ids = Array.from({ length: 51 }, (_, index) => String(1000 + index))
    await menu.vm.$emit('update:modelValue', ids.slice(0, 50))
    await flushPromises()
    expect(byId('block-too-many')).toBeNull()
    expect(((menu.props() as { modelValue: string[] }).modelValue).length).toBe(50)
    await menu.vm.$emit('update:modelValue', ids)
    await flushPromises()
    expect(byId('block-too-many')!.textContent).toContain('At most 50 ABBs')
    expect(((menu.props() as { modelValue: string[] }).modelValue).length).toBe(50)
  })

  it('creates an ABB with the level, the maturity, the status and its refined ABB', async () => {
    const { wrapper, recorded } = await dialog()
    await type('block-name', 'New IAM')
    await fillAbb(wrapper, 'organization')
    await menuOf(wrapper).vm.$emit('update:modelValue', ['602', '601'])
    await flushPromises()
    byId('block-save')!.click()
    await flushPromises()
    const body = posts(recorded)[0]!
    expect(body).toMatchObject({ kind: 'abb', name: 'New IAM', refinesIds: [602, 601] })
    expect(body).not.toHaveProperty('refinesId')
    expect(body.properties).toEqual([
      { propertyDefId: CONTINUUM_IDS.level, value: 'organization' },
      { propertyDefId: CONTINUUM_IDS.maturity, value: 'established' },
      { propertyDefId: CONTINUUM_IDS.abbStatus, value: 'proposed' },
    ])
    expect(wrapper.emitted('created')).toHaveLength(1)
  })

  it('takes 50 refined ABBs and refuses a 51st with a message', async () => {
    const { wrapper } = await dialog()
    const menu = menuOf(wrapper)
    const ids = Array.from({ length: 51 }, (_, index) => String(1000 + index))
    await menu.vm.$emit('update:modelValue', ids.slice(0, 50))
    await flushPromises()
    expect(byId('block-too-many-refined')).toBeNull()
    expect(((menu.props() as { modelValue: string[] }).modelValue).length).toBe(50)
    await menu.vm.$emit('update:modelValue', ids)
    await flushPromises()
    expect(byId('block-too-many-refined')!.textContent).toContain('At most 50 ABBs can be refined.')
    expect(((menu.props() as { modelValue: string[] }).modelValue).length).toBe(50)
  })

  it('shows the warning for an SBB without ABB, takes it away with one ABB and still sends the request', async () => {
    const { wrapper, recorded } = await dialog()
    expect(byId('block-without-abb')).toBeNull()
    await (wrapper.findAllComponents(USelect)[0] as unknown as VueWrapper).setValue('sbb')
    await flushPromises()
    expect(byId('block-without-abb')!.textContent).toContain('SBB without ABB reference is only a product catalog entry')
    await type('block-name', 'Legacy FTP Server')
    await propertySelect(wrapper, 'SBB Governance Status').setValue('approved')
    expect(byId('block-save')!.hasAttribute('disabled')).toBe(false)
    byId('block-save')!.click()
    await flushPromises()
    expect(posts(recorded)[0]).toMatchObject({ kind: 'sbb', name: 'Legacy FTP Server', implementsIds: [] })
    await menuOf(wrapper).vm.$emit('update:modelValue', ['601'])
    await flushPromises()
    expect(byId('block-without-abb')).toBeNull()
  })

  it('does not show the warning for an ABB', async () => {
    await dialog()
    expect(byId('block-without-abb')).toBeNull()
  })

  it('keeps the input and shows the error at "Industry" when the industry is missing', async () => {
    const { wrapper } = await dialog()
    await type('block-name', 'Core Banking 2')
    await fillAbb(wrapper, 'industry')
    byId('block-save')!.click()
    await flushPromises()
    expect(wrapper.emitted('created')).toBeUndefined()
    expect(byId('block-property-Industry')!.textContent).toContain('needs a value of Industry')
    expect((byId('block-name') as HTMLInputElement).value).toBe('Core Banking 2')
    expect((propertySelect(wrapper, 'Continuum Level').props() as { modelValue: string }).modelValue).toBe('industry')
  })

  it('shows the error at the refined ABB when it was deleted meanwhile', async () => {
    const { wrapper } = await dialog()
    await type('block-name', 'Orphan')
    await fillAbb(wrapper, 'organization')
    await menuOf(wrapper).vm.$emit('update:modelValue', ['601', '99999'])
    await flushPromises()
    byId('block-save')!.click()
    await flushPromises()
    // the fake answers the error at refinesIds[1], the second chosen ABB, and the form shows it at the field
    expect(byId('block-refines')!.closest('[class]')!.parentElement!.textContent).toContain('No active ABB has this ID.')
    expect((byId('block-name') as HTMLInputElement).value).toBe('Orphan')
  })

  it('shows the error at the name', async () => {
    const { wrapper } = await dialog({ createAnswer: { status: 422, body: { type: 'urn:oea:problem:validation-failed', title: 'x', status: 422, errors: [{ field: 'name', message: 'The name must not be blank.', code: 'REQUIRED' }] } } })
    await type('block-name', 'x')
    await fillAbb(wrapper, 'organization')
    byId('block-save')!.click()
    await flushPromises()
    expect(byId('block-dialog')!.textContent).toContain('The name must not be blank.')
  })

  it('shows a message for a 403', async () => {
    const { wrapper } = await dialog({ createAnswer: { status: 403, body: { type: 'urn:oea:problem:forbidden', title: 'Forbidden', status: 403 } } })
    await type('block-name', 'Secret')
    await fillAbb(wrapper, 'organization')
    byId('block-save')!.click()
    await flushPromises()
    expect(byId('block-failure')!.textContent).toContain('You may not write a value of a restricted property.')
  })

  it('does not offer to save without a name', async () => {
    await dialog()
    expect(byId('block-save')!.hasAttribute('disabled')).toBe(true)
    await type('block-name', 'x')
    expect(byId('block-save')!.hasAttribute('disabled')).toBe(false)
  })
})

describe('the form "New building block" for patterns and reference architectures', () => {
  async function chooseKind(wrapper: VueWrapper, kind: 'pattern' | 'referenceArchitecture') {
    await (wrapper.findAllComponents(USelect)[0] as unknown as VueWrapper).setValue(kind)
    await flushPromises()
    await flushPromises()
  }

  it('offers the four kinds and only three while the pattern part is unset', async () => {
    const { wrapper } = await dialog()
    const kinds = ((wrapper.findAllComponents(USelect)[0]!.props() as unknown as { items: unknown }).items as { value: string }[]).map((item) => item.value)
    expect(kinds).toEqual(['abb', 'sbb', 'pattern', 'referenceArchitecture'])
    const model = { ...continuumModel(), pattern: { metatypeId: null, metatypeName: null } }
    const fetchFn = continuumApi({})
    const without = mount(NewBuildingBlockDialog, { props: { model, fetchFn }, global: { plugins: [ui] }, attachTo: document.body })
    mounted.push(without)
    await flushPromises()
    expect(((without.findAllComponents(USelect)[0]!.props() as unknown as { items: unknown }).items as { value: string }[]).map((item) => item.value)).toEqual(['abb', 'sbb', 'referenceArchitecture'])
  })

  it('offers the problem as a required field and the related patterns for a pattern', async () => {
    const { wrapper } = await dialog()
    await chooseKind(wrapper, 'pattern')
    expect(byId('block-property-Pattern Problem')!.innerHTML.includes("after:content-['*']")).toBe(true)
    expect(byId('block-property-Pattern Solution')!.innerHTML.includes("after:content-['*']")).toBe(false)
    expect(byId('block-related')).not.toBeNull()
    expect(byId('block-composed')).toBeNull()
    expect(byId('block-refines')).toBeNull()
  })

  it('sends a pattern with the related patterns in the order chosen and searches patterns', async () => {
    const { wrapper, recorded } = await dialog()
    await chooseKind(wrapper, 'pattern')
    expect(recorded.some((request) => request.path.includes('kind=pattern'))).toBe(true)
    await type('block-name', 'Saga')
    await (wrapper.findAll('textarea')[0] ?? { setValue: async () => undefined }).setValue('A problem')
    await menuOf(wrapper).vm.$emit('update:modelValue', ['606', '605'])
    await flushPromises()
    byId('block-save')!.click()
    await flushPromises()
    expect(posts(recorded)[0]).toMatchObject({ kind: 'pattern', name: 'Saga', relatedIds: [606, 605] })
  })

  it('shows "Pattern Problem is a mandatory field." at "Problem" and keeps the input for PROBLEM_REQUIRED', async () => {
    const { wrapper } = await dialog()
    await chooseKind(wrapper, 'pattern')
    await type('block-name', 'API Gateway')
    byId('block-save')!.click()
    await flushPromises()
    expect(wrapper.emitted('created')).toBeUndefined()
    expect(byId('block-property-Pattern Problem')!.textContent).toContain('Pattern Problem is a mandatory field.')
    expect((byId('block-name') as HTMLInputElement).value).toBe('API Gateway')
  })

  it.each([
    { count: 50, refused: false },
    { count: 51, refused: true },
  ])('takes 50 related patterns and refuses a 51st with a message ($count)', async ({ count, refused }) => {
    const { wrapper } = await dialog()
    await chooseKind(wrapper, 'pattern')
    const menu = menuOf(wrapper)
    await menu.vm.$emit('update:modelValue', Array.from({ length: count }, (_, index) => String(2000 + index)))
    await flushPromises()
    expect(byId('block-too-many-related') !== null).toBe(refused)
    expect(((menu.props() as { modelValue: string[] }).modelValue).length).toBe(refused ? 0 : 50)
    if (refused) expect(byId('block-too-many-related')!.textContent).toContain('At most 50 patterns')
  })

  it.each([
    { count: 100, refused: false },
    { count: 101, refused: true },
  ])('takes 100 composed entries and refuses a 101st with a message ($count)', async ({ count, refused }) => {
    const { wrapper } = await dialog()
    await chooseKind(wrapper, 'referenceArchitecture')
    const menu = menuOf(wrapper)
    await menu.vm.$emit('update:modelValue', Array.from({ length: count }, (_, index) => String(3000 + index)))
    await flushPromises()
    expect(byId('block-too-many-composed') !== null).toBe(refused)
    expect(((menu.props() as { modelValue: string[] }).modelValue).length).toBe(refused ? 0 : 100)
  })

  it('searches ABBs and patterns for the composition and merges them by name', async () => {
    const { wrapper, recorded } = await dialog()
    await chooseKind(wrapper, 'referenceArchitecture')
    const searches = recorded.filter((request) => request.path.includes('/continuum/building-blocks') && request.path.includes('kind=')).map((request) => request.path)
    expect(searches.some((path) => path.includes('kind=abb'))).toBe(true)
    expect(searches.some((path) => path.includes('kind=pattern'))).toBe(true)
    const names = ((menuOf(wrapper).props() as unknown as { items: unknown }).items as { label: string }[]).map((item) => item.label)
    expect(names).toEqual([...names].sort((a, b) => a.localeCompare(b)))
  })

  it('shows the warning without composition, takes it away with one pattern and still sends the request', async () => {
    const { wrapper, recorded } = await dialog()
    await chooseKind(wrapper, 'referenceArchitecture')
    expect(byId('block-without-composition')!.textContent).toContain('Reference architecture without ABBs and patterns is an empty blueprint')
    await type('block-name', 'Draft Platform 2')
    await fillAbb(wrapper, 'organization')
    expect(byId('block-save')!.hasAttribute('disabled')).toBe(false)
    byId('block-save')!.click()
    await flushPromises()
    expect(posts(recorded)[0]).toMatchObject({ kind: 'referenceArchitecture', name: 'Draft Platform 2' })
    expect(posts(recorded)[0]).not.toHaveProperty('composedOfIds')
    await menuOf(wrapper).vm.$emit('update:modelValue', ['605'])
    await flushPromises()
    expect(byId('block-without-composition')).toBeNull()
  })

  it('sends the composition in the order chosen', async () => {
    const { wrapper, recorded } = await dialog()
    await chooseKind(wrapper, 'referenceArchitecture')
    await type('block-name', 'Composed Platform')
    await fillAbb(wrapper, 'organization')
    await menuOf(wrapper).vm.$emit('update:modelValue', ['605', '601'])
    await flushPromises()
    byId('block-save')!.click()
    await flushPromises()
    expect(posts(recorded)[0]).toMatchObject({ composedOfIds: [605, 601] })
  })

  it('marks the first chosen entry for a 422 at composedOfIds[0]', async () => {
    const { wrapper } = await dialog()
    await chooseKind(wrapper, 'referenceArchitecture')
    await type('block-name', 'Broken Platform')
    await fillAbb(wrapper, 'organization')
    await menuOf(wrapper).vm.$emit('update:modelValue', ['99999', '601'])
    await flushPromises()
    byId('block-save')!.click()
    await flushPromises()
    expect(wrapper.emitted('created')).toBeUndefined()
    expect(byId('block-composed')!.closest('[class]')!.parentElement!.textContent).toContain('No active ABB or pattern has this ID.')
  })

  it('marks "Industry" required for a reference architecture on the industry level', async () => {
    const { wrapper } = await dialog()
    await chooseKind(wrapper, 'referenceArchitecture')
    const star = () => byId('block-property-Industry')!.innerHTML.includes("after:content-['*']")
    expect(star()).toBe(false)
    await propertySelect(wrapper, 'Continuum Level').setValue('industry')
    await flushPromises()
    expect(star()).toBe(true)
  })
})

describe('the library page and the form', () => {
  it('opens the form for a writer, closes it after 201 and shows the new card in its column', async () => {
    session.me = ME_LIBRARY_WRITER as never
    const router = testRouter()
    await router.push('/continuum')
    const wrapper = mount(ContinuumLibraryPage, { props: { fetchFn: continuumApi({ me: ME_LIBRARY_WRITER }) }, global: { plugins: [ui, router] }, attachTo: document.body })
    mounted.push(wrapper)
    await flushPromises()
    await flushPromises()
    byId('block-new')!.click()
    await flushPromises()
    await flushPromises()
    const form = wrapper.findComponent(NewBuildingBlockDialog)
    expect(form.exists()).toBe(true)
    await type('block-name', 'Fresh ABB')
    await fillAbb(form as unknown as VueWrapper, 'organization')
    byId('block-save')!.click()
    await flushPromises()
    await flushPromises()
    expect(byId('block-dialog')).toBeNull()
    expect(byId(`continuum-column-${CONTINUUM_IDS.organization}`)!.textContent).toContain('Fresh ABB')
    expect(byId('block-created')).not.toBeNull()
  })

  it('offers no form to a reader', async () => {
    session.me = ME_LIBRARY_READER as never
    const router = testRouter()
    await router.push('/continuum')
    const wrapper = mount(ContinuumLibraryPage, { props: { fetchFn: continuumApi({ me: ME_LIBRARY_READER }) }, global: { plugins: [ui, router] }, attachTo: document.body })
    mounted.push(wrapper)
    await flushPromises()
    expect(byId('block-new')).toBeNull()
  })
})
