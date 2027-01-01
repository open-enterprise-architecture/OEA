---
id: REQ-176
title: Machine credential lifecycle and scoping (OAuth2 client credentials only)
type: functional
priority: must
status: realized
version: 0.3.1
created: 2026-10-13
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-22
    - UC-02
  business_objects:
    - person
    - authorization-role
    - machine-credential
  business_rules: []
  stakeholders:
    - SH-06
  concept:
    - concept/70-platform/21-api-architecture.md
  adrs:
    - ADR-026
    - ADR-006
    - ADR-050
supersedes:
  - REQ-002
superseded_by: []
---

# REQ-176: Machine Credential Lifecycle and Scoping (OAuth2 Client Credentials Only)

## Statement

Machine access **MUST** be possible only through service accounts with OAuth2 client credentials; client secrets **MUST** be stored only as a hash, **MUST** have a mandatory expiry (default 90 days, maximum configurable), service accounts **MUST** only receive roles flagged as assignable to service accounts and without `admin`-class permissions, and access tokens issued to them **MUST** have a lifetime of at most 15 minutes.

## Rationale

Two overlapping machine-access mechanisms double the attack surface. A leaked CI secret that never expires and may carry admin roles is an admin credential.

## Context

Source: security review SEC-15 (proposal PR-20); owner decision Q5: machine access only via service accounts with OAuth2 client credentials; API keys (REQ-002) are dropped. REQ-002 is rejected and superseded by this REQ. The token endpoint is not yet in the API contract (follow-up for the solution architect).

## Type-Specific Fields

### For type=functional

**Inputs**:

- Service account creation/rotation request (name, roles, secret expiry)
- Client credentials grant at the token endpoint

**Processing**:

- Validate that every requested role is flagged `assignableToServiceAccounts` and grants no `admin`-class permission
- Store the client secret as argon2id hash with expiry timestamp
- On grant: verify secret and expiry; issue an opaque access token linked to the `client_id`, lifetime ≤ 900 s (ADR-050)
- Admin UI lists secrets expiring within 14 days

**Outputs**:

- `client_id` and secret (plaintext once); access tokens

**Error cases**:

- Non-assignable or admin role → 422
- Expired or wrong secret → 401 and audit event

## Acceptance Criteria

**AC1**:

- Given: an admin creates a service account with role `system-admin`
- When: the request is processed
- Then: it is rejected with 422

**AC2**:

- Given: a client secret older than its expiry
- When: it is used at the token endpoint
- Then: authentication fails with 401, an audit event is logged, and the admin UI had shown the secret as expiring within 14 days beforehand

**AC3**:

- Given: a successful client credentials grant
- When: the token response and the stored token record are checked
- Then: the response has `token_type` `Bearer` and `expires_in` of at most 900; the stored record links the token to the `client_id` with an expiry at most 900 seconds after its issue; a request with the token is accepted up to one second before the expiry and rejected with 401 at the expiry (ADR-050: opaque token)

**AC4**:

- Given: a request that presents any other machine credential type (e.g. an API key header)
- When: processed
- Then: it is rejected with 401

**AC5** (Refused token requests):

- When: an unknown client, a wrong or an expired secret, and a deactivated account
- Then: all get the same 401 `invalid_client` and are audited as `token.denied`

**AC6** (Request form):

- When: another grant type, or the secret in the body or the address instead of HTTP Basic
- Then: 400 `unsupported_grant_type`, or 401; no token is issued

**AC7** (Throttling):

- Given: 5 failures of a client within 15 minutes, or 100 of one source address within 10 minutes
- When: another request arrives
- Then: it gets 429 with `Retry-After`; at most 4 secrets are checked at once, a request that waits longer than 2 seconds gets 429

**AC8** (Revocation):

- Given: the secret is rotated or the account deactivated
- When: a token issued before is used
- Then: it is rejected with 401 on the next request

**AC9** (Transport):

- When: a token in the address or a cookie, or together with a session cookie
- Then: the answer is 401; only the header `Authorization` counts, and such a request needs no CSRF token

**AC10** (Own account operations):

- When: a service account calls an operation of the own account other than reading the current principal
- Then: the answer is 403

## Verification Method

- [ ] Method: test (automated) + DB inspection
- [ ] Pass criterion: AC1–AC4 green
- [ ] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-155, REQ-157
- **Follow-on effects**: REQ-008 (token issuance latency), REQ-147, REQ-177
- **Conflicts**: none known

## Risks of Non-Fulfillment

- Risk 1: long-lived, over-privileged machine credentials – medium

## Implementation Notes

- Access tokens are opaque and stored only as a hash with `client_id`, issue time, expiry and revocation time; rules of the token endpoint in [ADR-050](../../adrs/ADR-050-service-account-access-tokens.md)
- `machine_credentials` stores the expiry per secret; `ServiceAccountWrite.roles` is restricted to assignable roles (implemented by change `us-142-service-accounts`)
- The secret expiry (default 90 days, at most `oea.service-accounts.secret-max-validity-days`, default 365) and the 14-day marker on SCR-041 are implemented by change `us-142-service-accounts`; the check of the expiry at the token endpoint (AC2) follows with change `s12-client-credentials-token`
- The token endpoint, bearer authentication, revocation and cleanup are implemented by change `s12-client-credentials-token` (AC2–AC4): the secret expiry is enforced at the token endpoint, the token response states `expires_in` 900, and any other credential, such as an API key header, is answered with 401

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-10-13 | requirements-engineer | Initial draft from security review SEC-15 (PR-20), owner decision Q5; supersedes REQ-002 |
| 0.2.0 | 2026-11-14 | solution-architect | AC3 reworded to the token response and the stored token record, since the access token is opaque (ADR-050) |
| 0.2.1 | 2026-11-14 | solution-architect | Implementation notes: secret expiry, 14-day marker and role restriction implemented by change us-142-service-accounts |
| 0.2.2 | 2026-11-15 | solution-architect | Implementation notes: token endpoint and bearer tokens implemented by change s12-client-credentials-token |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `identity` added |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
