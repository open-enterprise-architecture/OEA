---
id: REQ-018
title: Warning on empty or non-existent remote admin claim
type: functional
priority: should
status: realized
version: 0.3.1
created: 2026-06-24
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-02
  business_objects:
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

# REQ-018: Warning on empty or non-existent remote admin claim

## Statement

When configuring a remote bootstrapping mapping (REQ-014), the system SHOULD warn if the mapping has never matched in a login and no current session of the provider carries the group, so that it grants access to nobody known.

## Rationale

A mapping to an empty or non-existent group would mean that nobody receives system admin permissions via this path – a lockout risk if this is the only configured access. UC-02, Exception Flow E2.

## Context

Takes effect during configuration of the remote mapping (UC-02, A1, step 2), not only at a later login attempt.

## Type-Specific Fields

### For type=functional

**Inputs**:

- Configured provider, claim type, and claim value for the remote mapping

**Processing**:

- Check whether the mapping has matched in a login or a current session of the same provider carries the group
- Return the warning `group-not-seen` if neither is the case

**Outputs**:

- Warning to the operator (Max), together with the advice to additionally keep the local bootstrapping path (REQ-013) active

**Error Cases**:

- None; the check uses no interface of the provider and never blocks the change

## Acceptance Criteria

**AC1**:

- Given: a mapping to `system-admin` for a group that no login at this instance has presented
- When: Max saves it
- Then: the mapping is stored, and he receives the warning that it currently grants access to nobody known

**AC2**:

- Given: the same situation
- When: Max acknowledges the warning
- Then: he can still save the configuration (no hard block), ideally with an active local fallback (REQ-013)

**AC3** (Group seen):

- Given: a current session of the same provider carries the group
- When: the mapping is saved
- Then: no warning is returned

## Verification Method

- [x] Method: test (automated)
- [x] Test setup: configure a mapping against a test IdP with an empty/non-existent group
- [x] Measurement tool: test suite of the auth module
- [x] Pass criterion: AC1, AC2 green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-014
- **Downstream effects**: none known
- **Conflicts**: none known

## Risks of Non-Fulfillment

- Risk 1: Without a warning, an operator could accidentally configure the instance so that nobody gets system admin access via the remote path anymore – medium severity, mitigated by REQ-013 as a fallback

## Trade-offs

- vs. implementation effort: a reliable check requires provider-specific API access (e.g., Microsoft Graph for Entra ID) that goes beyond plain OIDC standards compliance

## Implementation Notes

- Realigned by OpenSpec change `us-019-admin-safeguards` (owner decision 2026-10-28): without provider API access OEA cannot see whether a group is empty or exists. The warning `group-not-seen` is returned when a mapping to `system-admin` has never matched in a login and no current session of the provider carries the group; the mapping is saved anyway. Every mapping shows its last match (`lastMatchedAt`).
- The check is best-effort, not a mandatory hard block, since not every provider offers a corresponding query API

## Implementation

- ADR(s): [ADR-006](../../adrs/ADR-006-auth-stack-choice.md)
- Implemented by: OpenSpec change `us-019-admin-safeguards`
- Tests: `MappingMatchTests`, Cucumber `identity/access-administration.feature` (US-018)
- Verification status: not-verified

## Notes

Derived from UC-02, Exception Flow E2.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-24 | requirements-engineer | Initial draft from UC-02 |
| 0.2.0 | 2026-10-28 | requirements-engineer | Realigned: warning based on logins seen at the instance instead of a provider API check (change `us-019-admin-safeguards`) |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `identity` added; statement and AC1 follow the owner decision of 2026-10-28 |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
