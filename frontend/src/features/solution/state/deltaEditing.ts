// The concurrent editing of a delta in a dialog (US-168 AC4, AC5; US-177 AC6; design D6 of us-168-presence-and-concurrent-editing
// and of us-177-edit-proposed-entity): while the dialog is open the delta is read again on a hint of the stream and merged field
// by field with what the person typed (deltaMerge.ts); a field both changed keeps the own value and shows a notice with "Take
// over" and "Keep mine"; a save refused as stale (412) reads the delta, merges and sends again, three attempts in all. It stops
// when the merge finds a conflict the person has not seen: the notice shows first, and the next save stores the own value.
// The dialogs "Modify entity" and "Edit proposed entity" use it; each supplies how a delta becomes fields, who edited a field
// and when a read delta no longer fits. US-174 (the properties panel) uses the same module.
import { onBeforeUnmount, ref, type Ref } from 'vue'
import { useI18n } from 'vue-i18n'
import { enumLabel } from '../../../i18n/labels'
import type { Rejection } from '../../../shared/api/problem'
import { backgroundFetch } from '../../../shared/live/backgroundFetch'
import { RetryLater, useLiveView } from '../../../shared/live/useLiveView'
import { fetchSolutionDelta, type SolutionDelta, type SolutionDeltaValue } from '../api/solutions'
import { useFieldMerge, type Notice } from '../../../shared/editing/fieldMerge'
import type { Values } from '../../../shared/editing/merge'

/** Attempts of one save in a row before the notice for a changed delta shows (design D6). */
export const SAVE_ATTEMPTS = 3

export type { Notice }

/** What a delta read again means for the dialog: it fits, it is another kind of delta, or it went live. */
export type Fit = 'fits' | 'other' | 'completed'

/** The result of reading the delta again; `merged` after a newer state was applied. */
export type ReadResult = 'merged' | 'gone' | 'stale' | 'failed' | 'other' | 'completed'

/** The shown form of a value of a delta: the name of a reference, else its text. */
export function display(value: SolutionDeltaValue | null | undefined): string | undefined {
  if (!value) return undefined
  const shown = value.valueRef?.name ?? value.valueText ?? value.valueEnum ?? value.valueDate ?? value.valueInt ?? value.valueBool
  return shown === undefined || shown === null ? undefined : String(shown)
}

/** The value as a person reads it: an enumeration value in the language of the person (US-172, design D9 of us-172-message-log). */
export function shownValue(value: SolutionDeltaValue | null | undefined, propertyDefId?: string | null): string | undefined {
  if (value?.valueEnum !== undefined && value.valueEnum !== null && !value.valueRef && (value.valueText === undefined || value.valueText === null)) {
    return enumLabel(propertyDefId, value.valueEnum)
  }
  return display(value)
}

/** The value as an input holds it: text, a reference as its entity ID. */
export function asInput(value: SolutionDeltaValue | null | undefined): string {
  if (!value) return ''
  if (value.valueRef) return String(value.valueRef.id)
  return display(value) ?? ''
}

export interface DeltaEditingOptions {
  solutionId: () => string
  fetchFn?: () => typeof fetch | undefined
  /** the delta the dialog opens with, if it edits one */
  delta?: SolutionDelta
  /** what the inputs hold now, by field */
  ownValues: () => Values
  /** puts values into the inputs */
  setOwn: (values: Values) => void
  /** how a delta becomes fields; a hidden value is never part of it */
  fromDelta: (delta: SolutionDelta) => Values
  /** the person who set the field in the delta read now, if known */
  editorOf: (key: string, fresh: SolutionDelta, baseVersion: number) => string | undefined
  /** the value of the field in the delta read now, for the notice; undefined when the other person took it out */
  shownIn: (key: string, fresh: SolutionDelta) => string | undefined
  /** whether a delta read again is still what the dialog edits */
  fits: (delta: SolutionDelta) => Fit
  /** the dialog is loading or saving: nothing is read meanwhile, one read follows */
  busy: () => boolean
  /** the form, for the focus after a notice closed */
  form: Ref<HTMLElement | undefined>
}

/** What a dialog sends and answers for one attempt of a save. */
export interface SaveAttempt {
  send: (target: SolutionDelta | undefined) => Promise<{ ok: true; value: SolutionDelta } | { ok: false; rejection: Rejection }>
  /**
   * A rejection the dialog handles itself: `retry` sends again, `stop` ends the save with the dialog open; `undefined` leaves
   * it to the module (412 of a delta read again, 404 of a removed delta) and then to `show`.
   */
  handle?: (rejection: Rejection, target: SolutionDelta | undefined, helpers: SaveHelpers) => Promise<'retry' | 'stop' | undefined>
  /** shows a rejection in the dialog */
  show: (rejection: Rejection) => void
  /** the message when the delta could not be read again */
  loadFailed: () => void
  /** the solution was completed: the delta went live */
  completed: () => void
}

/** What the module offers a dialog that handles a rejection itself. */
export interface SaveHelpers {
  /** reads a delta by ID and merges it, e.g. one captured at the same moment */
  read: (id: string) => Promise<ReadResult>
  /** whether the merge found a conflict the person has not seen yet */
  unseenConflict: () => boolean
}

export type SaveResult = { kind: 'saved'; delta: SolutionDelta } | { kind: 'stopped' } | { kind: 'stale' }

export function useDeltaEditing(options: DeltaEditingOptions) {
  const { t } = useI18n()
  // the delta being edited: it changes when someone else saved meanwhile, and it is gone when someone removed it
  const editing = ref<SolutionDelta | undefined>(options.delta)
  // the version of the delta the dialog last took from the server
  let baseVersion = options.delta?.version ?? 0
  let readSeq = 0
  let unmounted = false
  const removedNotice = ref(false)
  // the rejection of the last read of the delta that failed: a lost connection keeps the change (US-169, design D1)
  const lastRead = ref<Rejection>()
  const saving = ref(false)
  const merge = useFieldMerge({
    ownValues: () => options.ownValues(),
    setOwn: (values) => options.setOwn(values),
    form: options.form,
    texts: {
      conflicts: (count) => t('solutions.deltas.modify.concurrent.announce', { count }, count),
      updated: (count) => t('live.updatedFields', { count }, count),
    },
  })
  const { notices, announcement, highlight } = merge

  /** Starts from the delta the dialog opens with. */
  function adopt(delta: SolutionDelta) {
    merge.adopt(options.fromDelta(delta))
    baseVersion = delta.version
  }

  /** The delta was removed: the input stays, and the next save captures it again. */
  function forgetDelta() {
    editing.value = undefined
    merge.forget()
    baseVersion = 0
    removedNotice.value = true
  }

  /** Merges a delta read now with what the person typed; the own value wins, a conflict is reported. Synchronous, so no input is lost. */
  function applyFresh(fresh: SolutionDelta): void {
    merge.apply(options.fromDelta(fresh), (key) => ({ by: options.editorOf(key, fresh, baseVersion), shown: options.shownIn(key, fresh) }))
    removedNotice.value = false
    baseVersion = fresh.version
    editing.value = fresh
  }

  /** Reads the delta again and merges it. */
  async function readFresh(fetchFn: typeof fetch | undefined, id = editing.value?.id): Promise<ReadResult> {
    if (!id) return 'stale'
    const seq = ++readSeq
    const outcome = await fetchSolutionDelta(options.solutionId(), id, fetchFn)
    // the dialog was closed meanwhile, or a later read started: its answer counts
    if (unmounted || seq !== readSeq) return 'stale'
    lastRead.value = outcome.ok ? undefined : outcome.rejection
    if (!outcome.ok) {
      if (outcome.rejection.status === 404) {
        forgetDelta()
        return 'gone'
      }
      return 'failed'
    }
    const fit = options.fits(outcome.value)
    if (fit !== 'fits') return fit
    // an older read arriving later must not undo a newer one
    if (outcome.value.id === editing.value?.id && outcome.value.version < baseVersion) return 'stale'
    applyFresh(outcome.value)
    return 'merged'
  }

  useLiveView({
    concerns: (event) => event.type === 'changes' && editing.value !== undefined && (event.all || event.solutions.includes(options.solutionId())),
    async reload() {
      const result = await readFresh(backgroundFetch(options.fetchFn?.()))
      if (result === 'failed') throw new RetryLater(30_000)
      return 1
    },
    // the first load and a running save finish first; one read follows
    busy: () => saving.value || options.busy(),
  })
  onBeforeUnmount(() => {
    unmounted = true
  })

  /**
   * One save: sends, and on 412 of a delta reads, merges and sends again, up to three attempts. It stops when the merge finds a
   * conflict the person has not seen, so the notice shows first.
   */
  async function save(attempt: SaveAttempt): Promise<SaveResult> {
    saving.value = true
    // what the person has seen when saving: only these may be overwritten without asking
    const unseenConflict = merge.seen()
    try {
      for (let count = 0; count < SAVE_ATTEMPTS; count++) {
        const target = editing.value
        const outcome = await attempt.send(target)
        if (unmounted) return { kind: 'stopped' }
        if (outcome.ok) return { kind: 'saved', delta: outcome.value }
        const rejection = outcome.rejection
        const handled = await attempt.handle?.(rejection, target, { read: (id) => readFresh(options.fetchFn?.(), id), unseenConflict })
        if (unmounted) return { kind: 'stopped' }
        if (handled === 'retry') continue
        if (handled === 'stop') return { kind: 'stopped' }
        if (rejection.status === 412 && target) {
          // changed meanwhile: read, merge (the own value wins) and send again
          const result = await readFresh(options.fetchFn?.())
          if (result === 'failed') {
            attempt.loadFailed()
            return { kind: 'stopped' }
          }
          if (result === 'completed') {
            attempt.completed()
            return { kind: 'stopped' }
          }
          if (result === 'other') {
            attempt.show(rejection)
            return { kind: 'stopped' }
          }
          // removed, or changed in a field the person changed too: the person decides with the next save
          if (result === 'gone' || unseenConflict()) return { kind: 'stopped' }
          continue
        }
        if (rejection.status === 404 && target) {
          // removed meanwhile (or the solution is gone): the notice shows, the next save captures the changes again
          forgetDelta()
          return { kind: 'stopped' }
        }
        attempt.show(rejection)
        return { kind: 'stopped' }
      }
      // still changed by others after the retries
      return { kind: 'stale' }
    } finally {
      saving.value = false
    }
  }

  return { editing, lastRead, baseValues: merge.baseValues, notices, announcement, removedNotice, highlight, saving, adopt, forgetDelta, takeOver: merge.takeOver, dismiss: merge.dismiss, save }
}
