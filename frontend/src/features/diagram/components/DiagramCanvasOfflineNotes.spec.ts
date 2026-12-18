import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import type { DiagramNote } from '../api/diagramView'
import type { ReplayResult, WireOperation } from '../collab/session'
import { open } from '../offline/offlineCrypto'
import { fetchOfflineKey } from '../offline/offlineCrypto'
import { parse } from '../offline/offlineContent'
import type { OfflineStore } from '../offline/offlineStore'
import { harness, loseConnection, mountOffline, reconnect, reset, settle, SHAPE, unmountAll, type Server } from '../../../test/offlineHarness'

// spec diagram/diagram-notes "Log, versions, undo and offline of notes", scenario "Offline" (US-165; design D1 of us-165-diagram-notes-and-threads):
// notes are changed while the session is lost, replayed as one group per note and listed in "Changes not applied" by the beginning of their text
const NOTE = 'e1000000-0000-4000-8000-000000000001'
const NOTE2 = 'e1000000-0000-4000-8000-000000000002'
const actor = { id: 1, name: 'Kurt' }
const note = (over: Partial<DiagramNote> = {}): DiagramNote => ({ id: NOTE, text: 'Check', color: 'yellow', hiddenInExport: false, x: 10, y: 200, width: 160, height: 80, z: 0, linkedShapeIds: [], createdBy: actor, createdAt: '2026-12-18T10:00:00Z', updatedBy: actor, updatedAt: '2026-12-18T10:00:00Z', ...over })
const id = (value: string) => `[data-testid="${value}"]`
const kind = (op: WireOperation) => (op as unknown as { kind: string }).kind
let server: Server
let store: OfflineStore

beforeEach(() => {
  const h = harness()
  server = h.server
  store = h.store
})
afterEach(() => {
  unmountAll()
  reset()
})

async function colour(wrapper: Awaited<ReturnType<typeof mountOffline>>['wrapper'], noteId: string, value: string) {
  await wrapper.get(id(`note-actions-${noteId}`)).trigger('click')
  await wrapper.get(id(`note-colour-${noteId}-${value}`)).trigger('click')
  await settle()
}

describe('notes while the session is lost', () => {
  it('offers the note actions, counts the changes and sends nothing', async () => {
    const { wrapper, presence } = await mountOffline(server, { notes: [note()] })
    await loseConnection(presence)
    expect(wrapper.find(id('canvas-add-note')).exists()).toBe(true)
    await colour(wrapper, NOTE, 'blue')
    expect(wrapper.get(id('canvas-offline')).text()).toBe('Offline – 1 change kept on this device')
    expect(wrapper.get(id(`note-${NOTE}`)).classes().join(' ')).toContain('sky')
    await wrapper.get(id('canvas-add-note')).trigger('click')
    await settle()
    expect(wrapper.get(id('canvas-offline')).text()).toBe('Offline – 2 changes kept on this device')
    expect(presence.sent).toEqual([])
  })

  it('offers no note actions to a reader', async () => {
    const { wrapper, presence } = await mountOffline(server, { notes: [note()], editable: false })
    await loseConnection(presence)
    expect(wrapper.find(id('canvas-add-note')).exists()).toBe(false)
    expect(wrapper.find(id(`note-actions-${NOTE}`)).exists()).toBe(false)
  })

  it('replays one group per note, in the operations a note needs', async () => {
    const { wrapper, presence } = await mountOffline(server, { notes: [note(), note({ id: NOTE2, text: 'Second', linkedShapeIds: [SHAPE] })] })
    presence.state.operationSeq = 5
    await loseConnection(presence)
    await colour(wrapper, NOTE, 'green')
    await wrapper.get(id(`note-actions-${NOTE2}`)).trigger('click')
    await wrapper.get(id(`note-unlink-${NOTE2}-${SHAPE}`)).trigger('click')
    await settle()
    await wrapper.get(id('canvas-add-note')).trigger('click')
    await settle()
    server.operationSeq = 9
    await reconnect(presence)
    expect(presence.replays).toHaveLength(1)
    expect(presence.replays[0]!.baseSeq).toBe(5)
    expect(presence.replays[0]!.groups.map((group) => group.map(kind))).toEqual([['note.set'], ['note.unlink'], ['note.add']])
    expect(wrapper.get(id('canvas-merged')).text()).toContain('3 changes saved, 0 not applied')
  })

  it('undoes an offline note change with "Undo" and counts it away', async () => {
    const { wrapper, presence } = await mountOffline(server, { notes: [note()] })
    await loseConnection(presence)
    await colour(wrapper, NOTE, 'pink')
    expect(wrapper.get(id('canvas-offline')).text()).toBe('Offline – 1 change kept on this device')
    await wrapper.get(id('canvas-undo')).trigger('click')
    await settle()
    expect(wrapper.get(id('canvas-offline')).text()).toBe('Offline')
    expect(wrapper.get(id(`note-${NOTE}`)).classes().join(' ')).not.toContain('pink')
  })

  it('lists a text change that met a change of another person, naming the person and the note by the first 40 characters', async () => {
    const long = 'Assumption: the event bus is available in 2027 for all systems'
    const { wrapper, presence } = await mountOffline(server, { notes: [note({ text: long })] })
    presence.handle.answerReplay = (_base, groups): ReplayResult => ({ ok: true, results: groups.map((_, index) => ({ index, outcome: 'conflict' as const, person: 'Michael Meier', current: { [`note:${NOTE}`]: { text: long, color: 'green' } } })) })
    await loseConnection(presence)
    await colour(wrapper, NOTE, 'blue')
    await reconnect(presence)
    const panel = wrapper.get(id('not-applied-panel'))
    expect(panel.find('h2').text()).toBe('Changes not applied (1)')
    expect(panel.text()).toContain('Assumption: the event bus is available i…')
    expect(panel.text()).not.toContain('2027 for all')
    expect(panel.text()).toContain('Michael Meier changed it meanwhile')
    expect(panel.text()).toContain('Note colour changed: yours blue, now green')
  })

  it('lists a change of a note that another person removed meanwhile', async () => {
    const { wrapper, presence } = await mountOffline(server, { notes: [note()] })
    presence.handle.answerReplay = (_base, groups): ReplayResult => ({ ok: true, results: groups.map((_, index) => ({ index, outcome: 'conflict' as const, person: 'Michael Meier', current: { [`note:${NOTE}`]: null } })) })
    await loseConnection(presence)
    await colour(wrapper, NOTE, 'blue')
    await reconnect(presence)
    expect(wrapper.get(id('not-applied-panel')).text()).toContain('Michael Meier changed it meanwhile')
    expect(wrapper.get(id('not-applied-panel')).text()).toContain('Note colour changed')
  })

  it('discards nothing on the device after a merge without a conflict', async () => {
    const { wrapper, presence } = await mountOffline(server, { notes: [note()] })
    await loseConnection(presence)
    await colour(wrapper, NOTE, 'blue')
    await reconnect(presence)
    expect(wrapper.find(id('not-applied-panel')).exists()).toBe(false)
    expect(wrapper.find(id('canvas-add-note')).exists()).toBe(true)
  })

  it('keeps the changed notes and the confirmed notes in the encrypted record on the device', async () => {
    const { wrapper, presence, api } = await mountOffline(server, { notes: [note()] })
    await loseConnection(presence)
    await colour(wrapper, NOTE, 'blue')
    await new Promise((resolve) => setTimeout(resolve, 700))
    await settle()
    const [record] = await store.recordsOf(7, 'a1000000-0000-4000-8000-000000000001')
    expect(record).toBeDefined()
    const key = await fetchOfflineKey(api as unknown as typeof fetch)
    if (!key.ok) throw new Error('no key')
    const content = parse((await open(key.key, 7, 'a1000000-0000-4000-8000-000000000001', record!))!)!
    expect(content.shown?.notes?.[0]?.color).toBe('blue')
    expect(content.base?.notes?.[0]?.color).toBe('yellow')
  })
})
