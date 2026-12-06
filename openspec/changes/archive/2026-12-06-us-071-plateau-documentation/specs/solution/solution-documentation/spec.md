## MODIFIED Requirements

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

### Requirement: Discard a solution document

`solution:write` SHALL discard a solution document with `If-Match`, deleting it with its chapters and versions, audited. Removing a delta `new` SHALL discard its solution documents in its own solution; those of other solutions SHALL stay as orphaned documents.

Trace: REQ-206, US-159, owner decision 2026-12-06

#### Scenario: Discard

- **WHEN** Michael discards the documentation of "CRM" in "Arc42 Architecture" in "CRM Renewal"
- **THEN** the solution document is gone, the repository document is unchanged, and the solution shows the repository document again

#### Scenario: Delta removed

- **WHEN** Michael removes the delta `new` "Salesforce", which has a solution document
- **THEN** the solution document is gone too

## REMOVED Requirements

### Requirement: Read-only solution documentation

**Reason**: Plateau-mode solutions document now; the reason `plateau-mode` is dropped, and the reason `not-in-baseline` is added. The other read-only cases move to "Read-only cases of solution documentation".

**Migration**: see "Read-only cases of solution documentation".

## ADDED Requirements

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
