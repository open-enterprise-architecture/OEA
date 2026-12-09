## ADDED Requirements

### Requirement: Mentions in solution documents

In a solution document `[[` SHALL search the element entities of the solution's state by their planned names and the proposed entities whose metatype is "mentionable before go-live"; a proposed one SHALL be stored as `[[name#delta:<id>]]`. Mentions SHALL show the name in the solution's state and open its details there; a removed delta SHALL show "[deleted]".

Trace: US-073, REQ-070, REQ-206, US-158, US-159, owner decisions 2026-12-07

#### Scenario: Mention a proposed entity

- **GIVEN** "CRM Renewal" proposes "Customer Portal" of the metatype "Logical Application", which is mentionable before go-live
- **WHEN** Michael types `[[Cust` in its documentation and selects "Customer Portal"
- **THEN** the chapter stores `[[Customer Portal#delta:<id>]]` and shows a badge "Customer Portal" that opens its details in the state of "CRM Renewal"

#### Scenario: Metatype not mentionable

- **GIVEN** "CRM Renewal" also proposes "Portal Backend" of the metatype "Application", which is not mentionable before go-live
- **WHEN** Michael types `[[Portal`
- **THEN** "Portal Backend" is not offered

#### Scenario: Planned name

- **GIVEN** "CRM Renewal" renames "CRM-System" to "CRM Cloud"
- **WHEN** Michael opens a chapter of "CRM Renewal" that mentions "CRM-System"
- **THEN** the badge shows "CRM Cloud", and the repository chapter with the same mention shows "CRM-System"

#### Scenario: Removed proposal

- **WHEN** the delta of "Customer Portal" is removed from "CRM Renewal"
- **THEN** its mentions show "[deleted]" in red without a link

#### Scenario: Plateau copy

- **GIVEN** a solution of plateau 1 mentions its proposed "Customer Portal", and a solution of plateau 2 copies that document
- **WHEN** the plateau-2 solution shows the chapter, before and after the go-live of plateau 1
- **THEN** the mention shows "Customer Portal" both times

### Requirement: Mentions at the go-live

The project and plateau go-live SHALL rewrite each `#delta:<id>` mention whose delta has become an entity to `#entity:<id>` in the content they write, and SHALL compare and merge texts in the rewritten form, so that the rewrite causes no documentation conflict. Mentions of entities and of deltas without an entity SHALL stay unchanged.

Trace: US-073, REQ-070, REQ-206, owner decisions 2026-12-07

#### Scenario: Project go-live

- **GIVEN** a chapter of "CRM Renewal" mentions its proposed "Customer Portal"
- **WHEN** "CRM Renewal" goes live
- **THEN** the repository chapter stores `[[Customer Portal#entity:<new id>]]` and shows a badge "Customer Portal"

#### Scenario: Plateau go-live without conflict

- **GIVEN** a solution of plateau 1 proposes "Customer Portal" and mentions it, and an unchanged copy of the chapter is in a solution of plateau 2
- **WHEN** plateau 1 and then plateau 2 go live
- **THEN** no documentation conflict is reported for the chapter, and the repository chapter mentions the entity by its ID

#### Scenario: Changed on both sides

- **GIVEN** the chapter with the mention is changed in the repository and in the solution
- **WHEN** the solution goes live
- **THEN** the documentation conflict is reported, and SCR-070 shows the mention in the rewritten form
