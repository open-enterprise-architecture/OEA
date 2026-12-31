# US-071: Answer and Edit an Arc42 Question for a System

**ID**: US-071
**Story Points**: 5
**Status**: done
**Sprint**: S19
**Implementation**: OpenSpec changes `us-071-entity-documentation` (AC1–AC4) and `us-071-portal-entity-documentation` (AC5)

## Story

As a Solution Architect, I want to answer each chapter question individually in the tab "Documentation" of the system details and edit it later – so that the architecture documentation lives directly in the EA repository and is linked to the model.

## Reference

**Use Case**: [UC-09](../use-cases/UC-09-document-solution-architecture-arc42.md)
**Persona**: Michael – Solution Architect (SH-04)
**Requirements**: [REQ-069](../req/REQ-069-edit-arc42-documentation.md)

## Acceptance Criteria

Realigned on 2026-12-05 to change `us-071-entity-documentation` (owner decisions 2026-11-29 and 2026-12-05): the documentation lives in tables of its own, a page per entity and collection (SCR-069) edits it, and an "answer" is the content of a chapter.

**AC1** (tab + questions visible):

- When: Michael opens the CRM system entity
- Then: Tab "Documentation" visible with the offered collections and documents; "Start" creates a document whose chapters are the templates of the assigned collection, each showing its guiding question

**AC2** (create answer):

- When: Michael opens a chapter and writes text
- Then: the text is saved continuously (US-178), and the chapter shows a green checkmark icon in the tree; the progress indicator is updated

**AC3** (edit answer):

- When: Michael opens a written chapter
- Then: Editor opens with the existing content; changes can be saved, and the earlier versions can be viewed and restored

**AC4** (progress indicator):

- When: 3 of 12 chapters written
- Then: Chip "3 / 12 written" and open chapters visually marked

**AC5** (web portal read-only):

- When: CIO opens the same entity in the web portal
- Then: Content readable; no edit button (the tab "Documentation" of the portal view SCR-051; SCR-069 renders the content without actions for readers)

## Implementation Notes

Realized in part by the change `us-071-entity-documentation` (S19): AC1 to AC4 with the tab in SCR-012 and the page SCR-069 (REQ-069); AC5 is realized by the change `us-071-portal-entity-documentation` (S20): the tab "Documentation" of the portal view SCR-051 shows the documents, the chapter tree and the chapters read-only, with entity mentions as links to the portal view; the portal operations `listPortalEntityDocuments`, `getPortalEntityDocument`, `getPortalDocumentChapter` and `resolvePortalEntityNames` need `portal:read`. The documentation in solutions is realized by change `us-071-solution-documentation` (US-158, REQ-206): the tab "Documentation" lists the documents in the state of a solution, and the go-live takes the documentation of a solution over into the repository.

The portal view SCR-051 gains the tabs "History" and "Lineage" by the change `us-071-portal-entity-lineage-history` (S20, owner decision 2026-12-10); they do not change the acceptance criteria of this story.

## Definition of Done

- [ ] AC1–AC5 met
- [ ] Tests: tab, create answer, edit, progress, read-only
- [ ] Code review; linter green; entered in trace matrix
