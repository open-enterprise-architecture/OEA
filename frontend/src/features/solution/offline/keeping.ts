import { i18n } from '../../../i18n'
import type { SolutionDelta } from '../api/solutions'
import { fieldsOfDelta } from './fields'
import { differingKeys, MAX_CHANGES, type ChangeInput, type KeptChange, type Values } from './changes'
import { currentOffline, currentRunner, mayKeep, notifySaved } from './host'
import type { KeepOutcome } from './solutionOffline'

// What the dialogs, the panel and the page do to keep a change (US-169, design D1 and D2 of us-169-offline-solution-saving).

export const NAME_MAX = 255
export const DESCRIPTION_MAX = 2000

const t = (key: string, named?: Record<string, unknown>) => i18n.global.t(key, named ?? {}) as string

/** The messages of the checks before a change is kept, by field (`name`, `description` or the ID of a property definition); empty when it passes. */
export function checkBeforeKeeping(input: { base: Values; own: Values; requireName?: boolean; mandatory?: { key: string; label: string }[]; allowEmpty?: boolean }): Record<string, string> {
  const errors: Record<string, string> = {}
  const name = input.own.name
  if (name !== undefined && name.trim().length === 0) errors.name = t('solutions.offline.check.nameBlank')
  else if (name !== undefined && name.length > NAME_MAX) errors.name = t('solutions.offline.check.nameTooLong', { max: NAME_MAX })
  else if (input.requireName && name === undefined) errors.name = t('solutions.offline.check.nameBlank')
  const description = input.own.description
  if (description !== undefined && description.length > DESCRIPTION_MAX) errors.description = t('solutions.offline.check.descriptionTooLong', { max: DESCRIPTION_MAX })
  for (const field of input.mandatory ?? []) {
    if ((input.own[field.key] ?? '').trim().length === 0) errors[field.key] = t('solutions.offline.check.mandatory', { property: field.label })
  }
  if (Object.keys(errors).length === 0 && !input.allowEmpty && differingKeys(input.base, input.own).length === 0) errors._ = t('solutions.offline.check.nothingChanged')
  return errors
}

/** Whether a proposed entity of the same metatype with the name (regardless of case) is loaded or kept. */
export function proposalNameTaken(solutionId: string, metatypeId: string, name: string, deltas: SolutionDelta[], exceptChangeId?: string): boolean {
  const wanted = name.trim().toLowerCase()
  const loaded = deltas.some((delta) => delta.deltaType === 'new' && delta.metatypeId === metatypeId && delta.name.trim().toLowerCase() === wanted)
  const kept = (currentOffline()?.changesOf(solutionId) ?? []).some(
    (change) => change.id !== exceptChangeId && change.action === 'propose' && change.metatypeId === metatypeId && (change.own.name ?? '').trim().toLowerCase() === wanted,
  )
  return loaded || kept
}

/** The notice for a save that could not be kept; undefined when the change is kept (on the device or in memory). */
export function keepProblem(outcome: KeepOutcome): string | undefined {
  if (outcome === 'limit') return t('solutions.offline.limit', { limit: MAX_CHANGES })
  if (outcome === 'failed') return t('solutions.offline.cannotKeep')
  return undefined
}

/** Keeps a change if the person may; undefined when they may not (no `solution:write`, no person). */
export async function keepChange(solutionId: string, input: ChangeInput): Promise<KeepOutcome | undefined> {
  if (!mayKeep()) return undefined
  // a target kept already may wait for the merge only, so it is tried at once; otherwise the connection was lost just now
  const known = keptFor(solutionId, input) !== undefined
  const outcome = await currentOffline()?.keep(solutionId, input)
  if (outcome === 'kept' || outcome === 'memory') {
    if (known) currentRunner()?.trigger()
    else currentRunner()?.schedule()
  }
  return outcome
}

export { notifySaved }

/** The kept change that targets an entity or a delta of the solution, if any. */
export function keptFor(solutionId: string, target: { entityId?: number | null; deltaId?: string | null }): KeptChange | undefined {
  return (currentOffline()?.changesOf(solutionId) ?? []).find(
    (change) => change.state === 'kept' && ((target.deltaId && change.deltaId === target.deltaId) || (target.entityId != null && change.entityId === target.entityId && change.action !== 'propose')),
  )
}

/** The base of a removal or an edit of a delta read: its fields and version. */
export function baseOfDelta(delta: SolutionDelta): { base: Values; baseVersion: number } {
  return { base: fieldsOfDelta(delta), baseVersion: delta.version }
}
