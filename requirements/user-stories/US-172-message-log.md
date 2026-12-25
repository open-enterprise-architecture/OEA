# US-172: See Validation Errors in a Log and Jump to the Entity

**ID**: US-172
**Story Points**: 8
**Status**: done
**Sprint**: S24
**Implementation**: OpenSpec change `us-172-message-log` – the log panel under the work area (collapsible, movable upper edge, narrow overlay), the tab "Validation" with the missing mandatory and recommended values and the open issues of solutions (shared list, filters, live update), the tab "Recent changes" with versions, deletions and restores of deleted entities, the jump to the field (canvas, history, proposed entity, open issue), the translated enumeration values in every view (issue #475)

## Story

As Kurt – Lead Enterprise Architect, I want a log at the bottom of the main window that lists validation errors and lets me jump to the entity by a double click, so that I find and correct incomplete or wrong data without searching for it.

## Reference

**Use Case**: [UC-26: Find and correct incomplete or wrong data](../use-cases/UC-26-correct-incomplete-data.md)
**Persona**: [SH-03: Kurt – Lead Enterprise Architect](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md)
**Requirements**: [REQ-222: Log of data problems in the main window](../req/REQ-222-validation-log.md), [REQ-223: Jump from the log to the entity and the field](../req/REQ-223-jump-from-log-to-field.md), [REQ-224: Recent changes in the log](../req/REQ-224-recent-changes-log.md), [REQ-226: Response time of the log](../req/REQ-226-validation-log-query-time.md), [REQ-149: Property Validation by Necessity](../req/REQ-149-property-validation-necessity.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../req/REQ-130-wcag-accessibility.md)

## Acceptance Criteria

**AC1** (List):

- Given: entities with validation errors exist
- When: Kurt opens the tab "Validation" of the log
- Then: every row shows the severity, the entity with its type, the message, the property concerned and, if it concerns a solution or a diagram, its name

**AC2** (Jump by double click):

- Given: a row names the missing property "Owner" of "SAP ERP"
- When: Kurt double-clicks the row or presses Enter on it
- Then: the entity opens and the cursor is in the field "Owner"; from an open diagram that shows the entity, its shape is selected and moved into view

**AC3** (Corrected):

- Given: a row names a missing property
- When: somebody enters the value
- Then: the row disappears without a reload

**AC4** (Filter):

- Given: the log lists errors of several kinds
- When: Kurt filters by severity, type or "Only this view"
- Then: only the matching rows are shown, with their number

**AC5** (Recent changes):

- Given: the log is open
- When: Kurt chooses the tab "Recent changes"
- Then: it lists the latest changes with time, entity, change and person, a deletion and the restore of a deleted entity as rows of their own with the number of dependent objects they took along, and a double click opens the entity

**AC6** (Nothing hidden):

- Given: Kurt may not read an entity or a property
- When: the log is shown
- Then: it contains neither the entity nor the name of the property

**AC7** (Panel):

- Given: the log is open
- When: Kurt collapses it or drags its upper edge
- Then: it behaves as the side panels of US-170

## Technical Notes

- Affected screen: SCR-010 (the area "Log" of the mockup)
- Validation errors exist today at the field of a form, as "Incomplete" at a shape, as open issues of a solution and on the page "Conformance analysis"; the change defines which of them the log collects
- The errors are read from the server in pages, computed for the whole repository, so the query needs a target value and a data volume when the change is specified
- Live update through the event stream of US-167
- Database changes: V78 `entity_lifecycle_events` (append-only, backfilled) and an index of the version headers; the validation list needs no table

## Definition of Done

- [ ] Acceptance criteria met
- [ ] Code review by a second person
- [ ] Tests written (unit, integration, story)
- [ ] Documentation updated (manual, `docs/screens/SCREENS.md`)

## Dependencies

- Waiting for: US-170, US-174 (the jump sets the cursor in a field of the properties panel), US-167 (done)
