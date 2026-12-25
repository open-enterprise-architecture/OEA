// The merge of one kept change (US-169, design D4 of us-169-offline-solution-saving), without a user interface. The rule is "what was
// saved online wins, per attribute": an attribute only the person changed is applied, one only others changed follows them, one both
// changed to the same value is done, and one both changed to different values is a conflict that goes to "Changes not applied" - unless
// the person who saved the other value is the person themselves (another device): then the own value applies, as in a diagram.
import { RequestRejected, type Rejection } from '../../../shared/api/problem'
import {
  createSolutionDelta,
  deleteSolutionDelta,
  fetchSolutionDelta,
  fetchSolutionLandscapeEntity,
  updateSolutionDelta,
  type SolutionDelta,
  type SolutionLandscapeEntity,
} from '../api/solutions'
import { differingKeys, type FieldConflict, type KeptChange, type NotAppliedReason, type Values } from './changes'
import { captureBody, editorOf, fieldsOfDelta, fieldsOfEntity, modificationBody, proposalBody } from './fields'

/** Attempts of one change against a delta that changes meanwhile (412), then it stays kept for the next run. */
export const MERGE_ATTEMPTS = 3

export interface Editor {
  id: number
  name: string
}

export interface Plan {
  /** the fields to write: the own value of every attribute that is not lost to another person */
  send: Values
  conflicts: FieldConflict[]
}

/**
 * The plan of a change against the state of the server now (pure). `base` is what the person last read, `own` what they saved, `theirs` what
 * the server holds now; `hidden` are the keys of values the person may not read (never compared or sent: listed without the current value).
 */
export function planFields(base: Values, own: Values, theirs: Values, editor: (key: string) => Editor | undefined, personId: number, hidden: ReadonlySet<string> = new Set()): Plan {
  const send: Values = {}
  const conflicts: FieldConflict[] = []
  for (const key of differingKeys(base, own)) {
    const mine = own[key]
    if (hidden.has(key)) {
      conflicts.push({ key, mine })
      continue
    }
    const current = theirs[key]
    const before = base[key]
    if ((current ?? '') === (before ?? '')) {
      send[key] = mine
    } else if ((current ?? '') === mine) {
      // both changed it to the same value: done
    } else {
      const by = editor(key)
      if (by && by.id === personId) send[key] = mine
      else conflicts.push({ key, mine, theirs: current, person: by?.name })
    }
  }
  return { send, conflicts }
}

/** What the merge of one change came to. */
export type MergeOutcome =
  /** applied, or counted as done; `base` is the state of the delta now, for a target the person saved again meanwhile */
  | { kind: 'done'; base?: Values; baseVersion?: number; deltaId?: string }
  /** attributes or the whole change go to the list; `wrote` is set when the rest was saved */
  | { kind: 'listed'; reason: NotAppliedReason; person?: string; message?: string; conflicts?: FieldConflict[]; current?: Values; baseVersion?: number; deltaId?: string; wrote?: boolean }
  /** the solution was completed: every change of the solution is listed */
  | { kind: 'completed' }
  /** the change stays kept for the next run (the delta changed 3 times, or the server failed) */
  | { kind: 'again' }
  /** nothing of the application answers, or the session ended (401) */
  | { kind: 'offline'; status: number }
  /** 403: the runner reads `/me` to tell a lost permission from a value the person may not write */
  | { kind: 'forbidden'; message?: string }
  /** 429: wait */
  | { kind: 'wait'; seconds: number }

export interface MergeContext {
  solutionId: string
  personId: number
  fetchFn: typeof fetch
}

/** The message of a rejection of the server. */
export function messageOf(rejection: Rejection): string | undefined {
  return rejection.errors?.[0]?.message ?? rejection.detail
}

const existsOf = (rejection: Rejection) => rejection.status === 422 && rejection.errors?.some((error) => error.code === 'DELTA_EXISTS') === true

/** How a rejection of a read or write ends the merge of a change. */
export function classify(rejection: Rejection): MergeOutcome {
  if (rejection.status === 401 || ((rejection.status === 502 || rejection.status === 503 || rejection.status === 504) && rejection.problemType === 'unknown')) return { kind: 'offline', status: rejection.status }
  if (rejection.status === 429) return { kind: 'wait', seconds: rejection.retryAfterSeconds ?? 60 }
  if (rejection.status === 403) return { kind: 'forbidden', message: messageOf(rejection) }
  if (rejection.status === 409 && rejection.problemType === 'solution-completed') return { kind: 'completed' }
  if (rejection.status >= 500) return { kind: 'again' }
  return { kind: 'listed', reason: 'rejected', message: messageOf(rejection) ?? rejection.problemType }
}

/** A result of a read that may reject: the value, or the rejection (a thrown rejection is caught; a lost connection is thrown on). */
async function reading<T>(work: () => Promise<{ ok: true; value: T } | { ok: false; rejection: Rejection }> | Promise<T>): Promise<{ ok: true; value: T } | { ok: false; rejection: Rejection }> {
  try {
    const result = (await work()) as { ok?: boolean; value?: T; rejection?: Rejection }
    if (typeof result === 'object' && result !== null && 'ok' in result && typeof result.ok === 'boolean') return result as { ok: true; value: T } | { ok: false; rejection: Rejection }
    return { ok: true, value: result as T }
  } catch (error) {
    if (error instanceof RequestRejected) return { ok: false, rejection: error.rejection }
    throw error
  }
}

function hiddenKeys(delta: SolutionDelta): Set<string> {
  const hidden = new Set<string>()
  for (const change of delta.changes) if (change.redacted && change.propertyDefId) hidden.add(change.propertyDefId)
  for (const value of delta.properties) if (value.redacted) hidden.add(value.propertyDefId)
  return hidden
}

/** The listed outcome of a plan with conflicts: the own values of the conflicts, the current values as the new base. */
function listConflicts(plan: Plan, theirs: Values, version: number | undefined, deltaId: string | undefined, wrote: boolean): MergeOutcome {
  const person = plan.conflicts.find((conflict) => conflict.person)?.person
  return { kind: 'listed', reason: 'conflict', person, conflicts: plan.conflicts, current: theirs, baseVersion: version, deltaId, wrote }
}

/** The baseline of an entity: the values a delta `modified` does not hold are as they are there. */
interface Baseline {
  values: Values
  hidden: Set<string>
}

function baselineOf(entity: SolutionLandscapeEntity): Baseline {
  return { values: fieldsOfEntity(entity), hidden: new Set(entity.properties.filter((value) => value.redacted).map((value) => value.propertyDefId)) }
}

/** Merges a change that edits a delta (a modification or a proposed entity) against the delta read now. */
async function mergeIntoDelta(change: KeptChange, deltaId: string, ctx: MergeContext, known?: Baseline): Promise<MergeOutcome> {
  let baseline = known
  for (let attempt = 0; attempt < MERGE_ATTEMPTS; attempt++) {
    const read = await reading(() => fetchSolutionDelta(ctx.solutionId, deltaId, ctx.fetchFn))
    if (!read.ok) return read.rejection.status === 404 ? { kind: 'listed', reason: 'removed' } : classify(read.rejection)
    const delta = read.value
    const expected = change.action === 'edit-proposal' ? 'new' : 'modified'
    if (delta.deltaType !== expected) return { kind: 'listed', reason: 'removed' }
    const theirs = fieldsOfDelta(delta)
    const hidden = hiddenKeys(delta)
    if (change.action === 'modify') {
      // an attribute the delta does not hold is as in the baseline: the panel read it there, or someone took it out of the delta
      const missing = differingKeys(change.base, change.own).filter((key) => change.base[key] !== undefined && !(key in theirs) && !hidden.has(key))
      const entityId = delta.entityId ?? change.entityId
      if (missing.length > 0 && !baseline && entityId !== undefined) {
        const entity = await reading(() => fetchSolutionLandscapeEntity(ctx.solutionId, entityId, ctx.fetchFn))
        if (!entity.ok) return entity.rejection.status === 404 ? { kind: 'listed', reason: 'removed' } : classify(entity.rejection)
        baseline = baselineOf(entity.value)
      }
      for (const key of missing) {
        if (baseline?.hidden.has(key)) hidden.add(key)
        else theirs[key] = baseline?.values[key]
      }
    }
    const plan = planFields(change.base, change.own, theirs, (key) => editorOf(delta, key), ctx.personId, hidden)
    if (Object.keys(plan.send).length === 0) {
      return plan.conflicts.length > 0 ? listConflicts(plan, theirs, delta.version, delta.id, false) : { kind: 'done', base: theirs, baseVersion: delta.version, deltaId: delta.id }
    }
    const body = change.action === 'edit-proposal' ? proposalBody({ ...theirs, ...plan.send }) : modificationBody(plan.send)
    const written = await reading(() => updateSolutionDelta(ctx.solutionId, delta.id, body, delta.version, ctx.fetchFn))
    if (written.ok) {
      const now = fieldsOfDelta(written.value)
      return plan.conflicts.length > 0 ? listConflicts(plan, { ...theirs, ...now }, written.value.version, delta.id, true) : { kind: 'done', base: now, baseVersion: written.value.version, deltaId: delta.id }
    }
    if (written.rejection.status === 412) continue
    return classify(written.rejection)
  }
  return { kind: 'again' }
}

/** A modification without a delta: the baseline is read first and compared with what the person read. */
async function mergeFromBaseline(change: KeptChange, ctx: MergeContext): Promise<MergeOutcome> {
  const entityId = change.entityId!
  const read = await reading(() => fetchSolutionLandscapeEntity(ctx.solutionId, entityId, ctx.fetchFn))
  if (!read.ok) return read.rejection.status === 404 ? { kind: 'listed', reason: 'removed' } : classify(read.rejection)
  const baseline = baselineOf(read.value)
  const theirs = baseline.values
  // the person who changed the repository meanwhile is not known
  const plan = planFields(change.base, change.own, theirs, () => undefined, ctx.personId, baseline.hidden)
  if (Object.keys(plan.send).length === 0) return plan.conflicts.length > 0 ? listConflicts(plan, theirs, undefined, undefined, false) : { kind: 'done' }
  const created = await reading(() => createSolutionDelta(ctx.solutionId, captureBody(entityId, plan.send), ctx.fetchFn))
  if (created.ok) {
    const now = fieldsOfDelta(created.value)
    return plan.conflicts.length > 0 ? listConflicts(plan, theirs, created.value.version, created.value.id, true) : { kind: 'done', base: now, baseVersion: created.value.version, deltaId: created.value.id }
  }
  if (existsOf(created.rejection) && created.rejection.deltaId) return mergeIntoDelta(change, created.rejection.deltaId, ctx, baseline)
  return classify(created.rejection)
}

async function mergePropose(change: KeptChange, ctx: MergeContext): Promise<MergeOutcome> {
  const body = proposalBody(change.own)
  const created = await reading(() => createSolutionDelta(ctx.solutionId, { deltaType: 'new', metatypeId: change.metatypeId, ...body }, ctx.fetchFn))
  if (created.ok) return { kind: 'done', base: fieldsOfDelta(created.value), baseVersion: created.value.version, deltaId: created.value.id }
  const rejection = created.rejection
  if (!existsOf(rejection)) return classify(rejection)
  // an answer lost: the proposal is there with the own values
  const existing = rejection.deltaId ? await reading(() => fetchSolutionDelta(ctx.solutionId, rejection.deltaId!, ctx.fetchFn)) : undefined
  if (existing?.ok) {
    const fields = fieldsOfDelta(existing.value)
    const own = proposalValues(change.own)
    const same = existing.value.createdBy.id === ctx.personId && [...new Set([...Object.keys(fields), ...Object.keys(own)])].every((key) => (fields[key] ?? '') === (own[key] ?? ''))
    if (same) return { kind: 'done', base: fields, baseVersion: existing.value.version, deltaId: existing.value.id }
    return { kind: 'listed', reason: 'exists', person: existing.value.createdBy.name, message: messageOf(rejection) }
  }
  if (existing && !existing.ok && existing.rejection.status !== 404) return classify(existing.rejection)
  return { kind: 'listed', reason: 'exists', message: messageOf(rejection) }
}

/** The fields of a proposal as the server stores them: no empty description or value. */
function proposalValues(own: Values): Values {
  const fields: Values = {}
  for (const [key, value] of Object.entries(own)) if (value !== undefined && value !== '') fields[key] = value
  return fields
}

async function mergeRetire(change: KeptChange, ctx: MergeContext): Promise<MergeOutcome> {
  const created = await reading(() => createSolutionDelta(ctx.solutionId, { deltaType: 'retiring', entityId: change.entityId! }, ctx.fetchFn))
  if (created.ok) return { kind: 'done', deltaId: created.value.id, baseVersion: created.value.version }
  const rejection = created.rejection
  if (!existsOf(rejection)) return classify(rejection)
  const existing = rejection.deltaId ? await reading(() => fetchSolutionDelta(ctx.solutionId, rejection.deltaId!, ctx.fetchFn)) : undefined
  if (existing?.ok && existing.value.deltaType === 'retiring') return { kind: 'done' }
  return { kind: 'listed', reason: 'exists', person: existing?.ok ? existing.value.createdBy.name : undefined, message: messageOf(rejection) }
}

/** A removal is carried out only if no other person edited the delta since; a delta gone already counts as done. */
async function mergeRemove(change: KeptChange, ctx: MergeContext): Promise<MergeOutcome> {
  let version = change.baseVersion ?? 0
  for (let attempt = 0; attempt < MERGE_ATTEMPTS; attempt++) {
    const removed = await deleteSolutionDelta(ctx.solutionId, change.deltaId!, version, ctx.fetchFn)
    if (removed.ok) return { kind: 'done' }
    if (removed.rejection.status === 404) return { kind: 'done' }
    if (removed.rejection.status !== 412) return classify(removed.rejection)
    const read = await reading(() => fetchSolutionDelta(ctx.solutionId, change.deltaId!, ctx.fetchFn))
    if (!read.ok) return read.rejection.status === 404 ? { kind: 'done' } : classify(read.rejection)
    const fields = fieldsOfDelta(read.value)
    const keys = new Set([...Object.keys(fields), ...Object.keys(change.base)])
    const others: FieldConflict[] = []
    for (const key of keys) {
      if ((fields[key] ?? '') === (change.base[key] ?? '')) continue
      const by = editorOf(read.value, key)
      if (!by || by.id !== ctx.personId) others.push({ key, mine: undefined, theirs: fields[key], person: by?.name })
    }
    if (others.length > 0) {
      return { kind: 'listed', reason: 'conflict', person: others.find((other) => other.person)?.person, conflicts: others, current: fields, baseVersion: read.value.version, deltaId: change.deltaId }
    }
    version = read.value.version
  }
  return { kind: 'again' }
}

/** Merges one change into the state of the server now. The caller handles the outcome (deleting the record, listing, waiting). */
export function mergeChange(change: KeptChange, ctx: MergeContext): Promise<MergeOutcome> {
  switch (change.action) {
    case 'propose':
      return mergePropose(change, ctx)
    case 'retire':
      return mergeRetire(change, ctx)
    case 'remove':
      return mergeRemove(change, ctx)
    case 'edit-proposal':
      return mergeIntoDelta(change, change.deltaId!, ctx)
    case 'modify':
      return change.deltaId ? mergeIntoDelta(change, change.deltaId, ctx) : mergeFromBaseline(change, ctx)
  }
}
