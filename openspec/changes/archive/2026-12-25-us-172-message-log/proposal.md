# Proposal

## Why

Change 5 of S24, owner request of 2026-12-23. Missing values and open issues show only at the field, shape or solution concerned; nobody sees what is open altogether. A log at the bottom of the main window lists them and leads to the field by a double click; its second tab lists the latest changes. With it, enumeration values show their translated label in every view (issue #475, owner decision of 2026-12-25).

## Traceability

| Artifact | Reference |
|---|---|
| Use Case | [UC-26: Find and correct incomplete or wrong data](../../../../requirements/use-cases/UC-26-correct-incomplete-data.md) |
| User Story | [US-172: See Validation Errors in a Log and Jump to the Entity](../../../../requirements/user-stories/US-172-message-log.md) |
| Requirements | [REQ-222: Log of data problems](../../../../requirements/req/REQ-222-validation-log.md), [REQ-223: Jump from the log](../../../../requirements/req/REQ-223-jump-from-log-to-field.md), [REQ-224: Recent changes](../../../../requirements/req/REQ-224-recent-changes-log.md), [REQ-226: Response time of the log](../../../../requirements/req/REQ-226-validation-log-query-time.md), [REQ-149: Property validation](../../../../requirements/req/REQ-149-property-validation-necessity.md), [REQ-160: Visibility on all read channels](../../../../requirements/req/REQ-160-visibility-on-all-read-channels.md), [REQ-208: Side panels](../../../../requirements/req/REQ-208-side-panels-collapse-resize.md), [REQ-210: Select and open](../../../../requirements/req/REQ-210-select-and-open-entity.md), [REQ-130: Accessibility](../../../../requirements/req/REQ-130-wcag-accessibility.md) |
| Issue | [#475](https://github.com/open-enterprise-architecture/OEA/issues/475) |
| Sprint / Milestone | S24 / v1.x ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Contract and backend:** two reads, the data problems (D1 to D3, one list shared by all open logs) and the recent changes (D4) of what the caller may read, with the deletions and restores of deleted entities as rows of their own (owner decision of 2026-12-25; new append-only table `entity_lifecycle_events`, migration V78, backfilled with today's deletions).
- **Main window:** the log as a panel under the work area, collapsible, with a movable upper edge (D5); its tabs, filters and keyboard use (D6); live update (D7).
- **Jump:** double click or Enter leads to the field (D8).
- **Enumeration values:** the translated label in every view outside catalogs (D9).
- **Documentation:** SCR-010, manual in English and German, REQ-222, REQ-223 and REQ-226.

## Capabilities

### New Capabilities

- `platform/message-log`

### Modified Capabilities

- `metamodel/labels`

## Out of Scope

- Findings of the conformance analysis stay on their page (owner decision of 2026-12-25).
- Values of a delta `modified`: the preview of the go-live shows its violations.
- The log in the web portal (US-175 decides about the frame there).
- Validation of an input that is not saved: it stays at its field.
- Database changes: none; the list is shared in memory per instance (D3), so the data model is unchanged.
