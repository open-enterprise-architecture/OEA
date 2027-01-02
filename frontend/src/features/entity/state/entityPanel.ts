// The editing of the properties panel for an entity (US-174, design D1, D4, D5, D6 and D7 of us-174-edit-in-properties-panel): the
// inputs by field, the read of the details with the merge of what the person typed, the save to the repository (`patchEntity`) or to the
// delta of a solution, the messages at the field and the handle the selection and the logout ask. The component only shows it.
import { computed, nextTick, onBeforeUnmount, ref, type Ref } from 'vue'
import { useI18n } from 'vue-i18n'
import {
  fetchEntityDetails,
  fetchSolutionEntityDetails,
  patchEntity,
  type EntityDetails,
  type SolutionEntityDetails,
} from '../../../shared/api/entityDetails'
import { rateLimitMessage, type Rejection } from '../../../shared/api/problem'
import { useFieldMerge } from '../../../shared/editing/fieldMerge'
import type { Values } from '../../../shared/editing/merge'
import { differs, draftOf, dropDraft, keepDraft } from '../../../shared/editing/panelInputs'
import { backgroundFetch } from '../../../shared/live/backgroundFetch'
import { changedKeys as changedFingerprints } from '../../../shared/live/highlight'
import { emitLive } from '../../../shared/live/live'
import { useLiveView } from '../../../shared/live/useLiveView'
import { registerPanelInputs } from '../../../shared/workspace/unsaved'
import { session } from '../../../shared/state/session'
import { select, selectionKey, type EntitySelection } from '../../../shared/state/selection'
import { fetchMetatype, type PropertyMapping } from '../../metamodel/api/metamodel'
import { createSolutionDelta, fetchSolutionDelta, updateSolutionDelta, type SolutionDelta } from '../../solution/api/solutions'
import { fieldsOf, inputOf, messagesOf, patchOf, shownOf, writableField, type Messages } from './panelFields'
import type { MandatoryConnection } from './mandatoryConnections'
import { captureUpdate, modifiedUpdate, proposedUpdate } from './solutionAdapter'
import { cachedFetch } from '../../solution/offline/host'
import { failedOffline, keepsOffline } from '../../solution/offline/detect'
import { checkBeforeKeeping, keepChange, keepProblem, keptFor, notifySaved, proposalNameTaken } from '../../solution/offline/keeping'

/** What the panel holds of the details; the details of a solution have more. */
export type Loaded = EntityDetails & Partial<Pick<SolutionEntityDetails, 'lifecycle' | 'changedBy' | 'deltaId' | 'ownDelta' | 'solution'>>

export type PanelState = 'idle' | 'loading' | 'ready' | 'failed' | 'gone'

/** Attempts of one save in a row: a stale version is read and merged, then sent again (design D5). */
export const PANEL_SAVE_ATTEMPTS = 3

export interface EntityPanelOptions {
  subject: () => EntitySelection
  visible: () => boolean
  fetchFn: () => typeof fetch | undefined
  form: Ref<HTMLElement | undefined>
}

export function useEntityPanel(options: EntityPanelOptions) {
  const { t } = useI18n()
  const details = ref<Loaded>()
  const state = ref<PanelState>('idle')
  const mappings = ref<PropertyMapping[]>([])
  /** the mandatory connections of the type; the panel offers those the entity lacks (US-069) */
  const rules = ref<MandatoryConnection[]>([])
  const own = ref<Values>({})
  const messages = ref<Messages>({ fields: {} })
  const saving = ref(false)
  // the entity is deleted or left the solution while inputs exist: they stay, saving is off
  const goneMeanwhile = ref(false)
  const completedMeanwhile = ref(false)
  const staleNotice = ref(false)
  const nothingLeft = ref(false)
  const saved = ref(false)
  /** The change of this entity kept on the device and not transferred yet (US-169): it lies over what was read. */
  const keptChange = () => {
    const subject = options.subject()
    const found = subject.solution ? keptFor(subject.solution.id, { entityId: subject.entityId, deltaId: details.value?.ownDelta?.id ?? subject.deltaId }) : undefined
    return found?.action === 'modify' || found?.action === 'edit-proposal' ? found : undefined
  }
  const keptOffline = computed(() => details.value !== undefined && keptChange() !== undefined)
  const withKept = (values: Values): Values => ({ ...values, ...keptChange()?.own })
  let generation = 0
  let loadedKey: string | undefined
  let unmounted = false
  // the metamodel changed since the mappings were read, or their read failed
  let mappingsStale = false

  const key = computed(() => selectionKey(options.subject())!)
  const solution = computed(() => options.subject().solution)
  const proposed = computed(() => options.subject().deltaId !== undefined && options.subject().entityId === undefined)

  const merge = useFieldMerge({
    ownValues: () => ({ ...own.value }),
    setOwn: (values) => {
      own.value = { ...values }
    },
    form: options.form,
    texts: {
      conflicts: (count) => t('editing.announce.conflicts', { count }, count),
      updated: (count) => t('live.updatedFields', { count }, count),
    },
  })

  // ---- what may be changed ----

  const canEdit = computed(() => {
    const value = details.value
    if (!value || value.deleted || goneMeanwhile.value || completedMeanwhile.value) return false
    return value.nameWritable || value.fields.some((field) => field.writable)
  })
  const writable = (propertyDefId: string) => writableField(details.value, propertyDefId)
  const nameWritable = computed(() => details.value?.nameWritable === true)

  // ---- the inputs and their store ----

  const dirty = computed(() => differs(merge.baseValues.value, own.value))

  /** Keeps the inputs for the same person after a session end; called after every change. */
  function persist() {
    keepDraft({
      key: key.value,
      name: details.value?.name ?? options.subject().name,
      base: merge.currentBase(),
      own: { ...own.value },
      version: details.value?.version,
      extra: details.value?.ownDelta ? { ownDelta: details.value.ownDelta } : undefined,
    })
  }

  function setValue(field: string, value: string | undefined) {
    own.value = { ...own.value, [field]: value ?? '' }
    // typing clears the message at the field and the notice that was about another value
    if (messages.value.fields[field]) {
      const { [field]: _gone, ...rest } = messages.value.fields
      messages.value = { ...messages.value, fields: rest }
    }
    saved.value = false
    persist()
  }

  function discard() {
    own.value = { ...merge.currentBase() }
    merge.forgetNotices()
    messages.value = { fields: {} }
    staleNotice.value = false
    nothingLeft.value = false
    dropDraft(key.value)
    if (goneMeanwhile.value) {
      // only the inputs kept the form of the deleted entity
      goneMeanwhile.value = false
      details.value = undefined
      state.value = 'gone'
    }
  }

  // ---- reading ----

  function read(fetchFn?: typeof fetch) {
    const subject = options.subject()
    if (subject.solution) return fetchSolutionEntityDetails(subject.solution.id, subject, fetchFn)
    if (subject.entityId !== undefined) return fetchEntityDetails(subject.entityId, fetchFn)
    return undefined
  }

  function show(value: unknown): Loaded {
    const loaded = value as Partial<SolutionEntityDetails> & EntityDetails
    return { ...loaded, deleted: loaded.deleted ?? false, deletedAt: loaded.deletedAt ?? null, nameWritable: loaded.nameWritable ?? false, fields: loaded.fields ?? [] } as Loaded
  }

  /** The fields as the server holds them now; a field the person may not change any more keeps its value from the details. */
  function theirsOf(read: Loaded, base: Values): Values {
    const theirs = fieldsOf(read)
    for (const field of Object.keys(base)) {
      if (field in theirs) continue
      if (field === 'name') theirs.name = read.name
      else if (field === 'description') theirs.description = read.description
      else theirs[field] = inputOf(read.properties.find((value) => value.propertyDefId === field))
    }
    return theirs
  }

  function shownIn(field: string, read: Loaded): string | undefined {
    if (field === 'name') return read.name
    if (field === 'description') return read.description
    return shownOf(read.properties.find((value) => value.propertyDefId === field))
  }

  /** The reads of a solution answer from the cache of this window when the connection is lost (US-169, design D3). */
  const readFn = () => (options.subject().solution ? cachedFetch(options.fetchFn()) : options.fetchFn())

  /** The rules the person can fulfil here: none in a solution, which holds no connections, for a deleted entity or without `entity:write`. */
  function lacking(read: Loaded): string[] {
    if (solution.value || read.deleted || !session.me?.permissions.some((entry) => entry.permission === 'entity:write')) return []
    return read.missingConnections ?? []
  }
  const missingRules = computed(() => {
    const ids = details.value ? lacking(details.value) : []
    return rules.value.filter((rule) => ids.includes(rule.id))
  })

  async function loadMappings(read: Loaded) {
    // a package locks the values of an entity, not its connections
    const editable = read.nameWritable || read.fields.some((field) => field.writable)
    if (!editable && lacking(read).length === 0) return
    try {
      const metatype = await fetchMetatype(read.metatype.id, readFn())
      mappings.value = (editable ? (metatype.propertyMappings ?? []) : [])
        .filter((mapping) => mapping.state === undefined || mapping.state === 'active')
        .sort((a, b) => a.sortOrder - b.sortOrder)
      rules.value = metatype.mandatoryConnections ?? []
      mappingsStale = false
    } catch {
      // the inputs shown stay; without any the values show as text, and the next read tries again
      mappingsStale = true
    }
  }

  /** Reads the entity again after the panel added a connection: the inputs stay (US-069, design D6). */
  async function refresh() {
    await reloadInBackground().catch(() => undefined)
  }

  async function load() {
    const current = ++generation
    loadedKey = key.value
    // a new selection replaces the old content at once
    details.value = undefined
    mappings.value = []
    rules.value = []
    state.value = 'loading'
    own.value = {}
    merge.forget()
    messages.value = { fields: {} }
    goneMeanwhile.value = false
    completedMeanwhile.value = false
    saved.value = false
    const answer = read(readFn())
    const outcome = answer ? await answer : undefined
    if (current !== generation) return
    const draft = draftOf(key.value)
    if (!outcome || (!outcome.ok && outcome.rejection.status === 404)) {
      // nothing is left the inputs could be stored to
      dropDraft(key.value)
      state.value = 'gone'
      return
    }
    if (!outcome.ok) {
      state.value = 'failed'
      return
    }
    const loaded = show(outcome.value)
    await loadMappings(loaded)
    if (current !== generation) return
    details.value = loaded
    state.value = 'ready'
    const fields = fieldsOf(loaded)
    if (draft) {
      // the inputs of an earlier read of the same person: the next read merges them with what the server holds now
      merge.restore(draft.base, draft.own)
      merge.apply(withKept(theirsOf(loaded, draft.base)), (field) => ({ shown: shownIn(field, loaded) }))
    } else {
      // changes kept on this device lie over what was read (US-169, design D6)
      merge.adopt(withKept(fields))
    }
    persist()
  }

  function fingerprints(value: Loaded | undefined): Map<string, string> {
    const map = new Map<string, string>()
    if (value) {
      map.set('name', value.name)
      map.set('description', value.description)
      map.set('version', String(value.version))
      for (const property of value.properties) map.set(`property:${property.propertyName}`, JSON.stringify(property))
    }
    return map
  }

  /** Merges a newer read with the inputs: a read never replaces what the person typed. Synchronous after the answer. */
  function takeRead(value: Loaded, announceTo?: (count: number) => void) {
    const before = fingerprints(details.value)
    const first = details.value
    details.value = value
    state.value = 'ready'
    goneMeanwhile.value = false
    if (value.solution?.completed && !first?.solution?.completed && dirty.value) completedMeanwhile.value = true
    merge.apply(withKept(theirsOf(value, merge.currentBase())), (field) => ({ shown: shownIn(field, value) }))
    const changed = changedFingerprints(before, fingerprints(value))
    merge.highlight.mark(changed)
    if (changed.length > 0) announceTo?.(changed.length)
    persist()
  }

  async function reloadInBackground(): Promise<number> {
    const current = generation
    const answer = read(backgroundFetch(options.fetchFn()))
    const outcome = answer ? await answer : undefined
    if (current !== generation) return 1
    if (!outcome || (!outcome.ok && outcome.rejection.status === 404)) {
      // deleted, or no longer part of the solution: inputs stay with a message and saving is off
      if (dirty.value) goneMeanwhile.value = true
      else {
        details.value = undefined
        state.value = 'gone'
      }
      return 1
    }
    if (!outcome.ok) throw new Error('background read failed')
    await loadMappingsIfNeeded(show(outcome.value))
    if (current !== generation) return 1
    takeRead(show(outcome.value), (count) => merge.highlight.announce(t('live.updatedFields', { count }, count)))
    return 1
  }

  async function loadMappingsIfNeeded(read: Loaded) {
    if (mappings.value.length === 0 || mappingsStale) await loadMappings(read)
  }

  useLiveView({
    concerns(event) {
      const id = options.subject().entityId
      // a hidden panel remembers the hint and reads when it shows; nothing read yet means the first read is still to come
      if (loadedKey !== key.value) return false
      if (event.type === 'metamodel_updated') mappingsStale = true
      // a proposed entity has no ID: it changes with its solution (US-177)
      if (proposed.value) return event.type === 'changes' && solution.value !== undefined && (event.all || event.solutions.includes(solution.value.id))
      if (id === undefined) return false
      if (event.type === 'changes') {
        return event.all || event.entities.some((entity) => entity.id === id) || (solution.value !== undefined && event.solutions.includes(solution.value.id))
      }
      return event.type === 'metamodel_updated' || event.type === 'access_changed'
    },
    // a hidden panel and a running save read nothing; one read follows
    busy: () => !options.visible() || saving.value,
    reload: reloadInBackground,
  })

  // ---- saving ----

  const rejectionTexts = (rejection: Rejection) => ({
    forbidden: t('mainWindow.properties.edit.forbidden'),
    completed: solution.value ? t('mainWindow.properties.edit.completed') : t('mainWindow.properties.edit.conflict'),
    tooLarge: t('mainWindow.properties.edit.tooLarge'),
    failed: t('mainWindow.properties.edit.failed'),
    blocked: (names: string) => t('mainWindow.properties.edit.blocked', { solutions: names }),
    rateLimited: rateLimitMessage(rejection),
  })

  function showRejection(rejection: Rejection, sent: { propertyDefId: string }[]) {
    messages.value = messagesOf(rejection, sent, rejectionTexts(rejection))
    if (solution.value && rejection.status === 409 && rejection.problemType !== 'entity-blocked') completedMeanwhile.value = true
    void nextTick(() => focusFirstMessage())
  }

  function focusFirstMessage() {
    const order = ['name', 'description', ...mappings.value.map((mapping) => mapping.propertyDefinition.id)]
    const first = order.find((field) => messages.value.fields[field] !== undefined)
    if (first) options.form.value?.querySelector<HTMLElement>(`[data-field="${first}"] :is(input, textarea, button, [tabindex="0"])`)?.focus()
  }

  /** `stale`: the delta is not the one the panel read, so a change of someone else may not have been shown yet */
  type Sent = { ok: true; version: number; ownDelta?: SolutionDelta } | { ok: false; rejection: Rejection; sent: { propertyDefId: string }[] } | 'nothing' | 'stale'

  /** One send to the repository. */
  async function sendRepository(base: Values, snapshot: Values): Promise<Sent> {
    const subject = options.subject()
    const patch = patchOf(base, snapshot, writable, nameWritable.value)
    if (!patch || subject.entityId === undefined || !details.value) return 'nothing'
    const outcome = await patchEntity(subject.entityId, patch.body, details.value.version, options.fetchFn())
    return outcome.ok ? { ok: true, version: outcome.value.version } : { ok: false, rejection: outcome.rejection, sent: patch.sent }
  }

  /** One send to the solution: the delta is read again, its changes are laid over, the `If-Match` is the version of that read. */
  async function sendSolution(base: Values, snapshot: Values): Promise<Sent> {
    const subject = options.subject()
    const target = subject.solution!
    const own_ = details.value?.ownDelta
    const create = !own_ && !proposed.value
    if (create) {
      if (subject.entityId === undefined) return 'nothing'
      const { update, sent } = captureUpdate(base, snapshot, writable, nameWritable.value)
      if (update.name === undefined && update.description === undefined && (update.properties ?? []).length === 0) return 'nothing'
      const outcome = await createSolutionDelta(target.id, { deltaType: 'modified', entityId: subject.entityId, ...update }, options.fetchFn())
      return outcome.ok ? { ok: true, version: outcome.value.version, ownDelta: outcome.value } : { ok: false, rejection: outcome.rejection, sent }
    }
    const deltaId = proposed.value ? subject.deltaId! : own_!.id
    const fresh = await fetchSolutionDelta(target.id, deltaId, options.fetchFn())
    // the delta was removed: the entity may still be part of the solution, then the next attempt captures the change anew
    if (!fresh.ok) return fresh.rejection.status === 404 ? 'stale' : { ok: false, rejection: fresh.rejection, sent: [] }
    // changed since the panel read it: merge first, so that a conflict shows before it is overwritten
    if (own_ && fresh.value.version !== own_.version) return 'stale'
    const { update, sent } = proposed.value
      ? proposedUpdate(fresh.value, base, snapshot, writable, nameWritable.value)
      : modifiedUpdate(fresh.value, base, snapshot, writable, nameWritable.value)
    const outcome = await updateSolutionDelta(target.id, deltaId, update, fresh.value.version, options.fetchFn())
    return outcome.ok ? { ok: true, version: outcome.value.version, ownDelta: outcome.value } : { ok: false, rejection: outcome.rejection, sent }
  }

  /** Reads the details again after a stale version or a delta captured at the same moment, and merges. */
  async function readAndMerge(): Promise<'merged' | 'gone' | 'failed'> {
    const answer = read(options.fetchFn())
    const outcome = answer ? await answer : undefined
    if (unmounted) return 'failed'
    if (!outcome || (!outcome.ok && outcome.rejection.status === 404)) {
      goneMeanwhile.value = true
      return 'gone'
    }
    if (!outcome.ok) return 'failed'
    await loadMappingsIfNeeded(show(outcome.value))
    takeRead(show(outcome.value))
    return 'merged'
  }

  async function save(): Promise<boolean> {
    if (saving.value || !canEdit.value) return false
    messages.value = { fields: {} }
    staleNotice.value = false
    nothingLeft.value = false
    saved.value = false
    saving.value = true
    // what the person has seen when saving: only these notices may be overwritten without asking
    const unseen = merge.seen()
    let last: { base: Values; snapshot: Values } | undefined
    try {
      // a kept change of this entity waits for the merge: this save belongs to it, or the merge would overwrite it with the older value
      if (keptChange()) return await keepOffline(merge.currentBase(), { ...own.value })
      for (let attempt = 0; attempt < PANEL_SAVE_ATTEMPTS; attempt++) {
        const snapshot = { ...own.value }
        const base = merge.currentBase()
        last = { base, snapshot }
        const sent = await (solution.value ? sendSolution(base, snapshot) : sendRepository(base, snapshot))
        if (unmounted) return false
        if (sent === 'nothing') {
          // nothing differs from what is stored: the inputs are the stored state
          nothingLeft.value = true
          return false
        }
        if (sent !== 'stale' && sent.ok) {
          afterSave(base, snapshot, sent)
          if (solution.value) notifySaved()
          return true
        }
        const rejection = sent === 'stale' ? undefined : sent.rejection
        // no answer of the application, or the session ended: in a solution the change is kept on the device (US-169, design D1)
        if (solution.value && keepsOffline(rejection)) return await keepOffline(base, snapshot)
        const exists = rejection?.status === 422 && rejection.errors?.some((error) => error.code === 'DELTA_EXISTS')
        if (sent === 'stale' || rejection!.status === 412 || exists) {
          // changed meanwhile: read, merge (the own value wins) and send again
          const result = await readAndMerge()
          if (result === 'failed') {
            messages.value = { fields: {}, general: t('mainWindow.properties.edit.failed') }
            return false
          }
          if (result === 'gone' || unseen()) return false
          continue
        }
        if (rejection!.status === 404) {
          goneMeanwhile.value = true
          return false
        }
        showRejection(sent.rejection, sent.sent)
        return false
      }
      // still changed by others after the retries
      staleNotice.value = true
      return false
    } catch (error) {
      if (solution.value && last && failedOffline(error)) return await keepOffline(last.base, last.snapshot)
      messages.value = { fields: {}, general: t('common.backendUnreachable') }
      return false
    } finally {
      saving.value = false
    }
  }

  /**
   * Keeps the inputs of a solution on the device (US-169 AC1, design D1): checked locally first; the base is what the panel read, so the
   * merge finds what others saved meanwhile. A repository state keeps nothing.
   */
  async function keepOffline(base: Values, snapshot: Values): Promise<boolean> {
    const subject = options.subject()
    const target = subject.solution
    if (!target || !details.value) return false
    const mandatory = mappings.value
      .filter((mapping) => mapping.necessity === 'mandatory' && writable(mapping.propertyDefinition.id))
      .map((mapping) => ({ key: mapping.propertyDefinition.id, label: mapping.propertyDefinition.label ?? mapping.propertyDefinition.name }))
    const own_ = details.value.ownDelta
    const errors = checkBeforeKeeping({ base, own: snapshot, mandatory: proposed.value ? mandatory : [] })
    if (!errors.name && proposed.value && snapshot.name !== undefined && proposalNameTaken(target.id, details.value.metatype.id, snapshot.name, [], undefined) && snapshot.name !== base.name) errors.name = t('solutions.offline.check.exists')
    const { _: general, ...byField } = errors
    if (general || Object.keys(byField).length > 0) {
      messages.value = { fields: byField, general }
      void nextTick(() => focusFirstMessage())
      return false
    }
    const labels: Record<string, string> = { name: t('solutions.deltas.name'), description: t('solutions.deltas.description') }
    for (const mapping of mappings.value) labels[mapping.propertyDefinition.id] = mapping.propertyDefinition.label ?? mapping.propertyDefinition.name
    const outcome = await keepChange(target.id, {
      action: proposed.value ? 'edit-proposal' : 'modify',
      entityId: proposed.value ? undefined : subject.entityId,
      deltaId: proposed.value ? subject.deltaId : own_?.id,
      baseVersion: own_?.version,
      name: details.value.name,
      metatypeId: details.value.metatype.id,
      metatypeName: details.value.metatype.name,
      labels,
      base,
      own: snapshot,
    })
    if (outcome === undefined) {
      messages.value = { fields: {}, general: t('common.backendUnreachable') }
      return false
    }
    const problem = keepProblem(outcome)
    if (problem) {
      messages.value = { fields: {}, general: problem }
      return false
    }
    afterSave(base, snapshot, { version: details.value.version })
    return true
  }

  /** The save stored `snapshot`: it is the new base; what was typed meanwhile stays an input. */
  function afterSave(base: Values, snapshot: Values, sent: { version: number; ownDelta?: SolutionDelta }) {
    const stored: Values = { ...base }
    // a field the person may not change any more was not sent: it stays an input until it is discarded
    const wasSent = (field: string) => (field === 'name' || field === 'description' ? nameWritable.value : writable(field))
    for (const field of changedKeys(base, snapshot)) if (wasSent(field)) stored[field] = snapshot[field] ?? ''
    merge.rebase(stored)
    if (details.value) {
      if (solution.value) {
        if (sent.ownDelta) details.value = { ...details.value, ownDelta: { id: sent.ownDelta.id, version: sent.ownDelta.version, deltaType: sent.ownDelta.deltaType } }
      } else {
        details.value = { ...details.value, version: sent.version }
      }
    }
    saved.value = true
    persist()
    const subject = options.subject()
    // the name in tabs and the explorer follows
    if (stored.name !== undefined && stored.name !== subject.name) select({ ...subject, name: stored.name })
    announce(subject)
  }

  /** The views of the writer read at once and not only with the next hint of the stream (design D9). */
  function announce(subject: EntitySelection) {
    emitLive({
      type: 'changes',
      entities: subject.entityId !== undefined && !solution.value ? [{ id: subject.entityId, metatypeId: details.value?.metatype.id ?? '' }] : [],
      catalogs: [],
      dashboards: [],
      solutions: solution.value ? [solution.value.id] : [],
      all: false,
    })
  }

  function changedKeys(base: Values, snapshot: Values): string[] {
    return [...new Set([...Object.keys(base), ...Object.keys(snapshot)])].filter((field) => (base[field] ?? '') !== (snapshot[field] ?? ''))
  }

  // ---- what the selection and the logout ask ----

  const off = registerPanelInputs({
    key: () => key.value,
    label: () => details.value?.name ?? options.subject().name,
    // the inputs of an earlier read count also before the panel has read again
    dirty: () => differs(merge.currentBase(), own.value) || (state.value !== 'ready' && draftOf(key.value) !== undefined),
    save,
    discard,
  })
  onBeforeUnmount(() => {
    unmounted = true
    off()
  })

  /** The fields that hold an input the person changed but may not change any more (design D5). */
  const lostWritable = computed(() => {
    const result = new Set<string>()
    for (const field of changedKeys(merge.baseValues.value, own.value)) {
      if (field === 'name' || field === 'description') {
        if (!nameWritable.value) result.add(field)
      } else if (!writable(field)) result.add(field)
    }
    return result
  })

  return {
    details,
    state,
    mappings,
    own,
    messages,
    saving,
    saved,
    keptOffline,
    dirty,
    canEdit,
    goneMeanwhile,
    completedMeanwhile,
    staleNotice,
    nothingLeft,
    lostWritable,
    notices: merge.notices,
    announcement: merge.announcement,
    highlight: merge.highlight,
    key,
    solution,
    proposed,
    writable,
    nameWritable,
    setValue,
    takeOver: (field: string) => {
      merge.takeOver(field)
      persist()
    },
    dismiss: merge.dismiss,
    save,
    discard,
    load,
    refresh,
    missingRules,
    loadedKey: () => loadedKey,
  }
}
