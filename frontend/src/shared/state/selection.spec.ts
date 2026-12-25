import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { watch } from 'vue'
import { knownPrincipal } from './principal'
import { ME_DETAILS_ARCHITECT, ME_DETAILS_READER } from '../../test/entityDetails'
import { ME_PORTAL_READER } from '../../test/portal'
import { registerPanelInputs } from '../workspace/unsaved'
import {
  answerPanelQuestion,
  clearSelection,
  historyRoute,
  historyTarget,
  ownsSelection,
  panelQuestion,
  releaseCanvas,
  select,
  selectionKey,
  selectionState,
  setSelectionBlock,
  type EntitySelection,
  type Selection,
} from './selection'
import { endSession, refreshSession, session } from './session'

// spec platform/main-window "Selection": the selection lives in memory, follows the last click and ends with the session

const ERP: EntitySelection = { kind: 'entity', entityId: 7, name: 'SAP ERP' }
const SOLUTION = { id: 's1', name: 'Replacement' }

beforeEach(() => {
  clearSelection()
  session.me = undefined
  knownPrincipal.key = undefined
})
afterEach(() => {
  clearSelection()
  vi.restoreAllMocks()
})

describe('selection', () => {
  it('follows the last click: the next selection replaces the first', () => {
    select(ERP)
    select({ kind: 'catalog', id: 'c1', name: 'Applications' })
    expect(selectionState.current).toMatchObject({ kind: 'catalog', id: 'c1' })
  })

  it('keeps the object when the same subject is selected again, and takes the newer name', () => {
    select(ERP)
    const first = selectionState.current
    select({ ...ERP, name: 'SAP ERP 2' })
    expect(selectionState.current).toBe(first)
    expect((selectionState.current as EntitySelection).name).toBe('SAP ERP 2')
  })

  it('tells the same entity in the repository from the same entity in a solution and a proposed entity', () => {
    const keys = [selectionKey(ERP), selectionKey({ ...ERP, solution: SOLUTION }), selectionKey({ kind: 'entity', deltaId: 'd1', name: 'x', solution: SOLUTION })]
    expect(new Set(keys).size).toBe(3)
    expect(selectionKey(undefined)).toBeUndefined()
  })

  it('gives a canvas selection back as its fallback when the canvas is gone, and only for its owner', () => {
    select({ kind: 'canvas', owner: 'flow-1', fallback: ERP })
    expect(ownsSelection('flow-1')).toBe(true)
    expect(ownsSelection('flow-2')).toBe(false)
    releaseCanvas('flow-2')
    expect(selectionState.current?.kind).toBe('canvas')
    releaseCanvas('flow-1')
    expect(selectionState.current).toEqual(ERP)
    expect(ownsSelection('flow-1')).toBe(false)
  })

  it('names the history route of an entity, of an entity in a solution and of a proposed entity', () => {
    expect(historyRoute({ entityId: 7 })).toBe('/entities/7/history')
    expect(historyRoute({ entityId: 7, solution: SOLUTION })).toBe('/entities/7/history')
    expect(historyRoute({ deltaId: 'd 1', solution: SOLUTION })).toBe('/solutions/s1/deltas/d%201/history')
    // a delta without a solution, and nothing at all, have no history
    expect(historyRoute({ deltaId: 'd1' })).toBeUndefined()
    expect(historyRoute({})).toBeUndefined()
    expect(historyTarget({ entityId: 7 }, '/catalogs')).toEqual({ path: '/entities/7/history', query: { from: '/catalogs' } })
    expect(historyTarget({}, '/catalogs')).toBeUndefined()
  })
})

describe('the history of a portal session (US-175)', () => {
  it('leads a reader of the portal to the portal view of the entity, and a person with entity:read to the history', () => {
    session.me = ME_PORTAL_READER as never
    expect(historyTarget({ entityId: 7 }, '/portal')).toEqual({ path: '/portal/entities/7', query: {} })
    session.me = ME_DETAILS_READER as never
    expect(historyTarget({ entityId: 7 }, '/portal')).toEqual({ path: '/entities/7/history', query: { from: '/portal' } })
  })

  it('has no target for a change of a solution or without an entity in a portal session', () => {
    session.me = ME_PORTAL_READER as never
    expect(historyTarget({ deltaId: 'd1', solution: SOLUTION }, '/portal')).toBeUndefined()
    expect(historyTarget({}, '/portal')).toBeUndefined()
  })
})

describe('the page for "Back" of a history', () => {
  it('keeps one level of nesting, however many histories open one after the other', () => {
    let page = '/catalogs/c1?filter=a%20b'
    const lengths: number[] = []
    for (let id = 1; id <= 6; id++) {
      const target = historyTarget({ entityId: id }, page)!
      page = `${target.path}?${new URLSearchParams(target.query).toString()}`
      lengths.push(page.length)
    }
    expect(lengths[5]).toBe(lengths[3])
    // "Back" leads to the history before, with its version, and from there to the one before that
    const back = historyTarget({ entityId: 9 }, `/entities/8/history?${new URLSearchParams({ from: '/entities/7/history?from=%2Fcatalogs', version: '3' })}`)!.query.from
    expect(back).toBe('/entities/8/history?from=%2Fentities%2F7%2Fhistory&version=3')
    expect(historyTarget({ entityId: 2 }, '/entities/1/history?from=%2Fcatalogs')!.query.from).toBe('/entities/1/history?from=%2Fcatalogs')
    // a page that is no history stays as it is
    expect(historyTarget({ entityId: 2 }, '/lineage?start=1&from=x')!.query.from).toBe('/lineage?start=1&from=x')
  })
})

describe('selection and the session', () => {
  const meResponse = (me: unknown) => (async () => new Response(JSON.stringify(me), { status: 200, headers: { 'Content-Type': 'application/json' } })) as typeof fetch

  it('is cleared on logout', async () => {
    select(ERP)
    await endSession((async () => new Response(null, { status: 204 })) as typeof fetch)
    expect(selectionState.current).toBeUndefined()
  })

  it('is kept when the same person is read again, and cleared for another person', async () => {
    await refreshSession(meResponse(ME_DETAILS_READER))
    select(ERP)
    await refreshSession(meResponse(ME_DETAILS_READER))
    expect(selectionState.current).toEqual(ERP)
    await refreshSession(meResponse(ME_DETAILS_ARCHITECT))
    expect(selectionState.current).toBeUndefined()
  })

  it('is kept when the session is gone after it was there (US-174 AC6: the same person finds it after logging in)', async () => {
    await refreshSession(meResponse(ME_DETAILS_READER))
    select(ERP)
    await refreshSession((async () => new Response('{}', { status: 401, headers: { 'Content-Type': 'application/problem+json' } })) as typeof fetch)
    expect(selectionState.current).toEqual(ERP)
    // the same person again: kept; another person: cleared
    await refreshSession(meResponse(ME_DETAILS_READER))
    expect(selectionState.current).toEqual(ERP)
  })

  it('is cleared for another person who logs in after the session ended, before the person is set', async () => {
    await refreshSession(meResponse(ME_DETAILS_READER))
    select(ERP)
    await refreshSession((async () => new Response('{}', { status: 401, headers: { 'Content-Type': 'application/problem+json' } })) as typeof fetch)
    const seen: unknown[] = []
    const stop = watch(
      () => session.me,
      (me) => seen.push({ person: me?.principal.id, selection: selectionState.current }),
      { flush: 'sync' },
    )
    await refreshSession(meResponse(ME_DETAILS_ARCHITECT))
    stop()
    expect(selectionState.current).toBeUndefined()
    // no frame sees the new person with the selection of the former one
    expect(seen).toEqual([{ person: ME_DETAILS_ARCHITECT.principal.id, selection: undefined }])
  })

  it('is kept when the read of the person fails once', async () => {
    await refreshSession(meResponse(ME_DETAILS_READER))
    select(ERP)
    await refreshSession((async () => {
      throw new Error('offline')
    }) as typeof fetch)
    expect(selectionState.current).toEqual(ERP)
  })

  it('is kept for the first session of the tab', async () => {
    select(ERP)
    await refreshSession(meResponse(ME_DETAILS_READER))
    expect(selectionState.current).toEqual(ERP)
  })
})

// US-174 AC6 (design D7): a click on another subject while the panel holds unsaved inputs asks first
describe('selection with unsaved inputs of the panel', () => {
  const entity = (id: number): Selection => ({ kind: 'entity', entityId: id, name: `E${id}` })

  function holdInputs(save: () => Promise<boolean> = async () => true) {
    const calls: string[] = []
    const off = registerPanelInputs({
      key: () => 'entity:1',
      label: () => 'E1',
      dirty: () => true,
      save: async () => {
        calls.push('save')
        return save()
      },
      discard: () => calls.push('discard'),
    })
    return { calls, off }
  }

  afterEach(() => {
    clearSelection()
  })

  it('selects at once when the panel holds nothing', () => {
    select(entity(1))
    select(entity(2))
    expect(selectionState.current).toMatchObject({ entityId: 2 })
    expect(panelQuestion.pending).toBeUndefined()
  })

  it('asks instead of changing the selection, and "Stay" keeps subject and inputs', async () => {
    select(entity(1))
    const { calls, off } = holdInputs()
    select(entity(2))
    expect(selectionState.current).toMatchObject({ entityId: 1 })
    expect(panelQuestion.pending).toMatchObject({ entityId: 2 })
    await answerPanelQuestion('stay')
    expect(selectionState.current).toMatchObject({ entityId: 1 })
    expect(panelQuestion.pending).toBeUndefined()
    expect(calls).toEqual([])
    off()
  })

  it('"Discard" drops the inputs and shows the new subject', async () => {
    select(entity(1))
    const { calls, off } = holdInputs()
    select(entity(2))
    await answerPanelQuestion('discard')
    expect(calls).toEqual(['discard'])
    expect(selectionState.current).toMatchObject({ entityId: 2 })
    off()
  })

  it('"Save" shows the new subject only after a successful save', async () => {
    select(entity(1))
    const ok = holdInputs()
    select(entity(2))
    await answerPanelQuestion('save')
    expect(ok.calls).toEqual(['save'])
    expect(selectionState.current).toMatchObject({ entityId: 2 })
    ok.off()
    select(entity(1))
    const failed = holdInputs(async () => false)
    select(entity(3))
    await answerPanelQuestion('save')
    expect(selectionState.current).toMatchObject({ entityId: 1 })
    expect(panelQuestion.pending).toBeUndefined()
    failed.off()
  })

  it('does not ask again for the subject already shown', () => {
    select(entity(1))
    const { off } = holdInputs()
    select(entity(1))
    expect(panelQuestion.pending).toBeUndefined()
    off()
  })

  it('leaves the selection as it is while a question of the tabs is open', () => {
    select(entity(1))
    const { off } = holdInputs()
    setSelectionBlock(() => true)
    select(entity(2))
    expect(panelQuestion.pending).toBeUndefined()
    expect(selectionState.current).toMatchObject({ entityId: 1 })
    setSelectionBlock(undefined)
    off()
  })
})
