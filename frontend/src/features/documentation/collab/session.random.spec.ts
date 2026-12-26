import * as Y from 'yjs'
import { describe, expect, it } from 'vitest'
import { plainCodec } from './plainCodec'
import { World, type SimClient } from './simulation'
import { edit, Ledger, wordsOf } from './simulationOps'

const CHAPTER = 'c1'

/**
 * A word that a person deleted may come back once: the other person typed it offline in an epoch the deletion never saw,
 * and the merge of D9 keeps what a person typed (nothing typed is ever dropped; see the design, D7 and D9). The runs
 * count these words; the bounds below make a regression visible.
 */
const REAPPEARED_PER_RUN = 5
const reappeared = { total: 0, runs: 0 }

/** The text the server holds as state: the snapshot and the updates, as a new participant would read it. */
function serverText(world: World): string | null {
  const state = world.server.states.get(CHAPTER)
  if (!state) return null
  const doc = new Y.Doc()
  if (state.snapshot) Y.applyUpdate(doc, state.snapshot)
  for (const row of state.rows) Y.applyUpdate(doc, row.bytes)
  return plainCodec.toMarkdown(doc)
}

function check(world: World, clients: SimClient[], ledger: Ledger, label: string): void {
  const texts = clients.map((client) => plainCodec.toMarkdown(client.session.doc))
  const confirmed = clients.map((client) => plainCodec.toMarkdown(client.session.confirmed))
  for (let index = 0; index < clients.length; index++) {
    expect(texts[index], `${label}: client ${clients[index]!.name} differs from the first`).toBe(texts[0])
    expect(confirmed[index], `${label}: confirmed copy of ${clients[index]!.name}`).toBe(texts[0])
  }
  const server = serverText(world)
  if (server !== null) expect(server, `${label}: state of the server`).toBe(texts[0])
  expect(world.server.chapterOf(CHAPTER).content, `${label}: saved text`).toBe(texts[0])
  const words = wordsOf(texts[0]!)
  let comeBack = 0
  const counted = new Map<string, number>()
  words.forEach((word) => counted.set(word, (counted.get(word) ?? 0) + 1))
  for (const word of ledger.inserted) {
    const times = counted.get(word) ?? 0
    if (ledger.deleted.has(word)) {
      expect(times, `${label}: deleted word ${word}`).toBeLessThanOrEqual(1)
      if (times === 1) comeBack++
    }
    else expect(times, `${label}: word ${word} must appear once`).toBe(1)
  }
  for (const [word, times] of counted) expect(times, `${label}: ${word} appears ${times} times`).toBe(1)
  expect(comeBack, `${label}: deleted words that came back`).toBeLessThanOrEqual(REAPPEARED_PER_RUN)
  reappeared.total += comeBack
  if (comeBack > 0) reappeared.runs++
}

export function probe(world: World, ledger: Ledger, clients: SimClient[]): string | null {
  const server = serverText(world)
  const everywhere = new Set<string>()
  if (server !== null) wordsOf(server).forEach((word) => everywhere.add(word))
  clients.forEach((client) => wordsOf(plainCodec.toMarkdown(client.session.doc)).forEach((word) => everywhere.add(word)))
  wordsOf(world.server.chapterOf(CHAPTER).content).forEach((word) => everywhere.add(word))
  everywhere.forEach((word) => ledger.known.add(word))
  for (const word of ledger.deleted) {
    if (!everywhere.has(word)) ledger.gone.add(word)
  }
  for (const word of ledger.known) {
    if (!ledger.deleted.has(word) && !everywhere.has(word)) return word
  }
  return null
}

interface Run {
  seed: number
  chaos: boolean
}

function run({ seed, chaos }: Run): void {
  const world = new World({ seed, server: { compactAfter: 12 } })
  if (process.env.SIM_TRACE) world.trace = []
  if (process.env.SIM_PROBE) (globalThis as { __SIM_DEBUG?: boolean }).__SIM_DEBUG = true
  const rnd = world.rnd
  const ledger = new Ledger()
  const initial = 'alpha beta gamma\n\ndelta epsilon'
  ;['alpha', 'beta', 'gamma', 'delta', 'epsilon'].forEach((word) => ledger.inserted.add(word))
  world.server.chapterOf(CHAPTER).content = initial
  const count = 2 + Math.floor(rnd() * 4)
  const clients: SimClient[] = []
  for (let index = 0; index < count; index++) {
    const client = world.client(`c${index}w`, CHAPTER, initial)
    clients.push(client)
    world.time.schedule(Math.floor(rnd() * 800), () => client.connect())
  }
  const duration = 20_000
  for (let at = 500; at < duration; at += 20 + Math.floor(rnd() * 380)) {
    world.time.schedule(at, () => {
      const client = clients[Math.floor(rnd() * clients.length)]!
      edit(world, client, ledger)
    })
  }
  if (chaos) {
    for (let at = 1000; at < duration; at += 500 + Math.floor(rnd() * 2500)) {
      world.time.schedule(at, () => {
        const client = clients[Math.floor(rnd() * clients.length)]!
        const roll = rnd()
        if (roll < 0.5 && client.conn !== null) {
          client.drop()
          world.time.schedule(world.time.now() + Math.floor(rnd() * 8000), () => client.connect())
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
          const word = ledger.word('ext')
          world.server.externalWrite(CHAPTER, `${chapter.content}\n\n${word} `)
        }
      })
    }
  }
  try {
    if (process.env.SIM_PROBE) {
      for (let at = 0; at < duration; at += 5) {
        world.time.advance(5)
        const lost = probe(world, ledger, clients)
        if (lost) {
          console.log(`lost ${lost} at ${world.time.now()}`, JSON.stringify(serverText(world)), clients.map((c) => `${c.name}:${c.conn}:${JSON.stringify(plainCodec.toMarkdown(c.session.doc))}`))
          if (world.trace) console.log(world.trace.filter((line) => Number.parseInt(line, 10) > world.time.now() - Number(process.env.SIM_WINDOW ?? 1500)).join('\n'))
          throw new Error('lost')
        }
      }
    }
    world.time.advance(duration)
    clients.forEach((client) => client.connect())
    world.settle()
  } catch (error) {
    if (world.trace) console.log(world.trace.slice(-40).join('\n'))
    throw error
  }
  try {
    check(world, clients, ledger, `seed ${seed}${chaos ? ' chaos' : ''}`)
  } catch (error) {
    const word = /deleted word (\S+):/.exec(String(error))?.[1]
    if (world.trace) console.log('DELETED', word, word && ledger.deletedAt.get(word), world.trace.filter((line) => !/update \{|ack \{/.test(line)).join('\n'), '\n', clients.map((client) => `${client.name}: ${JSON.stringify(plainCodec.toMarkdown(client.session.doc))}`).join('\n'))
    throw error
  }
}

describe('shared text under random edits', () => {
  it('two clients converge', () => {
    const world = new World({ seed: 1 })
    world.server.chapterOf(CHAPTER).content = 'hello'
    const a = world.client('a', CHAPTER, 'hello')
    const b = world.client('b', CHAPTER, 'hello')
    a.connect()
    b.connect()
    world.settle(5000)
    const ledger = new Ledger()
    ledger.inserted.add('hello')
    edit(world, a, ledger)
    edit(world, b, ledger)
    world.settle()
    check(world, [a, b], ledger, 'smoke')
  })

  const seeds = Array.from({ length: 100 }, (_, index) => index + 1)
  // 100 runs without and 100 with interruptions: 200 seeded runs

  it.each(seeds)('random run %i without interruptions', (seed) => {
    run({ seed, chaos: false })
  })

  it.each(seeds)('random run %i with interruptions', (seed) => {
    run({ seed: seed + 1000, chaos: true })
  })

  it('lets few deleted words come back over all runs', () => {
    // at most 5 runs in 200 and 12 words in total (all runs above ran before this test)
    expect(reappeared.runs).toBeLessThanOrEqual(5)
    expect(reappeared.total).toBeLessThanOrEqual(12)
  })
})
