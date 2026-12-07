import type { AuthenticationResponseJSON, RegistrationResponseJSON } from '@simplewebauthn/browser'
import { describe, expect, it } from 'vitest'
import { confirmPasskeyRegistration, loginWithPasskeyAssertion, webAuthnJson } from './session'

const registration: RegistrationResponseJSON = {
  id: 'cred',
  rawId: 'cred',
  type: 'public-key',
  response: { clientDataJSON: 'cd', attestationObject: 'ao', transports: ['internal', 'hybrid'] },
  clientExtensionResults: { credProps: { rk: true } },
  authenticatorAttachment: 'platform',
}

const assertion: AuthenticationResponseJSON = {
  id: 'cred',
  rawId: 'cred',
  type: 'public-key',
  response: { clientDataJSON: 'cd', authenticatorData: 'ad', signature: 'sig', userHandle: 'uh' },
  clientExtensionResults: { appid: true },
}

function recording(body: unknown) {
  const calls: { url: string; init?: RequestInit }[] = []
  const fetchFn = (async (url: string, init?: RequestInit) => {
    calls.push({ url: String(url), init })
    return new Response(JSON.stringify(body), { status: 200, headers: { 'Content-Type': 'application/json' } })
  }) as typeof fetch
  return { calls, fetchFn }
}

const sent = (init?: RequestInit) => JSON.parse(String(init?.body))

describe('webAuthnJson', () => {
  it('copies every field unchanged', () => {
    expect(webAuthnJson(registration)).toEqual(registration)
    expect(webAuthnJson(assertion)).toEqual(assertion)
  })

  it('does not add a userHandle to an assertion without one', () => {
    const { userHandle: _omitted, ...response } = assertion.response
    const copy = webAuthnJson({ ...assertion, response })
    expect(copy.response).not.toHaveProperty('userHandle')
  })
})

describe('confirmPasskeyRegistration', () => {
  it('sends the registration response field by field, transports and extension results kept', async () => {
    const { calls, fetchFn } = recording({ id: 'f' })
    await confirmPasskeyRegistration('r1', registration, fetchFn)
    expect(calls[0]!.url).toBe('/api/v1/me/second-factors/passkey/r1/confirm')
    expect(sent(calls[0]!.init)).toEqual(registration)
  })
})

describe('loginWithPasskeyAssertion', () => {
  it('sends the assertion with its userHandle unchanged, with and without a login transaction', async () => {
    const passwordless = recording({})
    await loginWithPasskeyAssertion('c1', assertion, undefined, passwordless.fetchFn)
    expect(passwordless.calls[0]!.url).toBe('/api/v1/auth/passkey/login')
    expect(sent(passwordless.calls[0]!.init)).toEqual({ challengeId: 'c1', credential: assertion })

    const second = recording({})
    await loginWithPasskeyAssertion('c1', assertion, 'tx', second.fetchFn)
    expect(second.calls[0]!.url).toBe('/api/v1/auth/local/login/passkey')
    expect(sent(second.calls[0]!.init)).toEqual({ loginTransaction: 'tx', challengeId: 'c1', credential: assertion })
  })

  it('sends an assertion without userHandle without the key, not as null', async () => {
    const { userHandle: _omitted, ...response } = assertion.response
    const { calls, fetchFn } = recording({})
    await loginWithPasskeyAssertion('c1', { ...assertion, response }, undefined, fetchFn)
    const credential = sent(calls[0]!.init).credential
    expect(credential.response).not.toHaveProperty('userHandle')
    expect(credential.response).toEqual(response)
  })
})
