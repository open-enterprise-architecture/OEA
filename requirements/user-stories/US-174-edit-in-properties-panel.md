# US-174: Edit the Selected Entity in the Properties Panel Everywhere

**ID**: US-174
**Story Points**: 13
**Status**: done
**Sprint**: S24
**Implementation**: OpenSpec change `us-174-edit-in-properties-panel` – `patchEntity` (`PATCH /entities/{id}`, only the changed fields, `If-Match`), `nameWritable` and `fields` on `EntityDetails` and `SolutionEntityDetails`, `updateCatalog`, change locks `FOR NO KEY UPDATE`, the editable properties panel in SCR-010 for an entity (repository and solution), a diagram, a catalog and a dashboard, the merge of concurrent changes, the question before unsaved inputs are lost and the live lineage view

## Story

As Kurt – Lead Enterprise Architect, I want to change the properties of the selected entity in the panel in every view, so that I correct a value where I notice it.

## Reference

**Use Case**: [UC-25: Inspect, compare and correct the architecture in one main window](../use-cases/UC-25-work-in-main-window.md), [UC-06: Create, Configure and Use an Architecture Catalog](../use-cases/UC-06-create-and-use-catalog.md)
**Persona**: [SH-03: Kurt – Lead Enterprise Architect](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md)
**Requirements**: [REQ-215: Edit the selected entity in the properties panel](../req/REQ-215-edit-in-properties-panel.md), [REQ-216: Unsaved inputs are never lost silently](../req/REQ-216-unsaved-inputs-protected.md), [REQ-162: Property Write Protection on All Write Paths](../req/REQ-162-property-write-protection-all-paths.md), [REQ-126: Enforcement of role-restricted Property Visibility](../req/REQ-126-property-visibility-enforcement-role.md), [REQ-160: Property Visibility Enforced on Every Read Channel](../req/REQ-160-visibility-on-all-read-channels.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../req/REQ-130-wcag-accessibility.md)

## Acceptance Criteria

**AC1** (Edit from any view):

- Given: Kurt holds `entity:write` and selected an entity in the explorer, a catalog, a table of a dashboard or the lineage, or opened its change history
- When: he changes a value in the panel and saves
- Then: the entity has the new value in a new version, and the view shows it without a reload

**AC2** (In a solution):

- Given: Kurt holds `solution:write` and selected an entity in a solution that is not completed
- When: he changes a value and saves
- Then: the change is captured in the solution, and the entity in the repository stays as it is

**AC3** (Not writable):

- Given: Kurt may not write a property, or holds neither permission
- When: the panel shows the entity
- Then: the value is read-only; a value he may not read is shown as "Restricted"

**AC4** (Invalid value):

- Given: a value breaks a rule of the metamodel
- When: Kurt saves
- Then: nothing is stored and the message stands at the field

**AC5** (Changed by others):

- Given: another person saved the entity while Kurt edits it
- When: he saves
- Then: the rules of US-168 apply: other attributes are merged, for the same attribute a notice names the other value, and the last save wins

**AC6** (Unsaved inputs):

- Given: the panel holds inputs that are not saved
- When: Kurt clicks another entity
- Then: he is asked whether to save, to discard or to stay; nothing is lost silently

**AC7** (Diagrams and tables):

- Given: Kurt selected a diagram, a catalog or a dashboard and may change it
- When: he changes its name or description in the panel
- Then: it is saved by the rules of its page

## Technical Notes

- Owner decision 2026-12-23: the panel can be edited everywhere, not only in a diagram, also next to the open change history of the entity
- In a diagram the panel keeps its rules of today (inputs, checks, offline, saved with the diagram)
- In a solution the panel writes through the deltas of US-041; the merge of the dialog "Modify entity" (US-168) is reused
- An entity only proposed in a solution can be changed once US-177 is done; the panel then uses the same operation
- For an entity of the repository, `patchEntity` is only planned in the contract; the change implements it or uses `batchWriteEntities`, with the checks, the version history and the optimistic locking of today (ADR-052)
- Affected screens: SCR-010, SCR-020, SCR-055, SCR-061
- Database changes: none expected

## Definition of Done

- [ ] Acceptance criteria met
- [ ] Code review by a second person
- [ ] Tests written (unit, integration, story)
- [ ] Documentation updated (manual, `docs/screens/SCREENS.md`)

## Dependencies

- Waiting for: US-170, US-177
- Blocks: US-172
