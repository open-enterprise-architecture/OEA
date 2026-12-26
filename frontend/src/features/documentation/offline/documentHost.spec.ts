import { flushPromises, mount } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it } from 'vitest'
import { defineComponent, h as render } from 'vue'
import { session } from '../../../shared/state/session'
import { resetCapabilities } from '../state/rendering/capabilities'
import { documentLogoutStore, resetDocumentOffline, useDocumentOfflineHost } from './documentHost'
import { createHarness, ENTITY_DOCUMENT, type Harness } from '../../../test/documentOfflineHarness'
import { useDocumentStore } from './documentStore'
import { documentTransfer, resetDocumentTransfer } from './runner'

// The app shell starts the transfer (US-179, design D4 and D6 of us-179-offline-document-text, task 3.2): after `/me`, for a person who may write,
// and the logout store counts the chapters.

let h: Harness

const me = (permissions: string[]) => ({ principal: { principalType: 'person', id: 12, displayName: 'Michael' }, permissions: permissions.map((permission) => ({ permission, grantedBy: [] })), roles: [] })
const shell = () => mount(defineComponent({ setup: () => (useDocumentOfflineHost(h.fetchFn), () => render('div')) }))
const wait = async (condition: () => boolean | Promise<boolean>, ms = 3000) => {
  for (let spent = 0; spent < ms; spent += 20) {
    if (await condition()) return
    await new Promise((resolve) => setTimeout(resolve, 20))
  }
  throw new Error('the condition did not become true')
}

beforeEach(() => {
  h = createHarness()
  useDocumentStore(h.store)
  resetDocumentTransfer()
  resetCapabilities()
  session.me = undefined
})

afterEach(() => {
  resetDocumentOffline()
  useDocumentStore(undefined)
  session.me = undefined
})

describe('the host of the transfer', () => {
  it('runs after the session is known: a kept chapter of a document that is gone is listed, without any page open', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    h.documents.entity.status = 404
    session.me = me(['entity:read', 'entity:write']) as never
    const wrapper = shell()
    await wait(async () => (await h.records())[0]?.content.kind === 'listed')
    expect((await h.records())[0]!.content).toMatchObject({ kind: 'listed', reason: 'deleted' })
    expect(h.requests.some((request) => request.path === '/api/v1/me/offline-key')).toBe(true)
    wrapper.unmount()
  })

  it('runs again when the browser is online again', async () => {
    session.me = me(['entity:read', 'entity:write']) as never
    const wrapper = shell()
    await flushPromises()
    await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    h.documents.entity.status = 404
    window.dispatchEvent(new Event('online'))
    await wait(async () => (await h.records())[0]?.content.kind === 'listed')
    wrapper.unmount()
  })

  it('does nothing for a person who may not write: no key, no read of a document', async () => {
    session.me = me(['entity:read']) as never
    const wrapper = shell()
    await flushPromises()
    await new Promise((resolve) => setTimeout(resolve, 100))
    expect(h.requests).toHaveLength(0)
    wrapper.unmount()
  })

  it('does nothing without a session', async () => {
    const wrapper = shell()
    await new Promise((resolve) => setTimeout(resolve, 100))
    expect(h.requests).toHaveLength(0)
    expect(documentTransfer.merging).toBe(false)
    wrapper.unmount()
  })
})

describe('the logout store', () => {
  it('counts the records of the person, listed ones included, and deletes them', async () => {
    await h.keep({ base: 'Alpha', own: 'Alpha typed' })
    await h.keep({ base: 'Beta', own: 'Beta typed', document: ENTITY_DOCUMENT, chapter: 'f1000000-0000-4000-8000-000000000002' })
    const store = documentLogoutStore()
    expect(await store.countOf(12)).toBe(2)
    expect(await store.countOf(13)).toBe(0)
    await store.removeAllOf(12)
    expect(await store.countOf(12)).toBe(0)
  })
})
