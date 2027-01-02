import { flushPromises } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { closeOverlay, layout, measureWindow, overlay, setCollapsed } from '../../../shared/layout/panelLayout'
import { canvasShowing, jumpState, registerCanvas } from '../../../shared/state/jump'
import { answerPanelQuestion, clearSelection, panelQuestion, selectionState } from '../../../shared/state/selection'
import { registerPanelInputs } from '../../../shared/workspace/unsaved'
import { problem, SOLUTION_CRM, change } from '../../../test/messageLog'
import { testRouter } from '../../../test/router'
import { jumpToChange, jumpToProblem, selectChange, selectProblem } from './jumpTo'

// spec platform/message-log "Jump to the field" (US-172 AC4, design D8 of us-172-message-log)
const FIELD = 'a1000000-0000-4000-8000-0000000000c1'
const ISSUE = '9d000000-0000-4000-8000-000000000001'
const DELTA = '7d000000-0000-4000-8000-000000000001'

function setWindow(width: number) {
  Object.defineProperty(window, 'innerWidth', { value: width, configurable: true, writable: true })
  measureWindow()
}

async function router(path = '/catalogs') {
  const instance = testRouter()
  await instance.push(path)
  return instance
}

beforeEach(() => {
  clearSelection()
  jumpState.field = undefined
  jumpState.issue = undefined
  setCollapsed('properties', true)
  closeOverlay()
  setWindow(1280)
})
afterEach(() => {
  setCollapsed('properties', false)
  setWindow(1280)
})

describe('a problem of an entity', () => {
  it('selects the entity, expands the properties panel, opens the history and asks for the cursor in the field', async () => {
    const instance = await router()
    await jumpToProblem(problem(5), instance)
    expect(selectionState.current).toEqual({ kind: 'entity', entityId: 105, name: 'Entity 0005' })
    expect(layout.properties.collapsed).toBe(false)
    expect(instance.currentRoute.value.path).toBe('/entities/105/history')
    expect(instance.currentRoute.value.query.from).toBe('/catalogs')
    expect(jumpState.field).toMatchObject({ entityId: 105, field: FIELD })
  })

  it('asks for no field when a mandatory connection is missing (US-189)', async () => {
    const instance = await router()
    await jumpToProblem(problem(5, { kind: 'mandatory-connection-missing', label: 'Belongs To → Domain' }), instance)
    expect(layout.properties.collapsed).toBe(false)
    expect(instance.currentRoute.value.path).toBe('/entities/105/history')
    expect(jumpState.field).toBeUndefined()
  })

  it('opens the properties panel over the work area in a narrow window', async () => {
    setWindow(900)
    await jumpToProblem(problem(5), await router())
    expect(overlay.value).toBe('properties')
    expect(layout.properties.collapsed).toBe(true)
  })

  it('selects the entity of a click without a jump', async () => {
    selectProblem(problem(2))
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: 102 })
    expect(jumpState.field).toBeUndefined()
  })
})

describe('a canvas in view', () => {
  const canvas = (draws: boolean) => {
    const show = vi.fn(() => true)
    const off = registerCanvas({ id: 'c', inView: () => true, active: () => true, draws: () => draws, show })
    return { show, off }
  }

  it('draws the entity there and opens no tab', async () => {
    const { show, off } = canvas(true)
    const instance = await router('/diagrams/5d000000-0000-4000-8000-000000000002')
    await jumpToProblem(problem(5), instance)
    expect(show).toHaveBeenCalledWith(105)
    expect(instance.currentRoute.value.path).toBe('/diagrams/5d000000-0000-4000-8000-000000000002')
    expect(jumpState.field).toMatchObject({ entityId: 105, field: FIELD })
    off()
  })

  it('opens the history when the canvas does not draw the entity visibly', async () => {
    const { show, off } = canvas(false)
    const instance = await router('/diagrams/5d000000-0000-4000-8000-000000000002')
    await jumpToProblem(problem(5), instance)
    expect(show).not.toHaveBeenCalled()
    expect(instance.currentRoute.value.path).toBe('/entities/105/history')
    expect(canvasShowing(105)).toBeUndefined()
    off()
  })
})

describe('unsaved inputs of the properties panel', () => {
  function panel(saves = true) {
    const handle = { key: () => 'entity:::1', label: () => 'Old', dirty: () => true, save: vi.fn(async () => saves), discard: vi.fn() }
    return { handle, off: registerPanelInputs(handle) }
  }

  beforeEach(() => {
    selectionState.current = { kind: 'entity', entityId: 1, name: 'Old' }
  })

  it('asks first, and "Stay" ends the jump: nothing is selected, no tab opens', async () => {
    const { off } = panel()
    const instance = await router()
    const jump = jumpToProblem(problem(5), instance)
    await flushPromises()
    expect(panelQuestion.pending).toMatchObject({ entityId: 105 })
    await answerPanelQuestion('stay')
    await jump
    expect(selectionState.current).toMatchObject({ entityId: 1 })
    expect(instance.currentRoute.value.path).toBe('/catalogs')
    expect(jumpState.field).toBeUndefined()
    expect(layout.properties.collapsed).toBe(true)
    off()
  })

  it('"Discard" drops the inputs and the jump goes on', async () => {
    const { handle, off } = panel()
    const instance = await router()
    const jump = jumpToProblem(problem(5), instance)
    await flushPromises()
    await answerPanelQuestion('discard')
    await jump
    expect(handle.discard).toHaveBeenCalled()
    expect(selectionState.current).toMatchObject({ entityId: 105 })
    expect(instance.currentRoute.value.path).toBe('/entities/105/history')
    off()
  })

  it('"Save" stores the inputs and the jump goes on; when the save fails the jump ends', async () => {
    const saving = panel(true)
    const instance = await router()
    const jump = jumpToProblem(problem(5), instance)
    await flushPromises()
    await answerPanelQuestion('save')
    await jump
    expect(saving.handle.save).toHaveBeenCalled()
    expect(instance.currentRoute.value.path).toBe('/entities/105/history')
    saving.off()

    selectionState.current = { kind: 'entity', entityId: 1, name: 'Old' }
    const failing = panel(false)
    const other = await router('/catalogs')
    const second = jumpToProblem(problem(6), other)
    await flushPromises()
    await answerPanelQuestion('save')
    await second
    expect(selectionState.current).toMatchObject({ entityId: 1 })
    expect(other.currentRoute.value.path).toBe('/catalogs')
    failing.off()
  })
})

describe('an open issue of a solution', () => {
  it('selects the entity, opens the solution and hands the issue over in memory, not in the address', async () => {
    const instance = await router()
    const row = problem(3, { solution: { id: SOLUTION_CRM, name: 'CRM' }, issueId: ISSUE })
    await jumpToProblem(row, instance)
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: 103 })
    expect(instance.currentRoute.value.fullPath).toBe(`/solutions/${SOLUTION_CRM}`)
    expect(jumpState.issue).toMatchObject({ solutionId: SOLUTION_CRM, issueId: ISSUE })
    expect(jumpState.field).toBeUndefined()
  })
})

describe('a proposed entity', () => {
  it('is selected in the state of its solution and the history of its delta opens', async () => {
    const instance = await router()
    const row = problem(3, { entityId: null, deltaId: DELTA, entityName: 'New thing', solution: { id: SOLUTION_CRM, name: 'CRM' } })
    await jumpToProblem(row, instance)
    expect(selectionState.current).toEqual({ kind: 'entity', deltaId: DELTA, name: 'New thing', solution: { id: SOLUTION_CRM, name: 'CRM' } })
    expect(instance.currentRoute.value.path).toBe(`/solutions/${SOLUTION_CRM}/deltas/${DELTA}/history`)
    expect(jumpState.field).toMatchObject({ deltaId: DELTA, solutionId: SOLUTION_CRM, field: FIELD })
  })
})

describe('a recent change', () => {
  it('opens the history of the entity and selects it; a click only selects', async () => {
    selectChange(change(2))
    expect(selectionState.current).toMatchObject({ kind: 'entity', entityId: 202 })
    const instance = await router()
    await jumpToChange(change(4), instance)
    expect(selectionState.current).toMatchObject({ entityId: 204, name: 'Changed 4' })
    expect(instance.currentRoute.value.path).toBe('/entities/204/history')
    expect(jumpState.field).toBeUndefined()
    expect(overlay.value).toBeUndefined()
  })
})
