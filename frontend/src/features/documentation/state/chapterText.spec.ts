import { afterEach, describe, expect, it } from 'vitest'
import { ref } from 'vue'
import type { ConnectionState } from '../collab/connection'
import type { ChapterSession } from '../collab/session'
import { capabilities, resetCapabilities } from './rendering/capabilities'
import { saveText, sessionText, textMode } from './chapterText'

// spec repository/documentation-collaboration "Fallback to Save" (design D11 of us-178-document-co-editing)
afterEach(() => resetCapabilities())

describe('the mode of the text', () => {
  it.each([
    [false, 'save'],
    [true, 'session'],
    [null, 'session'],
  ])('the capability %s gives the mode %s', (value, mode) => {
    capabilities.documentCollaboration = value
    expect(textMode()).toBe(mode)
  })
})

function fake(parts: Partial<ChapterSession>): ChapterSession {
  return { closedReason: null, writable: true, tooLong: false, connected: true, joined: true, stored: false, unsaved: false, flush: async () => true, ...parts } as ChapterSession
}

const state = (status: ConnectionState['status'], everLive = true) => ({ status, everLive }) as ConnectionState

describe('the status of the shared text', () => {
  const status = (session: ChapterSession | undefined, connection: ConnectionState | undefined) => sessionText(() => session, () => connection, ref(0)).status.value

  it.each([
    ['no session', undefined, state('live'), 'idle'],
    ['connected and saved', fake({}), state('live'), 'live'],
    ['connected, own changes saved', fake({ stored: true }), state('live'), 'saved'],
    ['connected, the shared text not there yet', fake({ joined: false }), state('live'), 'connecting'],
    ['connected with changes on the way', fake({ unsaved: true }), state('live'), 'saving'],
    ['the connection down', fake({ connected: false, unsaved: true }), state('reconnecting'), 'offline'],
    ['never connected yet', fake({ connected: false }), state('connecting', false), 'connecting'],
    ['the chapter too long', fake({ tooLong: true }), state('live'), 'tooLong'],
    ['the chapter closed', fake({ closedReason: 'deleted' }), state('live'), 'readOnly'],
    ['no right to write', fake({ writable: false }), state('live'), 'readOnly'],
  ])('%s', (_name, session, connection, expected) => {
    expect(status(session, connection)).toBe(expected)
  })

  it('is dirty with own changes that are not saved, and flushes through the session', async () => {
    let flushed = 0
    const text = sessionText(() => fake({ unsaved: true, flush: async () => (flushed++, true) }), () => state('live'), ref(0))
    expect(text.dirty.value).toBe(true)
    expect(await text.flush(5000)).toBe(true)
    expect(flushed).toBe(1)
  })
})

describe('the text of "Save"', () => {
  it('is dirty with a changed draft, and saves it when flushed', async () => {
    let saved = 0
    const text = saveText(() => true, () => false, () => false, async () => (saved++, true))
    expect(text.mode).toBe('save')
    expect(text.dirty.value).toBe(true)
    expect(await text.flush(5000)).toBe(true)
    expect(saved).toBe(1)
  })

  it('has nothing to save for a clean draft', async () => {
    let saved = 0
    const text = saveText(() => false, () => false, () => true, async () => (saved++, true))
    expect(text.status.value).toBe('saved')
    expect(await text.flush(5000)).toBe(true)
    expect(saved).toBe(0)
  })
})
