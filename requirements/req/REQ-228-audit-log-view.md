---
id: REQ-228
title: Audit log view
type: functional
priority: should
status: realized
version: 0.2.1
created: 2026-12-26
last_updated: 2027-01-01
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

**Input**: filters (period, at most 20 event types, category, severity, outcome, one actor) and the position in the list; pages of 1 to 100 events, 50 by default, without a total number

**Output / Behavior**: the matching events with time, actor, event, object and outcome; on request the changed values

**Error cases**: without `audit:read` 403; a start after the end, a page size outside 1 to 100, more than 20 event types or a position that belongs to other filters 400; an unknown event 404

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

**AC5** (Values of an auditor):

- Given: a person who holds only the role `auditor`
- When: they open an event that changed a public property
- Then: the old and the new value are shown, without any permission to read entities

**AC6** (Current visibility):

- Given: a property was public when it was changed and is restricted now, or was restricted and its definition is deleted
- When: a reader without the right to read it opens the event
- Then: "Restricted" is shown, no value; a value whose key was destroyed is shown as no longer readable; values read only through an override role are recorded as `property-override-access` (REQ-128)

**AC7** (IP address):

- When: events are listed, and one of them is opened
- Then: the list contains no IP address, the details show it

**AC8** (Reading is recorded):

- When: a person reads the audit log several times in one session
- Then: one event `audit.read` names the reader; a new session, and for a service account a new access token, gives a new event; if it cannot be recorded, no event is returned

**AC9** (Search for an actor):

- When: a text of 2 to 100 characters is searched, optionally in one kind of actor
- Then: at most 20 persons, service accounts or local administrators who caused an event are offered by name, without e-mail addresses

**AC10** (Client and portal):

- When: a holder of `audit:read` opens the audit log in the client or in the web portal
- Then: both offer the same list, filters and details; `portal:read` and `entity:read` are not needed

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: integration tests of the server, component and story tests of the client
- [ ] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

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
| 0.2.0 | 2026-12-31 | Comparison with the specifications | Details of the specification `audit/audit-log-view` added: limits, AC5 to AC10 (owner decisions of 2026-12-31) |
| 0.2.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
