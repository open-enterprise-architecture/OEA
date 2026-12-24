import { VueFlow } from '@vue-flow/core'
import { flushPromises } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { isDeletionPending } from '../../../shared/state/pendingDeletion'
import { edge, ME_DIAGRAM_ARCHITECT, METATYPE_COMPONENT, shape } from '../../../test/diagrams'
import type { ReplayResult, WireOperation } from '../collab/session'
import AddExistingDialog from './AddExistingDialog.vue'
import { harness, loseConnection, mountOffline, reconnect, reset, settle, SHAPE, unmountAll, type Mounted, type Server } from '../../../test/offlineHarness'
import { inBody } from '../../../test/body'

// spec diagram/collaboration-editing "Delete from repository offline" (US-164 AC11, design D10 of us-164-offline-diagram-editing)

let server: Server
const CRM = 'd1000000-0000-4000-8000-000000000002'
const EDGE = 'f1000000-0000-4000-8000-000000000001'
const ERP_ID = 12

const shapes = () => [shape(), shape({ id: CRM, entity: { id: 13, name: 'Salesforce', metatypeId: METATYPE_COMPONENT, childCount: 0, parentEntityId: null, imported: false }, x: 400, y: 50 })]

beforeEach(() => {
  server = harness().server
})
afterEach(() => {
  unmountAll()
  reset()
})

const body = (testid: string) => document.body.querySelector<HTMLElement>(`[data-testid="${testid}"]`)
const kind = (op: WireOperation) => (op as unknown as { kind: string }).kind

async function mountWithDelete() {
  const mounted = await mountOffline(server, { shapes: shapes(), edges: [edge()], canDelete: true, me: ME_DIAGRAM_ARCHITECT })
  return mounted
}

async function openDialog(wrapper: Mounted['wrapper'], id = SHAPE) {
  wrapper.findComponent(VueFlow).vm.$emit('node-context-menu', { event: new MouseEvent('contextmenu', { clientX: 5, clientY: 6 }), node: { id } })
  await flushPromises()
  await inBody().get('[data-testid="canvas-menu-delete-repository"]').trigger('click')
  await vi.waitFor(() => expect(body('repository-delete-dialog')).not.toBeNull())
}

async function confirm() {
  await vi.waitFor(() => expect((body('repository-delete-confirm') as HTMLButtonElement | null)?.disabled).toBe(false))
  body('repository-delete-confirm')!.click()
  await settle(20)
}

/** The dialog is opened once while the connection is there, so that the page knows a preview; then the connection is lost. */
async function previewThenOffline(mounted: Mounted) {
  await openDialog(mounted.wrapper)
  await vi.waitFor(() => expect(body('repository-delete-counts')).not.toBeNull())
  body('repository-delete-cancel')!.click()
  await settle(20)
  await loseConnection(mounted.presence)
}

describe('deleting from the repository while offline', () => {
  it('with a preview of the page: keeps the deletion, removes shapes and edges, makes the entity pending and sends it with the preview version at the merge', async () => {
    const mounted = await mountWithDelete()
    await previewThenOffline(mounted)
    await openDialog(mounted.wrapper)
    expect(body('repository-delete-offline')!.textContent).toContain('This preview was read earlier')
    await confirm()
    expect(body('repository-delete-dialog')).toBeNull()
    expect(mounted.wrapper.find(`[data-testid="shape-${SHAPE}"]`).exists()).toBe(false)
    expect(mounted.wrapper.find(`[data-testid="edge-hit-${EDGE}"]`).exists()).toBe(false)
    expect(mounted.wrapper.find(`[data-testid="shape-${CRM}"]`).exists()).toBe(true)
    expect(isDeletionPending(ERP_ID)).toBe(true)
    expect(mounted.wrapper.get('[data-testid="canvas-offline"]').text()).toBe('Offline – 1 change kept on this device')
    expect(mounted.presence.sent).toEqual([])

    server.operationSeq = 9
    await reconnect(mounted.presence)
    expect(mounted.presence.replays).toHaveLength(1)
    const [delete_] = mounted.presence.replays[0]!.groups.flat() as unknown as Record<string, unknown>[]
    expect(delete_).toMatchObject({ kind: 'entity.delete', target: String(ERP_ID), expectedVersion: 4 })
    expect(isDeletionPending(ERP_ID)).toBe(false)
    expect(body('repository-delete-dialog')).toBeNull()
  })

  it('without a preview: says the effects are checked at the merge, sends nothing, and asks again with the current preview afterwards', async () => {
    const mounted = await mountWithDelete()
    await loseConnection(mounted.presence)
    await openDialog(mounted.wrapper)
    expect(body('repository-delete-offline')!.textContent).toContain('checked')
    await confirm()
    expect(isDeletionPending(ERP_ID)).toBe(true)
    await reconnect(mounted.presence)
    // nothing about the deletion was sent; the dialog asks with the current preview
    expect(mounted.presence.replays.flatMap((entry) => entry.groups.flat()).map(kind)).not.toContain('entity.delete')
    await vi.waitFor(() => expect(body('repository-delete-counts')).not.toBeNull())
    // confirming sends the deletion
    await confirm()
    await settle(20)
    expect(mounted.presence.sent.flat().map(kind)).toContain('entity.delete')
    expect(isDeletionPending(ERP_ID)).toBe(false)
  })

  it('without a preview, "Cancel" at the question after the merge lists the deletion as not confirmed and makes the entity usable again', async () => {
    const mounted = await mountWithDelete()
    await loseConnection(mounted.presence)
    await openDialog(mounted.wrapper)
    await confirm()
    await reconnect(mounted.presence)
    await vi.waitFor(() => expect(body('repository-delete-counts')).not.toBeNull())
    body('repository-delete-cancel')!.click()
    await settle(40)
    expect(mounted.wrapper.get('[data-testid="not-applied-panel"]').text()).toContain('Deletion not confirmed')
    expect(isDeletionPending(ERP_ID)).toBe(false)
    expect(mounted.wrapper.find(`[data-testid="shape-${SHAPE}"]`).exists()).toBe(true)
  })

  it('a rejected deletion brings the shapes back and makes the entity usable again', async () => {
    const mounted = await mountWithDelete()
    mounted.presence.handle.answerReplay = (_base, groups): ReplayResult => ({ ok: true, results: groups.map((_, index) => ({ index, outcome: 'rejected' as const, code: 'stale-version' })) })
    await previewThenOffline(mounted)
    await openDialog(mounted.wrapper)
    await confirm()
    expect(mounted.wrapper.find(`[data-testid="shape-${SHAPE}"]`).exists()).toBe(false)
    await reconnect(mounted.presence)
    expect(isDeletionPending(ERP_ID)).toBe(false)
    expect(mounted.wrapper.find(`[data-testid="shape-${SHAPE}"]`).exists()).toBe(true)
    expect(mounted.wrapper.find('[data-testid="not-applied-panel"]').exists()).toBe(true)
  })

  it('refuses to place an entity whose deletion is pending, with the notice, and places another', async () => {
    const mounted = await mountWithDelete()
    await loseConnection(mounted.presence)
    await openDialog(mounted.wrapper)
    await confirm()
    const dialog = mounted.wrapper.findComponent(AddExistingDialog)
    const entity = (id: number, name: string) => ({ id, name, metatype: { id: METATYPE_COMPONENT, name: 'Application Component', abbreviation: 'AC' }, childCount: 0, parentEntityId: null })
    const before = mounted.wrapper.findAll('.vue-flow__node').length
    dialog.vm.$emit('pick', entity(ERP_ID, 'SAP ERP'))
    await settle()
    expect(mounted.wrapper.text()).toContain('“SAP ERP” is deletion pending and cannot be used in the diagram.')
    expect(mounted.wrapper.findAll('.vue-flow__node')).toHaveLength(before)
    dialog.vm.$emit('pick', entity(15, 'Billing'))
    await settle()
    expect(mounted.wrapper.findAll('.vue-flow__node')).toHaveLength(before + 1)
  })

  it('a deletion that is cancelled in the dialog keeps everything', async () => {
    const mounted = await mountWithDelete()
    await loseConnection(mounted.presence)
    await openDialog(mounted.wrapper)
    body('repository-delete-cancel')!.click()
    await settle(20)
    expect(isDeletionPending(ERP_ID)).toBe(false)
    expect(mounted.wrapper.find(`[data-testid="shape-${SHAPE}"]`).exists()).toBe(true)
    expect(mounted.wrapper.find('[data-testid="canvas-offline"]').text()).toBe('Offline')
  })
})

