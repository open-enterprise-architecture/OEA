import * as Y from 'yjs'
import { describe, expect, it } from 'vitest'
import { editorCodec } from './editorCodec'
import { World, type SimClient } from './simulation'
import { Ledger } from './simulationOps'

// The random runs of the session with the real codec of the editor (review 1, B11): the schema of the chapter with lists,
// code blocks and tables, `updateYFragment` for every change. The people edit the Markdown of the document: a word typed
// or deleted, a list item, a table row, a line of code.

const CHAPTER = 'c1'
const codec = editorCodec()
const INITIAL = '# alpha\n\nbeta gamma\n\n- delta\n- epsilon\n\n| h1 | h2 |\n| -- | -- |\n| a1 | b1 |\n\n```\ncode1\n```'
const INITIAL_WORDS = ['alpha', 'beta', 'gamma', 'delta', 'epsilon', 'h1', 'h2', 'a1', 'b1', 'code1']

/**
 * The words the people typed: `c0w12`, `ext3` and the like. Two people who write at the same place at the same moment
 * may end up without a space between them (`c0w12c1w3`), as in every shared text; both words are there. A word that was
 * cut does not match any more and counts as lost.
 */
const TYPED = /c\d+w\d+|ext\d+/g

function serverText(world: World): string | null {
  const state = world.server.states.get(CHAPTER)
  if (!state) return null
  const doc = new Y.Doc()
  if (state.snapshot) Y.applyUpdate(doc, state.snapshot)
  for (const row of state.rows) Y.applyUpdate(doc, row.bytes)
  return codec.toMarkdown(doc)
}

function typedIn(markdown: string): Map<string, number> {
  const counted = new Map<string, number>()
  for (const word of markdown.match(TYPED) ?? []) counted.set(word, (counted.get(word) ?? 0) + 1)
  return counted
}

/** One edit of a person on the Markdown of the document. */
function edit(world: World, client: SimClient, ledger: Ledger): void {
  const session = client.session
  if (!session.editable) return
  const rnd = world.rnd
  const markdown = codec.toMarkdown(session.doc)
  const blocks = markdown === '' ? [] : markdown.split('\n\n')
  const roll = rnd()
  let next: string
  if (blocks.length === 0 || roll < 0.06) {
    // a new paragraph
    blocks.splice(Math.floor(rnd() * (blocks.length + 1)), 0, `${ledger.word(client.name)}`)
    next = blocks.join('\n\n')
  } else if (roll < 0.12) {
    // a new list item or a new table row, where the block is one
    const index = Math.floor(rnd() * blocks.length)
    const lines = blocks[index]!.split('\n')
    if (lines[0]!.startsWith('- ')) lines.splice(1 + Math.floor(rnd() * lines.length), 0, `- ${ledger.word(client.name)}`)
    else if (lines[0]!.startsWith('|')) {
      const cells = lines[0]!.split('|').length - 2
      lines.push(`| ${Array.from({ length: cells }, () => ledger.word(client.name)).join(' | ')} |`)
    } else lines.push(ledger.word(client.name))
    blocks[index] = lines.join('\n')
    next = blocks.join('\n\n')
  } else {
    const index = Math.floor(rnd() * blocks.length)
    const lines = blocks[index]!.split('\n')
    const candidates = lines.map((_line, at) => at).filter((at) => !/^(```|\| -+)/.test(lines[at]!.trim()) && !/^\|\s*-/.test(lines[at]!))
    if (candidates.length === 0) return
    const at = candidates[Math.floor(rnd() * candidates.length)]!
    const line = lines[at]!
    const typed = [...line.matchAll(/\b(?:c\d+w\d+|ext\d+|alpha|beta|gamma|delta|epsilon|h1|h2|a1|b1|code1)\b/g)]
    // a node is never emptied: a person who deletes the last word of an item takes the whole item away, which is another edit
    if (roll < 0.7 || typed.length < 2) {
      // insert before the first word of the line text (after a list mark, a heading mark or a table border)
      const start = /^(?:#+ |[-*+] |\d+\. |\| )?/.exec(line)![0].length
      lines[at] = `${line.slice(0, start)}${ledger.word(client.name)} ${line.slice(start)}`
    } else {
      const pick = typed[Math.floor(rnd() * typed.length)]!
      // a word that a person wrote is deleted; only the words of the people are counted as deleted
      if (TYPED.test(pick[0])) ledger.deleted.add(pick[0])
      TYPED.lastIndex = 0
      lines[at] = `${line.slice(0, pick.index)}${line.slice(pick.index! + pick[0].length)}`.replace(/\s{2,}/g, ' ')
      if (!(INITIAL_WORDS as string[]).includes(pick[0])) ledger.deletedAt.set(pick[0], `${world.time.now()} ${client.name}`)
    }
    blocks[index] = lines.join('\n')
    next = blocks.join('\n\n')
  }
  codec.applyMarkdown(session.doc, next)
}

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
