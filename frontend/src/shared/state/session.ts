import { reactive } from 'vue'
import { fetchMe, logout, type Me } from '../api/session'
import { browserLanguage, effectiveLanguage, setLanguage } from '../../i18n'
import { clearLabels, startLabels } from '../../i18n/labels'
import { announceLoggedOut } from '../workspace/unsaved'
import { clearTree } from './navigation'
import { dropDraft } from '../editing/panelInputs'
import { knownPrincipal } from './principal'
import { isPortalSession } from './portalSession'
import { clearSelection } from './selection'

export { isPortalSession }

/** The current principal as known to the pages; refreshed from GET /me. */
export const session = reactive<{ me?: Me; loaded: boolean }>({ loaded: false })

export async function refreshSession(fetchFn?: typeof fetch): Promise<Me | undefined> {
  try {
    const me = await fetchMe(fetchFn)
    const next = me ? String(me.principal.id) : undefined
    // another person in the same browser tab starts without a selection and without the inputs of the former person (US-170, US-174);
    // both are cleared before the person is set, so that no frame shows them. A session that merely ends, or a read that fails once
    // (e.g. after `access_changed`), keeps them for the same person.
    if (next !== undefined && knownPrincipal.key !== undefined && knownPrincipal.key !== next) {
      clearSelection()
      dropDraft()
    }
    if (next !== undefined) knownPrincipal.key = next
    session.me = me
  } catch {
    session.me = undefined
  }
  session.loaded = true
  await applyLanguage(fetchFn)
  return session.me
}

/**
 * Applies the effective language of the principal to the static texts and loads the metamodel
 * labels of that language (design D6 and D7 of us-140-dynamic-labels).
 */
export async function applyLanguage(fetchFn?: typeof fetch): Promise<void> {
  const language = effectiveLanguage(session.me?.uiLanguage)
  setLanguage(language)
  if (session.me) {
    await startLabels(language, fetchFn)
  } else {
    clearLabels()
  }
}

export async function endSession(fetchFn?: typeof fetch): Promise<void> {
  try {
    await logout(fetchFn)
  } finally {
    session.me = undefined
    announceLoggedOut()
    clearLabels()
    clearTree()
    clearSelection()
    dropDraft()
    knownPrincipal.key = undefined
    setLanguage(browserLanguage())
  }
}
