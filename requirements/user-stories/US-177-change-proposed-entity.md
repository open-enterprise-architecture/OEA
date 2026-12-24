# US-177: Change a Proposed Entity of a Solution

**ID**: US-177
**Story Points**: 5
**Status**: done
**Sprint**: S24
**Implementation**: OpenSpec change `us-177-edit-proposed-entity` – `updateSolutionDelta` for a delta `new` (whole content, `If-Match`), `createdBy` and `fieldEditors` on `SolutionDelta`, migration V77 (`name_edited_by`, `description_edited_by`), the dialog "Edit proposed entity" in SCR-061, the entry of SCR-026 naming proposer and last editor, and version 1 of every entity as the entry "Created" (owner decision 2026-12-24)

## Story

As Michael – Solution Architect, I want to change an entity that my solution only proposes, so that I complete or correct it without removing and capturing it again.

## Reference

**Use Case**: [UC-25: Inspect, compare and correct the architecture in one main window](../use-cases/UC-25-work-in-main-window.md), [UC-11: Define Architecture Plateau and Put It into Production](../use-cases/UC-11-define-plateau-and-go-live.md)
**Persona**: [SH-04: Michael – Solution Architect](../../business-analysis/stakeholders/SH-04-michael-solution-architect.md)
**Requirements**: [REQ-217: Change a proposed entity of a solution](../req/REQ-217-edit-proposed-entity.md), [REQ-212: History shows versions and the state side by side](../req/REQ-212-history-versions-and-state.md), [REQ-040: Capture the EntityDeltas of a solution](../req/REQ-040-capture-entity-deltas.md), [REQ-162: Property Write Protection on All Write Paths](../req/REQ-162-property-write-protection-all-paths.md)

## Acceptance Criteria

**AC1** (Change):

- Given: "CRM Clowd" is proposed in the solution "CRM Migration", and Michael holds `solution:write`
- When: he changes name, description or a value and saves
- Then: the solution holds the new values, the repository still has no such entity, and the audit log names the old and the new values

**AC2** (Checks as when capturing):

- Given: "Owner" is mandatory
- When: Michael clears it and saves
- Then: the change is rejected naming "Owner", and nothing is stored; a name of 255 characters is accepted, one of 256 is rejected

**AC3** (Who proposed it):

- Given: Kurt proposed the entity and Michael changed it
- When: Anna opens its history
- Then: there is still exactly one entry; it names Kurt as proposer with the time of the proposal and Michael as last editor with the time of the change

**AC4** (Closed solution):

- Given: the solution is completed or the entity went live
- When: Michael tries to save a change
- Then: it is rejected, and nothing is stored

**AC5** (No permission):

- Given: Franz holds only `entity:read`
- When: he tries to change the entity
- Then: it is refused, and the client offers no input

**AC6** (Two persons at the same time):

- Given: Kurt and Michael edit the same proposed entity
- When: both save
- Then: the rules of US-168 apply: other attributes are merged, for the same attribute the last save wins with a notice

## Technical Notes

- Found on 2026-12-23 while specifying US-170: `updateSolutionDelta` accepted deltas `modified` only and answered 422 for a delta `new`; the change extended the contract first (ADR-013)
- The answer of a delta names the person who captured it (`createdBy`) next to `lastEditedBy`, and per field the last editor (`fieldEditors`); without it, the history of a proposed entity loses the proposer after the first change
- Connections proposed in the solution that lead to the entity stay valid
- Affected screens: SCR-026 (one entry), SCR-061
- Database changes: migration V77 adds `name_edited_by` and `description_edited_by` to `entity_deltas` (the delta stored who captured it and who edited a value, but not who last set the name or the description), and `oea_app` may update name, description and both columns
- Capture, edit and removal lock the solution before the delta, so that they wait for a go-live (D5)
- The history shows version 1 of every entity as the entry "Created" and no longer "No changes since creation" (D9)

## Definition of Done

- [x] Acceptance criteria met
- [ ] Code review by a second person
- [x] Tests written (unit, integration, story)
- [x] Documentation updated (manual, `docs/screens/SCREENS.md`)

## Dependencies

- Waiting for: US-170, US-168 (done)
- Blocks: US-174
