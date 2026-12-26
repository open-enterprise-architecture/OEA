import { describe, expect, it } from 'vitest'
import { SEARCH_QUERY_MAX, SEARCH_RESULTS_MAX, editorEvent, embedUrl, isGraphModel, itemMention, originOf, pluginEvent, savedModel, searchResults, testUrl } from './bridge'

describe('bridge', () => {
  it('builds the embed URL of the editor with the parameters of the design', () => {
    const url = new URL(embedUrl('https://drawio.example.org/', 'de'))
    expect(url.origin).toBe('https://drawio.example.org')
    expect(Object.fromEntries(url.searchParams)).toEqual({
      embed: '1', proto: 'json', spin: '1', ui: 'min', stealth: '1', offline: '1', noSaveBtn: '1', saveAndExit: '1', lang: 'de',
    })
    expect(testUrl('https://drawio.example.org')).toBe('https://drawio.example.org/?embed=1&proto=json&stealth=1&offline=1')
  })

  it.each([
    ['https://drawio.example.org:8443/x', 'https://drawio.example.org:8443'],
    ['http://localhost:8081', 'http://localhost:8081'],
    ['not a url', undefined],
    ['data:text/html,x', undefined],
  ])('takes the origin of %s', (url, origin) => {
    expect(originOf(url)).toBe(origin)
  })

  it.each([
    ['<mxGraphModel/>', true],
    ['<mxGraphModel><root/></mxGraphModel>', true],
    ['<mxfile/>', false],
    ['<other/>', false],
    ['<mxGraphModel>', false],
    ['text', false],
  ])('checks %s as a graph model', (xml, valid) => {
    expect(isGraphModel(xml)).toBe(valid)
  })

  it('takes a model, or the uncompressed model of the first diagram of a file', () => {
    expect(savedModel('<mxGraphModel><root/></mxGraphModel>')).toEqual({ ok: true, xml: '<mxGraphModel><root/></mxGraphModel>' })
    expect(savedModel('<mxfile><diagram id="a" name="P"><mxGraphModel><root/></mxGraphModel></diagram></mxfile>')).toEqual({
      ok: true,
      xml: '<mxGraphModel><root/></mxGraphModel>',
    })
  })

  it('refuses a compressed diagram, an empty file and any other root', () => {
    expect(savedModel('<mxfile><diagram id="a">jZJNb4MwDIb/Sg</diagram></mxfile>')).toEqual({ ok: false, reason: 'compressed' })
    expect(savedModel('<mxfile><diagram/></mxfile>')).toEqual({ ok: false, reason: 'invalid' })
    expect(savedModel('<svg/>')).toEqual({ ok: false, reason: 'invalid' })
    expect(savedModel('<mxGraphModel>')).toEqual({ ok: false, reason: 'invalid' })
  })

  it('reads JSON events and ignores everything else', () => {
    expect(editorEvent('{"event":"save","xml":"<a/>","exit":true}')).toEqual({ event: 'save', xml: '<a/>', exit: true })
    expect(editorEvent('{"event":"init"}')).toEqual({ event: 'init' })
    for (const data of ['not json', '{"event":1}', '[]', 'null', 42, { event: 'init' }, undefined]) {
      expect(editorEvent(data)).toBeUndefined()
    }
  })
})

// design D4 of us-077-drawio-entity-search
describe('bridge, entity search', () => {
  it('loads the plugin and leaves out offline mode when the entity search is on', () => {
    const url = new URL(embedUrl('https://drawio.example.org/', 'en', 'https://oea.example.org'))
    expect(Object.fromEntries(url.searchParams)).toEqual({
      embed: '1', proto: 'json', spin: '1', ui: 'min', stealth: '1', p: 'rnd', oeaOrigin: 'https://oea.example.org', noSaveBtn: '1', saveAndExit: '1', lang: 'en',
    })
    expect(testUrl('https://drawio.example.org', 'https://oea.example.org')).toBe(
      'https://drawio.example.org/?embed=1&proto=json&stealth=1&p=rnd&oeaOrigin=https%3A%2F%2Foea.example.org',
    )
  })

  it('accepts the ready message and a search with a numeric seq', () => {
    expect(pluginEvent('{"event":"oea-entity-search-ready","protocol":1}')).toEqual({ kind: 'ready' })
    expect(pluginEvent('{"event":"oea-entity-search","seq":4,"q":"CR"}')).toEqual({ kind: 'search', seq: 4, q: 'CR' })
    expect(pluginEvent('{"event":"oea-entity-search","seq":0,"q":""}')).toEqual({ kind: 'search', seq: 0, q: '' })
  })

  it('takes a query of 255 characters and refuses one of 256', () => {
    const search = (length: number) => JSON.stringify({ event: 'oea-entity-search', seq: 1, q: 'a'.repeat(length) })
    expect(pluginEvent(search(SEARCH_QUERY_MAX))).toEqual({ kind: 'search', seq: 1, q: 'a'.repeat(SEARCH_QUERY_MAX) })
    expect(pluginEvent(search(SEARCH_QUERY_MAX + 1))).toBeUndefined()
  })

  it.each([
    ['not JSON', 'oea-entity-search'],
    ['null', 'null'],
    ['a string seq', '{"event":"oea-entity-search","seq":"1","q":"a"}'],
    ['no query', '{"event":"oea-entity-search","seq":1}'],
    ['another event', '{"event":"init"}'],
    ['an object, not text', { event: 'oea-entity-search', seq: 1, q: 'a' }],
  ])('ignores %s', (_name, data) => {
    expect(pluginEvent(data)).toBeUndefined()
  })

  it('answers with at most 10 names and metatypes, or an empty list with the error flag', () => {
    const items = Array.from({ length: SEARCH_RESULTS_MAX + 1 }, (_, index) => ({ name: `E${index}`, metatype: 'T', entityId: index }))
    const reply = searchResults(2, items) as { seq: number; items: object[] }
    expect(reply.items).toHaveLength(SEARCH_RESULTS_MAX)
    // an ID of 0 gives no valid mention: the item is answered without one
    expect(reply.items[0]).toEqual({ name: 'E0', metatype: 'T' })
    expect(reply.items[1]).toEqual({ name: 'E1', metatype: 'T', mention: '[[E1#entity:1]]' })
    expect((searchResults(2, items.slice(0, SEARCH_RESULTS_MAX)) as { items: object[] }).items).toHaveLength(SEARCH_RESULTS_MAX)
    expect(searchResults(5, items, true)).toEqual({ action: 'oea-entity-results', seq: 5, items: [], error: true })
  })

  // design D2 of us-180-drawio-label-names
  describe('the mention of an item', () => {
    it.each([
      ['an entity', { name: 'CRM-System', entityId: 12 }, '[[CRM-System#entity:12]]'],
      ['a proposed entity', { name: 'Cloud', deltaId: '0b9f1a52-6d2e-4c1e-9a53-5b6f3c2d7e81' }, '[[Cloud#delta:0b9f1a52-6d2e-4c1e-9a53-5b6f3c2d7e81]]'],
      ['a name of 1 character', { name: 'x', entityId: 1 }, '[[x#entity:1]]'],
      ['the largest entity ID', { name: 'x', entityId: 2147483647 }, '[[x#entity:2147483647]]'],
      ['brackets and a bar in the name, written as spaces', { name: 'A[1]|B', entityId: 3 }, '[[A 1  B#entity:3]]'],
      ['a name of 255 characters', { name: 'n'.repeat(255), entityId: 3 }, `[[${'n'.repeat(255)}#entity:3]]`],
      ['a name of 256 characters, cut to 255', { name: 'n'.repeat(256), entityId: 3 }, `[[${'n'.repeat(255)}#entity:3]]`],
    ])('is given for %s', (_name, item, expected) => {
      expect(itemMention(item)).toBe(expected)
      const reply = searchResults(1, [{ ...item, metatype: 'T' }]) as { items: { mention?: string }[] }
      expect(reply.items[0]!.mention).toBe(expected)
    })

    it.each([
      ['an empty name', { name: '', entityId: 1 }],
      ['an entity ID of 0', { name: 'x', entityId: 0 }],
      ['an entity ID above the largest', { name: 'x', entityId: 2147483648 }],
      ['no target', { name: 'x' }],
      ['a delta that is no UUID', { name: 'x', deltaId: 'abc' }],
    ])('is left out for %s, and the item is kept', (_name, item) => {
      expect(itemMention(item)).toBeUndefined()
      const reply = searchResults(1, [{ ...item, metatype: 'T' }]) as { items: object[] }
      expect(reply.items).toEqual([{ name: item.name, metatype: 'T' }])
    })
  })
})
