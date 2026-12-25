// The changes of a solution kept on the device (US-169, design D2 and D5 of us-169-offline-solution-saving): what the person saved without
// a connection, and what the merge could not apply. A change is one target of one solution; fields are keyed `name`, `description` or the
// ID of a property definition, the form `shared/editing/merge.ts` and the dialogs use.
import type { Values } from '../../../shared/editing/merge'

export type { Values }

/** What the change does: edit a modification (existing delta or not), propose an entity, edit a proposal, retire an entity, remove a delta. */
export type ChangeAction = 'modify' | 'propose' | 'edit-proposal' | 'retire' | 'remove'

/** Why a change is listed as not applied (design D5). `rejected`: the server answered 422, 403 or 409 `entity-blocked`. */
export type NotAppliedReason = 'conflict' | 'removed' | 'exists' | 'rejected' | 'completed'

/** One attribute both sides changed: the own value, the value of the server now and the person who saved it (unknown: none). */
export interface FieldConflict {
  key: string
  mine?: string
  theirs?: string
  /** the person who saved the other value; undefined when unknown */
  person?: string
}

/** The decrypted content of a record. */
export interface KeptChange {
  id: string
  action: ChangeAction
  entityId?: number
  deltaId?: string
  /** the name and metatype for the display */
  name: string
  metatypeId?: string
  metatypeName?: string
  /** the labels of the fields, for the list offline */
  labels: Record<string, string>
  createdAt: number
  /** grows with every save of the target */
  revision: number
  /** the fields and the version of the delta as last read; for a modification without a delta the values of the baseline */
  base: Values
  baseVersion?: number
  /** the fields as the person saved them */
  own: Values
  state: 'kept' | 'not-applied'
  reason?: NotAppliedReason
  /** the person who saved the other value; undefined when unknown */
  person?: string
  /** the message of the server for a rejection */
  message?: string
  conflicts?: FieldConflict[]
}

/** A change the dialogs, the panel or the page hand over; the keeper adds ID, time and revision. */
export type ChangeInput = Pick<KeptChange, 'action' | 'name' | 'base' | 'own'> &
  Partial<Pick<KeptChange, 'entityId' | 'deltaId' | 'metatypeId' | 'metatypeName' | 'labels' | 'baseVersion'>> & {
    /** replaces this kept change (a kept proposal edited in its dialog) */
    changeId?: string
  }

/** The records of one person and solution at most (as in a diagram, US-164). */
export const MAX_CHANGES = 5000

/** The target of a change: the delta, else the entity, else (a proposal not sent) the change itself. */
export function targetOf(change: Pick<KeptChange, 'action' | 'entityId' | 'deltaId' | 'id'>): string {
  if (change.deltaId) return `delta:${change.deltaId}`
  if (change.entityId !== undefined) return `entity:${change.entityId}`
  return `change:${change.id}`
}

/** The fields the person set to another value than the base holds; a field without an own value is no part of the change. */
export function differingKeys(base: Values, own: Values): string[] {
  return Object.keys(own).filter((key) => own[key] !== undefined && (base[key] ?? '') !== own[key])
}
