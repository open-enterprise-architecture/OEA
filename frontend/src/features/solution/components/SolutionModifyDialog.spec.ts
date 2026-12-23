import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { emitLive } from '../../../shared/live/live'
import { COST, MODIFIED_ERP, OWNER, TIER, USERS, solutionApi } from '../../../test/solutions'
import SolutionModifyDialog from './SolutionModifyDialog.vue'

// the spell checking of the text fields measures on the next tick; unmounting ends it with the test
enableAutoUnmount(afterEach)

// spec solution/solution-deltas "Actions \"Modify\" and \"Edit\" on the page \"Solution\"" and
// "Before values recorded by the server" (US-041 AC1, AC2; design D6 of us-041-modified-delta)
const ERP_SOLUTION = '5d000000-0000-4000-8000-000000000002'
const ERP_CORE = 102

async function mountDialog(options: { delta?: typeof MODIFIED_ERP; api?: Parameters<typeof solutionApi>[0] } = {}) {
  const api = solutionApi({ deltas: options.delta ? [structuredClone(options.delta)] : [], ...options.api })
  const wrapper = mount(SolutionModifyDialog, {
    props: { solutionId: ERP_SOLUTION, entityId: ERP_CORE, delta: options.delta, fetchFn: api.fetch },
    global: { plugins: [ui] },
  })
  await flushPromises()
  return Object.assign(wrapper, { api })
}

function input(wrapper: VueWrapper, testId: string) {
  const field = wrapper.get(`[data-testid="${testId}"]`)
  return ['INPUT', 'TEXTAREA'].includes(field.element.tagName) ? field : field.get('input, textarea')
}

function current(wrapper: VueWrapper, testId: string) {
  return wrapper.get(`[data-testid="${testId}"] [data-testid="modify-current"]`).text()
}

async function save(wrapper: VueWrapper) {
  await wrapper.get('form').trigger('submit')
  await flushPromises()
}

describe('SolutionModifyDialog', () => {
  it('shows the current values read-only, a restricted one as hidden', async () => {
    const wrapper = await mountDialog()
    expect(current(wrapper, 'modify-field-name')).toBe('Current: ERP-Core')
    expect(current(wrapper, 'modify-property-Owner')).toBe('Current: IT')
    expect(current(wrapper, 'modify-property-Users')).toBe('Current: 250')
    expect(current(wrapper, 'modify-property-Tier')).toBe('Current: silver')
    expect(current(wrapper, 'modify-property-Cost')).toBe('Current: hidden')
    expect(current(wrapper, 'modify-property-Live')).toBe('Current: no value')
    // the current value is text, not an input
    expect(wrapper.get('[data-testid="modify-property-Users"] [data-testid="modify-current"]').element.tagName).toBe('P')
  })

  it('sends only the changed fields, a cleared input as empty', async () => {
    const wrapper = await mountDialog()
    await input(wrapper, 'modify-name').setValue('ERP-Core 2')
    await input(wrapper, 'modify-property-Users').setValue('400')
    await input(wrapper, 'modify-property-Owner').setValue('')
    await save(wrapper)
    expect(wrapper.api.deltaPosts).toEqual([
      {
        deltaType: 'modified',
        entityId: ERP_CORE,
        name: 'ERP-Core 2',
        properties: [
          { propertyDefId: USERS, value: '400' },
          { propertyDefId: OWNER, value: '' },
        ],
      },
    ])
    // Owner is mandatory, so the fake rejects removing it
    expect(wrapper.get('[data-testid="modify-failure"]').text()).toContain('The mandatory property Owner has no value.')
    expect(wrapper.emitted('saved')).toBeUndefined()
  })

  // spec platform/optimistic-locking "Two architects edit the same delta", "Conflict on the screen"
  it('sends the version of the delta as If-Match when it edits a delta', async () => {
    const wrapper = await mountDialog({ delta: { ...MODIFIED_ERP, version: 2 } })
    await input(wrapper, 'modify-property-Users').setValue('500')
    await save(wrapper)
    expect(wrapper.api.ifMatches).toEqual(['"2"'])
    expect((wrapper.emitted('saved')![0]![0] as typeof MODIFIED_ERP).version).toBe(3)
  })

  it('reads the delta, merges and saves again when the delta changed meanwhile, keeping the input', async () => {
    const wrapper = await mountDialog({ delta: MODIFIED_ERP, api: { staleOnce: true } })
    await input(wrapper, 'modify-property-Users').setValue('500')
    await save(wrapper)
    expect(wrapper.api.deltaGets).toEqual([MODIFIED_ERP.id])
    expect(wrapper.api.deltaPuts).toHaveLength(1)
    expect(wrapper.find('[data-testid="stale-version-notice"]').exists()).toBe(false)
    expect(wrapper.emitted('saved')).toHaveLength(1)
  })

  // spec solution/solution-deltas, "Concurrent save" (US-168 AC4): three attempts in a row, then the notice
  it.each([
    [2, true],
    [3, false],
  ])('after %i refused saves in a row it saves is %s and otherwise shows the notice and keeps the input', async (times, saved) => {
    const wrapper = await mountDialog({ delta: MODIFIED_ERP, api: { staleTimes: times } })
    await input(wrapper, 'modify-property-Users').setValue('500')
    await save(wrapper)
    expect(wrapper.emitted('saved')?.length ?? 0).toBe(saved ? 1 : 0)
    expect(wrapper.find('[data-testid="stale-version-notice"]').exists()).toBe(!saved)
    expect((input(wrapper, 'modify-property-Users').element as HTMLInputElement).value).toBe('500')
    if (!saved) {
      expect(wrapper.get('[data-testid="stale-version-notice"]').text()).toContain('Changed by someone else meanwhile')
      expect(wrapper.api.deltaPuts).toEqual([])
      await wrapper.get('[data-testid="stale-version-reload"]').trigger('click')
      expect(wrapper.emitted('reload')).toHaveLength(1)
    }
  })

  it('shows the generic error, not the notice, for a 428', async () => {
    const wrapper = await mountDialog({ delta: MODIFIED_ERP, api: { answer428: true } })
    await input(wrapper, 'modify-property-Users').setValue('500')
    await save(wrapper)
    expect(wrapper.find('[data-testid="stale-version-notice"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="modify-failure"]').exists()).toBe(true)
  })

  it('emits the saved modification', async () => {
    const wrapper = await mountDialog()
    await input(wrapper, 'modify-property-Users').setValue('400')
    await save(wrapper)
    const saved = wrapper.emitted('saved')![0]![0] as typeof MODIFIED_ERP
    expect(saved.deltaType).toBe('modified')
    expect(saved.changes[0]).toMatchObject({ propertyDefId: USERS, before: { valueInt: 250 }, after: { valueInt: 400 } })
  })

  it('shows the message of a rejected value at its field', async () => {
    const wrapper = await mountDialog()
    await input(wrapper, 'modify-property-Users').setValue('1.5')
    await save(wrapper)
    expect(wrapper.get('[data-testid="modify-property-Users"]').text()).toContain('The value must be an integer.')
  })

  it('names a restricted property it may not set', async () => {
    const wrapper = await mountDialog()
    await input(wrapper, 'modify-property-Cost').setValue('100')
    await save(wrapper)
    expect(wrapper.get('[data-testid="modify-failure"]').text()).toBe(
      'You may not set a restricted property. Leave it empty or ask a person with its write role.',
    )
  })

  it('edits a delta from its after values and sends the full set', async () => {
    const wrapper = await mountDialog({ delta: MODIFIED_ERP })
    expect((input(wrapper, 'modify-property-Users').element as HTMLInputElement).value).toBe('400')
    await input(wrapper, 'modify-property-Users').setValue('500')
    await save(wrapper)
    expect(wrapper.api.deltaPosts).toEqual([])
    expect(wrapper.api.deltaPuts).toEqual([
      {
        properties: [
          { propertyDefId: USERS, value: '500' },
          { propertyDefId: TIER, value: 'gold' },
        ],
      },
    ])
    const saved = wrapper.emitted('saved')![0]![0] as typeof MODIFIED_ERP
    // the recorded before value stays
    expect(saved.changes[0]).toMatchObject({ before: { valueInt: 250 }, after: { valueInt: 500 } })
  })

  it('reports a completed solution', async () => {
    const wrapper = await mountDialog({ api: { completeOnWrite: true } })
    await input(wrapper, 'modify-property-Users').setValue('400')
    await save(wrapper)
    expect(wrapper.emitted('completed')).toHaveLength(1)
  })

  // boundaries: the new name ends at 255 characters, the new description at 2000 (maxlength)
  it.each([
    ['modify-name', 255],
    ['modify-description', 2000],
  ])('limits %s to %i characters', async (testId, max) => {
    const wrapper = await mountDialog()
    expect(input(wrapper, testId).attributes('maxlength')).toBe(String(max))
  })

  it('leaves out a restricted property it may not read when editing', async () => {
    const hidden = structuredClone(MODIFIED_ERP)
    hidden.changes.push({
      field: 'property',
      propertyDefId: COST,
      propertyName: 'Cost',
      dataType: 'integer',
      redacted: true,
      lastEditedBy: null,
      before: null,
      after: null,
    })
    const wrapper = await mountDialog({ delta: hidden })
    expect((input(wrapper, 'modify-property-Cost').element as HTMLInputElement).value).toBe('')
  })

  // spec solution/solution-deltas, "Merge of a concurrent edit" (US-168 AC2, AC3; design D6)
  describe('while the delta changes on the server', () => {
    const EDITOR = { id: 9, name: 'Anna Meier' }

    function someoneChanges(wrapper: Awaited<ReturnType<typeof mountDialog>>, users: string, by: { id: number; name: string } | null = EDITOR) {
      const delta = wrapper.api.deltas[0]!
      const change = delta.changes.find((candidate) => candidate.propertyDefId === USERS)!
      change.after = { valueInt: Number(users) }
      change.lastEditedBy = by
      delta.version += 1
      delta.lastEditedBy = EDITOR
    }

    // no wait before the first read after a hint; the view takes its random function when it is created
    beforeEach(() => {
      vi.spyOn(Math, 'random').mockReturnValue(0)
    })

    async function hint(solutions: string[] = [ERP_SOLUTION]) {
      emitLive({ type: 'changes', entities: [], catalogs: [], dashboards: [], solutions, all: false })
      await new Promise((resolve) => setTimeout(resolve, 20))
      await flushPromises()
    }

    afterEach(() => vi.restoreAllMocks())

    it('takes over a field the person did not touch', async () => {
      const wrapper = await mountDialog({ delta: MODIFIED_ERP })
      someoneChanges(wrapper, '777')
      await hint()
      expect((input(wrapper, 'modify-property-Users').element as HTMLInputElement).value).toBe('777')
      expect(wrapper.find('[data-testid^="modify-notice-"]').exists()).toBe(false)
    })

    it('keeps what the person typed, saves it with the new version, and shows no notice when only the person changed a field', async () => {
      const wrapper = await mountDialog({ delta: MODIFIED_ERP })
      await input(wrapper, 'modify-name').setValue('ERP-Core 3')
      someoneChanges(wrapper, '777')
      await hint()
      expect((input(wrapper, 'modify-name').element as HTMLInputElement).value).toBe('ERP-Core 3')
      expect((input(wrapper, 'modify-property-Users').element as HTMLInputElement).value).toBe('777')
      await save(wrapper)
      expect(wrapper.api.ifMatches).toEqual([`"${MODIFIED_ERP.version + 1}"`])
    })

    it('keeps the own value of a field both changed, names the person and offers "Take over" and "Keep mine"', async () => {
      const wrapper = await mountDialog({ delta: MODIFIED_ERP })
      await input(wrapper, 'modify-property-Users').setValue('500')
      someoneChanges(wrapper, '777')
      await hint()
      expect((input(wrapper, 'modify-property-Users').element as HTMLInputElement).value).toBe('500')
      const notice = wrapper.get('[data-testid="modify-notice-' + USERS + '"]')
      expect(notice.text()).toContain('Anna Meier saved another value: “777”. Your value stays')
      await wrapper.get('[data-testid="modify-takeover-' + USERS + '"]').trigger('click')
      expect((input(wrapper, 'modify-property-Users').element as HTMLInputElement).value).toBe('777')
      expect(wrapper.find('[data-testid^="modify-notice-"]').exists()).toBe(false)
    })

    it('keeps the own value and drops the notice on "Keep mine"', async () => {
      const wrapper = await mountDialog({ delta: MODIFIED_ERP })
      await input(wrapper, 'modify-property-Users').setValue('500')
      someoneChanges(wrapper, '777')
      await hint()
      await wrapper.get('[data-testid="modify-keep-' + USERS + '"]').trigger('click')
      expect((input(wrapper, 'modify-property-Users').element as HTMLInputElement).value).toBe('500')
      expect(wrapper.find('[data-testid^="modify-notice-"]').exists()).toBe(false)
    })

    it('names nobody when the attribute records no person', async () => {
      const wrapper = await mountDialog({ delta: MODIFIED_ERP })
      await input(wrapper, 'modify-property-Users').setValue('500')
      someoneChanges(wrapper, '777', null)
      await hint()
      expect(wrapper.get('[data-testid="modify-notice-' + USERS + '"]').text()).toContain('Another value was saved: “777”.')
    })

    it.each([
      [1, true],
      [2, false],
    ])('names the last editor of the delta for an attribute taken out after %i saves in between: %s', async (saves, named) => {
      const wrapper = await mountDialog({ delta: MODIFIED_ERP })
      await input(wrapper, 'modify-property-Users').setValue('500')
      const delta = wrapper.api.deltas[0]!
      delta.changes = delta.changes.filter((change) => change.propertyDefId !== USERS)
      delta.version += saves
      delta.lastEditedBy = EDITOR
      await hint()
      const text = wrapper.get('[data-testid="modify-notice-' + USERS + '"]').text()
      expect(text.includes('Anna Meier')).toBe(named)
      expect(text).toContain('out of the change')
    })

    // spec "Unseen conflict on saving": the person sees the other value before it is replaced
    it('stores nothing at the first save when it meets a conflict not seen, and the own value at the next', async () => {
      const wrapper = await mountDialog({ delta: MODIFIED_ERP })
      await input(wrapper, 'modify-property-Users').setValue('500')
      someoneChanges(wrapper, '777')
      await save(wrapper)
      expect(wrapper.api.deltaPuts).toEqual([])
      expect(wrapper.emitted('saved')).toBeUndefined()
      expect(wrapper.get('[data-testid="modify-notice-' + USERS + '"]').text()).toContain('“777”')
      await save(wrapper)
      expect(wrapper.api.deltaPuts).toHaveLength(1)
      expect(JSON.stringify(wrapper.api.deltaPuts[0])).toContain('500')
      expect(wrapper.emitted('saved')).toHaveLength(1)
    })

    it('stops again when the value of a notice changed once more before the save', async () => {
      const wrapper = await mountDialog({ delta: MODIFIED_ERP })
      await input(wrapper, 'modify-property-Users').setValue('500')
      someoneChanges(wrapper, '777')
      await hint()
      someoneChanges(wrapper, '888')
      await save(wrapper)
      expect(wrapper.api.deltaPuts).toEqual([])
      expect(wrapper.get('[data-testid="modify-notice-' + USERS + '"]').text()).toContain('“888”')
    })

    it('links the notice to its field, moves the focus there after a decision and tints a value taken over', async () => {
      const wrapper = await mountDialog({ delta: MODIFIED_ERP })
      await input(wrapper, 'modify-property-Users').setValue('500')
      someoneChanges(wrapper, '777')
      const tier = wrapper.api.deltas[0]!.changes.find((change) => change.propertyDefId === TIER)!
      tier.after = { valueEnum: 'silver' }
      await hint()
      const field = wrapper.get('[data-field="' + USERS + '"]')
      expect(field.attributes('aria-describedby')).toBe('modify-notice-' + USERS)
      expect(field.find('#modify-notice-' + USERS).exists()).toBe(true)
      expect(field.classes()).not.toContain('oea-live-changed')
      expect(wrapper.get('[data-field="' + TIER + '"]').classes()).toContain('oea-live-changed')
      await wrapper.get('[data-testid="modify-keep-' + USERS + '"]').trigger('click')
      expect(wrapper.get('[data-field="' + USERS + '"]').attributes('aria-describedby')).toBeUndefined()
    })

    // AC6: both opened the dialog before a delta existed
    describe('when someone captured the entity first', () => {
      it('merges its input into that delta and saves it as an edit', async () => {
        const wrapper = await mountDialog()
        await input(wrapper, 'modify-name').setValue('ERP-Core 3')
        wrapper.api.deltas.push(structuredClone(MODIFIED_ERP))
        await save(wrapper)
        expect(wrapper.emitted('saved')).toHaveLength(1)
        expect(wrapper.api.deltas).toHaveLength(1)
        expect(wrapper.api.ifMatches.at(-1)).toBe(`"${MODIFIED_ERP.version}"`)
        const put = JSON.stringify(wrapper.api.deltaPuts[0])
        expect(put).toContain('ERP-Core 3')
        expect(put).toContain('400')
      })

      it('shows the notice first when both changed the same field', async () => {
        const wrapper = await mountDialog()
        await input(wrapper, 'modify-property-Users').setValue('500')
        wrapper.api.deltas.push(structuredClone(MODIFIED_ERP))
        await save(wrapper)
        expect(wrapper.api.deltaPuts).toEqual([])
        expect(wrapper.get('[data-testid="modify-notice-' + USERS + '"]').text()).toContain('“400”')
        await save(wrapper)
        expect(wrapper.emitted('saved')).toHaveLength(1)
      })

      it('keeps the input and shows the message when the entity is retired in the solution', async () => {
        const wrapper = await mountDialog()
        await input(wrapper, 'modify-property-Users').setValue('500')
        wrapper.api.deltas.push({ ...structuredClone(MODIFIED_ERP), deltaType: 'retiring', changes: [] })
        await save(wrapper)
        expect(wrapper.text()).toContain('A delta already exists for this entity in this solution')
        expect((input(wrapper, 'modify-property-Users').element as HTMLInputElement).value).toBe('500')
        expect(wrapper.api.deltaPuts).toEqual([])
        expect(wrapper.emitted('saved')).toBeUndefined()
      })
    })

    it('says that the delta was removed when a save finds out, and the next save captures it again', async () => {
      const wrapper = await mountDialog({ delta: MODIFIED_ERP })
      await input(wrapper, 'modify-property-Users').setValue('500')
      wrapper.api.deltas.splice(0)
      await save(wrapper)
      expect(wrapper.find('[data-testid="modify-removed"]').exists()).toBe(true)
      expect(wrapper.api.deltaPosts).toEqual([])
      await save(wrapper)
      expect(wrapper.api.deltaPosts).toHaveLength(1)
      expect(wrapper.emitted('saved')).toHaveLength(1)
    })

    it('does not let a change during the first load be overwritten unseen', async () => {
      const api = solutionApi({ deltas: [structuredClone(MODIFIED_ERP)] })
      let release = () => {}
      const gate = new Promise<void>((resolve) => (release = resolve))
      const slow = (async (request: RequestInfo | URL, init?: RequestInit) => {
        if (String(request instanceof Request ? request.url : request).includes('/landscape/')) await gate
        return api.fetch(request, init)
      }) as typeof fetch
      const wrapper = mount(SolutionModifyDialog, {
        props: { solutionId: ERP_SOLUTION, entityId: ERP_CORE, delta: structuredClone(MODIFIED_ERP), fetchFn: slow },
        global: { plugins: [ui] },
      })
      const delta = api.deltas[0]!
      delta.changes.find((change) => change.propertyDefId === USERS)!.after = { valueInt: 777 }
      delta.version += 1
      // the hint arrives before the current values are loaded
      await hint()
      release()
      await flushPromises()
      await new Promise((resolve) => setTimeout(resolve, 20))
      await flushPromises()
      expect((input(wrapper, 'modify-property-Users').element as HTMLInputElement).value).toBe('777')
    })

    it('does not read for a hint of another solution', async () => {
      const wrapper = await mountDialog({ delta: MODIFIED_ERP })
      await hint(['5d000000-0000-4000-8000-0000000000ff'])
      expect(wrapper.api.deltaGets).toEqual([])
    })

    it('does not read after the dialog was closed', async () => {
      const wrapper = await mountDialog({ delta: MODIFIED_ERP })
      wrapper.unmount()
      await hint()
      expect(wrapper.api.deltaGets).toEqual([])
    })

    it('says so and captures again when the delta was removed meanwhile', async () => {
      const wrapper = await mountDialog({ delta: MODIFIED_ERP })
      await input(wrapper, 'modify-property-Users').setValue('500')
      wrapper.api.deltas.splice(0)
      await hint()
      expect(wrapper.find('[data-testid="modify-removed"]').exists()).toBe(true)
      expect((input(wrapper, 'modify-property-Users').element as HTMLInputElement).value).toBe('500')
      await save(wrapper)
      expect(wrapper.api.deltaPosts).toHaveLength(1)
      expect(wrapper.api.deltaPuts).toEqual([])
    })

    it('never sends a hidden change', async () => {
      const hidden = structuredClone(MODIFIED_ERP)
      hidden.changes.push({ field: 'property', propertyDefId: COST, propertyName: 'Cost', dataType: 'integer', redacted: true, lastEditedBy: null, before: null, after: null })
      const wrapper = await mountDialog({ delta: hidden })
      await input(wrapper, 'modify-property-Users').setValue('500')
      await save(wrapper)
      expect(JSON.stringify(wrapper.api.deltaPuts)).not.toContain(COST)
    })

    it('reads for the dialog only when it is not saving', async () => {
      const wrapper = await mountDialog({ delta: MODIFIED_ERP })
      await input(wrapper, 'modify-property-Users').setValue('500')
      const pending = save(wrapper)
      await hint()
      await pending
      expect(wrapper.emitted('saved')).toHaveLength(1)
    })
  })
})
