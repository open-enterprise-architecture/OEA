---
id: REQ-155
title: Service Account Management for External Systems
type: functional
priority: should
status: realized
version: 0.4.1
created: 2026-06-29
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-02
  adrs:
    - ADR-026
    - ADR-006
supersedes: []
superseded_by: []
---

# REQ-155: Service Account Management for External Systems

## Statement

The system **MUST** enable administrators to create service accounts, assign them the role `integration-writer`, and issue rotating client credentials, so that external systems can access the write API without human user login. Service accounts with OAuth2 client credentials are the only mechanism for machine access; credential lifecycle (hashing, mandatory expiry, token lifetime, assignable roles) follows REQ-176.

## Rationale

External systems (scanners, CI/CD) must not use human user accounts. Service accounts have restricted roles and rotatable credentials. Without this separation, a security and audit problem arises: human actions and automated writes are indistinguishable.

Security review SEC-15 / owner decision Q5 (2026-10-13): API keys (REQ-002) are dropped; one mechanism only.

## Context

Service accounts are `persons` with `person_type=service-account`. Credentials in `machine_credentials`. The role `integration-writer` has write permission on entities/connections, but no admin rights; only roles flagged as assignable to service accounts and without `admin`-class permissions can be assigned (REQ-176). In the audit log, `agent_id` is set from the authenticated `client_id` only; client-supplied values (e.g. `X-Agent-Id`) are stored only as untrusted informational fields (REQ-174). Creating and rotating secrets requires re-authentication of the administrator (REQ-172). (ADR-026)

## Type-Specific Fields

**Inputs**:

- Name (1 to 100 characters, unique among service accounts ignoring case) and optional description (at most 1000 characters)
- Roles to be assigned: a list of at most 20 roles flagged `assignableToServiceAccounts`, default `["integration-writer"]`
- Optional secret validity in days (default 90, at most the configured maximum)

**Processing**:

- Create a person entry with `person_type=service-account`
- Create a `machine_credentials` entry with `client_id` (UUID) and `client_secret_hash`
- Role assignment via `role_assignments` (ADR-032; only roles with `assignable_to_service_accounts`)
- Credential rotation: new secret; old one immediately invalid

**Outputs**:

- `client_id` + `client_secret` (plaintext, once) on creation and rotation
- Afterwards: only `client_id` visible (secret is hashed)

**Error Cases**:

- A role that is unknown or not assignable to service accounts → 422 naming the role; nothing is created
- A name taken by another service account → 422
- No authentication within the last 5 minutes for creation, rotation or deactivation → 401 `reauthentication-required` (REQ-172)
- Service account without a write role → must not call write endpoints

## Acceptance Criteria

**AC1**:

- Given: admin is logged in
- When: POST /admin/service-accounts with `{name: "ci-scanner", roles: ["integration-writer"]}`
- Then: 201 Created; response contains `clientSecret` once; DB contains a `machine_credentials` entry

**AC2**:

- Given: service account with valid client_id/secret
- When: OAuth2 client credentials flow → receive an opaque access token (ADR-050); a write operation with it, such as the entity batch (`PUT /entities/by-external-id/...` follows with ADR-026)
- Then: 200/201; audit log shows `source=API`, `agent_id=<client_id>`

**AC3**:

- Given: admin rotates the credentials of a service account
- When: old secret is used for an auth request
- Then: 401 Unauthorized; new secret required

**AC4**:

- Given: admin is logged in
- When: POST /admin/service-accounts with a role that grants an `admin`-class permission (e.g. `system-admin`)
- Then: 422; no service account created (REQ-176)

**AC5** (Limits):

- Then: a name of 1 to 100 characters (unique, ignoring case), a description of at most 1000 characters, at most 20 roles and a validity of 1 to 365 days are accepted; one more is rejected with 400, a taken name with 422

**AC6** (Deactivation is final):

- Given: an active service account
- When: it is deactivated
- Then: its secret, its tokens and its role assignments are revoked at once; changing, rotating or deactivating it again is rejected with 409

**AC7** (Change of roles):

- When: the roles are changed
- Then: this also needs `role:assign`; every added or removed role is audited as `role.assigned` or `role.revoked`

**AC8** (Setup phase):

- When: the first service account is created in the setup phase
- Then: the system admin account needs a confirmed second factor, and the setup phase ends

**AC9** (Page "Service accounts"):

- When: a principal with `service-account:manage` opens SCR-041
- Then: it lists status, roles, last use and expiry, marks secrets that expire within 14 days, offers only assignable roles, shows a new secret once with a copy button, and deactivates after a confirmation

## Verification Method

- [ ] Method: test (automated) + demonstration
- [ ] Test setup: integration test with client credentials flow; audit log check
- [ ] Pass criterion: service account can write; audit log contains agent_id
- [ ] Integrated in CI: yes

## Dependencies

- **Prerequisites**: ADR-006 (auth stack), ADR-026
- **Consequences**: US-142, REQ-153, REQ-154
- **Related**: REQ-172 (re-authentication), REQ-174 (audit actor identity), REQ-176 (credential lifecycle and scoping), REQ-177 (external_id ownership); supersedes the machine-access purpose of REQ-002 (rejected)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-29 | requirements-engineer | Initial draft from ADR-026 |
| 0.2.0 | 2026-10-13 | requirements-engineer | Security review SEC-13/SEC-15 / owner decision Q5: only machine access mechanism; lifecycle per REQ-176; `agent_id` from `client_id` only; no admin roles for service accounts (AC4) |
| 0.3.0 | 2026-11-14 | solution-architect | Change us-142-service-accounts: inputs as a role list with a default, name and validity limits; error cases for unknown or non-assignable roles, taken names and the re-authentication; AC1 with `roles` |
| 0.3.1 | 2026-11-15 | solution-architect | Change s12-client-credentials-token: AC2 with the opaque access token of ADR-050 instead of a JWT, and the entity batch as the implemented write operation |
| 0.4.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `identity` added |
| 0.4.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
