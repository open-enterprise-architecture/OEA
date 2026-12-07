import { flushPromises } from '@vue/test-utils'
import { beforeEach, describe, expect, it } from 'vitest'
import { metatypeById } from '../state/store'
import { session } from '../../../shared/state/session'
import { IDS } from '../../../test/metamodel'
import { choose, field, mountWithMetamodel } from '../../../test/metamodelMount'
import MetatypeDialog from './MetatypeDialog.vue'

// spec metamodel/configuration-screen "Editing metatypes" and "Warning on a collision"
describe('MetatypeDialog', () => {
  beforeEach(() => {
    session.me = undefined
  })

  it('creates an organization metatype with a base type', async () => {
    const { wrapper, api } = await mountWithMetamodel(MetatypeDialog)
    await field(wrapper, 'metatype-name').setValue('  SecurityZone ')
    await field(wrapper, 'metatype-abbreviation').setValue('SZ')
    await choose(wrapper, 'metatype-base', IDS.zone)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    const post = api.requests.find((request) => request.method === 'POST')!
    expect(post.body).toEqual(expect.objectContaining({ name: 'SecurityZone', abbreviation: 'SZ', baseMetatypeId: IDS.zone, isConnection: false }))
    expect(post.ifMatch).toBeUndefined()
    expect(wrapper.emitted('saved')).toHaveLength(1)
  })

  // spec metamodel/configuration-screen "Creating a connection metatype" (us-036-connection-metatypes)
  it('creates a connection metatype with allowed sources and targets', async () => {
    const { wrapper, api } = await mountWithMetamodel(MetatypeDialog)
    await field(wrapper, 'metatype-name').setValue('Contains')
    wrapper.findAllComponents({ name: 'Switch' })[0]!.vm.$emit('update:modelValue', true)
    await flushPromises()
    const menus = wrapper.findAllComponents({ name: 'SelectMenu' })
    expect(menus).toHaveLength(2)
    menus[0]!.vm.$emit('update:modelValue', [IDS.zone])
    menus[1]!.vm.$emit('update:modelValue', [IDS.component])
    await flushPromises()
    // only connection metatypes can be the base type of a connection metatype
    const base = wrapper.findAllComponents({ name: 'Select' }).find((candidate) => candidate.vm.$attrs['data-testid'] === 'metatype-base')!
    expect((base.props('items') as { value: string }[]).map((item) => item.value)).toEqual(['-', IDS.dataFlow])
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(api.requests.find((request) => request.method === 'POST')?.body).toEqual(
      expect.objectContaining({
        name: 'Contains',
        isConnection: true,
        allowedSourceMetatypeIds: [IDS.zone],
        allowedTargetMetatypeIds: [IDS.component],
      }),
    )
  })

  // spec metamodel/architecture-layers "Assign a layer" (change s17-architecture-layers)
  it('offers the layers and None, and sends no layer by default', async () => {
    const { wrapper, api } = await mountWithMetamodel(MetatypeDialog)
    const layer = wrapper.findAllComponents({ name: 'Select' }).find((candidate) => candidate.vm.$attrs['data-testid'] === 'metatype-layer')!
    expect((layer.props('items') as { label: string; value: string }[]).map((item) => item.label)).toEqual(['No layer', 'Business', 'Application', 'Technology', 'Strategy'])
    expect(layer.props('modelValue')).toBe('-')
    await field(wrapper, 'metatype-name').setValue('Zone 3')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(api.requests.find((request) => request.method === 'POST')?.body).toEqual(expect.objectContaining({ architectureLayerId: null }))
  })

  it('sends the chosen layer and shows it when editing', async () => {
    const { wrapper, api } = await mountWithMetamodel(MetatypeDialog)
    await field(wrapper, 'metatype-name').setValue('Zone 4')
    await choose(wrapper, 'metatype-layer', IDS.layerStrategy)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(api.requests.find((request) => request.method === 'POST')?.body).toEqual(expect.objectContaining({ architectureLayerId: IDS.layerStrategy }))
    expect(api.state.metatypes.at(-1)!.architectureLayerId).toBe(IDS.layerStrategy)

    const { wrapper: editing, api: other } = await mountWithMetamodel(MetatypeDialog, () => ({ metatype: { ...metatypeById(IDS.zone)!, architectureLayerId: IDS.layerStrategy } }))
    const layer = editing.findAllComponents({ name: 'Select' }).find((candidate) => candidate.vm.$attrs['data-testid'] === 'metatype-layer')!
    expect(layer.props('modelValue')).toBe(IDS.layerStrategy)
    await choose(editing, 'metatype-layer', '-')
    await editing.get('form').trigger('submit')
    await flushPromises()
    expect(other.requests.find((request) => request.method === 'PUT')?.body).toEqual(expect.objectContaining({ architectureLayerId: null }))
  })

  it('shows an unknown layer at its field', async () => {
    const { wrapper } = await mountWithMetamodel(MetatypeDialog)
    await field(wrapper, 'metatype-name').setValue('Zone 5')
    await choose(wrapper, 'metatype-layer', 'f1000000-0000-4000-8000-0000000000ff')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('This value is not accepted.')
    expect(wrapper.emitted('saved')).toBeUndefined()
  })

  // spec metamodel/connection-metatypes "Composition mark" (us-135-component-hierarchy)
  it('shows the switch "Composition" only for a connection metatype and sends the mark', async () => {
    const { wrapper, api } = await mountWithMetamodel(MetatypeDialog)
    expect(wrapper.find('[data-testid="metatype-composition"]').exists()).toBe(false)
    await field(wrapper, 'metatype-name').setValue('Composed of')
    wrapper.findAllComponents({ name: 'Switch' })[0]!.vm.$emit('update:modelValue', true)
    await flushPromises()
    expect(wrapper.find('[data-testid="metatype-composition"]').exists()).toBe(true)
    wrapper.findAllComponents({ name: 'Switch' }).find((candidate) => candidate.vm.$attrs['data-testid'] === 'metatype-composition')!.vm.$emit('update:modelValue', true)
    await flushPromises()
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(api.requests.find((request) => request.method === 'POST')?.body).toEqual(expect.objectContaining({ isConnection: true, isComposition: true }))
  })

  it('sends no mark for an element metatype', async () => {
    const { wrapper, api } = await mountWithMetamodel(MetatypeDialog)
    await field(wrapper, 'metatype-name').setValue('Zone 2')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(api.requests.find((request) => request.method === 'POST')?.body).toEqual(expect.objectContaining({ isConnection: false, isComposition: false }))
  })

  it('shows the mark of a connection metatype that is the composition when editing', async () => {
    const { wrapper } = await mountWithMetamodel(MetatypeDialog, { metatype: { ...metatypeById(IDS.dataFlow)!, isComposition: true } })
    const marked = wrapper.findAllComponents({ name: 'Switch' }).find((candidate) => candidate.vm.$attrs['data-testid'] === 'metatype-composition')!
    expect(marked.props('modelValue')).toBe(true)
  })

  it('offers no connection switch when editing', async () => {
    const { wrapper } = await mountWithMetamodel(MetatypeDialog, () => ({ metatype: metatypeById(IDS.dataFlow) }))
    expect(wrapper.find('[data-testid="metatype-connection"]').exists()).toBe(false)
    expect(wrapper.findAllComponents({ name: 'SelectMenu' })[0]!.props('modelValue')).toEqual([IDS.component])
  })

  // "Name already taken"
  it('shows a taken name at the field and creates nothing', async () => {
    const { wrapper, api } = await mountWithMetamodel(MetatypeDialog)
    await field(wrapper, 'metatype-name').setValue('application component')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.text()).toContain('This name is already used, regardless of upper and lower case.')
    expect(wrapper.emitted('saved')).toBeUndefined()
    expect(api.state.metatypes).toHaveLength(5)
  })

  // "Overwriting after a warning"
  it('warns on a collision with the current state and overwrites on request', async () => {
    const { wrapper, api } = await mountWithMetamodel(MetatypeDialog, () => ({ metatype: metatypeById(IDS.zone) }))
    api.changeElsewhere(IDS.zone, 'NET')
    await field(wrapper, 'metatype-abbreviation').setValue('ZN')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    expect(wrapper.find('[data-testid="collision-warning"]').exists()).toBe(true)
    expect(wrapper.get('[data-testid="collision-abbreviation"]').text()).toBe('NET')
    expect(api.requests.filter((request) => request.method === 'PUT').map((request) => request.ifMatch)).toEqual(['"3"'])

    await wrapper.get('[data-testid="collision-overwrite"]').trigger('click')
    await flushPromises()
    expect(api.requests.filter((request) => request.method === 'PUT').map((request) => request.ifMatch)).toEqual(['"3"', '"4"'])
    expect(api.state.metatypes.find((metatype) => metatype.id === IDS.zone)?.abbreviation).toBe('ZN')
    expect(wrapper.emitted('saved')).toHaveLength(1)
  })

  it('discards the input after a collision', async () => {
    const { wrapper, api } = await mountWithMetamodel(MetatypeDialog, () => ({ metatype: metatypeById(IDS.zone) }))
    api.changeElsewhere(IDS.zone, 'NET')
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    await wrapper.get('[data-testid="collision-discard"]').trigger('click')
    expect(wrapper.emitted('cancel')).toHaveLength(1)
    expect(api.state.metatypes.find((metatype) => metatype.id === IDS.zone)?.abbreviation).toBe('NET')
  })
})
