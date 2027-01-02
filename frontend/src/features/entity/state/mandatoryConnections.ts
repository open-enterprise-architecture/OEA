import { label, labelKeys } from '../../../i18n/labels'
import { searchEntities } from '../../../shared/api/entityDetails'
import type { MetatypeDetail } from '../../metamodel/api/metamodel'
import type { ReferenceChoice } from '../components/PropertyInput.vue'

/** A connection the entities of a type need (US-189, REQ-243). */
export type MandatoryConnection = NonNullable<MetatypeDetail['mandatoryConnections']>[number]

/** The candidates a search lists at most. */
export const CANDIDATES = 50

/** The rule in words in the language of the person, as the server names it: "Belongs To → Domain". */
export function ruleLabel(rule: MandatoryConnection): string {
  const connection = label(labelKeys.metatype(rule.connectionMetatype.id), rule.connectionMetatype.name)
  const arrow = rule.direction === 'outgoing' ? '→' : '←'
  return [connection, arrow, ...(rule.otherMetatype ? [label(labelKeys.metatype(rule.otherMetatype.id), rule.otherMetatype.name)] : [])].join(' ')
}

/** The entities that can fulfil the rule and whose name contains the term (design D2 of us-069-capture-entity-in-catalog). */
export async function searchCandidates(ruleId: string, term: string, fetchFn?: typeof fetch): Promise<ReferenceChoice[]> {
  const outcome = await searchEntities(term, { mandatoryConnectionId: ruleId, pageSize: CANDIDATES }, fetchFn)
  return outcome.ok ? outcome.value.items.map((entry) => ({ label: entry.name, value: String(entry.id) })) : []
}
