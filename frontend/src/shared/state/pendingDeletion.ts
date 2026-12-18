import { reactive } from 'vue'

// Entities whose deletion from the repository was chosen offline on this device and is not applied, rejected or cancelled yet (US-164, design D10
// of us-164-offline-diagram-editing): lists of the application show them greyed out with "Deletion pending", and the diagram does not offer them.

const state = reactive({ ids: new Set<number>() })

/** Whether the deletion of the entity is pending on this device. */
export function isDeletionPending(entityId: number | undefined): boolean {
  return entityId !== undefined && state.ids.has(entityId)
}

/** Replaces the pending set (the canvas derives it from the kept deletions). */
export function setPendingDeletions(ids: number[]): void {
  state.ids = new Set(ids)
}
