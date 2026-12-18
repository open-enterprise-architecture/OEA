import { flushPromises } from '@vue/test-utils'
import { session } from '../../../shared/state/session'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { diagramApi, METATYPE_PROCESS, ME_DIAGRAM_READER, ME_DIAGRAM_WRITER, shape } from '../../../test/diagrams'
import { editingSession } from '../../../test/collaboration'
import { open } from '../offline/offlineCrypto'
import { parse } from '../offline/offlineContent'
import { fetchOfflineKey } from '../offline/offlineCrypto'
import { harness, KEY_ID, loseConnection, mountOffline, move, reconnect, reset, serverFor, settle, SHAPE, unmountAll, type Server } from '../../../test/offlineHarness'
import type { OfflineStore } from '../offline/offlineStore'

// spec diagram/collaboration-editing "Editing without connection" (US-164 AC1, AC5 to AC9, design D1 of us-164-offline-diagram-editing)

let store: OfflineStore
let server: Server

/** The decrypted content of the record of this tab. */
async function recordOf(fetchFn: typeof fetch) {
  const [record] = await store.recordsOf(7, 'a1000000-0000-4000-8000-000000000001')
  if (!record) return undefined
  const key = await fetchOfflineKey(fetchFn)
  if (!key.ok) throw new Error('no key')
  return { record, content: parse((await open(key.key, 7, 'a1000000-0000-4000-8000-000000000001', record))!)! }
}

beforeEach(() => {
  const h = harness()
  store = h.store
  server = h.server
})

afterEach(() => {
  unmountAll()
  reset()
})

describe('editing while the session is lost', () => {
  it('keeps the palette, counts the changes and shows the status "Offline – N changes kept on this device"', async () => {
    const { wrapper, presence } = await mountOffline(server)
    await loseConnection(presence)
    expect(wrapper.get('[data-testid="canvas-offline"]').text()).toBe('Offline')
    expect(wrapper.find('[data-testid="canvas-read-only"]').exists()).toBe(false)
    expect(wrapper.find('[data-testid="canvas-palette"]').exists()).toBe(true)
    await move(wrapper)
    expect(wrapper.get('[data-testid="canvas-offline"]').text()).toBe('Offline – 1 change kept on this device')
    await wrapper.get(`[data-testid="palette-${METATYPE_PROCESS}"]`).trigger('click')
    await wrapper.get('[data-testid="shape-name-input"]').setValue('Billing')
    await wrapper.get('[data-testid="shape-name-input"]').trigger('keydown', { key: 'Enter' })
    await settle()
    // a move, and a new entity with its shape: three operations
    expect(wrapper.get('[data-testid="canvas-offline"]').text()).toBe('Offline – 3 changes kept on this device')
    expect(presence.sent).toEqual([])
  })

  it('does not count a gesture that changes nothing', async () => {
    const { wrapper, presence } = await mountOffline(server)
    await loseConnection(presence)
    await move(wrapper)
    await selectShapeAndBack(wrapper)
    expect(wrapper.get('[data-testid="canvas-offline"]').text()).toBe('Offline – 1 change kept on this device')
  })

  it('writes the record encrypted, with the plaintext count and the shown state', async () => {
    const { wrapper, presence, api } = await mountOffline(server)
    await loseConnection(presence)
    await move(wrapper)
    await settle(650)
    const found = await recordOf(api)
    expect(found?.record.count).toBe(1)
    expect(found?.content.shown?.shapes.find((entry) => entry.id === SHAPE)?.x).toBe(101)
    expect(found?.content.base?.shapes.find((entry) => entry.id === SHAPE)?.x).toBe(100)
    // nothing readable in the stored bytes
    const stored = new TextDecoder('latin1').decode(found!.record.ciphertext)
    expect(stored).not.toContain('SAP ERP')
  })

  it('keeps a reader read-only and keeps nothing on the device', async () => {
    server.keyStatus = 403
    session.me = ME_DIAGRAM_READER as unknown as typeof session.me
    const { wrapper, presence } = await mountOffline(server, { editable: false, me: ME_DIAGRAM_READER })
    presence.state.status = 'reconnecting'
    await settle()
    expect(wrapper.find('[data-testid="canvas-palette"]').exists()).toBe(false)
    expect(wrapper.get('[data-testid="canvas-reconnecting"]').text()).toBe('Reconnecting…')
    expect(wrapper.find('[data-testid="canvas-offline"]').exists()).toBe(false)
    await settle(650)
    expect(await store.allOf(10)).toEqual([])
    expect(server.seen.some((line) => line.includes('/me/offline-key'))).toBe(false)
  })

  it('stays in memory only when the key endpoint answers 503, and says so', async () => {
    server.keyStatus = 503
    const { wrapper, presence } = await mountOffline(server)
    await loseConnection(presence)
    await move(wrapper)
    await settle(650)
    expect(await store.allOf(7)).toEqual([])
    expect(wrapper.get('[data-testid="canvas-offline-cannot-keep"]').text()).toContain('cannot be kept')
    expect(wrapper.get('[data-testid="canvas-offline"]').text()).toBe('Offline – 1 change kept on this device')
  })

  it('shows the notice when the write fails and stays editable', async () => {
    const { wrapper, presence } = await mountOffline(server)
    store.put = () => Promise.reject(new DOMException('full', 'QuotaExceededError'))
    await loseConnection(presence)
    await move(wrapper)
    await settle(650)
    expect(wrapper.find('[data-testid="canvas-offline-cannot-keep"]').exists()).toBe(true)
    expect(wrapper.find('[data-testid="canvas-palette"]').exists()).toBe(true)
  })
})

describe('the end of the access while offline', () => {
  it.each([
    ['withdrawn', 'Access to this diagram was withdrawn.'],
    ['deleted', 'This diagram was deleted.'],
  ] as const)('deletes the record on %s and names the number of changes and the reason', async (status, reason) => {
    const { wrapper, presence } = await mountOffline(server)
    await loseConnection(presence)
    await move(wrapper)
    await settle(650)
    expect(await store.allOf(7)).toHaveLength(1)
    presence.state.offlineEditing = false
    presence.state.status = status
    await settle()
    expect(wrapper.get('[data-testid="canvas-offline-lost"]').text()).toBe(`1 change made offline could not be saved. ${reason}`)
    expect(await store.allOf(7)).toEqual([])
  })

  it('deletes the record when the welcome says the person can no longer edit', async () => {
    const { wrapper, presence } = await mountOffline(server)
    await loseConnection(presence)
    await move(wrapper)
    await settle(650)
    await reconnect(presence, { canEdit: false })
    expect(wrapper.get('[data-testid="canvas-offline-lost"]').text()).toBe('1 change made offline could not be saved. You can no longer edit this diagram.')
    expect(presence.replays).toEqual([])
    expect(await store.allOf(7)).toEqual([])
    expect(wrapper.emitted('reload')).toHaveLength(1)
  })
})

describe('after a session that ended (4401)', () => {
  it('stays editable, offers "Log in again", and goes to the login after the pending write', async () => {
    const { wrapper, presence, router } = await mountOffline(server)
    const push = vi.spyOn(router, 'push')
    await loseConnection(presence, 'session-ended')
    expect(wrapper.find('[data-testid="canvas-palette"]').exists()).toBe(true)
    await move(wrapper)
    expect(wrapper.get('[data-testid="canvas-offline"]').text()).toBe('Session ended – 1 change kept on this device')
    await wrapper.get('[data-testid="canvas-login-again"]').trigger('click')
    await settle(20)
    // the record was written before the navigation
    expect(await store.allOf(7)).toHaveLength(1)
    expect(push).toHaveBeenCalledWith({ path: '/login', query: { returnTo: '/diagrams/a1000000-0000-4000-8000-000000000001' } })
  })
})

async function selectShapeAndBack(wrapper: Awaited<ReturnType<typeof mountOffline>>['wrapper']) {
  await wrapper.get('[data-testid="canvas-surface"]').trigger('keydown', { key: 'Escape' })
  await settle()
}

void [ME_DIAGRAM_WRITER, diagramApi, editingSession, serverFor, KEY_ID, shape, flushPromises]
