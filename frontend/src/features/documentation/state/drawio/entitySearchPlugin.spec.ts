import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { describe, expect, it, vi } from 'vitest'

// The Draw.io plugin of design D3 and D4 of us-077-drawio-entity-search: its pure functions and its start-up. The label editor
// itself is checked against the pinned image by the smoke test (.github/workflows/drawio-plugin.yml).
interface Plugin {
  detectQuery: (text: string, caret: number) => { start: number; query: string } | null
  parseOeaOrigin: (search: string) => string | null
  parseResults: (event: object, oeaWindow: object, oeaOrigin: string) => { seq: number; items: { name: string; metatype: string }[]; error: boolean } | null
  createChannel: (oeaWindow: { postMessage: (message: string, origin: string) => void }, oeaOrigin: string) => { post: (message: object) => void }
  start: (ui: object, win: object) => object | null
}

const module: { exports: Partial<Plugin> } = { exports: {} }
new Function('module', readFileSync(resolve(process.cwd(), '../deploy/drawio/oea-entity-search.js'), 'utf8'))(module)
const plugin = module.exports as Plugin

const ORIGIN = 'https://oea.example.org'

describe('detectQuery', () => {
  it.each([
    ['[[', 2, { start: 0, query: '' }],
    ['[[CR', 4, { start: 0, query: 'CR' }],
    ['Server [[CRM Cl', 15, { start: 7, query: 'CRM Cl' }],
    ['[[a [[b', 7, { start: 4, query: 'b' }],
    ['[[CR', 3, { start: 0, query: 'C' }],
  ])('finds the text after the last [[ before the caret in %j', (text, caret, expected) => {
    expect(plugin.detectQuery(text, caret)).toEqual(expected)
  })

  it.each([
    ['no brackets', 'CR', 2],
    ['one bracket', '[CR', 3],
    ['a closing bracket in the query', '[[CR]', 5],
    ['a closed pair', 'A[[x]]', 6],
    ['a line break', '[[a\nb', 5],
    ['a carriage return', '[[a\rb', 5],
    ['the caret before the brackets', 'x [[CR', 1],
    ['a caret out of range', '[[CR', 9],
  ])('finds nothing for %s', (_name, text, caret) => {
    expect(plugin.detectQuery(text, caret)).toBeNull()
  })

  it('accepts a query of 255 characters and refuses one of 256', () => {
    expect(plugin.detectQuery(`[[${'a'.repeat(255)}`, 257)).toEqual({ start: 0, query: 'a'.repeat(255) })
    expect(plugin.detectQuery(`[[${'a'.repeat(256)}`, 258)).toBeNull()
  })
})

describe('parseOeaOrigin', () => {
  it.each([
    ['?embed=1&p=rnd&oeaOrigin=https%3A%2F%2Foea.example.org', 'https://oea.example.org'],
    ['?oeaOrigin=http%3A%2F%2Flocalhost%3A5173', 'http://localhost:5173'],
    ['?oeaOrigin=http%3A%2F%2F%5B%3A%3A1%5D%3A8080', 'http://[::1]:8080'],
  ])('reads %s', (search, expected) => {
    expect(plugin.parseOeaOrigin(search)).toBe(expected)
  })

  it.each([['?embed=1'], ['?oeaOrigin='], ['?oeaOrigin=*'], ['?oeaOrigin=null'], ['?oeaOrigin=ftp%3A%2F%2Fx'], ['?oeaOrigin=https%3A%2F%2Fx%2Fpath'], ['?oeaOrigin=%E0%A4%A']])(
    'finds no origin in %s',
    (search) => {
      expect(plugin.parseOeaOrigin(search)).toBeNull()
    },
  )
})

describe('parseResults', () => {
  const oea = {}
  const message = (data: unknown, overrides: object = {}) => ({ source: oea, origin: ORIGIN, data: typeof data === 'string' ? data : JSON.stringify(data), ...overrides })
  const results = (items: unknown, seq: unknown = 1) => ({ action: 'oea-entity-results', seq, items })

  it('takes names and metatypes of the OEA window and origin', () => {
    expect(plugin.parseResults(message(results([{ name: 'CRM-System', metatype: 'Application' }, { name: 'ERP' }])), oea, ORIGIN)).toEqual({
      seq: 1,
      items: [{ name: 'CRM-System', metatype: 'Application' }, { name: 'ERP', metatype: '' }],
      error: false,
    })
    expect(plugin.parseResults(message({ ...results([]), error: true }), oea, ORIGIN)).toEqual({ seq: 1, items: [], error: true })
  })

  it('ignores another origin and another window', () => {
    expect(plugin.parseResults(message(results([]), { origin: 'https://evil.example.org' }), oea, ORIGIN)).toBeNull()
    expect(plugin.parseResults(message(results([]), { source: {} }), oea, ORIGIN)).toBeNull()
  })

  it.each([
    ['data that is no text', { a: 1 }],
    ['text that is no JSON', 'not json'],
    ['another action', { action: 'load', seq: 1, items: [] }],
    ['a non-numeric seq', results([], '1')],
    ['items that are no list', results({ length: 1 })],
    ['a name that is no string', results([{ name: 5 }])],
    ['an empty name', results([{ name: '' }])],
    ['a metatype that is no string', results([{ name: 'a', metatype: 5 }])],
    ['an item that is null', results([null])],
  ])('ignores %s', (_name, data) => {
    const event = message(data)
    if (typeof data === 'object' && 'a' in data) event.data = data as unknown as string
    expect(plugin.parseResults(event, oea, ORIGIN)).toBeNull()
  })

  it('takes 10 items and ignores 11', () => {
    const items = (count: number) => Array.from({ length: count }, (_, index) => ({ name: `E${index}` }))
    expect(plugin.parseResults(message(results(items(10))), oea, ORIGIN)?.items).toHaveLength(10)
    expect(plugin.parseResults(message(results(items(11))), oea, ORIGIN)).toBeNull()
  })

  it('takes a name and a metatype of 255 characters and ignores 256', () => {
    const long = (length: number) => 'a'.repeat(length)
    expect(plugin.parseResults(message(results([{ name: long(255), metatype: long(255) }])), oea, ORIGIN)).not.toBeNull()
    expect(plugin.parseResults(message(results([{ name: long(256) }])), oea, ORIGIN)).toBeNull()
    expect(plugin.parseResults(message(results([{ name: 'a', metatype: long(256) }])), oea, ORIGIN)).toBeNull()
  })
})

describe('createChannel and start', () => {
  it('posts JSON to the OEA origin, never to *', () => {
    const postMessage = vi.fn()
    plugin.createChannel({ postMessage }, ORIGIN).post({ event: 'oea-entity-search', seq: 1, q: 'CR' })
    expect(postMessage).toHaveBeenCalledWith('{"event":"oea-entity-search","seq":1,"q":"CR"}', ORIGIN)
    expect(postMessage.mock.calls.every((call) => call[1] !== '*')).toBe(true)
  })

  const editorWindow = (search: string, parent: object | null = {}) => {
    const win: Record<string, unknown> = { location: { search }, addEventListener: vi.fn() }
    win.parent = parent === null ? win : parent
    return win
  }
  const ui = () => ({ editor: { graph: { addListener: vi.fn(), cellEditor: {} } } })

  it('announces itself to the parent with the OEA origin as target', () => {
    const postMessage = vi.fn()
    const win = editorWindow('?embed=1&p=rnd&oeaOrigin=https%3A%2F%2Foea.example.org', { postMessage })
    expect(plugin.start(ui(), win)).not.toBeNull()
    expect(postMessage).toHaveBeenCalledWith('{"event":"oea-entity-search-ready","protocol":1}', ORIGIN)
  })

  it.each([
    ['no oeaOrigin', '?embed=1'],
    ['an origin that is not valid', '?oeaOrigin=*'],
  ])('stays inactive with %s', (_name, search) => {
    const postMessage = vi.fn()
    const win = editorWindow(search, { postMessage })
    expect(plugin.start(ui(), win)).toBeNull()
    expect(postMessage).not.toHaveBeenCalled()
    expect(win.addEventListener).not.toHaveBeenCalled()
  })

  it('stays inactive when the editor is not in a frame', () => {
    expect(plugin.start(ui(), editorWindow('?oeaOrigin=https%3A%2F%2Foea.example.org', null))).toBeNull()
  })
})
