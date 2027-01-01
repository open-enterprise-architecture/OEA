# Proposal

## Why

S20 change 2 ([sprint plan](../../../../docs/sprint-plan.md), owner decisions 2026-12-07). Chapters of the entity documentation name other entities of the repository as plain text. A rename leaves the text wrong, and a reader cannot open the named entity. US-073 and REQ-070 ask for mentions that are inserted from a live search, always show the current name, mark a deleted entity and open the entity. Diagram code (Mermaid, PlantUML) gets the plain name from the same search. In a solution, the documentation describes the planned state, so it names entities as the solution plans them, including entities the solution proposes.

## Traceability

| Artifact | Reference |
|---|---|
| User stories | [US-073](../../../../requirements/user-stories/US-073-entity-mention-autocomplete.md) AC1–AC6 |
| User stories (solutions) | [US-158](../../../../requirements/user-stories/US-158-document-within-a-solution.md), [US-159](../../../../requirements/user-stories/US-159-document-within-a-plateau-solution.md) |
| Requirements | [REQ-070](../../../../requirements/req/REQ-070-entity-mention-autocomplete.md) AC1–AC8 (realigned by this change; AC9 with change 4, the portal), [REQ-206](../../../../requirements/req/REQ-206-documentation-in-solutions.md) (solution documents) |
| Use case | [UC-09](../../../../requirements/use-cases/UC-09-document-solution-architecture-arc42.md) |
| Sprint | S20, change 2a of the cut of 2026-12-07 (the Draw.io label search is change 2b, `us-077-drawio-entity-search`) |
| Owner decisions | 2026-12-07: trigger `[[`; proposed entities mentionable per metatype setting; badge names in the state of the solution; Draw.io label search split off |
| Screens | SCR-069 (entity documentation), SCR-012 (entity details, opened by a mention), the metatype detail of the metamodel administration (new setting) |

## What Changes

- **Trigger and format (D1):** `[[` opens the entity search (REQ-070; US-073 and the earlier sprint row named `/@`). A mention of an entity is stored as `[[name#entity:<id>]]`, a mention of a proposed entity of a solution as `[[name#delta:<uuid>]]`; `#` instead of REQ-070's `|` because of GFM table cells, as in chapter references.
- **Search (D2):** in the repository the existing `searchEntities` (active element entities, `entity:read`); in a solution document the new `searchSolutionMentionTargets`: the element entities of the solution's state with their planned names and the proposed entities whose metatype is "mentionable before go-live". At most 10 results, debounced 150 ms. In code the plain name is inserted; the search is off in `drawio` and `oea-diagram` blocks and closes on `]`, so Mermaid subroutines `A[[text]]` and PlantUML links `[[url]]` can be typed (D6).
- **Rendering (D3):** a badge with the current name that opens the details (SCR-012); in a solution document the name and the details in the state of the solution; a deleted or unknown target shows "[deleted]" in red without a link.
- **Name resolution (D4):** no existing operation resolves names for a set of IDs; the new read operation `resolveEntityNames` (`POST /views/entities/names`, 1 to 200 entity and delta IDs, optional `solutionId`, `entity:read`, not audited).
- **Metatype setting (D5):** "Mentionable before go-live" (`mentionableBeforeGoLive`) per element metatype, off by default, not inherited, set by `updateMetatypeMentionBeforeGoLive` or shipped by a metamodel package (first import), kept by a re-import.
- **Go-live (D7):** project and plateau go-live rewrite `#delta:<uuid>` of deltas that have become entities to `#entity:<id>` in the content they write; comparisons and the three-way merge use the rewritten form, so the rewrite causes no documentation conflict. Copies between solutions stay byte-identical.
- **REQ-070, US-073 realigned:** trigger `[[`, format with `#`, ordering by name, search limit 10, solution mentions. The Draw.io part of REQ-070 and US-077 moves to change 2b.

## Capabilities

### New Capabilities

none

### Modified Capabilities

- `repository/documentation-rendering`: new requirement "Entity mentions".
- `repository/entity-details`: new requirement "Entity names by ID" (`resolveEntityNames`).
- `solution/solution-documentation`: new requirements "Mentions in solution documents" and "Mentions at the go-live".
- `metamodel/metatype-editing`: new requirement "Mention setting of a metatype".

## Impact

- Contract: `resolveEntityNames`, `searchSolutionMentionTargets`, `updateMetatypeMentionBeforeGoLive`; `mentionableBeforeGoLive` on `MetatypeDetail` and in the package format.
- Backend: migration V63 (`metatypes.mentionable_before_go_live`), the operations, the package import, the rewrite in `SolutionDocumentMerge` (project and plateau go-live).
- Frontend: pattern, editor node and `[[` suggestion, `MarkdownView` rendering, the metatype setting, i18n, SCR-069 story.
- Data model: `docs/data-model.puml` and `business-objects/metamodel-configuration.md` (metatype attribute).
- Manual *Documenting entities* and the metamodel administration chapter (en/de).
