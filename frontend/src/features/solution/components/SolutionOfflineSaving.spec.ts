import ui from '@nuxt/ui/vue-plugin'
import { enableAutoUnmount, flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { IDBFactory } from 'fake-indexeddb'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { session } from '../../../shared/state/session'
import { APPLICATION, ME_SOLUTION_ARCHITECT, ME_SOLUTION_VIEWER, OWNER, USERS, solutionApi } from '../../../test/solutions'
import { currentOffline, readCache, resetSolutionOffline } from '../offline/host'
import { createSolutionStore } from '../offline/solutionStore'
import { useSolutionStore } from '../offline/solutionStore'
import SolutionDeltaDialog from './SolutionDeltaDialog.vue'
import SolutionModifyDialog from './SolutionModifyDialog.vue'

enableAutoUnmount(afterEach)

// spec solution/solution-offline "Saving without connection", "Checks before a change is kept" and "Opening without connection"
// (US-169 AC1, AC5; design D1, D2, D3): the dialogs "New entity" and "Modify entity" keep their change when no answer arrives

const SOLUTION = '5d000000-0000-4000-8000-000000000002'
const ERP_CORE = 102
const KEY = btoa(String.fromCharCode(...new Uint8Array(32).fill(1))).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')

type Mode = 'up' | 'down' | { status: number; problem?: string }

let mode: Mode
let api: ReturnType<typeof solutionApi>

/** The fake API, whose writes (and reads of a delta) fail like a lost connection or answer as the spec says. */
function flaky(): typeof fetch {
  return (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = new URL(typeof input === 'string' ? input : input instanceof URL ? input.href : input.url, 'http://localhost')
    if (url.pathname.endsWith('/me/offline-key')) return new Response(JSON.stringify({ keyId: 'aaaaaaaaaaaaaaaa', key: KEY }), { status: 200, headers: { 'Content-Type': 'application/json' } })
    const write = (init?.method ?? 'GET') !== 'GET'
    if (mode === 'down') throw new TypeError('network')
    if (typeof mode === 'object' && write) {
      return new Response(JSON.stringify(mode.problem ? { type: `urn:oea:problem:${mode.problem}`, status: mode.status } : {}), { status: mode.status, headers: { 'Content-Type': mode.problem ? 'application/problem+json' : 'text/html' } })
    }
    return api.fetch(input, init)
  }) as typeof fetch
}

beforeEach(() => {
  mode = 'up'
  api = solutionApi({})
  useSolutionStore(createSolutionStore({ idb: new IDBFactory() }))
  session.me = ME_SOLUTION_ARCHITECT as unknown as typeof session.me
  session.loaded = true
  vi.stubGlobal('fetch', flaky())
})

afterEach(() => {
  resetSolutionOffline()
  useSolutionStore(undefined)
  session.me = undefined
  vi.unstubAllGlobals()
})

function input(wrapper: VueWrapper, testId: string) {
  const field = wrapper.get(`[data-testid="${testId}"]`)
  return ['INPUT', 'TEXTAREA'].includes(field.element.tagName) ? field : field.get('input, textarea')
}

async function submit(wrapper: VueWrapper) {
  await wrapper.get('form').trigger('submit')
  await vi.waitFor(() => expect(wrapper.vm).toBeTruthy())
  await flushPromises()
  await new Promise((resolve) => setTimeout(resolve, 150))
  await flushPromises()
}

async function modifyDialog(extra: Record<string, unknown> = {}) {
  const wrapper = mount(SolutionModifyDialog, { props: { solutionId: SOLUTION, entityId: ERP_CORE, fetchFn: flaky(), ...extra }, global: { plugins: [ui] } })
  await flushPromises()
  return wrapper
}

async function proposeDialog(extra: Record<string, unknown> = {}) {
  const wrapper = mount(SolutionDeltaDialog, { props: { solutionId: SOLUTION, fetchFn: flaky(), ...extra }, global: { plugins: [ui] } })
  await flushPromises()
  wrapper.findAllComponents({ name: 'Select' })[0]!.vm.$emit('update:modelValue', APPLICATION)
  await flushPromises()
  return wrapper
}

const kept = () => currentOffline()?.changesOf(SOLUTION) ?? []

describe('"Modify entity" without a connection', () => {
  it('keeps the change, closes the dialog and keeps the values read as the base', async () => {
    const wrapper = await modifyDialog()
    mode = 'down'
    await input(wrapper, 'modify-name').setValue('SAP S/4')
    await submit(wrapper)
    expect(wrapper.emitted('kept')).toHaveLength(1)
    expect(wrapper.find('[data-testid="modify-failure"]').exists()).toBe(false)
    expect(kept()).toHaveLength(1)
    expect(kept()[0]).toMatchObject({ action: 'modify', entityId: ERP_CORE, own: { name: 'SAP S/4' }, base: { name: 'ERP-Core' }, state: 'kept' })
  })

  it.each([
    [{ status: 502 }, true],
    [{ status: 503 }, true],
    [{ status: 504 }, true],
    [{ status: 401, problem: 'unauthorized' }, true],
    [{ status: 422, problem: 'validation-failed' }, false],
    [{ status: 429, problem: 'too-many-requests' }, false],
    [{ status: 503, problem: 'query-timeout' }, false],
  ])('keeps a save answered with %j: %s', async (answer, expectKept) => {
    const wrapper = await modifyDialog()
    mode = answer
    await input(wrapper, 'modify-name').setValue('SAP S/4')
    await submit(wrapper)
    expect(kept().length).toBe(expectKept ? 1 : 0)
    expect(wrapper.emitted('kept')?.length ?? 0).toBe(expectKept ? 1 : 0)
    // the message of a rejection is shown, and the dialog stays open
    // a 422 shows its messages at the fields, the fake sends none
    expect(wrapper.find('[data-testid="modify-failure"]').exists()).toBe(!expectKept && answer.status !== 422)
  })

  it('keeps one change with both attributes when the same entity is saved twice', async () => {
    const first = await modifyDialog()
    const second = await modifyDialog()
    mode = 'down'
    await input(first, 'modify-name').setValue('SAP S/4')
    await submit(first)
    await input(second, 'modify-description').setValue('A new description')
    await submit(second)
    expect(kept()).toHaveLength(1)
    expect(kept()[0]!.own).toEqual({ name: 'SAP S/4', description: 'A new description' })
    expect(kept()[0]!.revision).toBe(2)
  })

  it('shows the kept values when it is opened again, and a save with the connection back joins the kept change', async () => {
    const first = await modifyDialog()
    mode = 'down'
    await input(first, 'modify-name').setValue('SAP S/4')
    await submit(first)
    // reads work again, the merge has not run yet: the later value must not lose against the kept one
    mode = { status: 503 }
    const again = await modifyDialog()
    expect((input(again, 'modify-name').element as HTMLInputElement).value).toBe('SAP S/4')
    await input(again, 'modify-name').setValue('SAP S/4 HANA')
    await submit(again)
    expect(again.emitted('kept')).toHaveLength(1)
    expect(kept()).toHaveLength(1)
    expect(kept()[0]!.own).toEqual({ name: 'SAP S/4 HANA' })
  })

  it('keeps nothing for a person without solution:write, and says the server cannot be reached', async () => {
    session.me = ME_SOLUTION_VIEWER as unknown as typeof session.me
    const wrapper = await modifyDialog()
    mode = 'down'
    await input(wrapper, 'modify-name').setValue('SAP S/4')
    await submit(wrapper)
    expect(kept()).toHaveLength(0)
    expect(wrapper.get('[data-testid="modify-failure"]').text()).not.toBe('')
  })

  it('keeps a change after the session ended while the dialog was open', async () => {
    const wrapper = await modifyDialog()
    mode = { status: 401, problem: 'unauthorized' }
    await input(wrapper, 'modify-name').setValue('SAP S/4')
    await submit(wrapper)
    expect(kept()).toHaveLength(1)
  })

  // name and description limits: the last valid value is kept, the first invalid one is refused at the field
  it.each([
    ['name', 'modify-name', 'a'.repeat(255), true],
    ['name', 'modify-name', 'a'.repeat(256), false],
    ['name', 'modify-name', '   ', false],
    ['description', 'modify-description', 'b'.repeat(2000), true],
    ['description', 'modify-description', 'b'.repeat(2001), false],
  ])('the %s of %i characters is kept: %s', async (_field, testId, value, ok) => {
    const wrapper = await modifyDialog()
    mode = 'down'
    await input(wrapper, testId).setValue(value)
    await submit(wrapper)
    expect(kept().length).toBe(ok ? 1 : 0)
    if (!ok) expect(wrapper.find('.text-error, [data-slot="error"]').exists()).toBe(true)
  })

  it('refuses a save without a difference', async () => {
    const wrapper = await modifyDialog()
    mode = 'down'
    await submit(wrapper)
    expect(kept()).toHaveLength(0)
    expect(wrapper.get('[data-testid="modify-failure"]').text()).toContain('Nothing was changed')
  })
})

describe('"New entity" without a connection', () => {
  async function fill(wrapper: VueWrapper, name: string, owner = 'Sales') {
    await input(wrapper, 'delta-name').setValue(name)
    if (owner) await wrapper.get('[data-testid="delta-property-Owner"] input').setValue(owner)
  }

  it('keeps a proposal with its values', async () => {
    const wrapper = await proposeDialog()
    mode = 'down'
    await fill(wrapper, 'Salesforce')
    await submit(wrapper)
    expect(wrapper.emitted('kept')).toHaveLength(1)
    expect(kept()[0]).toMatchObject({ action: 'propose', metatypeId: APPLICATION, own: { name: 'Salesforce', [OWNER]: 'Sales' }, state: 'kept' })
  })

  it('names the mandatory property that has no value and keeps the dialog open', async () => {
    const wrapper = await proposeDialog()
    mode = 'down'
    await fill(wrapper, 'Salesforce', '')
    await submit(wrapper)
    expect(kept()).toHaveLength(0)
    expect(wrapper.get('[data-testid="delta-property-Owner"]').text()).toContain('Owner')
  })

  it('refuses the name of a proposal that is kept, regardless of case, and accepts it for another metatype', async () => {
    const first = await proposeDialog()
    const same = await proposeDialog()
    mode = 'down'
    await fill(first, 'Salesforce')
    await submit(first)
    await fill(same, 'salesforce')
    await submit(same)
    expect(kept()).toHaveLength(1)
    expect(same.text()).toContain('exists already')
    const other = mount(SolutionDeltaDialog, { props: { solutionId: SOLUTION, fetchFn: flaky() }, global: { plugins: [ui] } })
    await flushPromises()
    other.findAllComponents({ name: 'Select' })[0]!.vm.$emit('update:modelValue', '6a000000-0000-4000-8000-000000000002')
    await flushPromises()
    await fill(other, 'Salesforce', '')
    await submit(other)
    expect(kept()).toHaveLength(2)
  })

  it('refuses the name of a proposal the page loaded', async () => {
    const loaded = (await import('../../../test/solutions')).DELTAS.find((delta) => delta.deltaType === 'new')!
    const wrapper = await proposeDialog({ deltas: [loaded] })
    mode = 'down'
    await fill(wrapper, loaded.name.toUpperCase())
    await submit(wrapper)
    expect(kept()).toHaveLength(0)
    expect(wrapper.text()).toContain('exists already')
  })

  it('does not keep a rejection of the application', async () => {
    const wrapper = await proposeDialog()
    mode = { status: 422, problem: 'validation-failed' }
    await fill(wrapper, 'Salesforce')
    await submit(wrapper)
    expect(kept()).toHaveLength(0)
    expect(wrapper.emitted('kept')).toBeUndefined()
  })
})

describe('"Edit" of an entry of the list "Changes not applied"', () => {
  it('opens the dialog with the own values and replaces the same entry when saved, instead of adding another', async () => {
    const offline = currentOffline()!
    await offline.keep(SOLUTION, { action: 'propose', name: 'Salesforce', metatypeId: APPLICATION, labels: {}, base: {}, own: { name: 'Salesforce', [OWNER]: 'Sales' } })
    const [entry] = kept()
    await offline.update(SOLUTION, entry!.id, (change) => ({ ...change, state: 'not-applied', reason: 'exists', person: 'Kurt Keller' }))
    const wrapper = mount(SolutionDeltaDialog, { props: { solutionId: SOLUTION, fetchFn: flaky(), entry: kept()[0] }, global: { plugins: [ui] } })
    await flushPromises()
    expect((input(wrapper, 'delta-name').element as HTMLInputElement).value).toBe('Salesforce')
    mode = 'down'
    await input(wrapper, 'delta-name').setValue('Salesforce EMEA')
    await submit(wrapper)
    expect(kept()).toHaveLength(1)
    expect(kept()[0]).toMatchObject({ id: entry!.id, state: 'kept', own: { name: 'Salesforce EMEA' }, revision: 2 })
  })
})

describe('opening without a connection', () => {
  it('opens with what this window read before', async () => {
    const first = await modifyDialog()
    expect(first.find('[data-testid="modify-name"]').exists()).toBe(true)
    first.unmount()
    mode = 'down'
    const again = await modifyDialog()
    expect(again.find('[data-testid="modify-name"]').exists()).toBe(true)
    const proposal = await proposeDialog()
    expect(proposal.find('[data-testid="delta-name"]').exists()).toBe(true)
  })

  it('says that it needs a connection when the entity was not opened before, and offers no input', async () => {
    mode = 'down'
    const wrapper = await modifyDialog()
    expect(wrapper.get('[data-testid="modify-failure"]').text()).toContain('Needs a connection')
    expect(wrapper.find('[data-testid="modify-name"]').exists()).toBe(false)
  })

  it('shows nothing Michael read to another person', async () => {
    readCache.forPerson(12)
    const first = await modifyDialog()
    first.unmount()
    mode = 'down'
    readCache.forPerson(13)
    const wrapper = await modifyDialog()
    expect(wrapper.find('[data-testid="modify-name"]').exists()).toBe(false)
  })
})

void USERS
