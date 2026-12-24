import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { emitLive } from '../../../shared/live/live'
import type { SolutionDelta } from '../api/solutions'
import { APPLICATION, COST, DELTAS, EDITOR, OWNER, USERS, proposedValue, solutionApi } from '../../../test/solutions'
import SolutionDeltaDialog from './SolutionDeltaDialog.vue'

// the spell checking of the text fields measures on the next tick; unmounting ends it with the test
enableAutoUnmount(afterEach)

// spec solution/solution-deltas "Edit a proposed entity" (US-177; design D1, D6 of us-177-edit-proposed-entity): the dialog
// "Edit proposed entity" is the dialog "New entity" with a delta
const ERP = '5d000000-0000-4000-8000-000000000002'
const OTHER = { id: 9, name: 'Olga Ott' }

function proposed(extra: Partial<SolutionDelta> = {}): SolutionDelta {
  return {
    ...structuredClone(DELTAS[0]!),
    properties: [proposedValue(OWNER, 'Logistics'), proposedValue(USERS, '40')],
    fieldEditors: [
      { field: 'name', propertyDefId: null, lastEditedBy: EDITOR },
      { field: 'property', propertyDefId: OWNER, lastEditedBy: EDITOR },
      { field: 'property', propertyDefId: USERS, lastEditedBy: EDITOR },
    ],
    ...extra,
  }
}

async function mountDialog(delta: SolutionDelta = proposed(), options: Parameters<typeof solutionApi>[0] = {}) {
  const api = solutionApi({ deltas: [structuredClone(delta)], ...options })
  const wrapper = mount(SolutionDeltaDialog, { props: { solutionId: ERP, delta, fetchFn: api.fetch }, global: { plugins: [ui] } })
  await flushPromises()
  return Object.assign(wrapper, { api })
}

function input(wrapper: VueWrapper, testId: string) {
  const field = wrapper.get(`[data-testid="${testId}"]`)
  return ['INPUT', 'TEXTAREA'].includes(field.element.tagName) ? field : field.get('input, textarea')
}

async function save(wrapper: VueWrapper) {
  await wrapper.get('form').trigger('submit')
  await flushPromises()
}

describe('SolutionDeltaDialog as "Edit proposed entity"', () => {
  it('shows the metatype as text and the fields of the delta', async () => {
    const wrapper = await mountDialog()
    expect(wrapper.get('[data-testid="delta-metatype-text"]').text()).toBe('Application')
    expect(wrapper.find('[data-testid="delta-metatype"]').exists()).toBe(false)
    expect((input(wrapper, 'delta-name').element as HTMLInputElement).value).toBe('Warehouse Cloud')
    expect((input(wrapper, 'delta-description').element as HTMLTextAreaElement).value).toBe('Cloud WMS for DACH')
    expect((input(wrapper, 'delta-property-Owner').element as HTMLInputElement).value).toBe('Logistics')
    expect((input(wrapper, 'delta-property-Users').element as HTMLInputElement).value).toBe('40')
    expect(wrapper.get('[data-testid="delta-save"]').text()).toBe('Save changes')
  })

  it('sends the whole content with the version of the delta and emits the saved delta', async () => {
    const wrapper = await mountDialog(proposed({ version: 3 }))
    await input(wrapper, 'delta-name').setValue('Warehouse Cloud 2')
    await input(wrapper, 'delta-property-Users').setValue('55')
    await save(wrapper)
    expect(wrapper.api.ifMatches).toEqual(['"3"'])
    expect(wrapper.api.deltaPuts).toEqual([
      {
        name: 'Warehouse Cloud 2',
        description: 'Cloud WMS for DACH',
        properties: [
          { propertyDefId: OWNER, value: 'Logistics' },
          { propertyDefId: USERS, value: '55' },
        ],
      },
    ])
    expect(wrapper.emitted('saved')![0]![0]).toMatchObject({ name: 'Warehouse Cloud 2', version: 4 })
    expect(wrapper.emitted('created')).toBeUndefined()
  })

  it('removes a description and a value that were cleared', async () => {
    const wrapper = await mountDialog()
    await input(wrapper, 'delta-description').setValue('')
    await input(wrapper, 'delta-property-Users').setValue('')
    await save(wrapper)
    expect(wrapper.api.deltaPuts).toEqual([{ name: 'Warehouse Cloud', properties: [{ propertyDefId: OWNER, value: 'Logistics' }] }])
  })

  it('shows a restricted value as text without an input and never sends it', async () => {
    const hidden = { propertyDefId: COST, propertyName: 'Cost', dataType: 'integer', redacted: true } as SolutionDelta['properties'][number]
    const wrapper = await mountDialog(proposed({ properties: [proposedValue(OWNER, 'Logistics'), hidden] }))
    expect(wrapper.get('[data-testid="delta-property-Cost"]').text()).toContain('Restricted')
    expect(wrapper.find('[data-testid="delta-property-Cost"] input').exists()).toBe(false)
    await input(wrapper, 'delta-name').setValue('Warehouse Cloud 2')
    await save(wrapper)
    expect(JSON.stringify(wrapper.api.deltaPuts)).not.toContain(COST)
    expect(wrapper.emitted('saved')).toHaveLength(1)
  })

  it('sends the value of a property without an active mapping as it is', async () => {
    const gone = proposedValue('7b000000-0000-4000-8000-0000000000ff', 'old value')
    const wrapper = await mountDialog(proposed({ properties: [proposedValue(OWNER, 'Logistics'), gone] }))
    await input(wrapper, 'delta-name').setValue('Warehouse Cloud 2')
    await save(wrapper)
    expect(wrapper.api.deltaPuts[0]).toMatchObject({
      properties: expect.arrayContaining([{ propertyDefId: gone.propertyDefId, value: 'old value' }]),
    })
  })

  it('shows the duplicate at the name and the rejected value at its property, and stays open', async () => {
    const wrapper = await mountDialog(proposed(), { deltas: [proposed(), { ...proposed(), id: 'ae000000-0000-4000-8000-0000000000aa', name: 'Scanner Cloud' }] })
    await input(wrapper, 'delta-name').setValue('scanner cloud')
    await save(wrapper)
    expect(wrapper.text()).toContain('A delta already exists for this entity in this solution')
    expect(wrapper.emitted('saved')).toBeUndefined()
    await input(wrapper, 'delta-name').setValue('Warehouse Cloud')
    await input(wrapper, 'delta-property-Users').setValue('1.5')
    await save(wrapper)
    expect(wrapper.get('[data-testid="delta-property-Users"]').text()).toContain('The value must be an integer.')
    expect(wrapper.emitted('saved')).toBeUndefined()
  })

  it('reports a completed solution and a restricted value', async () => {
    const completed = await mountDialog(proposed(), { completeOnWrite: true })
    await save(completed)
    expect(completed.emitted('completed')).toHaveLength(1)
    const wrapper = await mountDialog(proposed({ properties: [proposedValue(OWNER, 'Logistics'), proposedValue(COST, '5')] }))
    await save(wrapper)
    expect(wrapper.get('[data-testid="delta-failure"]').text()).toContain('restricted property')
  })

  // boundaries of the name (255/256) and the description (2000/2001) are the maxlength of the inputs
  it.each([
    ['delta-name', 255],
    ['delta-description', 2000],
  ])('limits %s to %i characters', async (testId, max) => {
    const wrapper = await mountDialog()
    expect(input(wrapper, testId).attributes('maxlength')).toBe(String(max))
  })

  it('blocks saving with a blank name', async () => {
    const wrapper = await mountDialog()
    expect(wrapper.get('[data-testid="delta-save"]').attributes('disabled')).toBeUndefined()
    await input(wrapper, 'delta-name').setValue('   ')
    expect(wrapper.get('[data-testid="delta-save"]').attributes('disabled')).toBeDefined()
  })

  it('merges a save of someone else (412) and sends again, the own value wins', async () => {
    const wrapper = await mountDialog(proposed(), { staleOnce: true })
    await input(wrapper, 'delta-name').setValue('Mine')
    await save(wrapper)
    expect(wrapper.api.ifMatches).toEqual(['"1"', '"2"'])
    expect(wrapper.emitted('saved')![0]![0]).toMatchObject({ name: 'Mine', version: 3 })
  })

  it.each([
    [2, 'saves with the third attempt', true],
    [3, 'shows "Changed by someone else meanwhile" when the third is rejected too', false],
  ])('on %i stale answers in a row it %s', async (times, _label, saved) => {
    const wrapper = await mountDialog(proposed(), { staleTimes: times })
    await input(wrapper, 'delta-name').setValue('Mine')
    await save(wrapper)
    expect(wrapper.api.ifMatches).toEqual(['"1"', '"2"', '"3"'])
    expect(wrapper.emitted('saved')?.length ?? 0).toBe(saved ? 1 : 0)
    expect(wrapper.text().includes('Changed by someone else meanwhile')).toBe(!saved)
  })

  it('says that the solution is completed when the proposal has gone live meanwhile (412 and a delta with an entity ID)', async () => {
    const wrapper = await mountDialog(proposed(), { staleOnce: true })
    wrapper.api.deltas[0]!.entityId = 4711
    await save(wrapper)
    expect(wrapper.emitted('completed')).toHaveLength(1)
    expect(wrapper.get('[data-testid="delta-failure"]').text()).toContain('completed')
    expect(wrapper.emitted('saved')).toBeUndefined()
  })

  it('shows a failed request', async () => {
    const wrapper = await mountDialog()
    ;(wrapper.vm as unknown as { $: { props: { fetchFn: typeof fetch } } }).$.props.fetchFn = () => Promise.reject(new Error('offline'))
    await save(wrapper)
    expect(wrapper.get('[data-testid="delta-failure"]').text()).toContain('reach')
  })

  it('captures a proposed entity again when it was removed meanwhile, and says so', async () => {
    const wrapper = await mountDialog(proposed(), { deltas: [] })
    await input(wrapper, 'delta-name').setValue('Mine')
    await save(wrapper)
    expect(wrapper.find('[data-testid="delta-removed"]').exists()).toBe(true)
    expect(wrapper.emitted('saved')).toBeUndefined()
    await save(wrapper)
    expect(wrapper.api.deltaPosts).toEqual([
      { deltaType: 'new', metatypeId: APPLICATION, name: 'Mine', description: 'Cloud WMS for DACH', properties: expect.any(Array) },
    ])
    expect(wrapper.emitted('saved')).toHaveLength(1)
  })

  describe('concurrent edits', () => {
    beforeEach(() => {
      vi.spyOn(Math, 'random').mockReturnValue(0)
    })
    afterEach(() => vi.restoreAllMocks())

    async function hint() {
      emitLive({ type: 'changes', entities: [], catalogs: [], dashboards: [], solutions: [ERP], all: false })
      await new Promise((resolve) => setTimeout(resolve, 20))
      await flushPromises()
    }

    function someoneChanges(wrapper: Awaited<ReturnType<typeof mountDialog>>, field: 'name' | 'description', value: string) {
      const stored = wrapper.api.deltas[0]!
      stored[field] = value
      stored.version += 1
      stored.fieldEditors = [{ field, propertyDefId: null, lastEditedBy: OTHER }]
    }

    it('sends the newer value of a property without an input, not the one it was opened with', async () => {
      const gone = '7b000000-0000-4000-8000-0000000000ff'
      const wrapper = await mountDialog(proposed({ properties: [proposedValue(OWNER, 'Logistics'), proposedValue(gone, 'old value')] }))
      const stored = wrapper.api.deltas[0]!
      stored.properties = [proposedValue(OWNER, 'Logistics'), proposedValue(gone, 'new value')]
      stored.version += 1
      await hint()
      await input(wrapper, 'delta-name').setValue('Mine')
      await save(wrapper)
      expect(wrapper.api.deltaPuts[0]!.properties).toContainEqual({ propertyDefId: gone, value: 'new value' })
    })

    it('stops a save at a conflict the person has not seen, and stores the own value with the next save', async () => {
      const wrapper = await mountDialog()
      await input(wrapper, 'delta-name').setValue('Mine')
      someoneChanges(wrapper, 'name', 'Theirs')
      await save(wrapper)
      expect(wrapper.emitted('saved')).toBeUndefined()
      expect(wrapper.api.deltas[0]!.name).toBe('Theirs')
      expect(wrapper.get('[data-testid="modify-notice-name"]').text()).toContain('Olga Ott')
      await save(wrapper)
      expect(wrapper.emitted('saved')![0]![0]).toMatchObject({ name: 'Mine' })
    })

    it('takes over a field the person did not touch', async () => {
      const wrapper = await mountDialog()
      someoneChanges(wrapper, 'description', 'Changed by Olga')
      await hint()
      expect((input(wrapper, 'delta-description').element as HTMLTextAreaElement).value).toBe('Changed by Olga')
      expect(wrapper.find('[data-testid^="modify-notice-"]').exists()).toBe(false)
    })

    it('keeps what the person typed and names the other person in a notice', async () => {
      const wrapper = await mountDialog()
      await input(wrapper, 'delta-name').setValue('Mine')
      someoneChanges(wrapper, 'name', 'Theirs')
      await hint()
      expect((input(wrapper, 'delta-name').element as HTMLInputElement).value).toBe('Mine')
      expect(wrapper.get('[data-testid="modify-notice-name"]').text()).toContain('Olga Ott saved another value: “Theirs”')
      await wrapper.get('[data-testid="modify-takeover-name"]').trigger('click')
      expect((input(wrapper, 'delta-name').element as HTMLInputElement).value).toBe('Theirs')
      expect(wrapper.find('[data-testid="modify-notice-name"]').exists()).toBe(false)
    })
  })
})
