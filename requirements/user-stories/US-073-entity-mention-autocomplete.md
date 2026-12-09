# US-073: Embed an Entity via [[ in the Arc42 Editor

**ID**: US-073
**Story Points**: 5
**Status**: done
**Sprint**: S20

## Story

As a Solution Architect, I want to embed an entity from the repository in the Arc42 editor by typing `[[` and then searching, so that my documentation references the model directly and renames are picked up automatically.

## Reference

**Use Case**: [UC-09](../use-cases/UC-09-document-solution-architecture-arc42.md)
**Persona**: Michael – Solution Architect (SH-04)
**Requirements**: [REQ-070](../req/REQ-070-entity-mention-autocomplete.md)
**Implementation**: OpenSpec change `us-073-entity-mentions` (S20); AC1 to AC6 verified by the integration tests `EntityMentionTests`, `MentionSettingsTests`, the unit tests of the merge, the specs of the editor, the read view and the page, and the stories of SCR-069

## Acceptance Criteria

**AC1** (Dropdown in free text):

- When: Michael types `[[CRM` in the Markdown area
- Then: A list with up to 10 matching entities ordered by name appears

**AC2** (Selection → ID-stable link):

- When: Michael selects "CRM-System" (id=1)
- Then: `[[CRM-System#entity:1]]` is inserted; rendered as a button that opens the entity details

**AC3** (Rename automatic):

- Given: Entity id=1 is now named "Salesforce CRM"
- When: Michael reopens the answer
- Then: The badge shows "Salesforce CRM"; raw text unchanged

**AC4** (Dropdown in Mermaid block):

- When: Michael types `[[CRM` inside a Mermaid code block
- Then: The list appears; after selection the text name `CRM-System` is inserted without a link

**AC5** (PlantUML block analogous to AC4):

- When: `[[CRM` in a PlantUML block
- Then: The text name is inserted

**AC6** (Deleted entity):

- Given: Entity id=1 deleted
- When: Answer with mention is opened
- Then: `[deleted]` in red font, no link

## Technical Notes

- `GET /views/entities?q=CRM&pageSize=10` for the live search (debounce 150 ms); in a solution `GET /solutions/{id}/mention-targets`
- Name resolution on open: `POST /views/entities/names` (up to 200 IDs)
- TipTap suggestion on `[[`; code block detection for text-only insertion
- In the documentation of a solution a proposed entity is stored as `[[Name#delta:UUID]]` (see REQ-070)

## Definition of Done

- [x] AC1–AC6 fulfilled
- [x] Tests: list trigger, selection, ID resolution, rename, delete, code block mode
- [x] Component and story tests for the free-text and Mermaid flow (no separate E2E suite exists yet)
- [x] XSS prevention on entity names verified
- [ ] Code review; linter green; entered in trace matrix
