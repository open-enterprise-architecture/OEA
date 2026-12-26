import { describe, expect, it } from 'vitest'
import { elementLabel } from './label'

// design D4 of us-180-drawio-label-names: the label of a shape that holds custom data (`object`, `UserObject`)
describe('elementLabel', () => {
  const element = (xml: string) => new DOMParser().parseFromString(xml, 'application/xml').documentElement

  it.each([
    ['an object', '<object label="Order desk" owner="Kurt"><mxCell/></object>', 'Order desk'],
    ['a UserObject', '<UserObject label="Order desk"><mxCell/></UserObject>', 'Order desk'],
    ['an object without a label', '<object owner="Kurt"><mxCell/></object>', ''],
    ['an object with an empty label', '<object label=""><mxCell/></object>', ''],
    ['a label with markup', '<object label="&lt;b&gt;A&lt;/b&gt;"><mxCell/></object>', '<b>A</b>'],
  ])('reads the label of %s', (_name, xml, expected) => {
    expect(elementLabel(element(xml))).toBe(expected)
  })

  it.each([['text', 'Alice'], ['an empty string', ''], ['null', null], ['undefined', undefined], ['a number', 5], ['an object without a node type', { getAttribute: () => 'x' }], ['a text node', document.createTextNode('x')]])(
    'leaves %s to maxGraph',
    (_name, value) => {
      expect(elementLabel(value)).toBeUndefined()
    },
  )
})
