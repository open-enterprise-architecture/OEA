// The fields of a delta and of a baseline entity as the dialogs and the merge of kept changes hold them (US-169, design D2 and D4 of
// us-169-offline-solution-saving): `name`, `description` and the ID of the property definition as keys, the value as the input holds it.
// A value the person may not read is never part of it.
import type { SolutionDelta, SolutionDeltaChange, SolutionLandscapeEntity, SolutionDeltaUpdate, SolutionDeltaWrite } from '../api/solutions'
import { asInput, display } from '../state/deltaEditing'
import type { Values } from './changes'

/** The fields of a delta: of a modification the changes (after values), of a proposed entity everything it holds. */
export function fieldsOfDelta(delta: SolutionDelta): Values {
  const fields: Values = {}
  if (delta.deltaType === 'new') {
    fields.name = delta.name
    fields.description = delta.description ?? ''
    for (const value of delta.properties) {
      if (value.redacted) continue
      fields[value.propertyDefId] = value.valueRef ? String(value.valueRef.id ?? '') : String(value.valueText ?? value.valueEnum ?? value.valueDate ?? value.valueInt ?? value.valueBool ?? '')
    }
    return fields
  }
  for (const change of delta.changes) {
    if (change.redacted) continue
    if (change.field === 'name') fields.name = display(change.after) ?? ''
    else if (change.field === 'description') fields.description = display(change.after) ?? ''
    else if (change.propertyDefId) fields[change.propertyDefId] = asInput(change.after)
  }
  return fields
}

/** The values of an entity of the baseline, as the properties are stored: the base of a modification without a delta. */
export function fieldsOfEntity(entity: SolutionLandscapeEntity): Values {
  const fields: Values = { name: entity.name, description: entity.description ?? '' }
  for (const value of entity.properties) {
    if (value.redacted) continue
    fields[value.propertyDefId] = value.valueRef ? String(value.valueRef.id ?? '') : String(value.valueText ?? value.valueEnum ?? value.valueDate ?? value.valueInt ?? value.valueBool ?? '')
  }
  return fields
}

/** Who set a field of the delta read now. */
export function editorOf(delta: SolutionDelta, key: string): { id: number; name: string } | undefined {
  if (delta.deltaType === 'new') {
    return delta.fieldEditors.find((editor) => (editor.field === 'property' ? editor.propertyDefId === key : editor.field === key))?.lastEditedBy
  }
  const change = delta.changes.find((entry: SolutionDeltaChange) => (entry.field === 'property' ? entry.propertyDefId === key : entry.field === key))
  return change?.lastEditedBy ?? undefined
}

const isText = (key: string) => key === 'name' || key === 'description'

/** The properties of a write: a field that is no `name` or `description`. */
export function propertiesOf(values: Values, skipEmpty = false): { propertyDefId: string; value: string }[] {
  return Object.entries(values)
    .filter(([key, value]) => !isText(key) && value !== undefined && !(skipEmpty && value === ''))
    .map(([propertyDefId, value]) => ({ propertyDefId, value: value ?? '' }))
}

/** The body of a modification: the fields to write. */
export function modificationBody(values: Values): SolutionDeltaUpdate {
  return {
    ...(values.name !== undefined ? { name: values.name } : {}),
    ...(values.description !== undefined ? { description: values.description } : {}),
    properties: propertiesOf(values),
  }
}

/** The body of a capture of a modification. */
export function captureBody(entityId: number, values: Values): SolutionDeltaWrite {
  return { deltaType: 'modified', entityId, ...modificationBody(values) }
}

/** The content of a proposed entity, complete, as the dialog sends it: an empty description and empty values are left out. */
export function proposalBody(values: Values): { name: string; description?: string; properties: { propertyDefId: string; value: string }[] } {
  const description = values.description ?? ''
  return { name: values.name ?? '', ...(description.length > 0 ? { description } : {}), properties: propertiesOf(values, true) }
}
