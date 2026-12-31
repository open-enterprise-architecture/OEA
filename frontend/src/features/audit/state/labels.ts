import { i18n } from '../../../i18n'
import { enumLabel, label, labelKeys } from '../../../i18n/labels'
import { rateLimitMessage, type Rejection } from '../../../shared/api/problem'

// The texts of the audit log (design D6 of us-182-read-audit-log): the stored value is shown when there is no text (an event type
// of a later version, an unknown kind of object).
function known(key: string, fallback: string): string {
  return i18n.global.te(key) ? i18n.global.t(key) : fallback
}

export const eventLabel = (type: string) => known(`auditLog.events.${type}`, type)
export const targetTypeLabel = (type: string) => known(`auditLog.targetTypes.${type}`, type)
export const actorTypeLabel = (type: string) => known(`auditLog.actorTypes.${type}`, type)
export const categoryLabel = (value: string) => known(`auditLog.categories.${value}`, value)
export const severityLabel = (value: string) => known(`auditLog.severities.${value}`, value)
export const outcomeLabel = (value: string) => known(`auditLog.outcomes.${value}`, value)

/** The actor of a row: the name read when listing, else the kind of actor with its key. */
export function actorText(event: { actorType: string; actorRef?: string | null; actorDisplayName?: string | null }): string {
  if (event.actorDisplayName) return event.actorDisplayName
  const kind = actorTypeLabel(event.actorType)
  return event.actorRef ? `${kind} ${event.actorRef}` : kind
}

/** The object of a row: its name, else its kind with the key. */
export function objectText(event: { targetType?: string | null; targetId?: string | null; targetName?: string | null }): string {
  if (!event.targetType) return '—'
  const kind = targetTypeLabel(event.targetType)
  if (event.targetName) return `${kind}: ${event.targetName}`
  return event.targetId ? `${kind} ${event.targetId}` : kind
}

/** The text of a failed read: the time limit, the rate limit, or the fallback. */
export function problemText(rejection: Rejection | undefined, fallback: string): string {
  if (rejection?.problemType === 'query-timeout') return i18n.global.t('auditLog.timeout')
  return rateLimitMessage(rejection) ?? fallback
}

/**
 * The name of a changed property: a system field by its text, a property by its label in the language of the person (the label
 * bundle is read by every session), else the name stored with the event.
 */
export function propertyText(change: { propertyName: string; isSystemField: boolean; propertyDefinitionId?: string | null }): string {
  if (change.isSystemField) return known(`auditLog.systemFields.${change.propertyName}`, change.propertyName)
  return change.propertyDefinitionId ? label(labelKeys.property(change.propertyDefinitionId), change.propertyName) : change.propertyName
}

/** The text of a stored value: the label of an enumeration value, else the value. */
export function valueText(change: { isSystemField: boolean; propertyDefinitionId?: string | null }, value: string): string {
  return change.isSystemField ? value : enumLabel(change.propertyDefinitionId, value)
}
