import { flushPromises } from '@vue/test-utils'
import { beforeEach, describe, expect, it } from 'vitest'
import { metatypeById } from '../state/store'
import { session } from '../../../shared/state/session'
import { IDS } from '../../../test/metamodel'
import { choose, mountWithMetamodel, select } from '../../../test/metamodelMount'
import MandatoryConnectionDialog from './MandatoryConnectionDialog.vue'
import MetatypeDetail from './MetatypeDetail.vue'

// spec metamodel/mandatory-connections "Mandatory connections on the metamodel screen" (US-189)
type Mounted = Awaited<ReturnType<typeof mountWithMetamodel>>
const values = (wrapper: Mounted['wrapper'], testId: string) => (select(wrapper, testId)!.props('items') as { value: string }[]).map((item) => item.value)

async function submit(wrapper: Mounted['wrapper']) {
  await wrapper.get('form').trigger('submit')
  await flushPromises()
}

describe('MandatoryConnectionDialog', () => {
  beforeEach(() => {
    session.me = undefined
  })

  const open = (id: string) => mountWithMetamodel(MandatoryConnectionDialog, () => ({ metatype: metatypeById(id) }))

  it('defines the connection with its direction and the type at the other end', async () => {
    const { wrapper, api } = await open(IDS.component)
    expect(values(wrapper, 'mandatory-connection-type')).toEqual([`${IDS.dataFlow}|outgoing`, `${IDS.dataFlow}|incoming`])
    await choose(wrapper, 'mandatory-connection-type', `${IDS.dataFlow}|incoming`)
    // the other end offers what the connection type allows there
    expect(values(wrapper, 'mandatory-connection-other')).toEqual(['-', IDS.component])
    await choose(wrapper, 'mandatory-connection-other', IDS.component)
    await submit(wrapper)
    expect(api.requests.find((request) => request.method === 'POST')).toEqual(
      expect.objectContaining({
        path: `/api/v1/metamodel/metatypes/${IDS.component}/mandatory-connections`,
        body: { connectionMetatypeId: IDS.dataFlow, direction: 'incoming', otherMetatypeId: IDS.component },
        ifMatch: '"1"',
      }),
    )
    expect(wrapper.emitted('saved')).toHaveLength(1)
  })

  it('sends no type for any type at the other end', async () => {
    const { wrapper, api } = await open(IDS.component)
    await choose(wrapper, 'mandatory-connection-type', `${IDS.dataFlow}|outgoing`)
    await submit(wrapper)
    expect(api.requests.find((request) => request.method === 'POST')!.body).toEqual(expect.objectContaining({ otherMetatypeId: null }))
  })

  it('asks for the connection type and sends nothing without one', async () => {
    const { wrapper, api } = await open(IDS.component)
    await submit(wrapper)
    expect(wrapper.text()).toContain('Choose a connection type.')
    expect(api.requests.some((request) => request.method === 'POST')).toBe(false)
  })

  it('offers nothing when no connection type allows the type', async () => {
    const { wrapper } = await open(IDS.zone)
    expect(wrapper.get('[data-testid="mandatory-connection-no-types"]').text()).toBe('No connection type allows this entity type.')
  })

  it('names a connection that is mandatory already and the maximum', async () => {
    const { wrapper, api } = await open(IDS.component)
    const type = { id: IDS.dataFlow, name: 'Data Flow', abbreviation: 'DF' }
    const rule = (index: number) => ({ id: `r${index}`, connectionMetatype: type, direction: 'outgoing' as const, otherMetatype: null, inheritedFrom: null })
    const stored = api.state.metatypes.find((metatype) => metatype.id === IDS.component)!
    stored.mandatoryConnections = [rule(0)]
    await choose(wrapper, 'mandatory-connection-type', `${IDS.dataFlow}|outgoing`)
    await submit(wrapper)
    expect(wrapper.get('[data-testid="mandatory-connection-failure"]').text()).toContain('already mandatory')
    stored.mandatoryConnections = Array.from({ length: 20 }, (_, index) => rule(index))
    await choose(wrapper, 'mandatory-connection-type', `${IDS.dataFlow}|incoming`)
    await submit(wrapper)
    expect(wrapper.get('[data-testid="mandatory-connection-failure"]').text()).toContain('maximum of 20')
    expect(wrapper.emitted('saved')).toBeUndefined()
  })

  it('warns when someone else changed the type meanwhile', async () => {
    const { wrapper, api } = await open(IDS.component)
    api.state.metatypes.find((metatype) => metatype.id === IDS.component)!.version = 4
    await choose(wrapper, 'mandatory-connection-type', `${IDS.dataFlow}|outgoing`)
    await submit(wrapper)
    expect(wrapper.text()).toContain('Changed by someone else meanwhile')
  })
})

describe('the mandatory connections of a type', () => {
  beforeEach(() => {
    session.me = undefined
  })

  const open = (id: string, canWrite = true) => mountWithMetamodel(MetatypeDetail, () => ({ metatype: metatypeById(id), canWrite }))
  const rows = (wrapper: Mounted['wrapper']) => wrapper.findAll('[data-testid="mandatory-connection-row"]')

  it('lists an own one that can be removed', async () => {
    const { wrapper, api } = await open(IDS.zone)
    expect(rows(wrapper).map((row) => row.text())).toEqual([expect.stringContaining('Located In → (outgoing)')])
    expect(rows(wrapper)[0]!.text()).toContain('Any type')
    await wrapper.get('[data-testid="mandatory-connection-remove"]').trigger('click')
    await flushPromises()
    document.querySelector<HTMLButtonElement>('[data-testid="delete-confirm"]')!.click()
    await flushPromises()
    expect(api.requests.find((request) => request.method === 'DELETE')).toEqual(
      expect.objectContaining({ path: `/api/v1/metamodel/metatypes/${IDS.zone}/mandatory-connections/${IDS.zoneRule}`, ifMatch: '"3"' }),
    )
    await wrapper.setProps({ metatype: metatypeById(IDS.zone) })
    expect(rows(wrapper)).toHaveLength(0)
    expect(wrapper.get('[data-testid="mandatory-connection-empty"]').text()).toBe('No mandatory connections.')
  })

  it('marks an inherited one, which is not removed here', async () => {
    const { wrapper } = await open(IDS.cloudZone)
    expect(rows(wrapper)[0]!.text()).toContain('Inherited from Network Zone')
    expect(wrapper.find('[data-testid="mandatory-connection-remove"]').exists()).toBe(false)
  })

  it('offers no change to a reader and no section for a connection type', async () => {
    const reader = await open(IDS.zone, false)
    expect(rows(reader.wrapper)).toHaveLength(1)
    expect(reader.wrapper.find('[data-testid="mandatory-connection-new"]').exists()).toBe(false)
    expect(reader.wrapper.find('[data-testid="mandatory-connection-remove"]').exists()).toBe(false)
    reader.wrapper.unmount()
    const flow = await open(IDS.dataFlow)
    expect(flow.wrapper.find('[data-testid="mandatory-connections"]').exists()).toBe(false)
  })
})
