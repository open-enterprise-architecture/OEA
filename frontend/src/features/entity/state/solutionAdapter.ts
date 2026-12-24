// The target "solution" of the properties panel (US-174 AC2, design D4 of us-174-edit-in-properties-panel): what a save sends to the
// deltas of a solution. The changes the delta already holds stay; the changed fields are laid over them; a field set back to the
// value recorded before stays out; a value the caller may not read and a change the caller may not write are left out and never
// guessed, the server keeps them. Pure; the `If-Match` of the update is the version of the same delta read the changes come from.
import type { Values } from '../../../shared/editing/merge'
import type { SolutionDelta, SolutionDeltaChange, SolutionDeltaUpdate, SolutionDeltaValue } from '../../solution/api/solutions'
import { asInput, display } from '../../solution/state/deltaEditing'
import { changedKeys, inputOf } from './panelFields'

/** The fields of a delta `modified` as the inputs hold them: the changes the caller may read; a hidden value is never part of it. */
export function deltaFields(delta: SolutionDelta): Values {
  const fields: Values = {}
  for (const change of delta.changes) {
    if (change.redacted) continue
    const key = keyOf(change)
    if (key === undefined) continue
    fields[key] = valueOf(change.after, change)
  }
  return fields
}

function keyOf(change: SolutionDeltaChange): string | undefined {
  if (change.field === 'name' || change.field === 'description') return change.field
  return change.propertyDefId ?? undefined
}

function valueOf(value: SolutionDeltaValue | null | undefined, change: SolutionDeltaChange): string {
  return change.field === 'property' ? asInput(value) : (display(value) ?? '')
}

/** The update of a delta `modified`: the changes it holds (those the caller may write) with the changed fields laid over. */
export interface Update {
  update: SolutionDeltaUpdate
  /** the property written at index `i` of the request, for the messages of a 422 */
  sent: { propertyDefId: string }[]
}

export function modifiedUpdate(fresh: SolutionDelta, base: Values, own: Values, writable: (propertyDefId: string) => boolean, nameWritable: boolean): Update {
  const final: Values = {}
  const before: Values = {}
  for (const change of fresh.changes) {
    if (change.redacted) continue
    const key = keyOf(change)
    if (key === undefined) continue
    // a change the caller may not write stays in the delta when it is not sent
    if (change.field === 'property' ? !writable(key) : !nameWritable) continue
    final[key] = valueOf(change.after, change)
    before[key] = valueOf(change.before, change)
  }
  for (const key of changedKeys(base, own)) {
    const allowed = key === 'name' || key === 'description' ? nameWritable : writable(key)
    if (allowed) final[key] = own[key] ?? ''
  }
  // a field set back to the value recorded before is no change
  for (const key of Object.keys(final)) {
    if (key in before && (before[key] ?? '') === (final[key] ?? '')) delete final[key]
  }
  return built(final)
}

/** The state of a capture: the changed fields only. */
export function captureUpdate(base: Values, own: Values, writable: (propertyDefId: string) => boolean, nameWritable: boolean): Update {
  const final: Values = {}
  for (const key of changedKeys(base, own)) {
    const allowed = key === 'name' || key === 'description' ? nameWritable : writable(key)
    if (allowed) final[key] = own[key] ?? ''
  }
  return built(final)
}

/**
 * The update of a delta `new`: sent complete, as the dialog sends it. The values the caller may read stay as they are, the changed
 * fields are laid over, a value that is empty is left out; a value the caller may not read is never sent.
 */
export function proposedUpdate(fresh: SolutionDelta, base: Values, own: Values, writable: (propertyDefId: string) => boolean, nameWritable: boolean): Update {
  const final: Values = { name: fresh.name, description: fresh.description ?? '' }
  for (const value of fresh.properties) {
    if (!value.redacted) final[value.propertyDefId] = inputOf(value)
  }
  for (const key of changedKeys(base, own)) {
    const allowed = key === 'name' || key === 'description' ? nameWritable : writable(key)
    if (allowed) final[key] = own[key] ?? ''
  }
  const properties = Object.entries(final)
    .filter(([key, value]) => key !== 'name' && key !== 'description' && value !== '')
    .map(([propertyDefId, value]) => ({ propertyDefId, value: value ?? '' }))
  const description = final.description ?? ''
  return {
    update: { name: final.name ?? fresh.name, ...(description.length > 0 ? { description } : {}), properties },
    sent: properties.map(({ propertyDefId }) => ({ propertyDefId })),
  }
}

function built(final: Values): Update {
  const properties = Object.entries(final)
    .filter(([key]) => key !== 'name' && key !== 'description')
    .map(([propertyDefId, value]) => ({ propertyDefId, value: value ?? '' }))
  return {
    update: {
      ...(final.name !== undefined ? { name: final.name } : {}),
      ...(final.description !== undefined ? { description: final.description } : {}),
      properties,
    },
    sent: properties.map(({ propertyDefId }) => ({ propertyDefId })),
  }
}
