import type { components } from '../../../shared/api/generated/schema'
import { api, type Outcome } from '../../../shared/api/client'
import { readRejection } from '../../../shared/api/problem'
import type { RenderingTestResult } from './diagramRendering'

// The spell checking of the chapter editor (US-082, REQ-080; change us-082-spell-checking): the settings of the
// LanguageTool server (SCR-038), its connection test, the check of a text, and the preferences of a person.

export type SpellCheckingSettings = components['schemas']['SpellCheckingSettings']
export type SpellCheckingPreferences = components['schemas']['SpellCheckingPreferences']
export type SpellCheckLanguage = components['schemas']['SpellCheckLanguage']
export type SpellCheckMatch = components['schemas']['SpellCheckMatch']
export type SpellCheckResult = components['schemas']['SpellCheckResult']

/** The languages of the check (design D2 and D8 of us-082-spell-checking). */
export const SPELL_CHECK_LANGUAGES: readonly SpellCheckLanguage[] = ['en-US', 'en-GB', 'de-DE', 'de-AT', 'de-CH', 'fr', 'it']

/** The limits of the contract: the URL, the allowed hosts and the text of one check, in UTF-16 code units. */
export const SPELL_CHECKING_LIMITS = { url: 2000, hosts: 20, host: 253, text: 20_000 }

/** The settings with the version of their `ETag`. */
export interface VersionedSpellCheckingSettings {
  settings: SpellCheckingSettings
  version: number
}

/** The version of an `ETag` such as `"3"`. */
function versionOf(response: Response): number {
  const parsed = Number.parseInt((response.headers.get('ETag') ?? '').replaceAll('"', ''), 10)
  return Number.isFinite(parsed) ? parsed : 0
}

async function versioned(response: Response): Promise<Outcome<VersionedSpellCheckingSettings>> {
  if (response.status === 200) {
    return { ok: true, value: { settings: (await response.json()) as SpellCheckingSettings, version: versionOf(response) } }
  }
  return { ok: false, rejection: await readRejection(response) }
}

/** GET /admin/spell-checking (`settings:manage`). */
export async function fetchSpellCheckingSettings(fetchFn: typeof fetch = fetch): Promise<Outcome<VersionedSpellCheckingSettings>> {
  return versioned(await api(fetchFn).raw('get', '/admin/spell-checking'))
}

/** PUT /admin/spell-checking with `If-Match`; 412 for a stale version, 422 naming the field. */
export async function updateSpellCheckingSettings(
  settings: SpellCheckingSettings,
  version: number,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<VersionedSpellCheckingSettings>> {
  return versioned(await api(fetchFn).raw('put', '/admin/spell-checking', { body: settings, version }))
}

/** POST /admin/spell-checking/test: the connection test of an unsaved server URL. */
export function testLanguageToolServer(
  languageToolUrl: string,
  allowedHosts: string[],
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<RenderingTestResult>> {
  return api(fetchFn).post('/admin/spell-checking/test', { body: { languageToolUrl, allowedHosts } })
}

/** POST /documentation/spell-check: the matches of a text; the request is aborted with the signal. */
export function checkSpelling(
  text: string,
  language: SpellCheckLanguage,
  fetchFn: typeof fetch = fetch,
  signal?: AbortSignal,
): Promise<Outcome<SpellCheckResult>> {
  return api(fetchFn).post('/documentation/spell-check', { body: { text, language }, signal })
}

/** PUT /me/preferences/spell-checking: the own preferences (persons only). */
export async function saveSpellCheckingPreferences(preferences: SpellCheckingPreferences, fetchFn: typeof fetch = fetch): Promise<Outcome<void>> {
  const outcome = await api(fetchFn).put('/me/preferences/spell-checking', { body: preferences })
  return outcome.ok ? { ok: true, value: undefined } : outcome
}
