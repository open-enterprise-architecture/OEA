import { describe, expect, it } from 'vitest'
import { plainCodec } from './plainCodec'
import { World } from './simulation'
import { mergeWords } from './wordMerge'

const CHAPTER = 'c1'

function setup(seed = 7, text = 'alpha beta gamma') {
  const world = new World({ seed, delay: [10, 30], server: { compactAfter: 500 } })
  world.server.chapterOf(CHAPTER).content = text
  return world
}

const md = (client: { session: { doc: Parameters<typeof plainCodec.toMarkdown>[0] } }) => plainCodec.toMarkdown(client.session.doc)

/** Types a word at the start of the first paragraph (every word ends with a space). */
function type(client: ReturnType<World['client']>, word: string): void {
  const paragraph = client.session.doc.getXmlFragment('default').get(0) as unknown as { get(index: number): { insert(at: number, text: string): void } }
  paragraph.get(0).insert(0, `${word} `)
}

const count = (text: string, word: string) => text.split(/\s+/).filter((candidate) => candidate === word).length

describe('races of the shared text', () => {
  it('a lost acknowledgement does not repeat or lose the update', () => {
    const world = setup()
    const a = world.client('a', CHAPTER, 'alpha beta gamma')
    const b = world.client('b', CHAPTER, 'alpha beta gamma')
    a.connect()
    b.connect()
    world.settle(5000)
    type(a, 'one')
    // the update reaches the server (ack on its way), then the connection breaks before the ack arrives
    world.time.advance(100 + 15)
    a.drop()
    world.time.advance(500)
    a.connect()
    world.settle()
    for (const client of [a, b]) {
      expect(count(md(client), 'one')).toBe(1)
      expect(md(client)).toBe(md(a))
    }
    expect(world.server.chapterOf(CHAPTER).content).toBe(md(a))
  })

  it('an update that never reached the server is sent again after the reconnect', () => {
    const world = setup()
    const a = world.client('a', CHAPTER, 'alpha beta gamma')
    const b = world.client('b', CHAPTER, 'alpha beta gamma')
    a.connect()
    b.connect()
    world.settle(5000)
    type(a, 'one')
    a.drop()
    world.time.advance(300)
    a.connect()
    world.settle()
    expect(count(md(b), 'one')).toBe(1)
    expect(md(a)).toBe(md(b))
  })

  it('two clients that open at the same moment seed the chapter once', () => {
    const world = setup()
    const clients = ['a', 'b', 'c'].map((name) => world.client(name, CHAPTER, 'alpha beta gamma'))
    clients.forEach((client) => client.connect())
    world.settle()
    clients.forEach((client) => expect(md(client)).toBe('alpha beta gamma'))
    expect(world.server.states.get(CHAPTER)!.rows.length).toBe(1)
    // nothing was typed, so nothing was saved
    expect(world.server.saves.length).toBe(0)
    expect(world.server.chapterOf(CHAPTER).version).toBe(1)
  })

  it('the seeding client leaves: the next one seeds and the late seed of the first is refused', () => {
    const world = setup()
    const a = world.client('a', CHAPTER, 'alpha beta gamma')
    const b = world.client('b', CHAPTER, 'alpha beta gamma')
    a.connect()
    // the request reaches a, which seeds, but the connection breaks before the seed arrives
    world.time.advance(35)
    b.connect()
    a.drop()
    world.settle()
    expect(md(b)).toBe('alpha beta gamma')
    expect(world.server.states.get(CHAPTER)!.rows.length).toBe(1)
    a.connect()
    world.settle()
    expect(md(a)).toBe('alpha beta gamma')
    expect(md(a)).toBe(md(b))
  })

  it('a client that was silent for the seed gets replaced after 5 s', () => {
    const world = setup()
    const a = world.client('a', CHAPTER, 'alpha beta gamma')
    const b = world.client('b', CHAPTER, 'alpha beta gamma')
    a.connect()
    world.time.advance(10)
    b.connect()
    // a never answers: its messages are lost
    world.time.advance(20)
    a.session.disconnect()
    world.time.advance(6000)
    expect(md(b)).toBe('alpha beta gamma')
    expect(b.session.joined).toBe(true)
  })

  it('everybody leaves: words typed without a connection are merged into the saved text, once', () => {
    const world = setup()
    const a = world.client('a', CHAPTER, 'alpha beta gamma')
    const b = world.client('b', CHAPTER, 'alpha beta gamma')
    a.connect()
    b.connect()
    world.settle(5000)
    type(a, 'one')
    world.time.advance(1500)
    // the words of a reached the server and are saved; then a loses its connection and writes on
    a.drop()
    type(a, 'two')
    // b changes the same words, saves and leaves
    type(b, 'three')
    world.settle()
    b.leaveChapter()
    b.drop()
    world.time.advance(1000)
    expect(world.server.states.has(CHAPTER)).toBe(false)
    a.connect()
    world.settle()
    const text = md(a)
    for (const word of ['one', 'two', 'three']) expect(count(text, word)).toBe(1)
    expect(world.server.chapterOf(CHAPTER).content).toBe(text)
  })

  it('a restart of the server with unsaved text loses nothing', () => {
    const world = setup()
    const a = world.client('a', CHAPTER, 'alpha beta gamma')
    const b = world.client('b', CHAPTER, 'alpha beta gamma')
    a.connect()
    b.connect()
    world.settle(5000)
    type(a, 'one')
    world.time.advance(400)
    world.server.restart()
    for (const client of [a, b]) {
      client.conn = null
      client.session.disconnect()
    }
    type(b, 'two')
    world.time.advance(200)
    a.connect()
    b.connect()
    world.settle()
    for (const word of ['one', 'two']) expect(count(md(a), word)).toBe(1)
    expect(md(a)).toBe(md(b))
    expect(world.server.chapterOf(CHAPTER).content).toBe(md(a))
  })

  it('a write from elsewhere reaches everybody once, with the word typed meanwhile', () => {
    const world = setup()
    const a = world.client('a', CHAPTER, 'alpha beta gamma')
    const b = world.client('b', CHAPTER, 'alpha beta gamma')
    a.connect()
    b.connect()
    world.settle(5000)
    world.server.externalWrite(CHAPTER, 'alpha beta gamma\n\nrestored ')
    type(a, 'typed')
    world.settle()
    for (const client of [a, b]) {
      expect(md(client), `${client.name}`).toContain('restored')
      expect(count(md(client), 'restored')).toBe(1)
      expect(count(md(client), 'typed'), JSON.stringify([md(a), md(b)])).toBe(1)
    }
    expect(md(a)).toBe(md(b))
    // two writes in a row: the second is held, the first is not repeated
    world.server.externalWrite(CHAPTER, `${world.server.chapterOf(CHAPTER).content}\n\nfirst `)
    world.server.externalWrite(CHAPTER, `${world.server.chapterOf(CHAPTER).content}\n\nsecond `)
    world.settle()
    for (const client of [a, b]) {
      expect(count(md(client), 'first')).toBe(1)
      expect(count(md(client), 'second')).toBe(1)
    }
  })

  it('the client that is asked to merge leaves: another one merges, once', () => {
    const world = setup()
    const a = world.client('a', CHAPTER, 'alpha beta gamma')
    const b = world.client('b', CHAPTER, 'alpha beta gamma')
    a.connect()
    b.connect()
    world.settle(5000)
    world.server.externalWrite(CHAPTER, 'alpha beta gamma\n\nelsewhere ')
    // both are asked in turn; the first one drops at once
    a.drop()
    b.drop()
    world.time.advance(100)
    b.connect()
    world.settle()
    expect(count(md(b), 'elsewhere')).toBe(1)
    a.connect()
    world.settle()
    expect(count(md(a), 'elsewhere')).toBe(1)
    expect(md(a)).toBe(md(b))
  })

  it('a reader or a client without write access changes nothing', () => {
    const world = setup()
    const writer = world.client('w', CHAPTER, 'alpha beta gamma')
    const reader = world.client('r', CHAPTER, 'alpha beta gamma', false)
    writer.connect()
    reader.connect()
    world.settle(5000)
    type(reader, 'sneaky')
    world.settle()
    expect(count(md(writer), 'sneaky')).toBe(0)
    expect(reader.session.writable).toBe(false)
    expect(world.server.chapterOf(CHAPTER).content).not.toContain('sneaky')
  })

  it('compaction: a client that joins afterwards gets the snapshot and the later updates', () => {
    const world = new World({ seed: 3, delay: [5, 15], server: { compactAfter: 5 } })
    world.server.chapterOf(CHAPTER).content = 'alpha beta gamma'
    const a = world.client('a', CHAPTER, 'alpha beta gamma')
    a.connect()
    world.settle(3000)
    for (let index = 0; index < 12; index++) {
      type(a, `w${index}`)
      world.time.advance(150)
    }
    world.settle()
    expect(world.server.states.get(CHAPTER)!.snapshot).not.toBeNull()
    const late = world.client('late', CHAPTER, 'alpha beta gamma')
    late.connect()
    world.settle()
    expect(md(late)).toBe(md(a))
  })

  it('a duplicate update is dropped by its counter', () => {
    const world = setup()
    const a = world.client('a', CHAPTER, 'alpha beta gamma')
    a.connect()
    world.settle(5000)
    type(a, 'one')
    world.time.advance(150)
    const state = world.server.states.get(CHAPTER)!
    const before = state.seq
    // the same message again, as a retry after a timeout would send it
    const row = state.rows[state.rows.length - 1]!
    world.server.handle(a.conn!, { type: 'update', chapter: CHAPTER, epoch: state.epoch, client: row.client, counter: row.counter, data: btoa(String.fromCharCode(...row.bytes)) })
    expect(state.seq).toBe(before)
  })
})

describe('three-way merge by words', () => {
  const merge = mergeWords

  it.each([
    ['separate changes', 'a b c d', 'a X b c d', 'a b c Y d', 'a X b c Y d'],
    ['identical changes on both sides', 'a b c', 'a X b c', 'a X b c', 'a X b c'],
    ['same words changed: both stay', 'a b c', 'a X c', 'a Y c', 'a X Y c'],
    ['deletion against change: the change stays', 'a b c', 'a c', 'a B c', 'a B c'],
    ['deletion on one side only', 'a b c', 'a c', 'a b c', 'a c'],
    ['an empty base keeps both', '', 'one', 'two', 'one two'],
    ['a word both sides wrote is kept once', 'a b', 'a X b', 'a X Y b', 'a X Y b'],
  ])('%s', (_name, base, theirs, mine, expected) => {
    expect(merge(base, theirs, mine)).toBe(expected)
  })

  it('keeps paragraphs and does not glue words', () => {
    expect(merge('a b\n\nc d', 'a b\n\nc X d', 'a b\n\nY c d')).toBe('a b\n\nY c X d')
    expect(merge('a', 'a x', 'a y')).toBe('a x y')
  })

  it('does not bring back a word the other side deleted when only the spacing next to it changed', () => {
    expect(merge('a b\n\nc', 'a\n\nc', 'a b \n\nc')).not.toContain('b')
  })

  it('code blocks and tables are merged as text', () => {
    const table = '| h1 | h2 |\n| --- | --- |\n| a | b |'
    expect(merge(table, `${table}\n| c | d |`, table.replace('| a | b |', '| a | B |'))).toBe('| h1 | h2 |\n| --- | --- |\n| a | B |\n| c | d |')
    const code = '```js\nlet a = 1\n```'
    expect(merge(code, code.replace('1', '2'), `${code}\n\ndone`)).toBe('```js\nlet a = 2\n```\n\ndone')
  })
})

describe('mergeWords keeps whole lines (review 1, B9)', () => {
  it('keeps two list items inserted at one place as two items', () => {
    const base = 'Intro\n\nend'
    const theirs = 'Intro\n\n- foo\n\nend'
    const mine = 'Intro\n\n- bar\n\nend'
    const merged = mergeWords(base, theirs, mine)
    expect(merged).toContain('- foo')
    expect(merged).toContain('- bar')
    expect(merged).not.toContain('foo bar')
    expect(merged).not.toContain('bar foo')
  })

  it('keeps two table rows inserted at one place as two rows', () => {
    const base = '| a | b |\n| - | - |\n| 1 | 2 |\n'
    const theirs = '| a | b |\n| - | - |\n| 1 | 2 |\n| x | y |\n'
    const mine = '| a | b |\n| - | - |\n| 1 | 2 |\n| p | q |\n'
    const merged = mergeWords(base, theirs, mine)
    const rows = merged.split('\n').filter((line) => line.startsWith('|'))
    expect(rows).toContain('| x | y |')
    expect(rows).toContain('| p | q |')
    expect(rows).toHaveLength(5)
  })

  it('keeps a line both sides wrote once (a lost acknowledgement)', () => {
    const base = 'one\n\ntwo'
    const theirs = 'one\n\n- item\n\ntwo'
    const mine = 'one\n\n- item\n\n- more\n\ntwo'
    const merged = mergeWords(base, theirs, mine)
    expect(merged.match(/- item/g)).toHaveLength(1)
    expect(merged).toContain('- more')
  })

  it('does not share the dash of two different list items written in one line', () => {
    const merged = mergeWords('a', 'a - foo', 'a - bar')
    expect(merged).toContain('foo')
    expect(merged).toContain('bar')
    expect(merged.match(/-/g)!.length).toBe(2)
  })
})
