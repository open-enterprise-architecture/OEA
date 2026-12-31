---
id: REQ-228
title: Audit log view
type: functional
priority: should
status: accepted
version: 0.1.0
created: 2026-12-26
last_updated: 2026-12-31
author: requirements-engineer
references:
  use_cases:
    - UC-23
  business_objects:
    - person
    - entity
  business_rules: []
  stakeholders:
    - SH-06
  concept:
    - concept/70-platform/21-api-architecture.md
  adrs:
    - ADR-024
    - ADR-032
    - ADR-033
supersedes: []
superseded_by: []
---

# REQ-228: Audit log view

## Statement

The system SHOULD list the events of the audit log to holders of `audit:read`, page by page with the latest first, filterable by period, actor, kind of event, severity and outcome, with the changed values of an event. The view MUST be read-only and MUST NOT reveal values the reader may not read.

## Rationale

The events are recorded since the first version, but reading them needs access to the database today, which auditors do not and should not have.

## Context

The operations `listAuditEvents`, `getAuditEventChanges` and `searchAuditActors` are implemented (change `us-182-read-audit-log`, SCR-074). The names of persons are resolved when reading (ADR-033). Owner decisions of 2026-12-31: `audit:read` alone shows the old and new values of a changed entity, values of restricted properties as "Restricted"; reading the audit log is recorded once per session (`audit.read`); the view is available in the client and in the web portal; the IP address is shown only in the details of an event; names of modeled persons are not part of the audit trail.

## Type-Specific Fields

### For type=functional

**Trigger**: the page "Audit log" is opened

**Input**: filters and page

**Output / Behavior**: the matching events with time, actor, event, object and outcome; on request the changed values

**Error cases**: without `audit:read` 403; an invalid period 400

## Acceptance Criteria

**AC1** (List and filter):

- Given: events of several persons and kinds
- When: a holder of `audit:read` filters by person and period
- Then: only the matching events are listed, the latest first

**AC2** (Changed values):

- Given: an event changed a property the reader may not read
- When: the event is opened
- Then: the property is named, its values are shown as "Restricted"

**AC3** (Permission):

- Given: a person without `audit:read`
- When: the operation is called
- Then: 403, and no event is returned

**AC4** (Read-only):

- When: an event is shown
- Then: no operation changes or deletes it

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: integration tests of the server, component and story tests of the client
- [ ] Pass criterion: all acceptance criteria green
- [ ] Integrated in CI: planned with the implementing change

## Dependencies

- **Prerequisites**: REQ-175 (security events), REQ-160 (restricted values), REQ-083 (retention)
- **Downstream effects**: US-182

## Risks of Non-Fulfillment

- Audits need an operator with database access (medium)

## Trade-offs

- Names of persons are visible to auditors

## Notes

Planned for S27 (owner decision 2026-12-26).

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-26 | requirements-engineer | Initial draft |
