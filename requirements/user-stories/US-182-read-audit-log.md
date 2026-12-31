# US-182: Read the Audit Log

**ID**: US-182
**Story Points**: 8
**Status**: done
**Sprint**: S27

## Story

As Max – Operator responsible for demonstrable access controls, I want to read and filter the audit log in the application, so that I can answer who did what and when without access to the database.

## Reference

**Use Case**: [UC-23: Manage Roles and Role Assignments](../use-cases/UC-23-manage-roles-and-role-assignments.md)
**Persona**: [SH-06: Max – Operator](../../business-analysis/stakeholders/SH-06-max-operator-sme.md)
**Requirements**: [REQ-228: Audit log view](../req/REQ-228-audit-log-view.md), [REQ-175: Security event logging](../req/REQ-175-security-event-logging.md)

## Acceptance Criteria

**AC1** (List):

- Given: Max holds `audit:read`
- When: he opens the audit log
- Then: the events are listed page by page, the latest first, with time, person or service account, event, object and outcome

**AC2** (Filter):

- When: Max filters by period, actor, kind of event, severity or outcome
- Then: only the matching events are listed; the filters can be combined

**AC3** (Details):

- When: Max opens an event of a changed entity
- Then: the changed properties are shown with old and new value; a value he may not read is shown as "Restricted"

**AC4** (Without permission):

- Given: Anna does not hold `audit:read`
- When: she opens the address of the page or calls the API
- Then: she sees no events, the API answers 403, and the menu does not offer the page

**AC5** (Read-only):

- When: Max looks at an event
- Then: no action changes or deletes it, neither in the interface nor in the API

**AC6** (Reading is recorded):

- When: Max opens the audit log, filters it and opens an event in one session
- Then: the audit log contains one event "Audit log read" by Max; the next session adds another

**AC7** (IP address):

- When: Max looks at the list and opens the event of a login
- Then: the IP address is shown in the details only

**AC8** (Client and portal):

- When: Max opens the audit log in the web portal
- Then: he finds the same page as in the client

## Technical Notes

- Implemented by the change `us-182-read-audit-log` (`listAuditEvents`, `getAuditEventChanges`, `searchAuditActors`, screen SCR-074); the events are written since S1 (ADR-024, ADR-033)
- Owner decisions of 2026-12-31: `audit:read` alone shows old and new values; the first read of a session is recorded as `audit.read`; the page is available in the client and in the web portal; the IP address is shown only in the details; the audit trail holds no names of modeled persons
- `audit:read` belongs to the role `auditor` (ADR-032)
- Not part of this story: the export for a SIEM, the check of the hash chain and the retention settings, which are planned operations of their own
- The log of the main window (US-172) stays as it is: it lists recent changes for every reader, not the audit log

## Definition of Done

- [x] Acceptance criteria met
- [ ] Code review by a second person
- [x] Tests written (unit, integration, story)
- [x] Documentation updated (manual, `docs/screens/SCREENS.md`)

## Implementation

- Implemented by: OpenSpec change `us-182-read-audit-log`
- Verification status: verified

## Dependencies

- Waiting for: none
- Blocks: none
