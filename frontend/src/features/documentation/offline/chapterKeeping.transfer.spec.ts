import { beforeEach, describe, expect, it } from 'vitest'
import { SCHEMA_NUMBER } from '../collab/protocol'
import { SimClient } from '../collab/simulation'
import { resetCapabilities } from '../state/rendering/capabilities'
import { sharedCodec } from '../state/sharedCodec'
import { createChapterKeeping, type ChapterKeeping, type KeepTarget } from './chapterKeeping'
import { chapterOf, createHarness, ENTITY_DOCUMENT, type Harness } from '../../../test/documentOfflineHarness'
import { createDocumentRunner, resetDocumentTransfer, type DocumentRunner } from './runner'

// The page, the keeper and the runner together (US-179, tasks 2.2 and 3.2): a text typed offline survives the closed page, is transferred by the
// runner next to the text of another person, or is taken up again by the page that opens the chapter, and no word is lost or doubled.

let h: Harness
let page: SimClient
let keeping: ChapterKeeping
let live: boolean
let runner: DocumentRunner

const BASE = 'Alpha\n\nBeta'
const count = (text: string, word: string) => text.split(word).length - 1
const target: KeepTarget = { chapterId: chapterOf(1), document: ENTITY_DOCUMENT, schema: SCHEMA_NUMBER, names: () => ({ document: 'Arc42', chapter: 'Goals', subject: 'CRM' }) }

const newKeeping = () => createChapterKeeping({ keeper: () => h.keeper, live: () => live, rename: () => undefined, hidden: () => false, clock: h.time })

async function openPage() {
  keeping = newKeeping()
  const claimed = await keeping.claim(target, { title: 'Goals', alias: null })
  page = h.world.client('me', chapterOf(1), BASE)
  if (claimed) page.restoreFrom(claimed.snapshot)
  keeping.attach(page.session, claimed)
  return claimed
}

/** Waits in real time, the virtual time standing still, until the write of the keeping has ended. */
const wrote = async () => {
  for (let index = 0; index < 400 && keeping.state.kept === undefined; index++) await new Promise((resolve) => setTimeout(resolve, 0))
}

const typeInto = (client: SimClient, text: string) => sharedCodec().applyMarkdown(client.session.doc, text)

/** A second person, online in the same chapter. */
async function ben() {
  const person = h.world.client('ben', chapterOf(1), BASE)
  person.connect()
  await h.until(() => person.session.joined)
  return person
}

beforeEach(async () => {
  h = createHarness()
  live = false
  resetDocumentTransfer()
  resetCapabilities()
  await h.keeper.start()
  h.world.server.chapters.set(chapterOf(1), { content: BASE, version: 1 })
  runner = createDocumentRunner({ keeper: h.keeper, fetchFn: () => h.fetchFn, createSocket: h.farm.createSocket, location: { protocol: 'http:', host: 'localhost' }, permissions: () => h.permissions, clock: h.time })
})

describe('a text written offline and a closed page', () => {
  it('is transferred by the runner next to the text of another person, each once', async () => {
    await openPage()
    typeInto(page, `${BASE}\n\nOwnword typed offline`)
    keeping.evaluate()
    await wrote()
    await keeping.leave()
    expect(h.keeper.isHeld((await h.records())[0]!.recordId)).toBe(false)
    // somebody else writes in the meantime
    const other = await ben()
    typeInto(other, `Alpha\n\nBenword typed online\n\nBeta`)
    await h.until(() => other.session.saved, 30_000)
    await h.pump(runner.trigger())
    await h.until(() => count(h.serverText(chapterOf(1)), 'Ownword') === 1 && count(h.serverText(chapterOf(1)), 'Benword') === 1, 30_000)
    const text = h.serverText(chapterOf(1))
    expect(count(text, 'Ownword')).toBe(1)
    expect(count(text, 'Benword')).toBe(1)
    expect(await h.records()).toHaveLength(0)
  })

  it('is taken up again by the page that opens the chapter, which goes on writing: every word once', async () => {
    await openPage()
    typeInto(page, `${BASE}\n\nFirstword typed offline`)
    keeping.evaluate()
    await wrote()
    await keeping.leave()
    const claimed = await openPage()
    expect(claimed).toBeDefined()
    expect(page.session.text()).toContain('Firstword')
    typeInto(page, `${page.session.text()}\n\nSecondword typed later`)
    keeping.evaluate()
    live = true
    page.connect()
    await h.until(() => (keeping.evaluate(), page.session.saved), 60_000)
    await h.advance(200)
    const text = h.serverText(chapterOf(1))
    expect(count(text, 'Firstword')).toBe(1)
    expect(count(text, 'Secondword')).toBe(1)
    expect(await h.records()).toHaveLength(0)
  })

  it('keeps the last second when the page is closed within it', async () => {
    await openPage()
    typeInto(page, `${BASE}\n\nFirstword typed`)
    keeping.evaluate()
    await wrote()
    // 200 ms later, inside the second in which the first write was made
    await h.advance(200)
    typeInto(page, `${BASE}\n\nFirstword typed\n\nLastword within the second`)
    keeping.evaluate()
    await keeping.leave()
    await h.pump(runner.trigger())
    const text = h.serverText(chapterOf(1))
    expect(count(text, 'Firstword')).toBe(1)
    expect(count(text, 'Lastword')).toBe(1)
    expect(await h.records()).toHaveLength(0)
  })

  it('is transferred by the runner after the page ended with the text of two tabs: both records, each word once', async () => {
    await openPage()
    typeInto(page, `${BASE}\n\nTabone typed`)
    keeping.evaluate()
    await wrote()
    await keeping.leave()
    // the second tab was offline too and opened the chapter at the same time: its own record
    const second = h.world.client('second', chapterOf(1), BASE)
    typeInto(second, `${BASE}\n\nTabtwo typed`)
    const id = h.keeper.newRecordId()
    await h.keeper.hold(id)
    await h.keeper.write(id, { version: 1, kind: 'session', recordId: id, chapterId: chapterOf(1), document: ENTITY_DOCUMENT, names: { document: 'a', chapter: 'b', subject: 'c' }, snapshot: second.session.snapshot() }, { immediate: true })
    h.keeper.letGo(id)
    expect(await h.records()).toHaveLength(2)
    await h.pump(runner.trigger())
    await h.pump(runner.trigger())
    const text = h.serverText(chapterOf(1))
    expect(count(text, 'Tabone')).toBe(1)
    expect(count(text, 'Tabtwo')).toBe(1)
    expect(await h.records()).toHaveLength(0)
  })
})
