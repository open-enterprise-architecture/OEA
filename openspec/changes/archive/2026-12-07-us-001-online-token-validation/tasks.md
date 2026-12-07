# Tasks

## 1. Contract and database

- [x] 1.1 `api/openapi.yaml` per D1 and "API Changes": `onlineTokenValidation` in `AuthProvider` (required) and `AuthProviderWrite` (`default: false`); descriptions of `createAuthProvider` and `updateAuthProvider`.

  Verification: the Redocly lint, `python3 scripts/check_openapi_authorization.py`, `python3 scripts/test_check_openapi_authorization.py`, `python3 scripts/check_openapi_conventions.py` and `python3 scripts/test_check_openapi_conventions.py`; `npm run type-check` in `frontend/` passes with the regenerated schema; `npm run generate:api` in `manual/` regenerates the API reference.
- [x] 1.2 V61 `online_token_validation` (D1).

  Verification: a migration test: a provider inserted before V61 has `false` after it; an insert with `NULL` is rejected.

## 2. Backend

- [x] 2.1 The setting in `AuthProvider` (entity), `AuthProviders` (`Settings`, `Provider`, `apply`, `audit`) and `AuthenticationController` (D1).

  Verification: integration tests: create without the field gives `false`; create with `true` gives `true` and `auth-provider.changed` carries `onlineTokenValidation: true`; update with `true` and the current `If-Match` gives `true` and raises the version; a `PUT` without the field gives `false`; an update with a stale `If-Match` gives 412 and leaves the setting unchanged; without `auth-config:manage` 403 and unchanged.
- [x] 2.2 `OidcClient`: access token in `Tokens`, optional `userinfo_endpoint` in `Metadata`, `userinfo(settings, accessToken, expectedSubject)` with the outcomes and exceptions of D2 (new `OidcTokenRevokedException`) and D3.

  Verification: `OidcClientTests` against the Keycloak container: a fresh access token returns normally (positive); after `KeycloakAdmin.logout(user)` the same token throws `OidcTokenRevokedException` (real revocation); an expected subject other than the token's throws `InvalidIdTokenException`. Against a JDK `HttpServer` stub whose discovery document is Keycloak's with `userinfo_endpoint` replaced (served through a discovery location, `OidcProperties.DiscoveryLocation`): 200 without `sub` → `InvalidIdTokenException`; 403, 500, 302 (not followed, the redirect target is not called), a non-JSON body and a connection refused → `OidcProviderUnavailableException`; a discovery without `userinfo_endpoint` → `OidcProviderUnavailableException` on `userinfo`, while `authorizationUri` still works. Both sides of the 5-second read timeout: an answer after 4 s is accepted, an answer after 6 s → `OidcProviderUnavailableException`. `Tokens.toString()` contains none of the three token values.
- [x] 2.3 `OidcLoginFlow`: the check when the setting is on (D2), its own exception mapping and audit reasons, measurement paused around the call.

  Verification: integration tests with `OidcTestInstance` started with a userinfo stub (test support class, e.g. `testsupport/auth/UserinfoStub`, JDK `HttpServer` on `127.0.0.1`: serves Keycloak's discovery document with `userinfo_endpoint` pointing at itself, passed as `--oea.security.oidc.discovery-locations[0].*`; modes: forward to Keycloak's userinfo, 401, 403, 500, other `sub`, closed; counts calls); the setting switched with `OidcTestInstance.update(...)`. Setting off → session and 0 userinfo calls; on, forwarded → session and 1 call; on, 401 → no session, `/login?error=login-failed`, `auth.login-failed` with `token-revoked`; on, other `sub` → `login-failed`, `token-invalid`; on, 403, 500 and closed (parameterized) → no session, `/login?error=provider-unavailable`, `validation-unavailable`, no `provider-unavailable` event; no audit detail and no captured log line contains the access token.
- [x] 2.4 Cucumber (`backend/src/test/resources/features/identity/oidc-login.feature`, `OidcLoginSteps`): the delta-spec scenarios "Validation off by default", "Active token", "Token revoked at the provider", "Different subject" and "Validation endpoint unavailable" (as scenario outline over 500 and closed), with the stub of 2.3.

## 3. Wrap-up

- [x] 3.1 Manual *Identity providers and persons* (`manual/administration/identity-providers.md` and `manual/de/administration/identity-providers.md`, section "Store the provider"): the setting with a `PUT` example, its effect, fail closed and how to switch it off, the Entra ID scope note and the limit for providers whose userinfo endpoint does not check the session (D2, "Risks"); `npm run build` in `manual/`, `python3 scripts/check_manual.py`.
- [x] 3.2 Doc sync: `docs/data-model.puml`, `business-objects/auth-provider.md` and `docs/audit-event-catalog.md` (see "Data Model"); US-001: AC4 realized with this change (implementation line and status note); SCREENS.md unchanged.
- [x] 3.3 `python3 scripts/generate_traceability.py`, `python3 scripts/validate_links.py`, markdownlint (`--config .markdownlint.json`) on the changed Markdown, `openspec validate us-001-online-token-validation --strict` and `openspec validate --specs --strict`.
