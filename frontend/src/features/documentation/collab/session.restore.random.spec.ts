import { describe, expect, it } from 'vitest'
import { CHAPTER, codec, edit, INITIAL, INITIAL_WORDS, serverText, TYPED, typedIn } from './simulationEditor'
import type { SessionSnapshot } from './session'
import { World, type SimClient } from './simulation'
import { Ledger } from './simulationOps'

// Random runs with pages that are closed and opened again from a snapshot (design D1 and D3 of us-179-offline-document-text, task
// 1.1), with the real codec of the editor like the runs of `session.editor.random.spec.ts`. A keeper writes a snapshot of each page every
// second; a page "crashes" and restarts from the last one it wrote. Words typed after that snapshot may be lost with the page; every
// other word, above all each one that was in a snapshot, ends up in the chapter exactly once, and every page reports saved at the end.

interface Kept {
  snapshot: SessionSnapshot
  at: number
}

function run(seed: number, chaos: boolean): void {
  const world = new World({ seed, codec, server: { compactAfter: 12 } })
  const rnd = world.rnd
  const ledger = new Ledger()
  INITIAL_WORDS.forEach((word) => ledger.inserted.add(word))
  world.server.chapterOf(CHAPTER).content = INITIAL
  const count = 2 + Math.floor(rnd() * 3)
  const clients: SimClient[] = []
  /** The words each client typed, with the moment. */
  const typed = new Map<SimClient, Array<{ word: string; at: number }>>()
  const keptOf = new Map<SimClient, Kept>()
  /** Words typed after the snapshot a page was restored from: the page may have lost them. */
  const mayBeLost = new Set<string>()
  const typeOn = (client: SimClient) => {
    const before = typedIn(codec.toMarkdown(client.session.doc))
    edit(world, client, ledger, count)
    for (const word of typedIn(codec.toMarkdown(client.session.doc)).keys()) {
      if (!before.has(word)) typed.get(client)!.push({ word, at: world.time.now() })
    }
  }
  for (let index = 0; index < count; index++) {
    const client = world.client(`c${index}w`, CHAPTER, INITIAL)
    clients.push(client)
    typed.set(client, [])
    world.time.schedule(Math.floor(rnd() * 800), () => client.connect())
  }
  const duration = 14_000
  for (let at = 500; at < duration; at += 40 + Math.floor(rnd() * 500)) {
    world.time.schedule(at, () => typeOn(clients[Math.floor(rnd() * clients.length)]!))
  }
  // the keeper: each page writes a snapshot every second (it writes at most once per second), each with a phase of its own, so the
  // snapshot a page is restored from is up to a second old
  for (const client of clients) {
    for (let at = Math.floor(rnd() * 1000); at < duration; at += 1000) {
      world.time.schedule(at, () => {
        keptOf.set(client, { snapshot: JSON.parse(JSON.stringify(client.session.snapshot())) as SessionSnapshot, at: world.time.now() })
      })
    }
  }
  // a page is closed and opened again from its last snapshot; one that wrote none stays as it is
  const crashes = 1 + Math.floor(rnd() * 4)
  for (let index = 0; index < crashes; index++) {
    world.time.schedule(1500 + Math.floor(rnd() * (duration - 3000)), () => {
      const client = clients[Math.floor(rnd() * clients.length)]!
      const kept = keptOf.get(client)
      const wait = Math.floor(rnd() * 4000)
      if (!kept) return
      for (const entry of typed.get(client)!) if (entry.at > kept.at) mayBeLost.add(entry.word)
      client.restoreFrom(kept.snapshot)
      world.time.schedule(world.time.now() + wait, () => client.connect())
    })
  }
  if (chaos) {
    for (let at = 1000; at < duration; at += 500 + Math.floor(rnd() * 2500)) {
      world.time.schedule(at, () => {
        const client = clients[Math.floor(rnd() * clients.length)]!
        const roll = rnd()
        if (roll < 0.5 && client.conn !== null) {
          client.drop()
          world.time.schedule(world.time.now() + Math.floor(rnd() * 6000), () => client.connect())
        } else if (roll < 0.6) {
          world.server.restart()
          clients.forEach((other) => {
            if (other.conn !== null) {
              other.conn = null
              other.session.disconnect()
              world.time.schedule(world.time.now() + Math.floor(rnd() * 3000), () => other.connect())
            }
          })
        } else if (roll < 0.75) {
          const chapter = world.server.chapterOf(CHAPTER)
          world.server.externalWrite(CHAPTER, `${chapter.content}\n\n${ledger.word('ext')}`)
        }
      })
    }
  }
  world.time.advance(duration)
  clients.forEach((client) => client.connect())
  world.settle()
  check(world, clients, ledger, mayBeLost, `seed ${seed}${chaos ? ' chaos' : ''}`)
}

function check(world: World, clients: SimClient[], ledger: Ledger, mayBeLost: Set<string>, label: string): void {
  const texts = clients.map((client) => codec.toMarkdown(client.session.doc))
  clients.forEach((client, index) => {
    expect(texts[index], `${label}: client ${client.name} differs from the first`).toBe(texts[0])
    expect(codec.toMarkdown(client.session.confirmed), `${label}: confirmed copy of ${client.name}`).toBe(texts[0])
    expect(client.session.saved, `${label}: ${client.name} reports saved`).toBe(true)
  })
  const server = serverText(world)
  if (server !== null) expect(server, `${label}: state of the server`).toBe(texts[0])
  expect(world.server.chapterOf(CHAPTER).content, `${label}: saved text`).toBe(texts[0])
  const counted = typedIn(texts[0]!)
  for (const word of ledger.inserted) {
    if (!TYPED.test(word)) {
      TYPED.lastIndex = 0
      continue
    }
    TYPED.lastIndex = 0
    const times = counted.get(word) ?? 0
    expect(times, `${label}: word ${word} appears more than once`).toBeLessThanOrEqual(1)
    if (!ledger.deleted.has(word) && !mayBeLost.has(word)) expect(times, `${label}: word ${word} is lost`).toBe(1)
  }
  for (const [word, times] of counted) expect(times, `${label}: ${word} appears ${times} times`).toBe(1)
  for (const word of INITIAL_WORDS) {
    const times = texts[0]!.split(/\W+/).filter((candidate) => candidate === word).length
    expect(times, `${label}: ${word} of the first text`).toBeLessThanOrEqual(1)
  }
}

describe('shared text under random edits and restored sessions, with the codec of the editor', () => {
  const seeds = Array.from({ length: 100 }, (_, index) => index + 1)

  it.each(seeds)('random run %i without interruptions', (seed) => {
    run(seed, false)
  })

  it.each(seeds)('random run %i with interruptions', (seed) => {
    run(seed + 1000, true)
  })
})
