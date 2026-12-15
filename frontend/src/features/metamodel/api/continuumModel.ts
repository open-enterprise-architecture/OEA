import { api, orThrow } from '../../../shared/api/client'
import type { components } from '../../../shared/api/generated/schema'
import type { WriteOutcome } from './organization'

// The continuum model of the instance (change us-107-continuum-building-blocks; SCR-030): which metatypes play ABB, SBB,
// refines, implements, instance-of and conforms-to, which properties play the continuum level, the industry and the SBB
// governance status, and which values mean the industry level and prohibited; change us-109-patterns-reference-architectures adds the pattern, the reference
// architecture, composed-of, related-to, the problem, the architecture governance status and its approved value, and change us-118-abb-coverage the deprecated value (nineteen parts), and change us-115-trm-categories the TRM category, its classification and three assignment connections, the evaluation criteria and the review date (twenty-six parts).

export type ContinuumModel = components['schemas']['ContinuumModel']
export type ContinuumModelWrite = components['schemas']['ContinuumModelWrite']

/** What a part names. */
export type ContinuumPartKind = 'element' | 'connection' | 'enum-property' | 'text-property' | 'date-property' | 'value'

/** The parts of the continuum model in the order of the section, as the API names them, with what each names. */
export const CONTINUUM_PARTS = [
  { part: 'abb', kind: 'element' },
  { part: 'sbb', kind: 'element' },
  { part: 'refines', kind: 'connection' },
  { part: 'implements', kind: 'connection' },
  { part: 'instanceOf', kind: 'connection' },
  { part: 'conformsTo', kind: 'connection' },
  { part: 'continuumLevel', kind: 'enum-property' },
  { part: 'industryLevel', kind: 'value' },
  { part: 'industry', kind: 'text-property' },
  { part: 'governanceStatus', kind: 'enum-property' },
  { part: 'prohibitedStatus', kind: 'value' },
  { part: 'pattern', kind: 'element' },
  { part: 'referenceArchitecture', kind: 'element' },
  { part: 'composedOf', kind: 'connection' },
  { part: 'relatedTo', kind: 'connection' },
  { part: 'problem', kind: 'text-property' },
  { part: 'architectureGovernanceStatus', kind: 'enum-property' },
  { part: 'approvedStatus', kind: 'value' },
  { part: 'deprecatedStatus', kind: 'value' },
  { part: 'trmCategory', kind: 'element' },
  { part: 'classifiedIn', kind: 'connection' },
  { part: 'preferredStandard', kind: 'connection' },
  { part: 'acceptedAlternative', kind: 'connection' },
  { part: 'deprecatedOption', kind: 'connection' },
  { part: 'evaluationCriteria', kind: 'text-property' },
  { part: 'lastReviewed', kind: 'date-property' },
] as const satisfies readonly { part: keyof ContinuumModelWrite; kind: ContinuumPartKind }[]

export type ContinuumPart = (typeof CONTINUUM_PARTS)[number]['part']

/** The ID a part names in a continuum model read, or `null` while it is unset. */
export function partId(model: ContinuumModel, part: ContinuumPart): string | null {
  switch (part) {
    case 'abb':
    case 'sbb':
    case 'refines':
    case 'implements':
    case 'instanceOf':
    case 'conformsTo':
    case 'pattern':
    case 'referenceArchitecture':
    case 'composedOf':
    case 'relatedTo':
    case 'trmCategory':
    case 'classifiedIn':
    case 'preferredStandard':
    case 'acceptedAlternative':
    case 'deprecatedOption':
      return model[part].metatypeId ?? null
    case 'continuumLevel':
    case 'industry':
    case 'governanceStatus':
    case 'problem':
    case 'architectureGovernanceStatus':
    case 'evaluationCriteria':
    case 'lastReviewed':
      return model[part].propertyDefId ?? null
    case 'industryLevel':
    case 'prohibitedStatus':
    case 'approvedStatus':
    case 'deprecatedStatus':
      return model[part].enumValueId ?? null
  }
}

/** The continuum model with its version (the `ETag`). */
export async function fetchContinuumModel(fetchFn: typeof fetch = fetch): Promise<ContinuumModel> {
  return orThrow(await api(fetchFn).get('/metamodel/continuum-model'))
}

/** PUT /metamodel/continuum-model with `If-Match`: a part left out is unset; 412 for a stale version, 422 naming the part. */
export function updateContinuumModel(
  body: ContinuumModelWrite,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<WriteOutcome<ContinuumModel>> {
  return api(fetchFn).put('/metamodel/continuum-model', { body, version })
}
