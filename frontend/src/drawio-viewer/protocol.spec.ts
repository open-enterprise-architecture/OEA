import { describe, expect, it } from 'vitest'
import { frameHeight, MAX_HEIGHT, messageXml, MIN_HEIGHT } from './protocol'

// design D5 of us-078-plantuml-drawio: the height of the viewer frame is a number clamped to 40 to 2000 pixels
describe('frameHeight', () => {
  it.each([
    [39, MIN_HEIGHT],
    [40, 40],
    [41, 41],
    [1999, 1999],
    [2000, 2000],
    [2001, MAX_HEIGHT],
    [-5, MIN_HEIGHT],
    [120.4, 120],
  ])('reads %s as %s', (height, expected) => {
    expect(frameHeight({ height })).toBe(expected)
  })

  it.each([{ height: '120' }, { height: null }, { height: Number.NaN }, { height: Number.POSITIVE_INFINITY }, {}, null, 'text', 42, undefined])(
    'ignores %j',
    (data) => {
      expect(frameHeight(data)).toBeUndefined()
    },
  )
})

describe('messageXml', () => {
  it('reads the XML of a message and nothing else', () => {
    expect(messageXml({ xml: '<mxGraphModel/>' })).toBe('<mxGraphModel/>')
    for (const data of [{ xml: 1 }, {}, null, 'x', undefined]) expect(messageXml(data)).toBeUndefined()
  })
})
