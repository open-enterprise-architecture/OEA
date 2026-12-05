# solution/solution-documentation Specification

## Purpose

Defines the documentation of entities within a solution: the solution documents copied from the repository or seeded from the templates, their editing under the rules of the repository documentation, discarding, the read-only cases, the notice in the repository, the warnings between solutions, the area "Documentation" of SCR-061 and SCR-069 in the state of a solution.

## Requirements

### Requirement: Solution documents

`solution:write` SHALL start a solution document once per solution, entity or delta `new`, and active collection offered to the metatype, by copying the repository document with its chapters, or seeding the templates without one; a second start SHALL give 409. The repository SHALL stay unchanged until the go-live.

Trace: REQ-206, US-158, owner decisions 2026-12-05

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

`solution:write` SHALL discard a solution document with `If-Match`, deleting it with its chapters and versions, audited. Removing a delta `new` SHALL discard its solution documents.

Trace: REQ-206

#### Scenario: Discard

- **WHEN** Michael discards the documentation of "CRM" in "Arc42 Architecture" in "CRM Renewal"
- **THEN** the solution document is gone, the repository document is unchanged, and the solution shows the repository document again

#### Scenario: Delta removed

- **WHEN** Michael removes the delta `new` "Salesforce", which has a solution document
- **THEN** the solution document is gone too

### Requirement: Read-only solution documentation

The documentation of a retiring entity, of a solution in status `implemented` or `archived` or in plateau mode, and of an archived or unassigned collection SHALL be read-only in a solution, with 409 on every write that changes nothing and is not audited, and every read SHALL name the reason.

Trace: REQ-206, owner decision 2026-12-05

#### Scenario: Retiring entity

- **WHEN** Michael saves a chapter of the documentation of "CRM-Legacy", which "CRM Renewal" retires
- **THEN** the save is rejected with 409, and the documentation reads as read-only with the reason `retiring`

#### Scenario: Implemented solution

- **WHEN** Michael saves a chapter in a solution in status `implemented`
- **THEN** the save is rejected with 409 `solution-completed`, as for deltas

#### Scenario: Plateau mode

- **WHEN** Michael opens the documentation of "CRM" in the solution "ERP Extension", which targets the plateau "Target 2027", and starts a solution document
- **THEN** the repository document is shown read-only with the reason `plateau-mode`, the start is rejected with 409, and a later go-live of "Target 2027" leaves the repository documentation unchanged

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
