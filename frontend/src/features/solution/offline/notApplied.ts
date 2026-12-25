import type { KeptChange, NotAppliedReason } from './changes'
import { fetchSolutionLandscapeEntity } from '../api/solutions'
import { fieldsOfEntity } from './fields'
import { failedOffline } from './detect'
import { mergeChange, type MergeOutcome } from './mergeChange'
import { entryOf } from './runner'
import type { SolutionOffline } from './solutionOffline'

// "Changes not applied" (US-169, design D5 of us-169-offline-solution-saving): the actions on an entry of the list.

export type EntryAction = 'apply' | 'edit' | 'discard'

/** Which actions an entry offers: the table of design D5. `edit` needs a dialog, so it is offered for proposals and modifications only. */
export function actionsOf(entry: Pick<KeptChange, 'reason' | 'action'>): EntryAction[] {
  switch (entry.reason) {
    case 'conflict':
    case 'removed':
      return ['apply', 'discard']
    case 'exists':
      return entry.action === 'propose' || entry.action === 'edit-proposal' ? ['edit', 'discard'] : ['discard']
    case 'rejected':
      return entry.action === 'propose' || entry.action === 'modify' || entry.action === 'edit-proposal' ? ['apply', 'edit', 'discard'] : ['apply', 'discard']
    case 'completed':
    default:
      return ['discard']
  }
}

export type ApplyResult = 'applied' | 'listed' | 'kept'

/**
 * "Apply": sends the change again with the current values shown as the base, so that now the own value wins, because the person has seen
 * the other one. A value changed again since stays in the list with the new current value; a change rejected again stays with the new
 * reason; without a connection the entry becomes a kept change with the current values as its base.
 */
export async function applyEntry(offline: SolutionOffline, solutionId: string, entry: KeptChange, fetchFn: typeof fetch | undefined, personId: number): Promise<ApplyResult> {
  let prepared: KeptChange = { ...entry, state: 'kept', reason: undefined, conflicts: undefined, message: undefined, person: undefined }
  const f: typeof fetch = (input, init) => (fetchFn ?? fetch)(input, init)
  try {
    if (entry.reason === 'removed') {
      // the delta is gone: the change is captured anew over the baseline as it is now
      if (entry.action === 'edit-proposal') prepared = { ...prepared, action: 'propose', deltaId: undefined, baseVersion: undefined, base: {}, own: { ...entry.base, ...entry.own } }
      else {
        const entity = await fetchSolutionLandscapeEntity(solutionId, entry.entityId!, f)
        prepared = { ...prepared, deltaId: undefined, baseVersion: undefined, base: fieldsOfEntity(entity) }
      }
    }
    const outcome: MergeOutcome = await mergeChange(prepared, { solutionId, personId, fetchFn: f })
    if (outcome.kind === 'done') {
      await offline.discard(solutionId, entry.id)
      return 'applied'
    }
    if (outcome.kind === 'listed') {
      await offline.update(solutionId, entry.id, (current) => entryOf({ ...current, base: prepared.base, own: prepared.own, action: prepared.action, deltaId: prepared.deltaId }, outcome))
      return 'listed'
    }
    if (outcome.kind === 'completed') {
      await offline.update(solutionId, entry.id, (current) => ({ ...current, reason: 'completed' as NotAppliedReason }))
      return 'listed'
    }
    if (outcome.kind === 'forbidden') {
      await offline.update(solutionId, entry.id, (current) => ({ ...current, reason: 'rejected' as NotAppliedReason, message: outcome.message }))
      return 'listed'
    }
  } catch (error) {
    if (!failedOffline(error)) throw error
  }
  // no connection (or the merge ended without a result): the entry is a kept change again
  await offline.update(solutionId, entry.id, () => prepared)
  return 'kept'
}
