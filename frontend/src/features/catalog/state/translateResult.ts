import type { CatalogColumn, CatalogQueryResult } from '../api/catalogs'
import { enumLabel, label, labelKeys } from '../../../i18n/labels'

// Headers and enumeration values of a catalog result in the language of the person (US-140, US-172, design D3 of
// us-181-catalog-csv-export): the rules of the catalog page, moved here so that the page of the client and the page of the
// portal show the same texts. The portal cannot read property definitions; `propertyDefId` and `customLabel` of the
// column are enough: a header is the label of the property, a value the label of its enumeration value. The server
// writes the file by the same rules (`CatalogLabels`).

/** The translation function of vue-i18n. */
type Translate = (key: string, named?: Record<string, unknown>) => string

/** Whether vue-i18n knows the key. */
type Exists = (key: string) => boolean

/** Headers in the user's language; a configured header is shown as written (US-047). */
export function translatedColumns(columns: CatalogColumn[], t: Translate, te: Exists): CatalogColumn[] {
  return columns.map((column) => {
    if (column.customLabel) {
      return column
    }
    const endpoint = /^(source|target)\.(.+)$/.exec(column.key)
    if (endpoint) {
      // the source or target of a connection catalog (US-080): "Source", else "Source: <attribute>"
      const side = t(`catalog.columns.endpoint.${endpoint[1]}`)
      if (endpoint[2] === 'name') {
        return { ...column, label: side }
      }
      const attribute = column.propertyDefId
        ? label(labelKeys.property(column.propertyDefId), column.label.replace(/^[^:]*: /, ''))
        : te(`catalog.columns.field.${endpoint[2]}`)
          ? t(`catalog.columns.field.${endpoint[2]}`)
          : column.label
      return { ...column, label: t('catalog.columns.endpointAttribute', { side, name: attribute }) }
    }
    if (column.key === 'name') {
      return { ...column, label: t('catalog.nameColumn') }
    }
    if (column.propertyDefId) {
      return { ...column, label: label(labelKeys.property(column.propertyDefId), column.label) }
    }
    if (te(`catalog.columns.field.${column.key}`)) {
      return { ...column, label: t(`catalog.columns.field.${column.key}`) }
    }
    return column
  })
}

/** Values with the values of enumerations in the user's language; the stored value is never changed. */
export function translatedValues(values: Record<string, string | null>, columns: CatalogColumn[]): Record<string, string | null> {
  const byKey = new Map(columns.map((column) => [column.key, column]))
  return Object.fromEntries(
    Object.entries(values).map(([key, value]) => {
      const column = byKey.get(key)
      return [key, column?.enumValues && column.propertyDefId && value ? enumLabel(column.propertyDefId, value) : value]
    }),
  )
}

/** The result with translated column headers and enumeration values (design D7 of us-140-dynamic-labels). */
export function translatedResult(result: CatalogQueryResult, t: Translate, te: Exists): CatalogQueryResult {
  const joinColumns = new Map((result.joins ?? []).map((join) => [join.id, join.columns]))
  return {
    ...result,
    columns: translatedColumns(result.columns, t, te),
    joins: (result.joins ?? []).map((join) => ({ ...join, columns: translatedColumns(join.columns, t, te) })),
    rows: result.rows.map((row) => ({
      ...row,
      values: translatedValues(row.values, result.columns),
      joinResults: Object.fromEntries(
        Object.entries(row.joinResults ?? {}).map(([joinId, results]) => [
          joinId,
          results.map((joined) => ({ ...joined, values: translatedValues(joined.values, joinColumns.get(joinId) ?? []) })),
        ]),
      ),
    })),
  }
}
