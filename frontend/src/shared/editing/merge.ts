// Moved here from features/solution/deltaMerge.ts (US-174, design D5 of us-174-edit-in-properties-panel): the merge is the same for
// the dialogs of the deltas and for the properties panel. The text below is the original description.
// The merge of the dialog "Modify entity" (US-168 AC2, AC3; design D6 of us-168-presence-and-concurrent-editing): when the delta
// changed on the server while the person edits, every field is compared in three states. `base` is what the dialog last
// took from the server, `own` what the input holds now, `theirs` what the server holds now. A field the person did not
// touch follows the server; a field only the person changed stays; a field both changed to different values keeps the
// own value and is reported, so the person decides: the last save wins. `undefined` is "not part of the change".

export type Values = Record<string, string | undefined>

export interface FieldConflict {
  key: string
  /** the value on the server now */
  theirs: string | undefined
  /** the value of the input, which stays */
  mine: string | undefined
}

export interface Merged {
  /** the values for the inputs */
  values: Values
  /** the new base: what the server holds now */
  base: Values
  /** the fields where both sides changed to different values; the own value is in `values` */
  conflicts: FieldConflict[]
}

/** The three-way merge of the fields of a delta; pure, so nothing the person typed can be lost by timing. */
export function mergeDelta(base: Values, own: Values, theirs: Values): Merged {
  const keys = new Set([...Object.keys(base), ...Object.keys(own), ...Object.keys(theirs)])
  const values: Values = {}
  const conflicts: FieldConflict[] = []
  for (const key of keys) {
    const b = base[key]
    const o = own[key]
    const t = theirs[key]
    let result: string | undefined
    if (o === b) {
      // not touched by the person: follow the server
      result = t
    } else if (t === b || o === t) {
      // only the person changed it, or both changed it to the same value
      result = o
    } else {
      result = o
      conflicts.push({ key, theirs: t, mine: o })
    }
    if (result !== undefined) values[key] = result
  }
  return { values, base: { ...theirs }, conflicts }
}
