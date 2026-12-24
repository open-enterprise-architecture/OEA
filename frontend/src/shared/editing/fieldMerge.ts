// The generic part of the concurrent editing of fields (US-168 AC4, AC5; US-174 AC5; design D5 of us-174-edit-in-properties-panel):
// `base` is what the form last took from the server, the inputs hold `own`, a newer read is `theirs`. A field the person did not
// touch follows the server; a field both changed keeps the own value and shows a notice with "Take over" and "Keep mine"; the
// next save stores the own value. The dialogs of the deltas (features/solution/state/deltaEditing.ts) and the properties panel use
// it; what is specific (how a delta or an entity becomes fields, who edited a field, the retries of a save) stays with them.
import { nextTick, ref, type Ref } from 'vue'
import { changedKeys, useLiveHighlight } from '../live/highlight'
import { mergeDelta, type FieldConflict, type Values } from './merge'

/** A field both sides changed: the other value as the person reads it, and who changed it. */
export interface Notice extends FieldConflict {
  /** the other value as the person reads it: a reference by its name */
  shown?: string
  /** who changed it, when the answer names the person */
  by?: string
}

export interface FieldMergeOptions {
  /** what the inputs hold now, by field */
  ownValues: () => Values
  /** puts values into the inputs */
  setOwn: (values: Values) => void
  /** the form, for the focus after a notice closed */
  form: Ref<HTMLElement | undefined>
  /** the announcement for fields with a notice and for fields that took a newer value */
  texts: { conflicts: (count: number) => string; updated: (count: number) => string }
}

export function useFieldMerge(options: FieldMergeOptions) {
  // what the form last took from the server, by field; reactive, so that a view can tell whether the inputs differ
  const baseValues = ref<Values>({})
  const notices = ref<Record<string, Notice>>({})
  const announcement = ref('')
  const highlight = useLiveHighlight()

  /** Starts from the values read: the inputs show them, they are the base. */
  function adopt(theirs: Values): void {
    options.setOwn(theirs)
    baseValues.value = { ...theirs }
  }

  /** Takes the base and the inputs of an earlier read, e.g. the inputs kept in memory over a session end; the next read merges. */
  function restore(base: Values, own: Values): void {
    baseValues.value = { ...base }
    options.setOwn({ ...own })
  }

  /** The new base without touching the inputs, after a save that stored them. */
  function rebase(values: Values): void {
    baseValues.value = { ...values }
  }

  /** Forgets base and notices: what was read is gone. */
  function forget(): void {
    baseValues.value = {}
    notices.value = {}
  }

  /** Closes all notices, e.g. when the inputs are discarded. */
  function forgetNotices(): void {
    notices.value = {}
  }

  /** The base, for the store of the inputs. */
  function currentBase(): Values {
    return { ...baseValues.value }
  }

  /**
   * Merges the values read now with what the person typed; the own value wins, a conflict is reported. Synchronous, so no
   * input is lost by timing. `detail` names the other value and the person for a conflict.
   */
  function apply(theirs: Values, detail: (key: string) => { by?: string; shown?: string } = () => ({})): Notice[] {
    const before = options.ownValues()
    const merged = mergeDelta(baseValues.value, before, theirs)
    options.setOwn(merged.values)
    const fingerprints = (fields: Values) => new Map(Object.entries(fields).map(([key, value]) => [key, value ?? '']))
    const taken = [...changedKeys(fingerprints(before), fingerprints(merged.values)), ...Object.keys(before).filter((key) => !(key in merged.values))]
    highlight.mark(taken)
    const next: Record<string, Notice> = {}
    for (const conflict of merged.conflicts) next[conflict.key] = { ...conflict, ...detail(conflict.key) }
    // a notice stays until the person decides, as long as the values still differ
    for (const [key, notice] of Object.entries(notices.value)) {
      if (!(key in next) && merged.values[key] !== merged.base[key]) next[key] = notice
    }
    notices.value = next
    if (merged.conflicts.length > 0) announcement.value = options.texts.conflicts(merged.conflicts.length)
    else if (taken.length > 0) announcement.value = options.texts.updated(taken.length)
    baseValues.value = merged.base
    return merged.conflicts.map((conflict) => next[conflict.key]!)
  }

  function takeOver(key: string): void {
    const notice = notices.value[key]
    if (!notice) return
    const fields = options.ownValues()
    if (notice.theirs === undefined) delete fields[key]
    else fields[key] = notice.theirs
    options.setOwn(fields)
    dismiss(key)
  }

  /** Closes the notice; the button that had the focus goes with it, so the field gets it. */
  function dismiss(key: string): void {
    const { [key]: _gone, ...rest } = notices.value
    notices.value = rest
    void nextTick(() => options.form.value?.querySelector<HTMLElement>(`[data-field="${key}"] :is(input, textarea, button, [tabindex="0"])`)?.focus())
  }

  /**
   * What the person has seen when a save starts: only these notices may be overwritten without asking. The returned function says
   * whether a notice appeared or changed since.
   */
  function seen(): () => boolean {
    const known = new Map(Object.entries(notices.value).map(([key, notice]) => [key, notice.theirs]))
    return () => Object.entries(notices.value).some(([key, notice]) => !known.has(key) || known.get(key) !== notice.theirs)
  }

  return { notices, announcement, highlight, baseValues, adopt, restore, rebase, forget, forgetNotices, currentBase, apply, takeOver, dismiss, seen }
}
