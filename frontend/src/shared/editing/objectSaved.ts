// A diagram, a catalog or a dashboard was renamed or described in the properties panel (US-174 AC7, design D8 of
// us-174-edit-in-properties-panel). The version of such an object is shared by all its writes, so a page that is open on it must take
// the new version over, or its next save would answer 412 because of the person's own change. The panel announces the object, the
// version its save started from, the new version, name and description. A page that holds exactly the version the save started from
// takes the three over, also in an edit mode; every other page keeps its version and reads as for a hint of others, because taking
// over a newer version without that check could overwrite a change of another person made in between.
export interface ObjectSaved {
  kind: 'diagram' | 'catalog' | 'dashboard'
  id: string
  /** the version the save started from */
  from: number
  /** the version after the save */
  to: number
  name: string
  description: string
}

const listeners = new Set<(saved: ObjectSaved) => void>()

/** Calls the listener for every saved object; returns the function that removes it. */
export function onObjectSaved(listener: (saved: ObjectSaved) => void): () => void {
  listeners.add(listener)
  return () => listeners.delete(listener)
}

export function announceObjectSaved(saved: ObjectSaved): void {
  for (const listener of [...listeners]) listener(saved)
}
