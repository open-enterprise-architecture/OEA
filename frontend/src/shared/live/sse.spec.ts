import { describe, expect, it } from 'vitest'
import { SseParser } from './sse'

const changes = '{"type":"changes","entities":[{"id":1,"metatypeId":"m"}],"catalogs":[],"dashboards":[],"all":false}'

describe('SseParser', () => {
  it('reads an event and a heartbeat', () => {
    const parser = new SseParser()
    const parsed = parser.feed(`: heartbeat\n\nevent: changes\ndata: ${changes}\n\n`)
    expect(parsed.comments).toBe(1)
    expect(parsed.events).toHaveLength(1)
    expect(parsed.events[0]!.type).toBe('changes')
  })

  it('keeps a block that arrives in pieces, also inside a multi-byte character', () => {
    const parser = new SseParser()
    const bytes = new TextEncoder().encode('event: i18n_invalidated\ndata: {"type":"i18n_invalidated","locale":"de-ä"}\n\n')
    const cut = bytes.indexOf(0xc3) + 1
    expect(parser.feed(bytes.slice(0, cut)).events).toHaveLength(0)
    const parsed = parser.feed(bytes.slice(cut))
    expect(parsed.events).toEqual([{ type: 'i18n_invalidated', locale: 'de-ä' }])
  })

  it.each([
    ['unknown type', 'data: {"type":"other"}\n\n'],
    ['invalid JSON', 'data: {nope\n\n'],
    ['no type', 'data: {}\n\n'],
    ['no data', 'event: changes\n\n'],
  ])('drops a block with %s', (_name, text) => {
    expect(new SseParser().feed(text).events).toEqual([])
  })

  it('accepts CRLF line ends', () => {
    expect(new SseParser().feed('data: {"type":"metamodel_updated"}\r\n\r\n').events).toEqual([{ type: 'metamodel_updated' }])
  })
})
