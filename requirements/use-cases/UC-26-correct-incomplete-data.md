---
id: UC-26
title: Find and correct incomplete or wrong data
status: implemented
priority: should
target_release: v1.x
complexity: large
version: 0.2.1
created: 2026-12-23
last_updated: 2027-01-01
primary_actor: SH-03
secondary_actors:
  - SH-04
  - SH-01
references:
  business_objects:
    - entity
    - entity-version
    - solution
    - diagram
  concept:
    - concept/40-extensibility/15-schema-evolution.md
  related_use_cases:
    - UC-04
    - UC-20
    - UC-22
    - UC-25
---

# UC-26: Find and correct incomplete or wrong data

## Goal in Context

Mandatory properties are introduced over time, imports deliver gaps, and solutions leave open issues. Each problem shows at its field, shape or solution, but nobody sees what is open altogether. This use case gives the person responsible for data quality one list of all problems and the shortest way from a problem to its correction (owner request of 2026-12-23).

## Persona and Story

**Primary Actor**: [Kurt – Lead Enterprise Architect](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md)
**Other Stakeholders**: [Michael – Solution Architect](../../business-analysis/stakeholders/SH-04-michael-solution-architect.md), [Franz – Domain Architect](../../business-analysis/stakeholders/SH-01-franz-junior-domain-architect.md)

**Story**: As a lead enterprise architect, I want to see all data problems in one list and jump from each to the field concerned, so that the repository is complete before reports and decisions are based on it.

## Trigger

- External occasion: preparation of a report or go-live, a new mandatory property (UC-04), an import (UC-22)
- Timing: weekly and ad hoc

## Preconditions

- [ ] The person is logged in and holds `entity:read`
- [ ] For corrections: `entity:write`, or `solution:write` in a solution

## Postconditions

### On Success

- The corrected values are stored as new versions and audited
- The solved problems are no longer listed, for any reader

### On Failure

- Nothing is stored, and the problem stays in the list

## Basic Flow

1. **Kurt**: opens the log at the bottom of the main window
2. **System**: lists the data problems he may see with severity, entity, type, property and message, and their number
3. **Kurt**: filters by the severity "Error"
4. **System**: shows only the matching rows with their number
5. **Kurt**: double-clicks the row 'SAP ERP – "Owner" is missing'
6. **System**: opens "SAP ERP" and sets the cursor in the field "Owner" of the properties panel
7. **Kurt**: enters the owner and saves
8. **System**: stores the change as a new version and removes the row from the log
9. **Kurt**: continues with the next row

## Alternative Flows

**A1 – Problem in the open diagram**: At step 5, the open diagram shows the entity. The diagram stays, the shape is selected and moved into view, and the cursor is in the field. Rejoins at step 7.

**A2 – Only this view**: At step 3, Kurt restricts the log to the objects of the view in the work area, e.g. to a solution before its go-live. Rejoins at step 4.

**A3 – Recent changes**: At step 1, Kurt chooses the tab "Recent changes" and sees who changed what last, including who deleted or restored an entity and how many dependent objects it took along; a double click opens the history of the entity. Ends here.

## Exception Flows

**E1 – No write permission**:

- Condition: the person may read but not change the property
- Expected reaction: the field is shown and marked, but not editable
- Resumption: the person informs somebody with the permission

**E2 – Hidden entity or property**:

- Condition: a problem concerns something the person may not read
- Expected reaction: it is neither listed nor counted
- Resumption: –

**E3 – Solved meanwhile**:

- Condition: another person corrected the problem before step 5
- Expected reaction: the row disappears; a jump already started shows the current state
- Resumption: at step 2

## Data Flow

| Step | Data | Direction | Remark |
|---|---|---|---|
| 2, 4 | problems with their number, in pages | System → Persona | filtered by visibility |
| 7 | changed value with the version read | Persona → System | |
| 8 | new version, audit entry | System → DB | |
| 8 | hint that the problem is solved | System → open clients | event stream (§21.5) |

## Involved Business Objects

| Business Object | Operation | Note |
|---|---|---|
| [entity](../../business-objects/entity.md) | read, update | problems and corrections |
| [entity-version](../../business-objects/entity-version.md) | read, create | recent changes, new version |
| [solution](../../business-objects/solution.md) | read, update | open issues, corrections in a solution |
| [diagram](../../business-objects/diagram.md) | read | jump to the shape |

## Acceptance Criteria

- [ ] The log lists every missing mandatory and recommended value and every open issue the person may see (REQ-222)
- [ ] A double click leads to the field concerned, in an open diagram to the shape (REQ-223)
- [ ] A solved problem disappears without a reload (REQ-222)
- [ ] Nothing hidden from the person appears in rows or numbers (E2, REQ-222)
- [ ] The tab "Recent changes" lists the latest changes with their person (A3, REQ-224)
- [ ] The log answers within the time of REQ-226

## Out of Scope

- Correcting several problems at once
- Assigning problems to persons or tracking them as tasks
- Rules that check more than the presence of values (constraint rules, §14.3)

## Concept References

- [§15.3 Data quality instead of mandatory binarity](../../concept/40-extensibility/15-schema-evolution.md)
- [§15.8 Severity levels instead of binary gating](../../concept/40-extensibility/15-schema-evolution.md)
- [§21.5 Event stream](../../concept/70-platform/21-api-architecture.md)

## Implementation Notes

- The problems exist today in several places (field of a form, "Incomplete" at a shape, open issues of a solution); the log needs one query over them with the visibility rules
- Corrections use the properties panel (REQ-215), so US-174 precedes US-172

## Realizing Components

- Requirements: REQ-149, REQ-222, REQ-223, REQ-224, REQ-226
- User Stories: [US-172](../user-stories/US-172-message-log.md)
- ADRs: –
- Test Cases: –
- Implementation: –

## Open Questions

- [ ] Whether the findings of the conformance analysis (UC-20) also belong in the log – decided by the repository owner when US-172 is specified

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-23 | requirements-engineer | Initial draft (owner request of 2026-12-23) |
| 0.2.0 | 2026-12-25 | fullstack-engineer | A3: deletions and restores of deleted entities are listed (owner decision of 2026-12-25) |
| 0.2.1 | 2027-01-01 | requirements-engineer | Status raised to `implemented` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
