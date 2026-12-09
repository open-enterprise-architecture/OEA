# solution/solution-documentation Specification

## Purpose

Defines the documentation of entities within a solution: the solution documents copied from the repository or seeded from the templates, their editing under the rules of the repository documentation, discarding, the read-only cases, the notice in the repository, the warnings between solutions, the area "Documentation" of SCR-061 and SCR-069 in the state of a solution.

## Requirements

### Requirement: Solution documents

`solution:write` SHALL start a solution document once per solution, entity or delta `new`, and active collection offered to the metatype, by copying the document of its source with its chapters, the repository document in project mode, or seeding the templates without one; a second start SHALL give 409. The repository SHALL stay unchanged until the go-live.

Trace: REQ-206, US-158, US-159, owner decisions 2026-12-05

#### Scenario: Copy of the repository document

- **WHEN** Michael starts the documentation of "CRM" in "Arc42 Architecture" in the solution "CRM Renewal", and the repository document has 12 chapters with 3 written
- **THEN** the solution document has the same 12 chapters with their titles, aliases, content and order, and the repository document is unchanged

#### Scenario: New entity

- **WHEN** Michael starts the documentation of the delta `new` "Salesforce" in "Arc42 Architecture"
- **THEN** the solution document has the 12 templates as root chapters with empty content

#### Scenario: Second start

- **WHEN** Michael starts the documentation of "CRM" in "Arc42 Architecture" in "CRM Renewal" again
- **THEN** the request is rejected with 409, and the solution document is unchanged

#### Scenario: Without permission

- **WHEN** a person without `solution:write` starts a solution document
- **THEN** the request is rejected with 403, and no solution document exists

### Requirement: Editing a solution document

The chapters of a solution document SHALL be created, changed, moved, deleted, versioned and restored as in the repository, with `solution:write`, `If-Match` and the same limits: a title of 1–200 characters, an alias of at most 60, content of at most 100 000, at most 500 chapters and a depth of 5. Every accepted write SHALL be audited naming the solution.

Trace: REQ-206, REQ-132, REQ-133, owner decision 2026-12-05

#### Scenario: Save in the solution

- **WHEN** Michael saves the chapter "Quality Goals" of "CRM" in "CRM Renewal"
- **THEN** the solution chapter has the new content and a new version, and the repository chapter keeps its content

#### Scenario: Limits

- **WHEN** Michael saves content of 100 000 characters and then of 100 001 characters in a solution chapter
- **THEN** the first is saved, and the second is rejected with 400

#### Scenario: Stale save

- **WHEN** Michael saves a solution chapter that Anna saved in the same solution since he opened it
- **THEN** the save is rejected with 412

### Requirement: Reading solution documentation

`entity:read` SHALL list the documents of an entity in the state of a solution: the solution document where one exists, otherwise the repository document read-only, and the offered collections. A solution document SHALL be read with its chapters, progress and changed chapters.

Trace: REQ-206, US-158

#### Scenario: Not yet started

- **WHEN** Michael opens the documentation of "CRM" in "CRM Renewal" without a solution document
- **THEN** the repository document is shown read-only with "Edit in this solution" for holders of `solution:write`

#### Scenario: Changed chapters

- **WHEN** Michael has changed 2 chapters and added 1 in the solution document of "CRM"
- **THEN** the document names these 3 chapters as changed

### Requirement: Discard a solution document

`solution:write` SHALL discard a solution document with `If-Match`, deleting it with its chapters and versions, audited. Removing a delta `new` SHALL discard its solution documents in its own solution; those of other solutions SHALL stay as orphaned documents.

Trace: REQ-206, US-159, owner decision 2026-12-06

#### Scenario: Discard

- **WHEN** Michael discards the documentation of "CRM" in "Arc42 Architecture" in "CRM Renewal"
- **THEN** the solution document is gone, the repository document is unchanged, and the solution shows the repository document again

#### Scenario: Delta removed

- **WHEN** Michael removes the delta `new` "Salesforce", which has a solution document
- **THEN** the solution document is gone too

### Requirement: Revision notice in the repository

The repository documentation of an entity in a collection SHALL name every active solution with a solution document for it. SCR-069 SHALL show "Being revised in solution X" with a link to the solution document.

Trace: REQ-206, owner decision 2026-12-05

#### Scenario: Notice

- **WHEN** Anna opens the documentation of "CRM" in "Arc42 Architecture" in the repository while "CRM Renewal" has a solution document for it
- **THEN** the page shows "Being revised in solution CRM Renewal" with a link

#### Scenario: Completed solution

- **WHEN** "CRM Renewal" has gone live
- **THEN** the notice is gone

### Requirement: Warnings between solutions

When two active solutions have a solution document for the same entity and collection, each SHALL show a warning naming the other solution, on the document and in the area "Documentation". The warning SHALL NOT block any write or the go-live.

Trace: REQ-206, owner decision 2026-12-05

#### Scenario: Parallel revision

- **WHEN** "CRM Renewal" and "Cloud Move" both have a solution document of "CRM" in "Arc42 Architecture"
- **THEN** each shows a warning naming the other, and both can save and go live

### Requirement: Area "Documentation" on the page "Solution"

SCR-061 SHALL list the solution documents, paged with 1–200 entries and 50 by default, each with the entity, the collection, the number of changed chapters, the number of conflicts and the warnings, with "Open" and, for `solution:write`, "Discard changes" with a confirmation.

Trace: REQ-206, US-158

#### Scenario: List

- **WHEN** Michael opens "CRM Renewal" with solution documents of "CRM" and "Salesforce"
- **THEN** the area "Documentation" lists both with their changed chapters, and "Open" opens SCR-069 in the state of the solution

#### Scenario: Paging

- **WHEN** a solution has 51 solution documents and the default page is read
- **THEN** 50 are listed with "Load more", while a page size of 200 is accepted and 201 is rejected with 400

### Requirement: Documentation page in the state of a solution

SCR-069 opened from a solution SHALL be marked "Solution: <name>", edit the solution document with the actions of the repository page, mark the changed chapters, and offer "Show repository state". Without a solution document, the first edit SHALL start it after a confirmation.

Trace: REQ-206, US-158, owner decision 2026-12-05

#### Scenario: Edit in the solution

- **WHEN** Michael opens the documentation of "CRM" from "CRM Renewal" and chooses "Edit in this solution"
- **THEN** the solution document is started, the page is marked "Solution: CRM Renewal", and saves go to the solution

#### Scenario: Changed marker

- **WHEN** Michael has saved "Quality Goals" in the solution
- **THEN** the chapter tree marks "Quality Goals" as changed in the solution

### Requirement: Read-only cases of solution documentation

The documentation of an entity retired by the solution or a predecessor-plateau solution, of a subject no longer in the baseline, of a solution in status `implemented` or `archived`, and of an archived or unassigned collection SHALL be read-only in a solution. Every write SHALL answer 409, change nothing and not be audited, and every read SHALL name the reason.

Trace: REQ-206, US-159, owner decisions 2026-12-05

#### Scenario: Retiring entity

- **WHEN** Michael saves a chapter of the documentation of "CRM-Legacy", which "CRM Renewal" retires
- **THEN** the save is rejected with 409, and the documentation reads as read-only with the reason `retiring`

#### Scenario: Retired by a predecessor

- **WHEN** "CRM Replacement" of "Target 2027" retires "Legacy CRM", and Michael starts its documentation in a solution of "Target 2028" with the basis `predecessor`
- **THEN** the start is rejected with 409, and the documentation reads as read-only with the reason `retiring`

#### Scenario: Implemented solution

- **WHEN** Michael saves a chapter in a solution in status `implemented`
- **THEN** the save is rejected with 409 `solution-completed`, as for deltas

### Requirement: Documentation in plateau mode

A solution that targets a plateau SHALL document like a project solution. Its first edit SHALL copy the document of its basis: the repository for `catalog`; for `predecessor`, that of an active solution of the nearest predecessor plateau that has one, else of the repository, else the templates.

Trace: REQ-206, US-159, owner decisions 2026-12-05

#### Scenario: Basis catalog

- **WHEN** Michael starts the documentation of "CRM" in "ERP Extension", which targets "Target 2027" with the basis `catalog`
- **THEN** the solution document is a copy of the repository document

#### Scenario: Copy from the predecessor

- **WHEN** "CRM Replacement" of "Target 2027" changed "Quality Goals" of "CRM", and Michael starts the documentation of "CRM" in "Analytics Platform" of "Target 2028" with the basis `predecessor`
- **THEN** the solution document is a copy of the document of "CRM Replacement" with its "Quality Goals"

#### Scenario: Chain of predecessors

- **WHEN** only a solution of "Target 2027" has a document of "CRM", and Michael starts it in a solution of "Phase 2", whose predecessor "Target 2028" has the basis `predecessor`
- **THEN** the solution document is a copy of the document of the solution of "Target 2027"

#### Scenario: No predecessor document

- **WHEN** no predecessor-plateau solution has a document of "CRM"
- **THEN** the solution document is a copy of the repository document

### Requirement: Choosing the predecessor version

When several active solutions of the nearest predecessor plateau with a document qualify, the start SHALL require one of them as the source, else 422 naming `sourceDocumentId`. The list SHALL name each candidate with its solution, last change and changed chapters, and a source outside the candidates SHALL give 422.

Trace: REQ-206, owner decision 2026-12-05

#### Scenario: Choice offered

- **WHEN** "CRM Replacement" and "ERP Extension" of "Target 2027" both have a document of "CRM", and Michael chooses "Edit in this solution" in "Analytics Platform" of "Target 2028"
- **THEN** both versions are listed with their solution, last change and changed chapters, and the copy uses the one he chooses

#### Scenario: Source missing

- **WHEN** the start names no source while two candidates exist
- **THEN** it is rejected with 422 naming `sourceDocumentId`, and no solution document exists

#### Scenario: One candidate

- **WHEN** only "CRM Replacement" has a document of "CRM"
- **THEN** the start copies it without a choice

### Requirement: Proposed entities of a predecessor

An entity a predecessor-plateau solution proposes SHALL be documentable in the later solution, by its delta. When that solution goes live, the later document SHALL be bound to the created entity. A document whose subject left the baseline, also by the removal of the delta, SHALL be kept, read-only with the reason `not-in-baseline`, discardable, reassignable and not applied at the go-live.

Trace: REQ-206, US-159, owner decisions 2026-12-05

#### Scenario: Document a proposed entity

- **WHEN** "CRM Replacement" of "Target 2027" proposes "Salesforce" with a document, and Michael starts its documentation in "Analytics Platform" of "Target 2028"
- **THEN** the solution document is a copy of the document of "CRM Replacement"

#### Scenario: Predecessor goes live

- **WHEN** "Target 2027" goes live and "Salesforce" is created
- **THEN** the document of "Analytics Platform" belongs to the entity "Salesforce"

#### Scenario: Predecessor archived

- **WHEN** "CRM Replacement" is archived before "Target 2027" goes live
- **THEN** the document of "Salesforce" in "Analytics Platform" is read-only with the reason `not-in-baseline`, can be discarded, and is not applied when "Target 2028" goes live

#### Scenario: Predecessor removes the delta

- **WHEN** Michael removes the delta `new` "Salesforce" from "CRM Replacement" while "Analytics Platform" has a document of it
- **THEN** the confirmation names 1 document of another solution, the removal is not blocked, and the document of "Analytics Platform" is kept as "No longer in the baseline" with the name "Salesforce"

### Requirement: Predecessor notice

When the source solution changes the copied document after the copy, the solution document SHALL name it and the chapters it changed since, on SCR-069 and in the area "Documentation". The notice SHALL NOT block a write or a go-live.

Trace: REQ-206, owner decision 2026-12-05

#### Scenario: Notice

- **WHEN** "CRM Replacement" saves "Risks" of "CRM" after "Analytics Platform" copied its document
- **THEN** the document of "Analytics Platform" shows "Changed in CRM Replacement since the copy" naming "Risks"

#### Scenario: Not changed

- **WHEN** the source solution has not changed the document since the copy
- **THEN** no notice is shown

### Requirement: Reassigning an orphaned document

`solution:write` SHALL assign an orphaned solution document to another entity or delta `new` in the content of the solution, with `If-Match`, when the collection is offered and writable for it, else 422; an unknown target SHALL give 404, and a document of the target and collection 409. The document SHALL keep its chapters and no longer be orphaned, and the reassignment SHALL be audited.

Trace: REQ-206, US-159, owner decision 2026-12-06

#### Scenario: Assigned to another entity

- **WHEN** Michael assigns the orphaned document of "Salesforce" in "Analytics Platform" to the entity "CRM", which has no solution document of "Arc42 Architecture"
- **THEN** the document belongs to "CRM" with its chapters, is no longer marked "No longer in the baseline", and `documentation.document-reassigned` is written

#### Scenario: Target already documented

- **WHEN** Michael assigns it to "ERP-Core", which already has a solution document of "Arc42 Architecture" in "Analytics Platform"
- **THEN** the request is rejected with 409, and the document stays orphaned

#### Scenario: Collection not offered

- **WHEN** Michael assigns it to an entity whose metatype has no "Arc42 Architecture"
- **THEN** the request is rejected with 422, and the document stays orphaned

#### Scenario: Taken live against the new subject

- **WHEN** the reassigned document goes live with "Target 2028", and "CRM" has a repository document of "Arc42 Architecture"
- **THEN** its chapters are added to the repository document of "CRM", and the existing chapters of "CRM" stay

### Requirement: Chapter references in solution copies

A chapter reference SHALL resolve to the corresponding chapter in every copy of its document: the solution copy of a repository document, the copy from a predecessor-plateau solution, the repository after the go-live and after the plateau go-live, including chapters created in a solution. A chapter reference alone SHALL NOT cause a documentation conflict.

Trace: US-131 AC2–AC4, REQ-134, REQ-206

#### Scenario: Reference in the solution copy

- **GIVEN** the repository chapter "Context" of "CRM" refers to "Building block view"
- **WHEN** Michael starts the documentation of "CRM" in the solution "CRM Renewal"
- **THEN** the reference in the solution chapter "Context" shows "Building block view" and selects the solution chapter

#### Scenario: Chapter created in a solution

- **GIVEN** Michael adds the chapter "Risks" in "CRM Renewal" and refers to it from "Context"
- **WHEN** "CRM Renewal" goes live
- **THEN** the repository chapter "Context" shows the reference "Risks" as a link to the repository chapter "Risks"

#### Scenario: Plateau copy

- **GIVEN** a solution of plateau 1 adds the chapter "Risks" and refers to it, and a solution of plateau 2 copies that document
- **WHEN** plateau 1 and then plateau 2 go live
- **THEN** the reference resolves in the plateau-2 copy and in the repository after each go-live

#### Scenario: No conflict from references

- **GIVEN** the solution copy of "Context" is unchanged and contains a reference
- **WHEN** "CRM Renewal" goes live
- **THEN** no documentation conflict is reported for "Context"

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
