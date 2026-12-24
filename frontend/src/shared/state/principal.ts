// The person whose inputs the client holds (US-174 AC6, design D7 of us-174-edit-in-properties-panel): the selection and the unsaved
// inputs of the properties panel belong to the person who made them. `refreshSession` sets the key when a principal is known and
// clears both before another person is set; a session that merely ends (no principal known) keeps them.
export const knownPrincipal: { key: string | undefined } = { key: undefined }
