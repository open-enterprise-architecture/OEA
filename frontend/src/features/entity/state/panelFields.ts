// The fields of the properties panel (US-174, design D2, D4 and D6 of us-174-edit-in-properties-panel): which fields have an input,
// what the inputs hold, what a save sends and where a rejection is shown. Pure, so that what is sent and what is shown can be
// tested without a component. Keys of the field map: `name`, `description` and the ID of a property definition.
import { enumLabel } from '../../../i18n/labels'
import type { components } from '../../../shared/api/generated/schema'
import type { Values } from '../../../shared/editing/merge'
import type { EntityPatch } from '../../../shared/api/entityDetails'
import type { Rejection } from '../../../shared/api/problem'

type PropertyValue = components['schemas']['PropertyValue']
type Field = components['schemas']['DiagramEntityField']

/** The parts of the details that decide about the inputs; the details of the repository and of a solution have them. */
export interface EditableDetails {
  name: string
  description: string
  nameWritable: boolean
  fields: Field[]
  properties: PropertyValue[]
}

/** The text of a value as an input holds it: a reference as its entity ID; a value the caller may not read is empty. */
export function inputOf(value: PropertyValue | undefined): string {
  if (!value || value.redacted) return ''
  if (value.valueRef) return String(value.valueRef.id ?? '')
  const shown = value.valueText ?? value.valueEnum ?? value.valueDate ?? value.valueInt ?? value.valueBool
  return shown === undefined || shown === null ? '' : String(shown)
}

/** The value as shown to a reader: the name of a reference, else the text. */
export function shownOf(value: PropertyValue | undefined): string {
  if (!value || value.redacted) return ''
  if (value.valueRef) return value.valueRef.name ?? String(value.valueRef.id ?? '')
  // an enumeration value shows in the language of the person; the input keeps the stored one (US-172, design D9)
  if (value.valueEnum !== undefined && value.valueEnum !== null && (value.valueText === undefined || value.valueText === null)) return enumLabel(value.propertyDefId, value.valueEnum)
  return inputOf(value)
}

/** Whether the caller may change the property now; false for a property the details do not list. */
export function writableField(details: Pick<EditableDetails, 'fields'> | undefined, propertyDefId: string): boolean {
  return details?.fields.find((field) => field.propertyDefId === propertyDefId)?.writable === true
}

/** Whether the caller may read the property now; a property the details do not list counts as readable (as in the other panels). */
export function readableField(details: Pick<EditableDetails, 'fields'> | undefined, propertyDefId: string): boolean {
  const field = details?.fields.find((entry) => entry.propertyDefId === propertyDefId)
  return field === undefined ? true : field.readable
}

/** The fields with an input and their values as read: name and description where allowed, each writable property. */
export function fieldsOf(details: EditableDetails): Values {
  const values: Values = {}
  if (details.nameWritable) {
    values.name = details.name
    values.description = details.description
  }
  for (const field of details.fields) {
    if (field.writable && field.readable) {
      values[field.propertyDefId] = inputOf(details.properties.find((value) => value.propertyDefId === field.propertyDefId))
    }
  }
  return values
}

/** The keys whose input differs from the base; an empty text equals no value. */
export function changedKeys(base: Values, own: Values): string[] {
  const keys = new Set([...Object.keys(base), ...Object.keys(own)])
  return [...keys].filter((key) => (base[key] ?? '') !== (own[key] ?? ''))
}

/** What a save sends for the changed fields the caller may write now, and the property IDs in the order of the request. */
export interface Patch {
  body: EntityPatch
  /** the property written at index `i` of the request, so that `properties[i]` of a rejection finds its field */
  sent: { propertyDefId: string }[]
}

/** The request of `patchEntity` for the changed fields; undefined when nothing is changed. */
export function patchOf(base: Values, own: Values, writable: (propertyDefId: string) => boolean, nameWritable: boolean): Patch | undefined {
  const body: EntityPatch = {}
  const properties: { propertyDefId: string; value: string }[] = []
  for (const key of changedKeys(base, own)) {
    const value = own[key] ?? ''
    if (key === 'name') {
      if (nameWritable) body.name = value
    } else if (key === 'description') {
      if (nameWritable) body.description = value
    } else if (writable(key)) {
      properties.push({ propertyDefId: key, value })
    }
  }
  if (properties.length > 0) body.properties = properties
  if (body.name === undefined && body.description === undefined && properties.length === 0) return undefined
  return { body, sent: properties.map(({ propertyDefId }) => ({ propertyDefId })) }
}

/** Where a rejection is shown: at a field, else above the buttons. */
export interface Messages {
  /** by field key: `name`, `description` or the ID of a property definition */
  fields: Record<string, string>
  /** above the buttons */
  general?: string
}

interface Texts {
  forbidden: string
  completed: string
  tooLarge: string
  failed: string
  blocked: (solutions: string) => string
  rateLimited?: string
}

/**
 * The messages of a rejected save (design D6): `properties[i]` goes back to the property sent at `i`, `name` and `description` to their
 * fields, everything else (403, 409, 413, 429, the rest of 422) above the buttons. A 412 is not shown here: it merges.
 */
export function messagesOf(rejection: Rejection, sent: { propertyDefId: string }[], texts: Texts): Messages {
  if (rejection.status === 422) {
    const errors = rejection.errors?.length ? rejection.errors : rejection.invalidFields.map((field) => ({ field, message: rejection.detail ?? texts.failed }))
    const messages: Messages = { fields: {} }
    const general: string[] = []
    for (const error of errors) {
      const property = /^properties\[(\d+)]/.exec(error.field)
      const id = property ? sent[Number(property[1])]?.propertyDefId : undefined
      if (id) messages.fields[id] ??= error.message
      else if (error.field === 'name' || error.field === 'description') messages.fields[error.field] ??= error.message
      else general.push(error.message)
    }
    if (general.length > 0) messages.general = general.join(' ')
    return messages
  }
  if (rejection.status === 403) return { fields: {}, general: texts.forbidden }
  if (rejection.status === 409 && rejection.problemType === 'entity-blocked') {
    const names = [...new Set((rejection.entities ?? []).flatMap((entity) => entity.issues.map((issue) => issue.solutionName)))]
    return { fields: {}, general: texts.blocked(names.join(', ')) }
  }
  if (rejection.status === 409) return { fields: {}, general: texts.completed }
  if (rejection.status === 413) return { fields: {}, general: texts.tooLarge }
  if (rejection.status === 429 && texts.rateLimited) return { fields: {}, general: texts.rateLimited }
  return { fields: {}, general: texts.failed }
}

/** The first field with a message in the order of the form: name, description, then the properties in the order given. */
export function firstFieldWithMessage(messages: Messages, order: string[]): string | undefined {
  return order.find((key) => messages.fields[key] !== undefined)
}
