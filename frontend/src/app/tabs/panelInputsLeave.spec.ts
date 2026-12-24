import { afterEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter, type Router } from 'vue-router'
import type { Me } from '../../shared/api/session'
import { select, selectionState, type Selection } from '../../shared/state/selection'
import { session } from '../../shared/state/session'
import { registerPanelInputs, confirmInputsLost } from '../../shared/workspace/unsaved'
import { ME_TREE_READER } from '../../test/navigation'
import { tabsController, type TabsController } from './tabController'

// spec platform/main-window "Edit in the properties panel" AC6 (US-174, design D7): the properties panel is one more entry of the question
// before a logout, a reload or a page without the frame, and a click on another object waits while that question is open

const page = { template: '<div />' }
let tabs: TabsController
let router: Router
const off: (() => void)[] = []

async function start() {
  router = createRouter({ history: createMemoryHistory(), routes: [{ path: '/', component: page }] })
  session.me = ME_TREE_READER as unknown as Me
  tabs = tabsController(router)
  await router.push('/')
  tabs.sync()
}

function hold(calls: string[], save = async () => true) {
  off.push(
    registerPanelInputs({
      key: () => 'entity:1',
      label: () => 'SAP ERP',
      dirty: () => true,
      save: async () => (calls.push('save'), save()),
      discard: () => calls.push('discard'),
    }),
  )
}

afterEach(() => {
  off.splice(0).forEach((remove) => remove())
  tabs?.dispose()
  session.me = undefined
  selectionState.current = undefined
})

describe('the question before leaving with inputs of the properties panel', () => {
  it('asks nothing when no input is unsaved', async () => {
    await start()
    expect(await confirmInputsLost()).toBe(true)
    expect(tabs.question.value).toBeUndefined()
  })

  it('lists the properties panel with the subject and waits for the answer', async () => {
    await start()
    hold([])
    const answered = confirmInputsLost()
    expect(tabs.question.value?.entries).toEqual([{ tab: 'Properties panel', names: ['SAP ERP'] }])
    tabs.question.value?.answer('stay')
    expect(await answered).toBe(false)
  })

  it('"Discard" drops the inputs and lets the leave go on', async () => {
    await start()
    const calls: string[] = []
    hold(calls)
    const answered = confirmInputsLost()
    tabs.question.value?.answer('discard')
    expect(await answered).toBe(true)
    expect(calls).toEqual(['discard'])
  })

  it('"Save" saves the panel and the leave goes on only when it worked', async () => {
    await start()
    const calls: string[] = []
    hold(calls)
    const worked = confirmInputsLost()
    tabs.question.value?.answer('save')
    expect(await worked).toBe(true)
    expect(calls).toEqual(['save'])
    off.splice(0).forEach((remove) => remove())
    hold(calls, async () => false)
    const failed = confirmInputsLost()
    tabs.question.value?.answer('save')
    expect(await failed).toBe(false)
  })

  it('leaves the selection as it is while the question is open', async () => {
    await start()
    select({ kind: 'entity', entityId: 1, name: 'A' } as Selection)
    hold([])
    const answered = confirmInputsLost()
    select({ kind: 'entity', entityId: 2, name: 'B' } as Selection)
    expect(selectionState.current).toMatchObject({ entityId: 1 })
    tabs.question.value?.answer('stay')
    await answered
  })
})
