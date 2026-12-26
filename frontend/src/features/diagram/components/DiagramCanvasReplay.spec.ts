import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import type { ReplayResult, WireOperation } from '../collab/session'
import { METATYPE_PROCESS, shape } from '../../../test/diagrams'
import { asTab, harness, loseConnection, mountOffline, move, placeOf, reconnect, reset, settle, SHAPE, unmountAll, type Server } from '../../../test/offlineHarness'
import type { OfflineStore } from '../offline/offlineStore'
import { placeStencil } from '../../../test/stencils'

// spec diagram/collaboration-editing "Merge on reconnect" and "Changes not applied" (US-164 AC2 to AC5, design D4 and D5 of
// us-164-offline-diagram-editing)

let store: OfflineStore
let server: Server
let h: ReturnType<typeof harness>

beforeEach(() => {
  h = harness()
  store = h.store
  server = h.server
})

afterEach(() => {
  unmountAll()
  reset()
})

const kind = (op: WireOperation) => (op as unknown as { kind: string }).kind
const applied = (groups: WireOperation[][]): ReplayResult => ({ ok: true, results: groups.map((_, index) => ({ index, outcome: 'applied' as const, serverSeq: 10 + index })) })
/** The group of the move of "SAP ERP" is a conflict, the others are applied. */
const conflictOn = (_index: number, current: Record<string, unknown>) => (groups: WireOperation[][]): ReplayResult => ({
  ok: true,
  results: groups.map((group, position) => (group.some((op) => kind(op) === 'shape.set') ? { index: position, outcome: 'conflict' as const, person: 'Kurt Keller', current } : { index: position, outcome: 'applied' as const, serverSeq: 10 + position })),
})

async function addBilling(wrapper: Awaited<ReturnType<typeof mountOffline>>['wrapper']) {
  await placeStencil(wrapper, METATYPE_PROCESS, 'Billing')
  await settle()
}

describe('the merge on reconnect', () => {
  it('sends the changes as groups per element with the base number, reads the view and tells how many were saved', async () => {
    const { wrapper, presence } = await mountOffline(server)
    presence.state.operationSeq = 5
    await loseConnection(presence)
    await move(wrapper)
    await addBilling(wrapper)
    server.operationSeq = 9
    await reconnect(presence)
    expect(presence.replays).toHaveLength(1)
    expect(presence.replays[0]!.baseSeq).toBe(5)
    const groups = presence.replays[0]!.groups
    expect(groups.map((group) => group.map(kind))).toEqual([['entity.create', 'shape.add'], ['shape.set']])
    expect(wrapper.get('[data-testid="canvas-merged"]').text()).toContain('2 changes saved, 0 not applied')
    expect(presence.reads).toEqual([9])
    // the page's read of the view is not used
    expect(wrapper.emitted('reload')).toBeUndefined()
    // nothing is left on the device
    expect(await store.allOf(7)).toEqual([])
    // the canvas is editable again
    expect(wrapper.find('[data-testid="stencil-list"]').exists()).toBe(true)
  })

  it('sends only the own change, with the values as they are, and leaves the shapes off the grid alone (US-121, design D5)', async () => {
    const other = shape({ id: 'd1000000-0000-4000-8000-000000000002', entity: { id: 13, name: 'Salesforce', metatypeId: METATYPE_PROCESS, childCount: 0, parentEntityId: null, imported: false }, x: 301.1, y: 82.45 })
    const { wrapper, presence } = await mountOffline(server, { shapes: [shape({ x: 12.34, y: 7 }), other] })
    await loseConnection(presence)
    await move(wrapper)
    await reconnect(presence)
    expect(presence.replays[0]!.groups).toEqual([[{ kind: 'shape.set', target: SHAPE, x: 15 }]])
    expect(placeOf(wrapper, other.id)).toEqual({ x: 301.1, y: 82.45 })
  })

  it('shows "1 change saved, 1 not applied" with the person, the own and the current value of the group not applied', async () => {
    const { wrapper, presence, api } = await mountOffline(server)
    presence.handle.answerReplay = (_base, groups) => conflictOn(0, { [`shape:${SHAPE}`]: { x: 300, y: 50, width: 120, height: 40 } })(groups)
    await loseConnection(presence)
    await move(wrapper)
    await addBilling(wrapper)
    // Kurt moved "SAP ERP" online meanwhile: the read state shows his move
    api.state.shapes[0]!.x = 300
    await reconnect(presence)
    expect(wrapper.get('[data-testid="canvas-merged"]').text()).toContain('1 change saved, 1 not applied')
    expect(placeOf(wrapper, SHAPE).x).toBe(300)
    const panel = wrapper.get('[data-testid="not-applied-panel"]')
    expect(panel.find('h2').text()).toBe('Changes not applied (1)')
    expect(panel.text()).toContain('SAP ERP')
    expect(panel.text()).toContain('Kurt Keller changed it meanwhile')
    expect(panel.text()).toContain('Moved: yours 105, 50, now 300, 50')
    // the buttons carry the name of the element
    expect(wrapper.get('[data-testid^="not-applied-apply-"]').attributes('aria-label')).toBe('Apply SAP ERP')
    expect(wrapper.get('[data-testid^="not-applied-discard-"]').attributes('aria-label')).toBe('Discard SAP ERP')
  })

  it('makes the canvas read-only with "Merging N changes…" and applies the `applied` messages above the read, not those at or below it', async () => {
    const { wrapper, presence } = await mountOffline(server, { shapes: [shape(), shape({ id: 'd1000000-0000-4000-8000-000000000002', entity: { id: 13, name: 'Salesforce', metatypeId: 'c1000000-0000-4000-8000-000000000001', childCount: 0, parentEntityId: null, imported: false }, x: 400 })] })
    let release: ((result: ReplayResult) => void) | undefined
    presence.handle.answerReplay = () => new Promise<ReplayResult>((resolve) => (release = resolve))
    await loseConnection(presence)
    await move(wrapper)
    server.operationSeq = 8
    await reconnect(presence)
    expect(wrapper.get('[data-testid="canvas-merging"]').text()).toBe('Merging 1 change…')
    // the stencil list stays, disabled, so that the canvas does not jump
    expect(wrapper.get('[data-testid="stencil-list"]').attributes('data-disabled')).toBe('true')
    const author = { participantId: 'p-michael', personId: 2, displayName: 'Michael Meier' }
    const second = 'd1000000-0000-4000-8000-000000000002'
    // seq 8 is in the read; seq 9 came after it
    presence.handlers.applied?.({ serverSeq: 8, diagramVersion: 8, author, op: { kind: 'shape.set', target: second, x: 666 } })
    presence.handlers.applied?.({ serverSeq: 9, diagramVersion: 9, author, op: { kind: 'shape.set', target: SHAPE, x: 777 } })
    release!(applied([[{} as WireOperation]]))
    await settle(20)
    expect(wrapper.find('[data-testid="canvas-merging"]').exists()).toBe(false)
    expect(placeOf(wrapper, SHAPE).x).toBe(777)
    expect(placeOf(wrapper, second).x).toBe(400)
  })

  it('sends nothing but reads the view when nothing was changed offline', async () => {
    const { wrapper, presence, api } = await mountOffline(server)
    await loseConnection(presence)
    api.state.shapes[0]!.x = 250
    server.operationSeq = 4
    await reconnect(presence)
    expect(presence.replays).toEqual([])
    expect(presence.reads).toEqual([4])
    expect(placeOf(wrapper, SHAPE).x).toBe(250)
    expect(wrapper.emitted('reload')).toBeUndefined()
  })

  it('stays offline with its changes when the connection is lost during the replay', async () => {
    const { wrapper, presence } = await mountOffline(server)
    presence.handle.answerReplay = () => ({ ok: false, code: 'connection-lost', message: '' })
    await loseConnection(presence)
    await move(wrapper)
    await reconnect(presence)
    expect(wrapper.find('[data-testid="canvas-merging"]').exists()).toBe(false)
    await loseConnection(presence)
    expect(wrapper.get('[data-testid="canvas-offline"]').text()).toBe('Offline – 1 change kept on this device')
  })

  it('merges a record kept by a closed tab on open, and deletes it afterwards', async () => {
    // a first page keeps a change and goes away without the replay
    const first = await mountOffline(server)
    await loseConnection(first.presence)
    await move(first.wrapper)
    await settle(650)
    expect(await store.allOf(7)).toHaveLength(1)
    first.wrapper.unmount()
    // the page opened after a new login merges it as in AC2
    const { presence, wrapper } = await mountOffline(server)
    await settle(60)
    expect(presence.replays).toHaveLength(1)
    expect(presence.replays[0]!.groups[0]!.map(kind)).toEqual(['shape.set'])
    expect(wrapper.get('[data-testid="canvas-merged"]').text()).toContain('1 change saved, 0 not applied')
    expect(await store.allOf(7)).toEqual([])
  })
})

describe('"Changes not applied"', () => {
  async function withEntry(current: Record<string, unknown>, serverShapes?: ReturnType<typeof shape>[]) {
    const mounted = await mountOffline(server)
    mounted.presence.handle.answerReplay = (_base, groups) => conflictOn(0, current)(groups)
    await loseConnection(mounted.presence)
    await move(mounted.wrapper)
    if (serverShapes) mounted.api.state.shapes = serverShapes
    await reconnect(mounted.presence)
    return mounted
  }

  it('"Apply" sends the own values as one gesture and removes the entry', async () => {
    const { wrapper, presence } = await withEntry({ [`shape:${SHAPE}`]: { x: 300, y: 50, width: 120, height: 40 } })
    await wrapper.get('[data-testid^="not-applied-apply-"]').trigger('click')
    await settle(20)
    expect(presence.sent.at(-1)).toEqual([{ kind: 'shape.set', target: SHAPE, x: 105 }])
    expect(wrapper.find('[data-testid="not-applied-panel"]').exists()).toBe(false)
  })

  it('"Discard" sends nothing and removes the entry, also from the record', async () => {
    const { wrapper, presence } = await withEntry({ [`shape:${SHAPE}`]: { x: 300, y: 50, width: 120, height: 40 } })
    await settle(100)
    expect(await store.allOf(7)).toHaveLength(1)
    await wrapper.get('[data-testid^="not-applied-discard-"]').trigger('click')
    await settle(60)
    expect(presence.sent).toEqual([])
    expect(wrapper.find('[data-testid="not-applied-panel"]').exists()).toBe(false)
    expect(await store.allOf(7)).toEqual([])
  })

  it('adds an element another person removed again, with a new shape ID', async () => {
    const { wrapper, presence } = await withEntry({ [`shape:${SHAPE}`]: null }, [])
    expect(wrapper.get('[data-testid="not-applied-panel"]').text()).toContain('yours 105, 50, now removed')
    await wrapper.get('[data-testid^="not-applied-apply-"]').trigger('click')
    await settle(20)
    const [add] = presence.sent.at(-1)! as unknown as Record<string, unknown>[]
    expect(add).toMatchObject({ kind: 'shape.add', entityId: 12, x: 105, y: 50, width: 120, height: 40 })
    expect(add!.target).not.toBe(SHAPE)
  })

  it('creates an entity deleted from the repository anew with the values of its last version and the own changes', async () => {
    const { wrapper, presence } = await withEntry({ [`shape:${SHAPE}`]: null, 'entity:12': null }, [])
    expect(wrapper.get('[data-testid="not-applied-panel"]').text()).toContain('Kurt Keller deleted it from the repository')
    await wrapper.get('[data-testid^="not-applied-apply-"]').trigger('click')
    await settle(20)
    const ops = presence.sent.at(-1)! as unknown as Record<string, unknown>[]
    expect(ops.map((op) => op.kind)).toEqual(['entity.create', 'shape.add'])
    expect(ops[0]).toMatchObject({ name: 'Legacy CRM', description: 'The old system', values: [{ propertyDefId: 'e1000000-0000-4000-8000-000000000001', value: 'Retired' }] })
    expect(ops[1]).toMatchObject({ newEntityKey: ops[0]!.newEntityKey, x: 105, y: 50 })
  })

  it('keeps the list after a remount with the same record', async () => {
    const first = await withEntry({ [`shape:${SHAPE}`]: { x: 300, y: 50, width: 120, height: 40 } })
    await settle(100)
    first.wrapper.unmount()
    const { wrapper } = await mountOffline(server)
    await settle(60)
    expect(wrapper.get('[data-testid="not-applied-panel"]').text()).toContain('SAP ERP')
  })
})

describe('records of other tabs', () => {
  /** A tab keeps one change and closes without a merge; a copy of its record stands for a second, newer closed tab. */
  async function closedTabs() {
    asTab(h, 'tab-a')
    const tab = await mountOffline(server)
    await loseConnection(tab.presence)
    await move(tab.wrapper)
    await settle(650)
    tab.wrapper.unmount()
    h.held.delete('oea-offline:tab-a')
    const [record] = await h.store.allOf(7)
    await h.store.put({ ...record!, tabId: 'tab-b', updatedAt: record!.updatedAt + 1000 })
  }

  it('takes over the records of tabs whose lock is free: the newest as the own, the older one replayed after it', async () => {
    await closedTabs()
    expect(await store.allOf(7)).toHaveLength(2)
    asTab(h, 'tab-c')
    const { presence } = await mountOffline(server)
    await settle(100)
    expect(presence.replays).toHaveLength(2)
    expect(await h.store.allOf(7)).toEqual([])
  })

  it('leaves the records of tabs whose lock is held alone: nothing is replayed and the record stays', async () => {
    await closedTabs()
    // the tab is open in another window: it holds its lock
    h.held.add('oea-offline:tab-a')
    h.held.add('oea-offline:tab-b')
    asTab(h, 'tab-c')
    const { presence, wrapper } = await mountOffline(server)
    await settle(100)
    expect(presence.replays).toEqual([])
    expect(wrapper.find('[data-testid="canvas-merged"]').exists()).toBe(false)
    expect(await h.store.allOf(7)).toHaveLength(2)
  })
})
