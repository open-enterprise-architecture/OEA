# Proposal

## Why

Change of S23 (US-077 v2.0). Since S20 an entity can be chosen with `[[` in a shape label of a Draw.io diagram, but the label keeps the plain name: after a rename the diagram shows the old one, while the mentions in the text beside it show the new one.

## Traceability

| Artifact | Reference |
|---|---|
| Use Case | [UC-09: Document the solution architecture](../../../../requirements/use-cases/UC-09-document-solution-architecture-arc42.md) |
| User Story | [US-180: Names in Draw.io labels follow renames](../../../../requirements/user-stories/US-180-drawio-label-names.md) |
| Requirements | [REQ-070](../../../../requirements/req/REQ-070-entity-mention-autocomplete.md) (AC11 to AC14), [REQ-078](../../../../requirements/req/REQ-078-embed-drawio.md), [REQ-180](../../../../requirements/req/REQ-180-safe-rendering-user-content.md), [REQ-130](../../../../requirements/req/REQ-130-wcag-accessibility.md) |
| ADRs | [ADR-014](../../../../adrs/ADR-014-frontend-component-library.md) (editor and preview of diagrams) |
| Sprint / Milestone | S23 / v1.x ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Reference:** a name chosen with `[[` in a label is stored with the shape as a mention of the entity, in the XML of the block (D1, D2).
- **Preview:** shows the current name; the name of a deleted entity stays, red and struck through (D3, D4).
- **Editor:** opens with the current names; saving writes them into the block (D5).
- **Edited by hand:** a name that is no longer in the label loses its reference on saving (D5).
- **Solutions:** the names are those of the state of the solution; the go-live turns the reference to a proposed entity into one to the entity (D6).
- **Fix:** the preview shows the label of a shape that holds custom data of Draw.io (D4).
- **Along the way:** a fixed point in time in the stories of SCR-073, whose images changed with every CI run.

No change of the API contract and no migration.

## Capabilities

### Modified Capabilities

- `repository/documentation-rendering` (requirements "Entity search in Draw.io labels" and "Draw.io preview", new requirements for the names in labels)

## Out of Scope

- Opening an entity with a click on a shape of the preview (owner decision 2026-12-26).
- Linking names in labels that were typed or chosen before this change: they stay text until the entity is chosen again.
- Search with an external Draw.io URL; references made in the shipped container are resolved there too.
