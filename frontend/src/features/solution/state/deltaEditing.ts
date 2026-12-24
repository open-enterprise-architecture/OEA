// The concurrent editing of a delta in a dialog (US-168 AC4, AC5; US-177 AC6; design D6 of us-168-presence-and-concurrent-editing
// and of us-177-edit-proposed-entity): while the dialog is open the delta is read again on a hint of the stream and merged field
// by field with what the person typed (deltaMerge.ts); a field both changed keeps the own value and shows a notice with "Take
// over" and "Keep mine"; a save refused as stale (412) reads the delta, merges and sends again, three attempts in all. It stops
// when the merge finds a conflict the person has not seen: the notice shows first, and the next save stores the own value.
// The dialogs "Modify entity" and "Edit proposed entity" use it; each supplies how a delta becomes fields, who edited a field
// and when a read delta no longer fits. US-174 (the properties panel) uses the same module.
import { nextTick, onBeforeUnmount, ref, type Ref } from 'vue'
import { useI18n } from 'vue-i18n'
import type { Rejection } from '../../../shared/api/problem'
import { backgroundFetch } from '../../../shared/live/backgroundFetch'
import { changedKeys, useLiveHighlight } from '../../../shared/live/highlight'
import { RetryLater, useLiveView } from '../../../shared/live/useLiveView'
import { fetchSolutionDelta, type SolutionDelta, type SolutionDeltaValue } from '../api/solutions'
import { mergeDelta, type FieldConflict, type Values } from '../deltaMerge'

/** Attempts of one save in a row before the notice for a changed delta shows (design D6). */
export const SAVE_ATTEMPTS = 3

/** A field both sides changed: the other value as the person reads it, and who changed it. */
export interface Notice extends FieldConflict {
  /** the other value as the person reads it: a reference by its name */
  shown?: string
  /** who changed it, when the attribute names the person or the delta was the only save in between */
  by?: string
}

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
  // what the dialog last took from the server, by field
  let base: Values = {}
  let baseVersion = options.delta?.version ?? 0
  let readSeq = 0
  let unmounted = false
  const notices = ref<Record<string, Notice>>({})
  const announcement = ref('')
  const removedNotice = ref(false)
  const highlight = useLiveHighlight()
  const saving = ref(false)

  /** Starts from the delta the dialog opens with. */
  function adopt(delta: SolutionDelta) {
    const theirs = options.fromDelta(delta)
    options.setOwn(theirs)
    base = { ...theirs }
    baseVersion = delta.version
  }

  /** The delta was removed: the input stays, and the next save captures it again. */
  function forgetDelta() {
    editing.value = undefined
    base = {}
    baseVersion = 0
    notices.value = {}
    removedNotice.value = true
  }

  /** Merges a delta read now with what the person typed; the own value wins, a conflict is reported. Synchronous, so no input is lost. */
  function applyFresh(fresh: SolutionDelta): void {
    const before = options.ownValues()
    const merged = mergeDelta(base, before, options.fromDelta(fresh))
    options.setOwn(merged.values)
    const fingerprints = (fields: Values) => new Map(Object.entries(fields).map(([key, value]) => [key, value ?? '']))
    const taken = [...changedKeys(fingerprints(before), fingerprints(merged.values)), ...Object.keys(before).filter((key) => !(key in merged.values))]
    highlight.mark(taken)
    const next: Record<string, Notice> = {}
    for (const conflict of merged.conflicts) {
      next[conflict.key] = { ...conflict, by: options.editorOf(conflict.key, fresh, baseVersion), shown: options.shownIn(conflict.key, fresh) }
    }
    // a notice stays until the person decides, as long as the values still differ
    for (const [key, notice] of Object.entries(notices.value)) {
      if (!(key in next) && merged.values[key] !== merged.base[key]) next[key] = notice
    }
    notices.value = next
    if (merged.conflicts.length > 0) {
      announcement.value = t('solutions.deltas.modify.concurrent.announce', { count: merged.conflicts.length }, merged.conflicts.length)
    } else if (taken.length > 0) {
      announcement.value = t('live.updatedFields', { count: taken.length }, taken.length)
    }
    removedNotice.value = false
    base = merged.base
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

  function takeOver(key: string) {
    const notice = notices.value[key]
    if (!notice) return
    const fields = options.ownValues()
    if (notice.theirs === undefined) delete fields[key]
    else fields[key] = notice.theirs
    options.setOwn(fields)
    dismiss(key)
  }

  /** Closes the notice; the button that had the focus goes with it, so the field gets it. */
  function dismiss(key: string) {
    const { [key]: _gone, ...rest } = notices.value
    notices.value = rest
    void nextTick(() => options.form.value?.querySelector<HTMLElement>(`[data-field="${key}"] :is(input, textarea, button, [tabindex="0"])`)?.focus())
  }

  /**
   * One save: sends, and on 412 of a delta reads, merges and sends again, up to three attempts. It stops when the merge finds a
   * conflict the person has not seen, so the notice shows first.
   */
  async function save(attempt: SaveAttempt): Promise<SaveResult> {
    saving.value = true
    // what the person has seen when saving: only these may be overwritten without asking
    const seen = new Map(Object.entries(notices.value).map(([key, notice]) => [key, notice.theirs]))
    const unseenConflict = () => Object.entries(notices.value).some(([key, notice]) => !seen.has(key) || seen.get(key) !== notice.theirs)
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

  return { editing, notices, announcement, removedNotice, highlight, saving, adopt, forgetDelta, takeOver, dismiss, save }
}
