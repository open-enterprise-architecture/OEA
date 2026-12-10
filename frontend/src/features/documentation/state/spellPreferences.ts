import { effectiveLanguage, type Language } from '../../../i18n'
import { session } from '../../../shared/state/session'
import { saveSpellCheckingPreferences, type SpellCheckingPreferences, type SpellCheckLanguage } from '../api/spellChecking'

// The spell checking preferences of a person (design D8 of us-082-spell-checking; US-082, REQ-080 AC2 AC4 AC7): on or off,
// style hints and a language override. They live in `GET /me` and are saved per person. Without an override the check
// language follows the language of the user interface.

/** The preferences of a principal without any stored value: on, style hints shown, the language of the interface. */
export const DEFAULT_SPELL_PREFERENCES: SpellCheckingPreferences = { enabled: true, styleHints: true, language: null }

/** The check language that follows the language of the user interface. */
const FOLLOWING: Record<Language, SpellCheckLanguage> = { en: 'en-US', de: 'de-DE', fr: 'fr', it: 'it' }

/** The preferences of the current principal. */
export function spellPreferences(): SpellCheckingPreferences {
  return session.me?.spellChecking ?? DEFAULT_SPELL_PREFERENCES
}

/** The language the check uses without an override: the chosen user interface language, else that of the browser. */
export function automaticSpellLanguage(browserLanguages?: readonly string[]): SpellCheckLanguage {
  return FOLLOWING[effectiveLanguage(session.me?.uiLanguage, browserLanguages)]
}

/** The language of the check: the override, else the automatic language. */
export function spellCheckLanguage(): SpellCheckLanguage {
  return spellPreferences().language ?? automaticSpellLanguage()
}

/**
 * Applies a change at once and saves it in the background. Only a person has preferences to save: the system admin
 * account keeps its change for the session. `false` when saving failed; the change stays for the session.
 */
export async function changeSpellPreferences(change: Partial<SpellCheckingPreferences>, fetchFn?: typeof fetch): Promise<boolean> {
  const me = session.me
  if (!me) return true
  const next = { ...spellPreferences(), ...change }
  me.spellChecking = next
  if (me.principal.principalType !== 'person') return true
  try {
    return (await saveSpellCheckingPreferences(next, fetchFn)).ok
  } catch {
    return false
  }
}
