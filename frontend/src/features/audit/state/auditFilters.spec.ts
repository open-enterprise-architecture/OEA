import { describe, expect, it } from 'vitest'
import de from '../../../i18n/de.json'
import en from '../../../i18n/en.json'
import { MAX_EVENT_TYPES } from '../api/auditLog'
import { NO_FILTERS, fromRoute, instantOf, isFiltered, periodReversed, toQuery, toRoute } from './auditFilters'

describe('the period', () => {
  it('is the first and the last millisecond of the local days', () => {
    expect(instantOf('2026-11-14', false)).toBe(new Date(2026, 10, 14, 0, 0, 0, 0).toISOString())
    expect(instantOf('2026-11-14', true)).toBe(new Date(2026, 10, 14, 23, 59, 59, 999).toISOString())
  })

  it.each(['', '14.11.2026', '2026-13-01', '2026-11-31x', '2026-02-31', 'abc'])('ignores %j', (day) => {
    expect(instantOf(day, false)).toBeUndefined()
  })

  it('is reversed only when it starts after it ends: the same day is valid', () => {
    expect(periodReversed({ ...NO_FILTERS, from: '2026-11-14', to: '2026-11-14' })).toBe(false)
    expect(periodReversed({ ...NO_FILTERS, from: '2026-11-14', to: '2026-11-13' })).toBe(true)
    expect(periodReversed({ ...NO_FILTERS, from: '2026-11-14' })).toBe(false)
  })
})

describe('the filters', () => {
  it('make the same query after a round trip through the route', () => {
    const filters = {
      from: '2026-11-01',
      to: '2026-11-30',
      actorType: 'person' as const,
      actorRef: '11',
      actorName: 'Anna',
      eventTypes: ['entity.updated', 'authz.denied'],
      category: 'security' as const,
      severities: ['warning' as const, 'high' as const],
      outcome: 'denied' as const,
    }
    expect(fromRoute(toRoute(filters) as never)).toEqual(filters)
  })

  it('send an actor reference only with its kind', () => {
    expect(toQuery({ ...NO_FILTERS, actorRef: '11' }).actorRef).toBeUndefined()
    expect(toQuery({ ...NO_FILTERS, actorType: 'system', actorRef: '11' }).actorRef).toBe('11')
    expect(fromRoute({ actorRef: '11' }).actorRef).toBeUndefined()
  })

  it('keep at most 20 event types and tell filtered from unfiltered', () => {
    const many = Array.from({ length: MAX_EVENT_TYPES + 1 }, (_, i) => `type.${i}`)
    expect(fromRoute({ eventType: many }).eventTypes).toHaveLength(MAX_EVENT_TYPES)
    expect(toQuery({ ...NO_FILTERS, eventTypes: many }).eventType).toHaveLength(MAX_EVENT_TYPES)
    expect(isFiltered(NO_FILTERS)).toBe(false)
    expect(isFiltered({ ...NO_FILTERS, outcome: 'success' })).toBe(true)
  })
})

describe('the texts of the event types', () => {
  // design D6 of us-182-read-audit-log: every event type of the catalog has a text in both languages
  const catalog = import.meta.glob('../../../../../docs/audit-event-catalog.md', { query: '?raw', import: 'default', eager: true }) as Record<string, string>
  const text = Object.values(catalog)[0] ?? ''

  /** The types of the headings under "Event Types"; a listed `-suffix` continues the previous type. */
  function catalogTypes(): string[] {
    const section = text.slice(text.indexOf('## Event Types'), text.indexOf('## Planned Event Types'))
    const types: string[] = []
    for (const heading of section.split('\n').filter((line) => line.startsWith('### '))) {
      let previous = ''
      for (const [, token] of heading.matchAll(/`([^`]+)`/g)) {
        const type = token!.startsWith('-') ? previous.replace(/-[^-.]+$/, '') + token! : token!
        if (/^[a-z][a-z0-9-]*(\.[a-z0-9-]+)*$/.test(type)) {
          types.push(type)
          previous = type
        }
      }
    }
    return types
  }

  function lookup(bundle: unknown, type: string): unknown {
    return ['auditLog', 'events', ...type.split('.')].reduce<unknown>((node, key) => (typeof node === 'object' && node !== null ? (node as Record<string, unknown>)[key] : undefined), bundle)
  }

  const types = catalogTypes()

  it('reads the catalog', () => {
    expect(types.length).toBeGreaterThan(150)
    expect(types).toContain('audit.read')
    expect(types).toContain('metamodel.document-collection-unarchived')
  })

  it.each(types.map((type) => [type]))('has a text for %s in English and German', (type) => {
    expect(typeof lookup(en, type)).toBe('string')
    expect(typeof lookup(de, type)).toBe('string')
    expect(lookup(en, type)).not.toBe('')
    expect(lookup(de, type)).not.toBe('')
  })

  /** The kinds of object of the "Target" rows of the catalog (first term in code format of the row). */
  function catalogTargetTypes(): string[] {
    const section = text.slice(text.indexOf('## Event Types'), text.indexOf('## Planned Event Types'))
    const types = new Set<string>()
    for (const [, cell] of section.matchAll(/^\| Target[^|]*\| `([a-z][a-z0-9-]*)`/gm)) types.add(cell!)
    return [...types].sort()
  }

  const targetTypes = catalogTargetTypes()

  it('reads the kinds of object of the catalog', () => {
    expect(targetTypes.length).toBeGreaterThan(30)
    expect(targetTypes).toContain('approval-request')
    expect(targetTypes).toContain('tree-node')
  })

  it.each(targetTypes.map((type) => [type]))('has a text for the kind of object %s in English and German', (type) => {
    for (const bundle of [en, de]) {
      const value = (bundle as { auditLog: { targetTypes: Record<string, string> } }).auditLog.targetTypes[type]
      expect(typeof value).toBe('string')
      expect(value).not.toBe('')
    }
  })
})
