import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'
import { afterEach, describe, expect, it, vi } from 'vitest'

// The Draw.io plugin of design D3 and D4 of us-077-drawio-entity-search: its pure functions and its start-up. The label editor
// itself is checked against the pinned image by the smoke test (.github/workflows/drawio-plugin.yml).
interface Plugin {
  detectQuery: (text: string, caret: number) => { start: number; query: string } | null
  parseOeaOrigin: (search: string) => string | null
  parseResults: (event: object, oeaWindow: object, oeaOrigin: string) => { seq: number; items: { name: string; metatype: string; mention: string }[]; error: boolean } | null
  validMention: (value: unknown) => string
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
      items: [{ name: 'CRM-System', metatype: 'Application', mention: '' }, { name: 'ERP', metatype: '', mention: '' }],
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

// design D2 of us-180-drawio-label-names: the mention an item carries is taken only in the exact form of a mention of the text
describe('the mention of an item', () => {
  const UUID = '0b9f1a52-6d2e-4c1e-9a53-5b6f3c2d7e81'

  it.each([
    ['an entity', '[[CRM-System#entity:12]]'],
    ['a proposed entity', `[[Cloud#delta:${UUID}]]`],
    ['a name of 1 character', '[[x#entity:1]]'],
    ['a name of 255 characters', `[[${'n'.repeat(255)}#entity:1]]`],
    ['the ID 1', '[[x#entity:1]]'],
    ['the largest ID', '[[x#entity:2147483647]]'],
    ['an upper-case UUID', `[[Cloud#delta:${UUID.toUpperCase()}]]`],
  ])('is accepted for %s', (_name, mention) => {
    expect(plugin.validMention(mention)).toBe(mention)
  })

  it.each([
    ['an empty name', '[[#entity:1]]'],
    ['a name of 256 characters', `[[${'n'.repeat(256)}#entity:1]]`],
    ['the ID 0', '[[x#entity:0]]'],
    ['an ID with a leading zero', '[[x#entity:01]]'],
    ['an ID above the largest', '[[x#entity:2147483648]]'],
    ['an ID of 11 digits', '[[x#entity:12345678901]]'],
    ['a delta that is no UUID', '[[x#delta:abc]]'],
    ['a foreign form', '[[x#user:1]]'],
    ['a bracket in the name', '[[a[b#entity:1]]'],
    ['a bar in the name', '[[a|b#entity:1]]'],
    ['a line break in the name', '[[a\nb#entity:1]]'],
    ['text before', 'x [[x#entity:1]]'],
    ['text after', '[[x#entity:1]] y'],
    ['two mentions', '[[x#entity:1]][[y#entity:2]]'],
    ['a trailing line break', '[[x#entity:1]]\n'],
    ['no mention', 'CRM-System'],
    ['a number', 12],
    ['null', null],
    ['undefined', undefined],
  ])('is not accepted for %s', (_name, mention) => {
    expect(plugin.validMention(mention)).toBe('')
  })

  it('keeps an item whose mention is not valid, taken as a plain name, and an item without a mention', () => {
    const oea = {}
    const data = JSON.stringify({ action: 'oea-entity-results', seq: 1, items: [{ name: 'A', mention: '[[A#entity:0]]' }, { name: 'B', mention: 5 }, { name: 'C', mention: '[[C#entity:3]]' }, { name: 'D' }] })
    expect(plugin.parseResults({ source: oea, origin: ORIGIN, data }, oea, ORIGIN)?.items).toEqual([
      { name: 'A', metatype: '', mention: '' },
      { name: 'B', metatype: '', mention: '' },
      { name: 'C', metatype: '', mention: '[[C#entity:3]]' },
      { name: 'D', metatype: '', mention: '' },
    ])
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

// design D2 of us-180-drawio-label-names: the plugin stores the mention of a chosen name with the shape. The label editor of
// Draw.io is faked (graph events, a text node, the selection); the smoke test checks the real one against the pinned image.
describe('storing the mention of a chosen name', () => {
  const PROTOTYPE = ['label', 'tooltip', 'placeholders', 'placeholder', 'note']
  type Listener = (sender: unknown, event: { getProperty: (name: string) => unknown }) => void

  function editor() {
    vi.useFakeTimers()
    const parent = { postMessage: vi.fn() }
    const windowListeners: Record<string, ((event: object) => void)[]> = {}
    const graphListeners: Record<string, Listener[]> = {}
    const textarea = document.createElement('div')
    document.body.append(textarea)
    const cell = { id: 'a', attributes: {} as Record<string, string> }
    const graph = {
      cellEditor: { textarea },
      builtInProperties: PROTOTYPE,
      addListener: (name: string, listener: Listener) => (graphListeners[name] ??= []).push(listener),
      getAttributeForCell: vi.fn((target: typeof cell, name: string) => target.attributes[name]),
      setAttributeForCell: vi.fn((target: typeof cell, name: string, value: string) => void (target.attributes[name] = value)),
    }
    const win = {
      location: { search: '?embed=1&p=rnd&oeaOrigin=https%3A%2F%2Foea.example.org' },
      parent,
      document,
      getSelection: () => window.getSelection(),
      setTimeout: (callback: () => void, ms: number) => setTimeout(callback, ms),
      clearTimeout: (id: number) => clearTimeout(id),
      addEventListener: (name: string, listener: (event: object) => void) => (windowListeners[name] ??= []).push(listener),
    }
    plugin.start({ editor: { graph } }, win)
    const fire = (name: string, properties: Record<string, unknown> = {}) =>
      graphListeners[name]?.forEach((listener) => listener(graph, { getProperty: (key: string) => properties[key] }))

    /** Edits a label: types `[[CR`, the OEA answer lists the items and the first one is chosen with Enter. */
    function choose(items: object[], text = '[[CR') {
      textarea.textContent = text
      const node = textarea.firstChild!
      const range = document.createRange()
      range.setStart(node, text.length)
      range.collapse(true)
      window.getSelection()!.removeAllRanges()
      window.getSelection()!.addRange(range)
      textarea.dispatchEvent(new Event('input'))
      vi.advanceTimersByTime(150)
      const sent = JSON.parse(parent.postMessage.mock.calls.at(-1)![0] as string) as { seq: number }
      windowListeners.message!.forEach((listener) => listener({ source: parent, origin: ORIGIN, data: JSON.stringify({ action: 'oea-entity-results', seq: sent.seq, items }) }))
      textarea.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true }))
      return node.nodeValue
    }
    return { graph, cell, fire, choose, textarea }
  }

  const crm = { name: 'CRM-System', metatype: 'Application', mention: '[[CRM-System#entity:12]]' }
  const erp = { name: 'ERP', metatype: 'Application', mention: '[[ERP#entity:3]]' }

  afterEach(() => {
    vi.useRealTimers()
    document.body.innerHTML = ''
  })

  it('appends the mention in the transaction of the label, and not a second time when the editing stops', () => {
    const { graph, cell, fire, choose } = editor()
    fire('editingStarted', { cell })
    expect(choose([crm])).toBe('CRM-System')
    fire('labelChanged', { cell })
    expect(graph.setAttributeForCell).toHaveBeenCalledTimes(1)
    expect(graph.setAttributeForCell).toHaveBeenCalledWith(cell, 'oeaMentions', '[[CRM-System#entity:12]]')
    fire('editingStopped', { cancel: undefined })
    expect(graph.setAttributeForCell).toHaveBeenCalledTimes(1)
  })

  it.each([[undefined], [false]])('sets the mention when the editing stops without a change of the label (cancel %s)', (cancel) => {
    const { graph, cell, fire, choose } = editor()
    fire('editingStarted', { cell })
    choose([crm])
    fire('editingStopped', { cancel })
    expect(graph.setAttributeForCell).toHaveBeenCalledTimes(1)
    expect(cell.attributes.oeaMentions).toBe('[[CRM-System#entity:12]]')
  })

  it('drops the mention of a cancelled editing', () => {
    const { graph, cell, fire, choose } = editor()
    fire('editingStarted', { cell })
    choose([crm])
    fire('editingStopped', { cancel: true })
    expect(graph.setAttributeForCell).not.toHaveBeenCalled()
  })

  it('does not carry a mention over to the next editing', () => {
    const { graph, cell, fire, choose } = editor()
    fire('editingStarted', { cell })
    choose([crm])
    fire('editingStopped', { cancel: true })
    fire('editingStarted', { cell })
    fire('editingStopped', { cancel: undefined })
    expect(graph.setAttributeForCell).not.toHaveBeenCalled()
  })

  it('appends two choices of one label in the order of the choice, after the mentions the shape has', () => {
    const { graph, cell, fire, choose } = editor()
    cell.attributes.oeaMentions = '[[Old#entity:1]]'
    fire('editingStarted', { cell })
    choose([crm])
    choose([erp], '[[ER')
    fire('labelChanged', { cell })
    expect(graph.setAttributeForCell).toHaveBeenCalledTimes(1)
    expect(cell.attributes.oeaMentions).toBe('[[Old#entity:1]][[CRM-System#entity:12]][[ERP#entity:3]]')
  })

  it('lists the same entity twice when it is chosen twice', () => {
    const { cell, fire, choose } = editor()
    fire('editingStarted', { cell })
    choose([crm])
    choose([crm], '[[CR')
    fire('labelChanged', { cell })
    expect(cell.attributes.oeaMentions).toBe('[[CRM-System#entity:12]][[CRM-System#entity:12]]')
  })

  it.each([
    ['without a mention', { name: 'CRM-System', metatype: 'Application' }],
    ['with a mention that is not valid', { name: 'CRM-System', mention: '[[CRM-System#entity:0]]' }],
  ])('stores nothing for an item %s', (_name, item) => {
    const { graph, cell, fire, choose } = editor()
    fire('editingStarted', { cell })
    expect(choose([item])).toBe('CRM-System')
    fire('labelChanged', { cell })
    fire('editingStopped', { cancel: undefined })
    expect(graph.setAttributeForCell).not.toHaveBeenCalled()
  })

  it('ignores the change of the label of another shape', () => {
    const { graph, cell, fire, choose } = editor()
    fire('editingStarted', { cell })
    choose([crm])
    fire('labelChanged', { cell: { id: 'other', attributes: {} } })
    expect(graph.setAttributeForCell).not.toHaveBeenCalled()
  })

  it('stores nothing for a label that changes while no editing runs', () => {
    const { graph, cell, fire } = editor()
    fire('labelChanged', { cell })
    expect(graph.setAttributeForCell).not.toHaveBeenCalled()
  })

  it('keeps the attribute out of the tooltip and the description with a copy of the list, not the prototype', () => {
    const { graph } = editor()
    expect(graph.builtInProperties).toEqual([...PROTOTYPE, 'oeaMentions'])
    expect(PROTOTYPE).toEqual(['label', 'tooltip', 'placeholders', 'placeholder', 'note'])
  })
})
