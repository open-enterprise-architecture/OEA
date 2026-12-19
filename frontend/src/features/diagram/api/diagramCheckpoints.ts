import type { components } from '../../../shared/api/generated/schema'
import { api, type Outcome } from '../../../shared/api/client'

// The checkpoints, the comparison and the restore of a state of a diagram (US-166, design D1 to D5 of us-166-diagram-checkpoints).

export type DiagramCheckpoint = components['schemas']['DiagramCheckpoint']
export type DiagramCheckpointList = components['schemas']['DiagramCheckpointList']
export type DiagramComparison = components['schemas']['DiagramComparison']
export type DiagramLayoutDifference = components['schemas']['DiagramLayoutDifference']
export type DiagramEntityDifference = components['schemas']['DiagramEntityDifference']
export type DiagramAttributeDifference = components['schemas']['DiagramAttributeDifference']
export type DiagramRestorePreview = components['schemas']['DiagramRestorePreview']
export type DiagramRestoreResult = components['schemas']['DiagramRestoreResult']
export type DiagramRestoreSkipped = components['schemas']['DiagramRestoreSkipped']

export type { Outcome }

/** The most characters of a checkpoint name. */
export const CHECKPOINT_NAME_MAX = 200
/** The most checkpoints of a diagram. */
export const CHECKPOINT_LIMIT = 1000
/** The most operation log rows of a restore, and the most differences of a comparison. */
export const RESTORE_LIMIT = 5000

/** The state a comparison or a restore starts from: a checkpoint or a version, never both. */
export type StateRef = { checkpointId: string; versionId?: undefined } | { versionId: number; checkpointId?: undefined }

/** GET /diagrams/{id}/checkpoints: the checkpoints, the newest position first, and the position from which a state can be read. */
export function fetchCheckpoints(diagramId: string, fetchFn: typeof fetch = fetch): Promise<Outcome<DiagramCheckpointList>> {
  return api(fetchFn).get('/diagrams/{id}/checkpoints', { path: { id: diagramId } })
}

/** POST /diagrams/{id}/checkpoints: names the current state; 409 for a name in use, 422 for the limit of 1000. */
export function createCheckpoint(diagramId: string, name: string, fetchFn: typeof fetch = fetch): Promise<Outcome<DiagramCheckpoint>> {
  return api(fetchFn).post('/diagrams/{id}/checkpoints', { path: { id: diagramId }, body: { name } })
}

/** PATCH /diagrams/{id}/checkpoints/{checkpointId} with `If-Match`: renames; 412 for a stale version, 409 for a name in use. */
export function renameCheckpoint(
  diagramId: string,
  checkpoint: DiagramCheckpoint,
  name: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DiagramCheckpoint>> {
  return api(fetchFn).patch('/diagrams/{id}/checkpoints/{checkpointId}', {
    path: { id: diagramId, checkpointId: checkpoint.id },
    body: { name },
    version: checkpoint.version,
  })
}

/** GET /diagrams/{id}/comparison: the differences between the state and the current state. */
export function compareState(diagramId: string, state: StateRef, fetchFn: typeof fetch = fetch): Promise<Outcome<DiagramComparison>> {
  return api(fetchFn).get('/diagrams/{id}/comparison', { path: { id: diagramId }, query: { checkpointId: state.checkpointId, versionId: state.versionId } })
}

/** POST /diagrams/{id}/restore-state/preview: what a restore would do; changes nothing. */
export function previewRestore(diagramId: string, state: StateRef, fetchFn: typeof fetch = fetch): Promise<Outcome<DiagramRestorePreview>> {
  return api(fetchFn).post('/diagrams/{id}/restore-state/preview', { path: { id: diagramId }, body: { ...state } })
}

/** POST /diagrams/{id}/restore-state with `If-Match` (the version of the preview) and the digest of the preview. */
export function restoreState(
  diagramId: string,
  state: StateRef,
  preview: DiagramRestorePreview,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<DiagramRestoreResult>> {
  return api(fetchFn).post('/diagrams/{id}/restore-state', {
    path: { id: diagramId },
    body: { ...state, previewDigest: preview.previewDigest },
    version: preview.diagramVersion,
  })
}
