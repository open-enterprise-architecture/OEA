import type { AuthenticationResponseJSON, RegistrationResponseJSON } from '@simplewebauthn/browser'
import type { components } from './generated/schema'
import { api, type Outcome } from './client'
import { currentCsrfToken, rememberCsrfToken } from './csrf'
import type { Rejection } from './problem'

export { currentCsrfToken }
export type { Outcome }

export type Me = components['schemas']['Me']
export type LoginResult = components['schemas']['LoginResult']
export type TotpEnrollment = components['schemas']['TotpEnrollment']
export type LoginProvider = components['schemas']['LoginProvider']
export type PasswordSuggestion = components['schemas']['PasswordSuggestion']
export type PasswordRules = components['schemas']['PasswordRules']
export type SecondFactor = components['schemas']['SecondFactor']
export type PasskeyChallenge = components['schemas']['PasskeyChallenge']
export type PasskeyRegistration = components['schemas']['PasskeyRegistration']

type WebAuthnJson = components['schemas']['WebAuthnJson']

/**
 * The JSON of the WebAuthn library as the contract's open object: the contract types the payload as
 * `additionalProperties: true`, which the library's interfaces are not assignable to. The body sent is unchanged.
 */
export function webAuthnJson(value: RegistrationResponseJSON | AuthenticationResponseJSON): WebAuthnJson {
  return { ...value }
}

/** Second-factor methods of a login transaction (design D5 of us-022-passkeys). */
export type SecondFactorMethod = 'totp' | 'passkey'

/** Outcome of a login step (US-013 AC2, ADR-042). */
export type LoginOutcome =
  | { kind: 'success'; result: LoginResult }
  | { kind: 'second-factor'; loginTransaction: string; methods: SecondFactorMethod[] }
  | { kind: 'rejected'; rejection: Rejection }

async function loginOutcome(outcome: Outcome<LoginResult>): Promise<LoginOutcome> {
  if (outcome.ok) {
    rememberCsrfToken(outcome.value.csrfToken)
    return { kind: 'success', result: outcome.value }
  }
  const rejection = outcome.rejection
  if (rejection.problemType === 'second-factor-required' && rejection.loginTransaction) {
    const methods = (rejection.secondFactors ?? ['totp']) as SecondFactorMethod[]
    return { kind: 'second-factor', loginTransaction: rejection.loginTransaction, methods }
  }
  return { kind: 'rejected', rejection }
}

/** Outcome without a value: the success of a call whose answer has no body. */
function empty(outcome: Outcome<unknown>): Outcome<void> {
  return outcome.ok ? { ok: true, value: undefined } : outcome
}

/** GET /auth/oidc/providers: enabled identity providers; an unreachable backend yields none. */
export async function fetchLoginProviders(fetchFn: typeof fetch = fetch): Promise<LoginProvider[]> {
  try {
    const outcome = await api(fetchFn).get('/auth/oidc/providers')
    return outcome.ok ? outcome.value : []
  } catch {
    return []
  }
}

/** Start URL of the OIDC login; the browser navigates there (US-001, design D3). */
export function oidcLoginUrl(providerId: string, returnTo = '/me'): string {
  return `/api/v1/auth/oidc/${encodeURIComponent(providerId)}/start?returnTo=${encodeURIComponent(returnTo)}`
}

/** POST /auth/local/login: password step. */
export async function login(loginName: string, password: string, fetchFn: typeof fetch = fetch): Promise<LoginOutcome> {
  return loginOutcome(await api(fetchFn).post('/auth/local/login', { body: { loginName, password } }))
}

/** POST /auth/local/login/totp: second step after the setup phase. */
export async function loginTotp(
  loginTransaction: string,
  code: string,
  fetchFn: typeof fetch = fetch,
): Promise<LoginOutcome> {
  return loginOutcome(await api(fetchFn).post('/auth/local/login/totp', { body: { loginTransaction, code } }))
}

/** GET /me; undefined without a valid session. */
export async function fetchMe(fetchFn: typeof fetch = fetch): Promise<Me | undefined> {
  const outcome = await api(fetchFn).get('/me')
  if (!outcome.ok) {
    rememberCsrfToken(undefined)
    return undefined
  }
  rememberCsrfToken(outcome.value.csrfToken)
  return outcome.value
}

/** POST /auth/logout; the session ends server-side (REQ-164). */
export async function logout(fetchFn: typeof fetch = fetch): Promise<void> {
  try {
    await api(fetchFn).post('/auth/logout')
  } finally {
    rememberCsrfToken(undefined)
  }
}

/** POST /me/second-factors/totp: the secret is shown only once. */
export function startTotpEnrollment(
  label: string | undefined,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<TotpEnrollment>> {
  return api(fetchFn).post('/me/second-factors/totp', { body: label ? { label } : {} })
}

/** POST /me/second-factors/totp/{credentialId}/confirm; also confirms the session. */
export async function confirmTotpEnrollment(
  credentialId: string,
  code: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<void>> {
  return empty(await api(fetchFn).post('/me/second-factors/totp/{credentialId}/confirm', { path: { credentialId }, body: { code } }))
}

/** POST /me/password: changes the own local password (REQ-173 AC2); ends every other session. */
export async function changeOwnPassword(
  currentPassword: string,
  newPassword: string,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<void>> {
  return empty(await api(fetchFn).post('/me/password', { body: { currentPassword, newPassword } }))
}

/** POST /me/password/suggestion: a generated password that satisfies the password policy (REQ-027); not stored. */
export async function suggestPassword(fetchFn: typeof fetch = fetch): Promise<Outcome<string>> {
  const outcome = await api(fetchFn).post('/me/password/suggestion')
  return outcome.ok ? { ok: true, value: outcome.value.password } : outcome
}

/**
 * GET /me/password/rules: the rules of a new own password under the current policy (issue #262
 * API-6); also allowed while the session must change its password. 403 without a local password.
 */
export function fetchOwnPasswordRules(fetchFn: typeof fetch = fetch): Promise<Outcome<PasswordRules>> {
  return api(fetchFn).get('/me/password/rules')
}

/** PUT /me/preferences: the own language of the user interface; `null` means the browser language (US-140). */
export async function updateOwnLanguage(
  uiLanguage: 'de' | 'en' | 'fr' | 'it' | null,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<void>> {
  return empty(await api(fetchFn).put('/me/preferences', { body: { uiLanguage } }))
}

/** GET /me/second-factors: the active second factors of the principal (US-029 AC3); none on failure. */
export async function listOwnSecondFactors(fetchFn: typeof fetch = fetch): Promise<SecondFactor[]> {
  const outcome = await api(fetchFn).get('/me/second-factors')
  return outcome.ok ? outcome.value : []
}

/** DELETE /me/second-factors/{credentialId}: needs a login within the last 5 minutes; ends the other sessions. */
export async function removeOwnSecondFactor(credentialId: string, fetchFn: typeof fetch = fetch): Promise<Outcome<void>> {
  return empty(await api(fetchFn).delete('/me/second-factors/{credentialId}', { path: { credentialId } }))
}

/** POST /me/second-factors/passkey: creation options for the browser (US-022). */
export function startPasskeyRegistration(
  label: string | undefined,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<PasskeyRegistration>> {
  return api(fetchFn).post('/me/second-factors/passkey', { body: label ? { label } : {} })
}

/** POST /me/second-factors/passkey/{registrationId}/confirm: the response of the authenticator. */
export function confirmPasskeyRegistration(
  registrationId: string,
  response: RegistrationResponseJSON,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<SecondFactor>> {
  return api(fetchFn).post('/me/second-factors/passkey/{registrationId}/confirm', {
    path: { registrationId },
    body: webAuthnJson(response),
  })
}

/** POST /auth/passkey/options or /auth/local/login/passkey/options: request options (US-009, design D5). */
export function passkeyChallenge(
  loginTransaction: string | undefined,
  fetchFn: typeof fetch = fetch,
): Promise<Outcome<PasskeyChallenge>> {
  return loginTransaction
    ? api(fetchFn).post('/auth/local/login/passkey/options', { body: { loginTransaction } })
    : api(fetchFn).post('/auth/passkey/options')
}

/** POST /auth/passkey/login or /auth/local/login/passkey: the assertion of the authenticator. */
export async function loginWithPasskeyAssertion(
  challengeId: string,
  credential: AuthenticationResponseJSON,
  loginTransaction: string | undefined,
  fetchFn: typeof fetch = fetch,
): Promise<LoginOutcome> {
  const client = api(fetchFn)
  return loginOutcome(
    loginTransaction
      ? await client.post('/auth/local/login/passkey', { body: { loginTransaction, challengeId, credential: webAuthnJson(credential) } })
      : await client.post('/auth/passkey/login', { body: { challengeId, credential: webAuthnJson(credential) } }),
  )
}
