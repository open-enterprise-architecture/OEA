import type { EntityVersionDataType, RestoreWarning } from '../api/history'
import { currentLanguage } from '../../../i18n'
import { enumLabel, label, labelKeys } from '../../../i18n/labels'

// Labels and values of the fields of a version (SCR-026; design D5 of us-099-version-diff).

type Translate = (key: string) => string

/** The label of a field: the translated system field, or the property label of the metamodel. */
export function fieldLabel(field: { field: string; label: string; isSystemField: boolean }, t: Translate): string {
  if (field.isSystemField) return t(`history.fields.${field.field}`)
  return label(labelKeys.property(field.field), field.label)
}

/** A value for display: "—" without value, Yes or No for booleans, the local date for dates. */
export function fieldValue(value: string | null | undefined, dataType: EntityVersionDataType, field: string, t: Translate): string {
  if (value === null || value === undefined || value === '') return '—'
  if (dataType === 'boolean' || (dataType === 'system' && field === 'isLogical')) {
    return value === 'true' ? t('history.yes') : t('history.no')
  }
  // an enumeration value shows in the language of the person (US-172, design D9 of us-172-message-log)
  if (dataType === 'enum') return enumLabel(field, value)
  if (dataType === 'date' && /^\d{4}-\d{2}-\d{2}$/.test(value)) {
    const [year, month, day] = value.split('-').map(Number)
    return new Intl.DateTimeFormat(currentLanguage(), { dateStyle: 'medium' }).format(new Date(year!, month! - 1, day!))
  }
  return value
}

/**
 * The property of a restore warning (us-104-partial-restore D2): `field` is the ID of the property;
 * its label comes from a listed field, the metamodel labels, or the name in the message.
 */
export function warningLabel(warning: RestoreWarning, fields: { field: string; label: string; isSystemField: boolean }[], t: Translate): string {
  const listed = fields.find((candidate) => candidate.field === warning.field)
  if (listed) return fieldLabel(listed, t)
  const named = /property (.+?) (?:has no value|should have a value)/.exec(warning.message)
  return label(labelKeys.property(warning.field), named?.[1] ?? warning.field)
}
