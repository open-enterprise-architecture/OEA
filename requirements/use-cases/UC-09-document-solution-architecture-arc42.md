---
id: UC-09
title: Document an Entity in a Structured Way
version: 0.5.1
status: implemented
priority: should
created: 2026-06-26
last_updated: 2027-01-01
author: requirements-engineer
primary_actor: SH-04
references:
  stakeholders:
    - SH-04
  business_objects:
    - document-collection
    - metamodel-configuration
    - entity
  concept:
    - concept/40-extensibility/14-extensibility.md
---

# UC-09: Document an Entity in a Structured Way

## Diagram

```plantuml
@startuml UC-09-Documentation
left to right direction
skinparam actorStyle awesome

actor "Michael\n(Solution Architect)" as Michael
actor "Kurt\n(Lead EA)" as Kurt
actor "CIO" as CIO

rectangle "OEA – Document an Entity in a Structured Way" {
  usecase "Edit Documentation Chapter\n(WYSIWYG)" as UC_Edit
  usecase "Embed Diagram\n(Mermaid / PlantUML)" as UC_Diag
  usecase "Link ADR" as UC_ADR
  usecase "Edit Another Collection\n(Third-Party / License)" as UC_Coll
  usecase "Read\nDocumentation" as UC_Read
}

Michael --> UC_Edit
Michael --> UC_Coll
Kurt --> UC_Read
CIO --> UC_Read

UC_Edit ..> UC_Diag : <<extend>>
UC_Edit ..> UC_ADR : <<extend>>
UC_Edit ..> UC_Coll : <<extend>>
@enduml
```

## Short Description

The solution architect documents an entity (e.g., a system, an application, a third party) directly in OEA via an operator-defined chapter collection — linked with the EA model, without a separate documentation tool. Typical use cases are Arc42 architecture documentation, third-party management or a license register.

## Primary Actor

### SH-04 – Michael, Solution Architect in a mid-sized company

Secondary actors: SH-03 (Lead EA reads documentation along), SH-05 (CIO in the web portal)

## Goal

Every entity can be linked to one or more operator-defined documentation collections. The contents live in the EA repository, are visible via viewpoints and connected with ADRs, NFRs and the diagram canvas.

## Preconditions

- At least one `DocumentCollectionDefinition` is configured in the MetamodelConfiguration and assigned to the EntityType of the entity to be documented (UC-04)
- The entity to be documented exists as an ArchitectureEntity in the repository

## Basic Flow

*Default case: Michael documents a system according to Arc42.*

1. Michael opens the ArchitectureEntity "CRM System" (application-component, id=1)
2. The system shows the tab "Documentation" with all assigned `DocumentCollectionDefinitions` as tabs
3. Michael selects the tab "Arc42 Architecture" and sees all 12 chapters as sections
4. Michael clicks on "3. Context and Scope" — a WYSIWYG editor opens
5. Michael writes the context text and inserts a Mermaid block (C4 context diagram)
6. The system renders the Mermaid block as an inline preview in the editor
7. Michael saves — the system creates a `documentation-entry` entity and links it via `documents` to id=1
8. Michael switches to "9. Architecture Decisions" and links existing ADRs via link in the editor
9. Michael switches to "5. Building Block View" and inserts a PlantUML component diagram
10. After completion: all filled chapters are marked with status "✓" in the overview

**Realignment 2026-11-29 (owner decisions, S19):** the documentation of an entity is stored in tables of its own, apart from the architecture entities. Step 7 therefore writes the chapter to the documentation of the entity and the collection, not a `documentation-entry` entity linked via `documents`; A1 and E2 follow. A page of its own per entity and collection edits the documentation, and chapters embed OEA diagrams, Mermaid, PlantUML and Draw.io. A collection with documentation is archived instead of deleted: an archived collection is not offered for new documentation, and its existing documentation stays readable. The definitions (precondition) are implemented by change `us-070-document-collections` (US-070, REQ-067); the documentation of an entity is implemented by change `us-071-entity-documentation` (US-071, US-129, US-130, REQ-068, REQ-069, REQ-132, REQ-133).

**Realignment 2026-12-05 (owner decisions, S19):** the sprint is cut into four changes: the documentation in the repository with Markdown, Mermaid and OEA diagrams (`us-071-entity-documentation`), PlantUML and Draw.io (`us-078-plantuml-drawio`), and the documentation in solutions (`us-071-solution-documentation`). The templates only seed the documentation: every chapter can be renamed, moved and deleted, and further chapters and subchapters can be added up to a depth of 5 (the root is level 1). A removed template leaves its written chapter in place as an ordinary chapter. Whoever may write the entity (`entity:write`) may write its documentation. Every save of a chapter is audited, and the earlier versions of a chapter can be viewed and restored. A deleted entity's documentation answers 404 and returns with the entity; the documentation of an archived collection is read-only. Cross-references, entity mentions and spell checking follow in S20.

**Realignment 2026-12-05 (owner decisions, change `us-071-solution-documentation`, US-158, REQ-206):** the documentation is also edited inside a solution in project mode. The first edit copies the repository document into the solution (or seeds the templates); the repository stays unchanged until the go-live, which takes the changes over chapter by chapter: where the repository chapter did not change since the copy the solution wins, otherwise the go-live stops with a documentation conflict that a merge window resolves, like the conflict editor of GitHub. The repository page names the solutions revising a document, and two solutions revising the same documentation warn each other without blocking. A retiring entity and a completed solution are read-only.

**Realignment 2026-12-06 (owner decisions, change `us-071-plateau-documentation`, US-159, REQ-206):** a solution in plateau mode documents like a project solution and builds on the state of its predecessor plateau: the first edit copies the document of a predecessor-plateau solution (the author chooses between several), else the repository document; an entity a predecessor solution proposes is documentable; a notice names the chapters the source changed after the copy; the plateau go-live applies the documents in order, and conflicts between solutions of one plateau are resolved in the merge window, solution against solution. A document whose subject leaves the baseline is kept as "No longer in the baseline" and can be assigned to another entity.

## Alternative Flows

**A1 – Another DocumentCollection (e.g., third-party management):**

- Step 2a: Michael switches to the tab "Third-Party Management" of the same entity
- There, Michael fills chapters "Vendor Assessment", "SLA Terms" and "Exit Strategy"
- Each collection has a document of its own for the entity, with chapters of its own

**A2 – PlantUML server unavailable:**

- Step 6a: Rendering fails; system shows code fallback (raw text) and warning icon
- Michael can save the content; rendering is retried on the next load

**A3 – Several collections visible at the same time:**

- Step 2a: "Arc42 Architecture", "Third-Party Management" and "License Register" are configured for the EntityType
- Michael sees all three as tabs; fills one or more as needed

## Exception Flows

**E1 – Entity without collection assignment:**

- No documentation tab appears; no error; notice "No documentation collection configured for this type"

**E2 – Chapter content is overwritten:**

- Two authors save the same chapter: the second save is rejected with 412 and offers "Reload"; the first author's content stays, and every earlier version can be restored

## Acceptance Criteria

**AC1** (tab appears for assigned type):

- Given: EntityType `application-component` has collection `arc42-standard` assigned
- When: Michael opens the CRM System entity
- Then: Tab "Documentation" with tab "Arc42 Architecture" visible; all 12 chapters listed; unfilled chapters shown as empty

**AC2** (WYSIWYG save):

- When: Michael writes text + Mermaid block and clicks Save
- Then: the chapter of the document of the entity has a new version with the content (realigned 2026-12-05: no entity is created)

**AC3** (Mermaid rendering):

- When: Content contains a ```mermaid block
- Then: Block is rendered as an SVG diagram; fallback to code if mermaid.js is not available

**AC4** (PlantUML rendering):

- When: Content contains a ```plantuml block
- Then: Block is rendered as SVG via the configured PlantUML server or WASM

**AC5** (web portal read-only):

- When: CIO opens the same entity in the web portal
- Then: Documentation tab visible; contents readable; Mermaid/PlantUML rendered; no edit button

**AC6** (progress display):

- When: 4 of 12 chapters filled
- Then: Overview shows "4 / 12 filled" and which chapters are still empty

**AC7** (several collections at the same time):

- When: Two collections configured for the same EntityType
- Then: Both tabs visible; contents fillable independently of each other

## Out of Scope

- Automatic filling from the EA model (conceivable in v2.0: generate context scope from diagram)
- PDF export of the documentation (v2.0)
- Collaborative real-time editing (v2.0)

## Relationship to Other Use Cases

- **UC-04**: Metamodel admin configures `DocumentCollectionDefinitions` and assigns them to EntityTypes (prerequisite)
- **UC-05**: Architecture vision and solutions define the modeled system; UC-09 documents its contents
- **UC-06**: A catalog of documented entities is not part of the walking skeleton; the documentation is no entity (owner decisions 2026-11-29)

## Concept Reference

- §14 Extensibility: `DocumentCollectionDefinition` as an operator-defined metamodel concept
- §18 Reporting: structured documentation as output per entity

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.5.1 | 2027-01-01 | requirements-engineer | Status raised to `implemented` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
