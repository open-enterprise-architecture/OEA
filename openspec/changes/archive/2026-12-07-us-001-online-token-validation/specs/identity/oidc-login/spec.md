## ADDED Requirements

### Requirement: Optional online token validation

An OIDC provider SHALL have the setting online token validation, off by default. With it on, a login SHALL create a session only if the provider's userinfo endpoint answers the access token of the login with 200 and the `sub` of the identity token. A 401 SHALL give the generic failure (reason `token-revoked`); any other outcome SHALL give the technical error (reason `validation-unavailable`).

Trace: US-001 AC4, REQ-001, REQ-166, issue #122

#### Scenario: Validation off by default

- **WHEN** an administrator creates an OIDC provider without the setting
- **THEN** the provider has online token validation off, and a login through it creates a session without calling the userinfo endpoint

#### Scenario: Active token

- **GIVEN** a provider with online token validation on
- **WHEN** a person logs in and the userinfo endpoint answers 200 with the `sub` of the identity token
- **THEN** a session is created

#### Scenario: Token revoked at the provider

- **GIVEN** a provider with online token validation on
- **WHEN** a person logs in and the userinfo endpoint answers 401
- **THEN** no session is created, the login page shows the generic failure, and `auth.login-failed` is audited with reason `token-revoked`

#### Scenario: Different subject

- **GIVEN** a provider with online token validation on
- **WHEN** the userinfo endpoint answers 200 with another `sub` than the identity token, or without `sub`
- **THEN** no session is created, the login page shows the generic failure, and `auth.login-failed` is audited with reason `token-invalid`

#### Scenario: Validation endpoint unavailable

- **GIVEN** a provider with online token validation on
- **WHEN** the userinfo endpoint cannot be reached, does not answer within 5 seconds, answers 403 or 500, or the discovery document names no userinfo endpoint
- **THEN** no session is created, the login page shows the technical error that allows a retry, and `auth.login-failed` is audited with reason `validation-unavailable`

#### Scenario: Setting changed by an administrator

- **GIVEN** an OIDC provider with online token validation off
- **WHEN** an administrator updates it with online token validation on and the current version in `If-Match`
- **THEN** the provider has online token validation on, and `auth-provider.changed` is audited with `onlineTokenValidation` true
