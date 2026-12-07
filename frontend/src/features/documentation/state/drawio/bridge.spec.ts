import { describe, expect, it } from 'vitest'
import { editorEvent, embedUrl, isGraphModel, originOf, savedModel, testUrl } from './bridge'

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
