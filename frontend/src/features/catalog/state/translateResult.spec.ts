import { beforeEach, describe, expect, it } from 'vitest'
import { clearLabels, labels } from '../../../i18n/labels'
import type { CatalogColumn, CatalogQueryResult } from '../api/catalogs'
import { translatedColumns, translatedResult, translatedValues } from './translateResult'

// the rules of the column headers and enumeration values of the catalog page and the portal page (US-140, US-172, US-181)
const STATUS = 'fc59811d-d59e-539e-877a-c9164435eba7'
const KNOWN = new Set(['catalog.columns.field.createdAt', 'catalog.columns.endpoint.source', 'catalog.columns.endpoint.target'])
const TEXTS: Record<string, string> = {
  'catalog.nameColumn': 'Name',
  'catalog.columns.field.createdAt': 'Created',
  'catalog.columns.endpoint.source': 'Source',
  'catalog.columns.endpoint.target': 'Target',
  'catalog.columns.endpointAttribute': '{side}: {name}',
}
const t = (key: string, named?: Record<string, unknown>) =>
  (TEXTS[key] ?? key).replace(/\{(\w+)\}/g, (_, name: string) => String(named?.[name]))
const te = (key: string) => KNOWN.has(key)

function column(key: string, label: string, more: Partial<CatalogColumn> = {}): CatalogColumn {
  return { key, label, sortable: true, readable: true, filterType: 'text', customLabel: false, ...more }
}

describe('translateResult', () => {
  beforeEach(() => {
    clearLabels()
    labels.bundle = {
      [`property-def.${STATUS}.label`]: 'Zustand',
      [`property-def.${STATUS}.value.active`]: 'Aktiv',
    }
  })

  it('translates the name, a property and a system field', () => {
    const columns = translatedColumns(
      [column('name', 'Name'), column('status', 'Status', { propertyDefId: STATUS }), column('createdAt', 'createdAt')],
      t,
      te,
    )
    expect(columns.map((candidate) => candidate.label)).toEqual(['Name', 'Zustand', 'Created'])
  })

  it('keeps a configured header as written and a property without a translation under its name', () => {
    const columns = translatedColumns(
      [column('status', 'My status', { propertyDefId: STATUS, customLabel: true }), column('vendor', 'Vendor', { propertyDefId: 'other' })],
      t,
      te,
    )
    expect(columns.map((candidate) => candidate.label)).toEqual(['My status', 'Vendor'])
  })

  it('names the side of a connection and its attribute', () => {
    const columns = translatedColumns(
      [column('source.name', 'x'), column('target.status', 'x', { propertyDefId: STATUS }), column('source.createdAt', 'x')],
      t,
      te,
    )
    expect(columns.map((candidate) => candidate.label)).toEqual(['Source', 'Target: Zustand', 'Source: Created'])
  })

  it('translates the value of an enumeration and leaves a value without a translation and other columns', () => {
    const columns = [column('status', 'Status', { propertyDefId: STATUS, filterType: 'enum', enumValues: ['active', 'retired'] }), column('name', 'Name')]
    expect(translatedValues({ status: 'active', name: 'active' }, columns)).toEqual({ status: 'Aktiv', name: 'active' })
    expect(translatedValues({ status: 'retired' }, columns)).toEqual({ status: 'retired' })
    expect(translatedValues({ status: null }, columns)).toEqual({ status: null })
  })

  it('translates the columns and rows of the primary table and of a join', () => {
    const status = column('status', 'Status', { propertyDefId: STATUS, filterType: 'enum', enumValues: ['active'] })
    const result: CatalogQueryResult = {
      columns: [status],
      joins: [{ id: 'j1', name: 'Flows', mode: 'rows', columns: [status] }],
      rows: [{ entityId: 1, openIssues: false, prohibitedProductInUse: false, trmDeviation: false, values: { status: 'active' }, joinResults: { j1: [{ entityId: 2, values: { status: 'active' } }] } }],
      page: { page: 0, pageSize: 50, totalElements: 1, totalPages: 1 },
      sort: null,
    } as never
    const shown = translatedResult(result, t, te)
    expect(shown.columns[0]!.label).toBe('Zustand')
    expect(shown.joins![0]!.columns[0]!.label).toBe('Zustand')
    expect(shown.rows[0]!.values.status).toBe('Aktiv')
    expect(shown.rows[0]!.joinResults!.j1![0]!.values.status).toBe('Aktiv')
    expect(result.rows[0]!.values.status).toBe('active')
  })
})
