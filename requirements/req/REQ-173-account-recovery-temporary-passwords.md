---
id: REQ-173
title: Account recovery and temporary password lifecycle
type: functional
priority: must
status: realized
version: 0.7.1
created: 2026-10-13
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-02
    - UC-03
  business_objects:
    - local-credential
    - person
    - system-admin-account
  business_rules: []
  stakeholders:
    - SH-06
  concept:
    - concept/70-platform/21-api-architecture.md
  adrs:
    - ADR-006
supersedes: []
superseded_by: []
---

# REQ-173: Account Recovery and Temporary Password Lifecycle

## Statement

Initial and admin-reset passwords **MUST** expire after a configurable period (default 72 hours) and **MUST** be usable only to reach the mandatory password change; the system **MUST** provide an audited recovery path for lost second factors (recovery codes or admin-initiated factor reset with re-enrollment) and an audited break-glass procedure for complete admin lockout.

## Rationale

A temporary password without expiry can be used by whoever obtains it first. Without a defined recovery path, operators improvise unaudited database edits after a lost phone or an admin lockout.

## Context

Source: security review SEC-12 (proposal PR-17). REQ-024 and REQ-031 were aligned on 2026-10-13. UC-02 E4 (admin lockout) and UC-03 "Out of Scope" (recovery codes) leave the recovery path open; this REQ closes the requirement gap.

## Type-Specific Fields

### For type=functional

**Inputs**:

- Temporary password (initial or reset); recovery code; admin factor-reset request; break-glass command on the host

**Processing**:

- Store an expiry timestamp with every temporary password; reject expired ones with the generic error of REQ-006
- After login with a temporary password: only the password change is reachable
- Resets of accounts holding `admin`-class permissions only by the system admin account
- Lost second factor: recovery code (single use) or admin-initiated factor reset followed by re-enrollment at next login
- Break-glass: a command inside the backend container sets a new password of the system admin account

**Outputs**:

- Audit events for every reset, recovery and break-glass use

**Error cases**:

- Expired temporary password → login fails; admin must issue a new one
- Admin-on-admin reset by a non-system-admin → 403

## Acceptance Criteria

**AC1**:

- Given: an initial password set 73 hours ago and never used
- When: the person tries to log in with it
- Then: login fails and the admin must issue a new one

**AC2**:

- Given: a person logging in with an initial or reset password
- When: authentication succeeds
- Then: no application access is possible until a new password is set

**AC3**:

- Given: an administrator who is not the system admin account and a target person with an `admin`-class permission
- When: the administrator requests a password reset
- Then: it is rejected; every reset attempt is audited

**AC4**:

- Given: complete admin lockout (UC-02 E4)
- When: the operator runs `admin recover` inside the backend container and types a new password of 12 to 128 characters twice
- Then: the account is active, its sessions have ended, the old password no longer works, and `system.admin-recovered` is audited with the source `CLI`, without password or secret

**AC5**:

- Given: a person who lost every second factor
- When: an administrator performs a factor reset
- Then: every factor is revoked, all sessions of the person end, `person.second-factors-reset` is audited, and the next password login offers the setup of a new factor, or requires it while a second factor is enforced

**AC6** (Second factor of the recovery):

- Given: the setup phase has ended
- When: `admin recover` is run
- Then: it replaces the second factor and shows the new secret once; three wrong codes end the command, and nothing is changed; during the setup phase it asks for no second factor

**AC7** (Not bootstrapped):

- Given: an instance without a system admin account
- When: `admin recover` is run
- Then: it points to the setup and changes nothing

**AC8** (Limits of the factor reset):

- When: the person is the administrator; the person has no second factor; the target is a service account; the target holds an administrative permission and the caller is not the system admin account
- Then: 403 `self-administration`; 409; 422; 403; nothing changes

## Verification Method

- [ ] Method: test (automated) + inspection of operator documentation
- [ ] Pass criterion: AC1–AC5 green
- [ ] Integrated in CI: yes (AC1–AC3, AC5)

## Dependencies

- **Prerequisites**: REQ-024, REQ-031, REQ-164
- **Follow-on effects**: UC-02 E4, UC-03
- **Conflicts**: none known

## Risks of Non-Fulfillment

- Risk 1: account takeover through leaked initial passwords – medium
- Risk 2: unaudited emergency changes in the database – medium

## Implementation Notes

- AC5 completed by OpenSpec change `us-031-second-factor-enforcement`: while the enforcement of a second factor is on, the next login after a factor reset requires the enrollment of a new second factor (required action `enroll-second-factor`), unless the person is exempt.
- AC5 realized by OpenSpec change `us-021-person-totp` as `POST /admin/persons/{personId}/second-factors/reset` (`person:manage`): every second factor is revoked (`factor_reset`), all sessions end, and the reset is audited as `person.second-factors-reset`. "Must enroll a new factor at the next login" is the skippable enrollment offer until S5 change 5 enforces 2FA.
- AC3 realized by OpenSpec change `us-027-password-administration`: a password reset of a person holding an admin-class permission through a local role assignment is refused with `403` unless the caller is the system admin account, and audited as `authz.denied` (reason `admin-reset-restricted`). AC2 also covers reset passwords (origin `admin-reset`) and self-chosen passwords past the expiry of the password policy.
- AC1 and AC2 realized by OpenSpec change `us-011-local-password` for initial passwords of persons: they expire (default 72 hours) and fail like wrong passwords afterwards; a session created with them allows only `GET /me`, the logout and `POST /me/password`. AC3 and AC5 follow with the password reset and the factor reset of persons.
- AC4 realigned by OpenSpec change `us-019-admin-safeguards` (owner decision 2026-10-28): the break-glass command `admin recover` runs inside the backend container. The operator types the new password and, after the setup phase, confirms a new TOTP factor directly in the command instead of receiving a time-limited recovery credential. Nothing crosses a network, and the password-change flow a temporary credential would need does not exist yet. The recovery is audited as `system.admin-recovered` with source `CLI`. AC1–AC3 and AC5 follow with UC-03.
- Recovery codes vs. admin factor reset is a design choice; at least one must exist
- Temporary-password expiry and recovery codes need data model support (follow-up for business engineer)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-10-13 | requirements-engineer | Initial draft from security review SEC-12 (PR-17) |
| 0.2.0 | 2026-10-28 | requirements-engineer | AC4 realigned to the break-glass command `admin recover` (change `us-019-admin-safeguards`) |
| 0.3.0 | 2026-10-29 | requirements-engineer | AC1/AC2 realized for initial passwords (change `us-011-local-password`) |
| 0.4.0 | 2026-10-30 | requirements-engineer | AC3 realized for password resets (change `us-027-password-administration`) |
| 0.5.0 | 2026-10-30 | requirements-engineer | AC5 realized (change `us-021-person-totp`) |
| 0.6.0 | 2026-10-30 | requirements-engineer | AC5 completed with the enforcement (change `us-031-second-factor-enforcement`) |
| 0.7.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `identity` added; AC4 and AC5 follow the owner decisions of 2026-10-28 and 2026-10-30 |
| 0.7.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
