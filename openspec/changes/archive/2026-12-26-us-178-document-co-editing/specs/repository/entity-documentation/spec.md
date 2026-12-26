# Delta: repository/entity-documentation

## MODIFIED Requirements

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
