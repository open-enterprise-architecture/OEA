import { i18n } from '../../../i18n'
import { rateLimitMessage, type Rejection } from '../../../shared/api/problem'

/** What is changed at a person; a rejection can mean something else for each (design D4 of us-191-administer-persons). */
export type PersonAction = 'create' | 'status' | 'bind' | 'unbind' | 'initial-password' | 'reset-password' | 'reset-factors' | 'link' | 'unlink'

/** The message of a rejected change of a person. A 412 is shown as the notice of a stale version instead. */
export function personRejectionMessage(rejection: Rejection, action: PersonAction): string {
  const t = i18n.global.t
  switch (rejection.problemType) {
    case 'second-factor-required':
      return t('person.rejected.secondFactorRequired')
    case 'last-admin-path':
      return t('person.rejected.lastAdminPath')
    case 'invalid-status-transition':
      return t('person.rejected.transition')
    case 'password-already-set':
      return t('person.rejected.passwordSet')
  }
  if (rejection.status === 403) {
    if (rejection.reason === 'self-administration') return t('person.ownAccount')
    return action === 'reset-password' || action === 'reset-factors' ? t('person.resetRestricted') : t('persons.noAccess')
  }
  if (rejection.status === 404) return t('person.rejected.gone')
  if (rejection.status === 409) {
    if (action === 'create') return t('person.rejected.emailTaken')
    if (action === 'bind') return t('person.rejected.subjectBound')
    if (action === 'link') return t('person.rejected.elementLinked')
    if (action === 'initial-password') return t('person.passwordLoginOff')
    if (action === 'reset-password') return t('person.rejected.noPassword')
    if (action === 'reset-factors') return t('person.rejected.noFactors')
  }
  if (rejection.status === 422 && action === 'link') return t('person.rejected.noPersonElement')
  if (rejection.status === 400 && action === 'create') return t('person.rejected.invalidInput')
  return rateLimitMessage(rejection) ?? t('person.rejected.failed')
}
