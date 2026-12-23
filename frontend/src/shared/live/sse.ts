// The text format of the event stream (`text/event-stream`, design D6 of us-167-live-views): events are blocks of
// `field: value` lines separated by an empty line; a line that starts with a colon is a comment (the heartbeat of the
// server). The parser takes chunks of any size, also ones that end inside a line or inside a multi-byte character.
import type { components } from '../api/generated/schema'

export type ChangesEvent = components['schemas']['ChangesEvent']
export type SessionEndedEvent = components['schemas']['SessionEndedEvent']

/** What a view or the application receives: the events of the contract and `resync` after a lost stream. */
export type LiveEvent =
  | ChangesEvent
  | components['schemas']['MetamodelUpdatedEvent']
  | components['schemas']['I18nInvalidatedEvent']
  | components['schemas']['AccessChangedEvent']
  | SessionEndedEvent
  | { type: 'resync' }

const TYPES = new Set(['changes', 'metamodel_updated', 'i18n_invalidated', 'access_changed', 'session_ended'])

export interface Parsed {
  /** events of the contract; blocks with an unknown type or invalid JSON are dropped */
  events: LiveEvent[]
  /** number of comment lines, each one a heartbeat */
  comments: number
}

export class SseParser {
  private readonly decoder = new TextDecoder()
  private buffer = ''
  private data: string[] = []

  feed(chunk: Uint8Array | string): Parsed {
    this.buffer += typeof chunk === 'string' ? chunk : this.decoder.decode(chunk, { stream: true })
    const result: Parsed = { events: [], comments: 0 }
    let newline = this.buffer.search(/\r\n|\n|\r/)
    while (newline >= 0) {
      const match = /\r\n|\n|\r/.exec(this.buffer)!
      const line = this.buffer.slice(0, match.index)
      this.buffer = this.buffer.slice(match.index + match[0].length)
      this.line(line, result)
      newline = this.buffer.search(/\r\n|\n|\r/)
    }
    return result
  }

  private line(line: string, result: Parsed): void {
    if (line === '') {
      if (this.data.length > 0) {
        const event = parseEvent(this.data.join('\n'))
        if (event) {
          result.events.push(event)
        }
      }
      this.data = []
    } else if (line.startsWith(':')) {
      result.comments += 1
    } else if (line.startsWith('data:')) {
      this.data.push(line.slice(5).replace(/^ /, ''))
    }
  }
}

function parseEvent(text: string): LiveEvent | undefined {
  try {
    const value = JSON.parse(text) as { type?: unknown }
    return typeof value.type === 'string' && TYPES.has(value.type) ? (value as LiveEvent) : undefined
  } catch {
    return undefined
  }
}
