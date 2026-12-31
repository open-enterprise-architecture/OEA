# US-008: Meet and Measure Login Latency Targets

**ID**: US-008
**Story Points**: 5
**Status**: done
**Sprint**: S5
**Implementation**: OpenSpec change `us-008-login-latency`, commit c747413 (#148) – metric `oea.login.processing` and the measurement `LoginLatencyIT` (AC1); OpenSpec change `s12-client-credentials-token`, commit 376ed1e (#280) – metric `oea.token.processing` and the measurement of token requests with 1,000 service accounts in `LoginLatencyIT` (AC2)

## Story

As an operator, I want the login process to stay within a defined latency budget, so that daily use of the tool is not impaired by slow sign-in.

## Reference

**Use Case**: [UC-01: Login](../use-cases/UC-01-login.md)
**Persona**: [SH-03: Kurt – Lead Enterprise Architect](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md)
**Requirement**: [REQ-008: Login Latency](../req/REQ-008-login-latency.md)

## Acceptance Criteria

**AC1**:

- Given: a repository with 10,000 persons and 1,000 roles
- When: 95% of OIDC login processes are measured
- Then: the server-side processing time is below 300ms

**AC2**:

- Given: a repository with 1,000 active service accounts
- When: 95% of client credentials token requests are measured (server-side portion)
- Then: the processing time is below 300ms

**AC3** (Password logins):

- When: password logins of persons are measured under the conditions of AC1
- Then: the processing time is below 300ms as well

## Technical Notes

- Affected components: auth module, caching layer for role assignments
- Affected EntityTypes/Relations: `Person`, `Role`, `RoleAssignment`
- API endpoints: all login/auth endpoints
- Database changes: additional indexes if needed, cache layer (solution open, no solution design here)

## Definition of Done

- [ ] Acceptance criteria met
- [ ] Code review by a second person
- [ ] Load test with synthetic dataset written and integrated into CI as a performance gate
- [ ] Documentation updated
- [ ] ADR created if architecture decision (e.g. cache strategy)
- [ ] Linter and type checks green
- [ ] Entered in trace matrix

## Dependencies

- Waiting on: US-001, US-142 (US-002 rejected)
- Blocks: none

## Notes

Realigned by OpenSpec change `us-008-login-latency` (owner decision 2026-10-30): "server-side processing time" excludes the requests to the identity provider. AC1 is measured with every build by `LoginLatencyIT` on 10,000 persons, 1,000 roles and 1,000 IdP group mappings (first result: p95 14 ms for OIDC logins, 43 ms for password logins of persons). AC2 is measured by `LoginLatencyIT` since change `s12-client-credentials-token` on the token requests of 1,000 active service accounts (first result: p95 33 ms).

Target values are preliminary walking skeleton assumptions (see REQ-008) and must be validated with real load measurement. Should only be meaningfully measurable once US-001/US-142 are in place. 2026-10-13: AC2 changed from API key validation to client credentials token issuance (REQ-008 v0.2.0, security review SEC-15 / owner decision Q5).
