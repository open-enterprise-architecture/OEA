# Proposal

## Why

US-001 AC4 (optional, configurable): on an instance with online token validation against the identity provider, a login with a token that has already been revoked at the provider must not create a session. AC1 to AC3 are implemented (`us-001-oidc-login`, #35); AC4 was deferred in the re-scoping of S4 (owner decision 2026-10-29) and is tracked as issue #122. The owner decided on 2026-12-07 to close the remaining issues.

Today the login validates the identity token offline (signature, issuer, audience, expiry, nonce). A revoked IdP session ends the OEA session at the latest with the next token refresh (re-evaluation within 15 minutes, spec `identity/idp-roles`), but the login itself is not checked with the provider.

## Traceability

| Artifact | Reference |
|---|---|
| User story | [US-001](../../../../requirements/user-stories/US-001-oidc-login.md) AC4 |
| Requirements | [REQ-001](../../../../requirements/req/REQ-001-oidc-login-session.md), [REQ-166](../../../../requirements/req/REQ-166-oidc-hardening-identity-binding.md) |
| Issue | [#122](https://github.com/open-enterprise-architecture/OEA/issues/122) |
| ADRs | [ADR-036](../../../../adrs/ADR-036-dev-test-identity-provider.md) §6 (G1 to G3: token validation, `https`, no loopback) |
| Sprint | not assigned in `docs/sprint-plan.md`; deferred story criterion |
| Screens | none: identity providers are managed through the API (SCR-037 is a legacy mockup) |

## What Changes

The acceptance criteria of #122, as proposed in the issue:

- **Per provider, off by default:** an OIDC provider gets `onlineTokenValidation` (boolean, default `false`) in `AuthProvider` and `AuthProviderWrite`; changes are audited in `auth-provider.changed` (D1).
- **Check at login (D2):** with the setting on, after the identity token is validated, OEA calls the provider's userinfo endpoint with the access token of the login. The login continues only on 200 with the same `sub` as the identity token; another or no `sub` is the generic failure with reason `token-invalid`.
- **Revoked token:** 401 from the userinfo endpoint creates no session and is audited as `auth.login-failed` with the reason `token-revoked`; the user sees the generic login failure.
- **Fail closed:** an unreachable endpoint, a timeout (5 s), 403 or another status, a non-JSON answer or a provider without userinfo endpoint creates no session and gives the technical error of the login flow (retry), audited as `auth.login-failed` with the reason `validation-unavailable`.
- **Database:** V61 adds `auth_providers.online_token_validation`.
- **Manual:** *Identity providers and persons* (en/de) describes the setting.

## Capabilities

### New Capabilities

none

### Modified Capabilities

- `identity/oidc-login`: new requirement "Optional online token validation".

## Impact

- `api/openapi.yaml`: `AuthProvider`, `AuthProviderWrite`, the descriptions of `createAuthProvider` and `updateAuthProvider`.
- Backend: V61, `AuthProvider`, `AuthProviders`, `AuthenticationController`, `OidcClient` (access token kept in memory, userinfo call), `OidcLoginFlow`; test support: a userinfo stub server.
- `docs/data-model.puml`, `business-objects/auth-provider.md`, `docs/audit-event-catalog.md`, US-001 (AC4 realized), the manual page *Identity providers and persons* and the generated API reference.
- Frontend: none; the generated `schema.d.ts` is not versioned and picks the field up at build.
