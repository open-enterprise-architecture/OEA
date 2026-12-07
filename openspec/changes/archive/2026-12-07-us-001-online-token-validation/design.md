# Design

## Context

- `OidcLoginFlow.complete(...)` (`io.oea.app.login`) consumes the login state, redeems the code (`OidcClient.redeem`), validates the identity token (`OidcClient.validateIdToken`), finds the person by the identity binding and creates the session. Every refusal goes through `failed(providerId, reason)`, which audits `auth.login-failed` independently of the transaction (details `mechanism`, `reason`, `providerId`) and throws `OidcLoginFailedException`; `IdentityController.completeOidcLogin` redirects it to `/login?error=login-failed` (generic failure). `OidcProviderUnavailableException` is audited with reason `provider-unavailable`, rethrown and redirected to `/login?error=provider-unavailable` (technical error with retry). Existing reasons: `state-invalid`, `cancelled`, `provider-error`, `provider-unavailable`, `token-invalid`, `identity-unknown`, `person-not-active` (`docs/audit-event-catalog.md`).
- `OidcClient` (`io.oea.infrastructure.oidc`) fetches the discovery document from the issuer or from its configured discovery location (`oea.security.oidc.discovery-locations`), checks that it names the configured issuer, reads the authorization, token and JWKS endpoints, caches them for an hour, and calls the provider through its own `RestClient` with a 5-second connect and read timeout and without following redirects. `Tokens` holds the identity and refresh token; the access token is dropped.
- The issuer rules G2/G3 of ADR-036 §6 (`https`, no loopback outside the profile `dev`) are checked on the stored issuer only (`AuthProviders.validate`, `StoredProviderGuard`); the endpoints of the discovery document are trusted as published by that issuer. `BlockedAddresses` and `OutboundHttp` (`io.oea.infrastructure.outbound`) are not used by the OIDC client.
- Providers are stored in `auth_providers` and managed through the API only (`AuthenticationController`, `AuthProviders`): only `type: oidc` is accepted (422 on `type` otherwise), every write needs `auth-config:manage` and a recent authentication (REQ-172), `updateAuthProvider` needs `If-Match` (ADR-052), and every write is audited as `auth-provider.changed` with `action`, `issuer`, `enabled`, `clientSecretChanged`.
- Tests run against the Keycloak container of ADR-036 (`OeaKeycloak`, `OidcTestInstance`, `OidcLogin`, `KeycloakAdmin`). Keycloak publishes a `userinfo_endpoint` and rejects an access token with 401 once the user's sessions were ended (`KeycloakAdmin.logout`). Stub servers in tests use the JDK `com.sun.net.httpserver.HttpServer` (as in `DiagramRenderingTests`); there is no WireMock dependency.

## Goals / Non-Goals

**Goals:** US-001 AC4 as proposed in #122: configurable per provider, off by default, a revoked token creates no session and is audited, an unavailable endpoint fails closed.

**Non-Goals:** no online check on the token refresh or the 15-minute re-evaluation (`IdpReevaluation` stays as it is); no token introspection (RFC 7662); no check of the userinfo endpoint in the provider test (`testAuthProvider`); no frontend form (providers are API-only).

## Decisions

### D1 Setting

- Contract: `onlineTokenValidation` (boolean) in `AuthProvider` (added to `required`) and in `AuthProviderWrite` (optional, `default: false`; a `PUT` without it switches it off, the same full-replacement semantics as `enabled`, which defaults to `true`). The descriptions of `createAuthProvider` and `updateAuthProvider` name the setting in one sentence.
- No separate rule for `local`: `AuthProviders.validate` already rejects every `type` other than `oidc` with 422 on `type`, so the setting exists only on OIDC providers.
- V61 (next free number after V60): `ALTER TABLE auth_providers ADD COLUMN online_token_validation BOOLEAN NOT NULL DEFAULT false`. Existing providers keep the current behavior.
- Entity `AuthProvider`: field `onlineTokenValidation`, set through `configure(...)`; `AuthProviders.Settings` and `AuthProviders.Provider` carry it, including the hand-built `Provider` in `update`.
- `auth-provider.changed` gets the detail `onlineTokenValidation` (boolean) next to `enabled`.

### D2 Userinfo instead of introspection

With the setting on, after `validateIdToken` succeeds and before the person lookup, `OidcLoginFlow` calls `OidcClient.userinfo(settings, accessToken, expectedSubject)`: `GET` on the `userinfo_endpoint` of the discovery document with `Authorization: Bearer <access token>` and `Accept: application/json`, with the existing timeouts and without redirects. The call is outside the existing `try` block of the token request and has its own mapping, so its failures are not audited as `provider-unavailable`. The login-latency measurement is paused around the call, like around the token request (D1 of `us-008-login-latency`).

| Outcome | Result | Audit reason |
|---|---|---|
| 200, JSON object with `sub` equal to the identity token's `sub` | the login continues | – |
| 200, JSON object with another or no `sub` | generic failure (`OidcLoginFailedException`) | `token-invalid` |
| 401 | generic failure (`OidcLoginFailedException`) | `token-revoked` |
| 403, any other non-200 status (including 3xx, which is not followed), a body that is not a JSON object (e.g. a signed userinfo JWT), timeout, connection error, no `userinfo_endpoint` in the discovery document | technical error with retry: audited, then `OidcProviderUnavailableException` is rethrown and leads to `/login?error=provider-unavailable` | `validation-unavailable` |

Mapping in `OidcClient`: 401 throws a new `OidcTokenRevokedException`; a subject mismatch throws `InvalidIdTokenException` (the existing exception for an invalid token); every outcome of the last row throws `OidcProviderUnavailableException`. `OidcLoginFlow` maps them to the reasons above.

Rationale: the userinfo endpoint is part of OpenID Connect Core (5.3) and offered by every supported vendor, including Entra ID, which offers no introspection endpoint. A userinfo answer to the access token of the login proves that the provider still accepts the token and the session at the moment of the login; OIDC Core 5.3.2 requires the `sub` comparison. RFC 6750 §3.1 defines 401 (`invalid_token`) for a revoked or expired token and 403 (`insufficient_scope`) for a token without the needed scope; 403 is therefore a configuration problem, not a revocation, and gives the technical error.

Alternative considered: RFC 7662 introspection. Rejected: Entra ID does not support it, it needs client authentication per call, and it adds a second endpoint configuration.

### D3 Access token and endpoint handling

- `Tokens` gets the access token; it is held only in memory for the login request, never stored, logged or audited, and `toString()` keeps excluding all tokens. The refresh path (`refresh`, `IdpReevaluation`) ignores it.
- `Metadata` reads the optional `userinfo_endpoint`; a missing endpoint does not affect providers with the setting off (discovery stays valid).
- The userinfo endpoint gets the same trust as the token and JWKS endpoints: it comes from the discovery document that names the configured issuer, which outside the profile `dev` is `https` and not a loopback address (G2/G3). No additional address rule is added; the token endpoint already receives the client secret under the same trust.
- A provider with the setting off never calls the userinfo endpoint (verified with a stub that counts calls).

## Security

- Fail closed: every outcome other than a matching 200 creates no session; the audit is written independently of the rolled-back transaction, as for the existing reasons.
- The access token is sent only to the discovered userinfo endpoint and only as `Authorization` header; it does not reach logs, exception messages, audit details or responses.
- The new outbound call uses the OIDC client's `RestClient` (5-second connect and read timeouts, no redirects), so it adds no outbound path to an address not already published by the configured issuer.
- The userinfo response body is read only for `sub`; its other claims are not used (roles still come from the identity token).
- Changing the setting needs `auth-config:manage`, a recent authentication and `If-Match`; it is audited as `auth-provider.changed`.
- Switching the setting off weakens the login check; the audit detail `onlineTokenValidation` makes that visible.

## API Changes (delta to `api/openapi.yaml`)

- `AuthProvider.onlineTokenValidation` (boolean, required), `AuthProviderWrite.onlineTokenValidation` (boolean, `default: false`), each with a description: "Login checks the access token at the provider's userinfo endpoint; a revoked token or an unavailable endpoint refuses the login (US-001 AC4)".
- `createAuthProvider`, `updateAuthProvider`: the description names the setting.
- The generated manual API reference (`manual/api/reference/authentication.md`) is regenerated.

## Data Model

- `docs/data-model.puml`: `online_token_validation : BOOLEAN {NN} DEFAULT false` in `auth_providers`, with the comment "userinfo check at login (US-001 AC4, V61)".
- `business-objects/auth-provider.md`: the attribute `onlineTokenValidation` in the attribute table, a business rule (fail closed), and a change-history entry.
- `docs/audit-event-catalog.md`: reasons `token-revoked` and `validation-unavailable` in `auth.login-failed`; detail `onlineTokenValidation` in `auth-provider.changed`.

## Risks / Trade-offs

- An outage of the userinfo endpoint blocks logins through that provider → intended by #122 (fail closed); the setting is off by default and can be switched off by an administrator; local logins and the break-glass path are unaffected.
- One extra provider call per login (at most 5 s) → only with the setting on; excluded from the login-latency metric like the token request (REQ-001 vs REQ-008).
- Entra ID: the userinfo endpoint (Microsoft Graph) accepts only an access token for Graph. If the provider's scopes request another resource, every login is refused with `token-revoked` → the manual names this.
- Providers that issue self-contained access tokens and do not check the session at the userinfo endpoint detect a revocation only when the token expires; the check is as strong as the provider's userinfo endpoint → the manual names this.
