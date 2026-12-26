import { describe, expect, it } from 'vitest'
import { CHAPTER, codec, edit, INITIAL, INITIAL_WORDS, serverText, TYPED, typedIn } from './simulationEditor'
import { World, type SimClient } from './simulation'
import { Ledger } from './simulationOps'

// The random runs of the session with the real codec of the editor (review 1, B11): the schema of the chapter with lists,
// code blocks and tables, `updateYFragment` for every change. The people edit the Markdown of the document: a word typed
// or deleted, a list item, a table row, a line of code.

function check(world: World, clients: SimClient[], ledger: Ledger, label: string): void {
  const texts = clients.map((client) => codec.toMarkdown(client.session.doc))
  clients.forEach((client, index) => {
    expect(texts[index], `${label}: client ${client.name} differs from the first`).toBe(texts[0])
    expect(codec.toMarkdown(client.session.confirmed), `${label}: confirmed copy of ${client.name}`).toBe(texts[0])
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
    if (ledger.deleted.has(word)) expect(times, `${label}: deleted word ${word}`).toBeLessThanOrEqual(1)
    else {
      expect(times, `${label}: word ${word} appears more than once`).toBeLessThanOrEqual(1)
      expect(times, `${label}: word ${word} is lost`).toBe(1)
    }
  }
  for (const [word, times] of counted) expect(times, `${label}: ${word} appears ${times} times`).toBe(1)
  // the words of the first text stay unless somebody deleted them
  for (const word of INITIAL_WORDS) {
    const times = texts[0]!.split(/\W+/).filter((candidate) => candidate === word).length
    expect(times, `${label}: ${word} of the first text`).toBeLessThanOrEqual(1)
  }
}

function run(seed: number, chaos: boolean): void {
  const world = new World({ seed, codec, server: { compactAfter: 12 } })
  const rnd = world.rnd
  const ledger = new Ledger()
  INITIAL_WORDS.forEach((word) => ledger.inserted.add(word))
  world.server.chapterOf(CHAPTER).content = INITIAL
  const count = 2 + Math.floor(rnd() * 3)
  const clients: SimClient[] = []
  for (let index = 0; index < count; index++) {
    const client = world.client(`c${index}w`, CHAPTER, INITIAL)
    clients.push(client)
    world.time.schedule(Math.floor(rnd() * 800), () => client.connect())
  }
  const duration = 14_000
  for (let at = 500; at < duration; at += 40 + Math.floor(rnd() * 500)) {
    world.time.schedule(at, () => edit(world, clients[Math.floor(rnd() * clients.length)]!, ledger))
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
  check(world, clients, ledger, `seed ${seed}${chaos ? ' chaos' : ''}`)
}

describe('shared text under random edits with the codec of the editor', () => {
  const seeds = Array.from({ length: 100 }, (_, index) => index + 1)

  it.each(seeds)('random run %i without interruptions', (seed) => {
    run(seed, false)
  })

  it.each(seeds)('random run %i with interruptions', (seed) => {
    run(seed + 1000, true)
  })
})
