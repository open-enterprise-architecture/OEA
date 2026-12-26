# repository/entity-documentation Specification

## Purpose

Defines the documentation of an entity in the repository: a document per entity and document collection with free, nested chapters, their versions and progress, the cases in which a document is read-only, and the page that edits it.

## Requirements

### Requirement: Documents of an entity

An entity SHALL be documentable in every active collection assigned to its metatype or a base type. `entity:write` SHALL start a document once per entity and collection, seeding the templates as root chapters titled in the author's locale; a second start SHALL give 409. `entity:read` SHALL list the documents and the offered collections with progress. A deleted entity SHALL answer 404.

Trace: US-071 AC1, REQ-069, owner decisions 2026-11-29 and 2026-12-05

#### Scenario: Offered collections

- **WHEN** Michael opens the documentation of the application component "CRM" and "Arc42 Architecture" is assigned to "Application Component"
- **THEN** "Arc42 Architecture" is listed as offered with 0 written chapters

#### Scenario: Start a document

- **WHEN** Michael starts the documentation of "CRM" in "Arc42 Architecture" with the locale `de`
- **THEN** the document has the 12 templates as root chapters with their German titles and empty content, and the start is audited

#### Scenario: Start without permission

- **WHEN** a reader without `entity:write` starts a document
- **THEN** the request is rejected with 403, and no document exists

### Requirement: Chapters

`entity:write` SHALL create, rename, change and delete chapters with `If-Match`. A chapter SHALL have a title of 1–200 characters, an optional kebab-case alias of at most 60 characters unique in the document ignoring case, Markdown content of at most 100 000 characters, a parent and a position. A document SHALL hold at most 500 chapters. Deleting a chapter SHALL delete its subchapters.

Trace: US-129 AC1 AC2, US-130 AC4, REQ-132, REQ-133

#### Scenario: New chapter

- **WHEN** Michael adds the chapter "Risks" to the document of "CRM"
- **THEN** it is added at the end of its siblings with empty content

#### Scenario: Alias taken

- **WHEN** Michael sets the alias "context" that another chapter of the document has as "Context"
- **THEN** the request is rejected with 409 naming `alias`, and the chapter keeps its alias

#### Scenario: Limits

- **WHEN** Michael saves a title of 200 characters, content of 100 000 characters or the 500th chapter
- **THEN** it is saved, while 201 characters, 100 001 characters or a 501st chapter are rejected

#### Scenario: Delete with subchapters

- **WHEN** Michael deletes "Building Block View", which has 3 subchapters, and confirms the warning naming 3
- **THEN** the chapter and its 3 subchapters are gone, and the deletion is audited with their number

### Requirement: Nesting and moving

A chapter SHALL be moved under another chapter of the same document or to the root, with a position among its new siblings, with `If-Match`. A move or a creation that would exceed a depth of 5 or create a cycle SHALL be rejected with 422, and nothing SHALL change.

Trace: US-130 AC1 AC2 AC3, REQ-133

#### Scenario: Create a subchapter

- **WHEN** Michael creates "Whitebox Overall System" under "Building Block View"
- **THEN** it is a child of "Building Block View" and shows indented in the tree

#### Scenario: Move by drag

- **WHEN** Michael drags "Quality Scenarios" onto "Quality Requirements" in the tree
- **THEN** "Quality Scenarios" becomes the last child of "Quality Requirements", its parent and position are stored, and the tree shows it at once

#### Scenario: Depth limit

- **WHEN** Michael creates a subchapter under a chapter at depth 4, and then one under a chapter at depth 5
- **THEN** the first is created at depth 5, and the second is rejected with "Maximum depth (5) reached"

#### Scenario: Cycle

- **WHEN** Michael moves "Building Block View" under its own subchapter
- **THEN** the move is rejected with 422, and the tree is unchanged

### Requirement: Guiding questions and templates

A chapter seeded from a template SHALL show the template's prompt in the reader's locale while the template exists. Renaming or moving the chapter SHALL keep the link. A removed template SHALL leave its chapter as an ordinary chapter with its title and content. "New chapter" SHALL offer the templates without a chapter in the document.

Trace: US-071 AC1, owner decisions 2026-11-29 and 2026-12-05

#### Scenario: Guiding question

- **WHEN** Michael opens the chapter "Kontext und Abgrenzung" seeded from the template `system-context`
- **THEN** the chapter shows the German prompt of that template

#### Scenario: Removed template

- **WHEN** Kurt removes the template `system-context` from "Arc42 Architecture" while "CRM" has written that chapter
- **THEN** the chapter of "CRM" keeps its title and content and shows no guiding question

#### Scenario: Template offered again

- **WHEN** Michael has deleted the chapter seeded from `glossary` and opens "New chapter"
- **THEN** "Glossary" is offered as a template, and adding it links the new chapter to the template

### Requirement: Progress

Every read of a document SHALL name the chapters with content and the total number of chapters. Content that is empty or only whitespace SHALL count as not written.

Trace: US-071 AC2 AC4, REQ-069

#### Scenario: Progress

- **WHEN** 3 of the 12 chapters of the document of "CRM" have content
- **THEN** the progress reads "3 / 12 written", and the 9 open chapters are marked in the tree

### Requirement: Chapter versions

The saves of one person in the session of a document SHALL form one version per chapter, closed by the windows of the system settings, on leaving, and before a restore, another write or a go-live. Every other changing save SHALL write a version. `entity:read` SHALL list them newest first, paged, and read one; `entity:write` SHALL restore one with `If-Match` as a new version, audited with its number.

Trace: US-178 AC3, owner decisions 2026-12-05 and 2026-12-25, REQ-199 AC6, AC7, design D6

#### Scenario: Versions

- **WHEN** Michael saves the chapter "Quality Goals" twice through the API
- **THEN** the chapter has the versions 1 to 3, the newest first, with time and author

#### Scenario: One version per person

- **WHEN** Michael and Anna write in "Quality Goals" for 5 minutes, pausing less than 2 minutes
- **THEN** the list has one new version by Michael and one by Anna, each with the text at its author's last save

#### Scenario: Idle window

- **WHEN** Michael writes, writes again 1 minute 59 seconds later, and again 2 minutes after that
- **THEN** the first two belong to one version, and the third opens a new one

#### Scenario: Number of an open version

- **GIVEN** Anna's open version of "Quality Goals" has the number 7
- **WHEN** she writes on and the chapter reaches version 8
- **THEN** her version has the number 8, and reading version 7 answers 404

#### Scenario: Restore

- **WHEN** Michael restores version 1 of "Quality Goals" at version 3
- **THEN** version 4 holds the content of version 1, and the restore is audited naming version 1

#### Scenario: Unchanged save

- **WHEN** Michael saves a chapter without a change
- **THEN** no version is written, and nothing is audited

### Requirement: Read-only documents

A document SHALL be read-only, with 409 on every write, while its collection is archived or is no longer assigned to the entity's metatype or a base type. Every read SHALL name the reason. Such a collection SHALL NOT be offered for a new document.

Trace: REQ-067 AC5, owner decision 2026-11-29

#### Scenario: Archived collection

- **WHEN** Kurt archives "Arc42 Architecture" and Michael then saves a chapter of the document of "CRM"
- **THEN** the save is rejected with 409, and the document reads as read-only with the reason `archived`

#### Scenario: Unassigned collection

- **WHEN** "Arc42 Architecture" is no longer assigned to "Application Component"
- **THEN** the document of "CRM" stays readable and is read-only with the reason `not-assigned`

### Requirement: Concurrency and audit

Every write through the API SHALL need `If-Match` with the version of the chapter, or of the document for structure changes: 428 without it, 412 when stale. Every write SHALL be audited with the entity, the collection and the chapter, without the content; the saves of a session SHALL be audited when their version opens and when it closes. Rejected writes SHALL NOT be audited.

Trace: REQ-069, REQ-203, owner decision 2026-12-05, design D6

#### Scenario: Stale save

- **WHEN** Michael saves a chapter through the API that Anna saved since he read it
- **THEN** the save is rejected with 412, and Anna's content stays

#### Scenario: Audit of a session

- **WHEN** Michael writes in "Quality Goals" for 5 minutes and leaves
- **THEN** the audit names him, the chapter, the begin and the end of his version, and holds no text

### Requirement: Entity documentation page

SCR-069 SHALL show the documentation of one entity in one collection. The chapter tree SHALL be reorderable by drag and by Alt+Arrow keys and offer "New chapter", "New subchapter", "Rename" and "Delete". The selected chapter SHALL show its guiding question, the editor, the state of saving and "Versions". Without `entity:write`, or for a read-only document, the page SHALL be read-only.

Trace: US-071 AC3, US-129 AC3, US-130 AC1 AC2 AC4, US-178 AC2, owner decisions 2026-11-29 and 2026-12-25

#### Scenario: Chapter navigation

- **WHEN** Michael opens the documentation of "CRM" in "Arc42 Architecture"
- **THEN** the tree shows the chapters in their order with the open ones marked, and the selected chapter is highlighted

#### Scenario: Reader

- **WHEN** a reader with `entity:read` only opens the page
- **THEN** the content is rendered, and no edit action is offered

#### Scenario: Change the chapter while writing

- **WHEN** Michael types and selects another chapter at once
- **THEN** no question appears, and his text is saved

### Requirement: Versions from a solution

A chapter version written by a go-live SHALL name the solution, keep the last author of the solution chapter as its author, and be listed and restored like every other version. The audit SHALL name the person who took the solution live.

Trace: REQ-206, owner decision 2026-12-05

#### Scenario: Version from a go-live

- **WHEN** "CRM Renewal" goes live with a change of "Quality Goals" saved by Michael, and Kurt takes it live
- **THEN** the new version of "Quality Goals" has Michael as its author and names "CRM Renewal", and the audit names Kurt

#### Scenario: Restore before the go-live

- **WHEN** Anna restores the version of "Quality Goals" before the go-live
- **THEN** a new version holds that content, as for every restore
