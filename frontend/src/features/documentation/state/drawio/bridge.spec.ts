import { describe, expect, it } from 'vitest'
import { SEARCH_QUERY_MAX, SEARCH_RESULTS_MAX, editorEvent, embedUrl, isGraphModel, originOf, pluginEvent, savedModel, searchResults, testUrl } from './bridge'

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
    expect(reply.items[0]).toEqual({ name: 'E0', metatype: 'T' })
    expect((searchResults(2, items.slice(0, SEARCH_RESULTS_MAX)) as { items: object[] }).items).toHaveLength(SEARCH_RESULTS_MAX)
    expect(searchResults(5, items, true)).toEqual({ action: 'oea-entity-results', seq: 5, items: [], error: true })
  })
})
