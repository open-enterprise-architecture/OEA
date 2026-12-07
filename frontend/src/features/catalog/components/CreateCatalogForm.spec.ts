import ui from '@nuxt/ui/vue-plugin'
import { flushPromises, mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import { CATALOG, INFORMATION_FLOW, METATYPES, NAME_TAKEN } from '../../../test/catalogs'
import { routedFetch, type RecordedRequest } from '../../../test/fetch'
import CreateCatalogForm from './CreateCatalogForm.vue'

async function mountForm(
  canManage: boolean,
  created: { status?: number; body: unknown; contentType?: string },
  metatypes: unknown[] = METATYPES,
) {
  const recorded: RecordedRequest[] = []
  const fetchFn = routedFetch(
    { '/api/v1/metamodel/metatypes': { body: metatypes }, '/api/v1/catalogs': created },
    recorded,
  )
  const wrapper = mount(CreateCatalogForm, { props: { fetchFn, canManage }, global: { plugins: [ui] } })
  await flushPromises()
  return { wrapper, recorded }
}

function radio(wrapper: Awaited<ReturnType<typeof mountForm>>['wrapper'], group: string, value: string) {
  return wrapper.get(`[data-testid="${group}"] [value="${value}"]`)
}

async function submit(wrapper: Awaited<ReturnType<typeof mountForm>>['wrapper'], name: string) {
  await wrapper.get('[data-testid="catalog-name"] input, input[data-testid="catalog-name"]').setValue(name)
  await wrapper.get('form').trigger('submit')
  await flushPromises()
}

describe('CreateCatalogForm', () => {
  it('creates a shared catalog with the first entity type and emits it', async () => {
    const { wrapper, recorded } = await mountForm(true, { status: 201, body: CATALOG })
    await submit(wrapper, '  Application Inventory  ')
    const post = recorded.find((request) => request.init?.method === 'POST')
    expect(JSON.parse(String(post?.init?.body))).toEqual({
      name: 'Application Inventory',
      description: '',
      primaryMetatypeId: '5a000000-0000-4000-8000-000000000001',
      scope: 'instance',
      defaultJoinMode: 'aggregate',
    })
    expect(wrapper.emitted('created')?.[0]).toEqual([CATALOG])
  })

  // US-080: a connection metatype is a primary metatype like any other, offered in its own group
  it('groups the entity types into elements and connections', async () => {
    const { wrapper, recorded } = await mountForm(true, { status: 201, body: CATALOG }, [INFORMATION_FLOW, ...METATYPES])
    const select = wrapper.findAllComponents({ name: 'Select' }).find((component) => component.vm.$attrs['data-testid'] === 'catalog-type')!
    const groups = select.props('items') as { type?: string; label: string; value?: string }[][]
    expect(groups.map((group) => group[0]!.label)).toEqual(['Elements', 'Connections'])
    expect(groups[1]!.slice(1).map((item) => item.label)).toEqual(['Information Flow'])
    select.vm.$emit('update:modelValue', INFORMATION_FLOW.id)
    await flushPromises()
    await submit(wrapper, 'Data Flow Overview')
    const post = recorded.find((request) => request.init?.method === 'POST')
    expect(JSON.parse(String(post?.init?.body)).primaryMetatypeId).toBe(INFORMATION_FLOW.id)
  })

  // spec "Collision in the creation form"
  it('shows a name collision at the name field and stays open', async () => {
    const { wrapper } = await mountForm(true, NAME_TAKEN)
    await submit(wrapper, 'Application Inventory')
    expect(wrapper.text()).toContain('A catalog with this name already exists')
    expect(wrapper.emitted('created')).toBeUndefined()
    expect(wrapper.find('[data-testid="create-catalog-form"]').exists()).toBe(true)
  })

  // spec "Viewer opens the creation form"
  it('preselects personal and disables shared without catalog:manage', async () => {
    const { wrapper } = await mountForm(false, { status: 201, body: CATALOG })
    expect(radio(wrapper, 'catalog-scope', 'personal').attributes('aria-checked')).toBe('true')
    expect(radio(wrapper, 'catalog-scope', 'instance').attributes('disabled')).toBeDefined()
  })

  it('does not call the API without a name', async () => {
    const { wrapper, recorded } = await mountForm(true, { status: 201, body: CATALOG })
    await submit(wrapper, '   ')
    expect(recorded.filter((request) => request.init?.method === 'POST')).toHaveLength(0)
    expect(wrapper.text()).toContain('Enter a name with 1 to 255 characters.')
  })

  it('accepts a name of 255 and a description of 1000 characters and refuses one more', async () => {
    const { wrapper, recorded } = await mountForm(true, { status: 201, body: CATALOG })
    const posts = () => recorded.filter((request) => request.init?.method === 'POST')
    const description = wrapper.get('[data-testid="catalog-description"] textarea, textarea[data-testid="catalog-description"]')
    await description.setValue('d'.repeat(1001))
    await submit(wrapper, 'n'.repeat(256))
    expect(posts()).toHaveLength(0)
    expect(wrapper.text()).toContain('Enter a name with 1 to 255 characters.')
    await description.setValue('d'.repeat(1000))
    await submit(wrapper, 'n'.repeat(255))
    expect(posts()).toHaveLength(1)
    expect(JSON.parse(posts()[0]!.init!.body as string)).toMatchObject({ name: 'n'.repeat(255), description: 'd'.repeat(1000) })
  })

  it('maps other rejected fields to their messages', async () => {
    const { wrapper } = await mountForm(true, {
      status: 422,
      contentType: 'application/problem+json',
      body: { type: 'urn:oea:problem:validation-failed', title: 'Invalid', status: 422, invalidFields: ['primaryMetatypeId'] },
    })
    await submit(wrapper, 'Inventory')
    expect(wrapper.text()).toContain('Select an entity type of the metamodel.')
  })
})
