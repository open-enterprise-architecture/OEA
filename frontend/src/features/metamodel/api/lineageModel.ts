import { api, orThrow } from '../../../shared/api/client'
import type { components } from '../../../shared/api/generated/schema'
import type { WriteOutcome } from './organization'

// The lineage model of the instance (change us-065-lineage-model-and-query; SCR-030): which metatypes play data object,
// data flow, carries-data, data input and data output.

export type LineageModel = components['schemas']['LineageModel']
export type LineageModelWrite = components['schemas']['LineageModelWrite']

/** The parts of the lineage model, as the API names them. */
export const LINEAGE_PARTS = ['dataObject', 'dataFlow', 'carriesData', 'dataInput', 'dataOutput'] as const
export type LineagePart = (typeof LINEAGE_PARTS)[number]

/** The lineage model with its version (the `ETag`). */
export async function fetchLineageModel(fetchFn: typeof fetch = fetch): Promise<LineageModel> {
  return orThrow(await api(fetchFn).get('/metamodel/lineage-model'))
}

/** PUT /metamodel/lineage-model with `If-Match`: a part left out is unset; 412 for a stale version, 422 naming the part. */
export function updateLineageModel(
  body: LineageModelWrite,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<WriteOutcome<LineageModel>> {
  return api(fetchFn).put('/metamodel/lineage-model', { body, version })
}
