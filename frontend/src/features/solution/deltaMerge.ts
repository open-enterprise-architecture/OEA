// The three-way merge moved to `shared/editing/merge.ts` (US-174, design D5 of us-174-edit-in-properties-panel), where the
// properties panel uses it too; the dialogs of the deltas keep importing it from here.
export { mergeDelta, type FieldConflict, type Merged, type Values } from '../../shared/editing/merge'
