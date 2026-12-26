import * as Y from 'yjs'
import { describe, expect, it } from 'vitest'
import { plainCodec } from './plainCodec'
import { MAX_CONTENT_CHARACTERS } from './protocol'
import type { SessionSnapshot } from './session'
import { World, type SimClient } from './simulation'

// The guard of the length of the session of the runner (design D5 of us-179-offline-document-text, task 3.5): before it sends
// anything it compares the merged text with that of the server.

const CHAPTER = 'c1'
const LIMIT = MAX_CONTENT_CHARACTERS

type Edit = (text: { insert(at: number, value: string): void; delete(at: number, length: number): void }) => void

function paragraphText(client: SimClient) {
  const paragraph = client.session.doc.getXmlFragment('default').get(0) as unknown as { get(index: number): { insert(at: number, text: string): void; delete(at: number, length: number): void } }
  return paragraph.get(0)
}

/**
 * A person writes `edit` without a connection in a chapter that holds `base` characters; the page closes, and a session with the
 * guard restores the text. `epoch` says whether the chapter state of the person is still the one the server holds.
 */
function scenario(base: number, epoch: 'same' | 'other', edit: Edit, guard = true) {
  const world = new World({ seed: 5, delay: [10, 30], server: { compactAfter: 500 } })
  const content = 'w'.repeat(base)
  world.server.chapterOf(CHAPTER).content = content
  const a = world.client('a', CHAPTER, content)
  const b = world.client('b', CHAPTER, content)
  a.connect()
  b.connect()
  world.settle(5000)
  if (epoch === 'other') {
    a.drop()
    b.leaveChapter()
    b.drop()
    world.time.advance(1000)
    expect(world.server.states.has(CHAPTER)).toBe(false)
  } else {
    a.drop()
  }
  edit(paragraphText(a))
  const snapshot = JSON.parse(JSON.stringify(a.session.snapshot())) as SessionSnapshot
  a.guardLength = guard
  a.restoreFrom(snapshot)
  a.connect()
  world.time.advance(20_000)
  return { world, a, b, events: a.events, textOfA: plainCodec.toMarkdown(a.session.doc) }
}

/** The text the server holds as state of the chapter, as a new participant would read it; null without a state. */
function stateText(world: World): string | null {
  const state = world.server.states.get(CHAPTER)
  if (!state) return null
  const doc = new Y.Doc()
  if (state.snapshot) Y.applyUpdate(doc, state.snapshot)
  for (const row of state.rows) Y.applyUpdate(doc, row.bytes)
  return plainCodec.toMarkdown(doc)
}

const insert = (n: number): Edit => (text) => text.insert(0, 'x'.repeat(n))

describe('the guard of the length', () => {
  describe.each(['same', 'other'] as const)('in the %s epoch', (epoch) => {
    it.each([
      [LIMIT - 1000, 1000, true],
      [LIMIT - 1000, 1001, false],
      [LIMIT - 1000, 999, true],
    ])('a text of %i characters lengthened by %i is sent: %s', (base, extra, sent) => {
      const run = scenario(base, epoch, insert(extra))
      const total = base + extra
      expect(total === LIMIT || total === LIMIT + 1 || total === LIMIT - 1).toBe(true)
      expect(run.events.some((event) => event.type === 'merge-too-long')).toBe(!sent)
      if (sent) {
        expect(run.world.server.chapterOf(CHAPTER).content).toBe(run.textOfA)
        expect(Array.from(run.world.server.chapterOf(CHAPTER).content)).toHaveLength(total)
        expect(run.a.session.saved).toBe(true)
      } else {
        // nothing of it reached the server: no update, no merge, no text
        expect(run.world.server.chapterOf(CHAPTER).content).toBe('w'.repeat(base))
        // in another epoch the session may seed the chapter with the saved text, which is not its own
        expect(stateText(run.world) ?? 'w'.repeat(base)).toBe('w'.repeat(base))
        expect(run.a.session.saved).toBe(false)
        expect(run.a.session.unsaved || run.a.session.snapshot().forced).toBe(true)
        // the text stays in the session
        expect(Array.from(run.textOfA)).toHaveLength(total)
      }
    })

    it('a text of the server that is already longer and is not lengthened is sent', () => {
      const base = LIMIT + 500
      const run = scenario(base, epoch, (text) => {
        text.delete(0, 1)
        text.insert(0, 'y')
      })
      expect(run.events.some((event) => event.type === 'merge-too-long')).toBe(false)
      expect(stateText(run.world)).toBe(run.textOfA)
      expect(run.textOfA.startsWith('y')).toBe(true)
    })

    it('a text of the server that is already longer and is lengthened is held back', () => {
      const base = LIMIT + 500
      const run = scenario(base, epoch, insert(1))
      expect(run.events.filter((event) => event.type === 'merge-too-long')).toHaveLength(1)
      expect(run.events.find((event) => event.type === 'merge-too-long')).toMatchObject({ characters: base + 1, current: base })
      expect(stateText(run.world) ?? 'w'.repeat(base)).toBe('w'.repeat(base))
    })

    it('a session of a page without the guard sends as before', () => {
      const run = scenario(LIMIT - 1000, epoch, insert(1001), false)
      expect(run.events.some((event) => event.type === 'merge-too-long')).toBe(false)
      expect(stateText(run.world)).toBe(run.textOfA)
    })
  })

  it('counts code points: characters outside the BMP count once', () => {
    // 99,999 letters and one emoji (two UTF-16 units) are 100,000 characters
    const run = scenario(LIMIT - 1, 'same', (text) => text.insert(0, '\u{1F600}'))
    expect(run.events.some((event) => event.type === 'merge-too-long')).toBe(false)
    const blocked = scenario(LIMIT - 1, 'same', (text) => text.insert(0, '\u{1F600}\u{1F600}'))
    expect(blocked.events.some((event) => event.type === 'merge-too-long')).toBe(true)
  })

  it('a session held back sends nothing later either', () => {
    const run = scenario(LIMIT - 1000, 'same', insert(1001))
    expect(run.events.filter((event) => event.type === 'merge-too-long')).toHaveLength(1)
    run.a.drop()
    run.a.connect()
    run.world.time.advance(10_000)
    expect(run.events.filter((event) => event.type === 'merge-too-long')).toHaveLength(1)
    expect(stateText(run.world) ?? 'w'.repeat(LIMIT - 1000)).toBe('w'.repeat(LIMIT - 1000))
  })
})
