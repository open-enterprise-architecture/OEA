# metamodel/document-collections Specification

## Purpose

Defines the document collections of the metamodel: documentation types with chapter templates, assigned to element types, and the shipped Arc42 template.

## Requirements

### Requirement: Document collection definitions

`metamodel:write` SHALL create, change and delete document collections, changes and deletes with `If-Match`, not in `import-only`: a name of 1–200 characters unique ignoring case, a description of up to 2000, up to 200 assigned element metatypes of the instance (their subtypes included) and chapter templates. At most 50 collections SHALL exist. Changes SHALL be audited.

Trace: US-070 AC1, REQ-067, owner decisions 2026-11-29

#### Scenario: Create a collection

- **WHEN** Kurt creates "Arc42 Standard" with 12 chapters and assigns it to "Application Component"
- **THEN** the collection is stored with version 1, `metamodel.document-collection-created` is audited, and the collections offered for "Application Component" and for its subtypes include it

#### Scenario: Name taken

- **WHEN** Kurt creates "arc42 standard" while "Arc42 Standard" exists
- **THEN** the request is rejected with 409 `name-taken`, and nothing is stored

#### Scenario: Name and description limits

- **WHEN** Kurt saves names of 1 and 200 characters and a description of 2000, then a name of 0 or 201 characters or a description of 2001
- **THEN** the first are accepted, the others are rejected with 400

#### Scenario: Connection metatype assigned

- **WHEN** Kurt assigns the connection metatype "Data Flow"
- **THEN** the request is rejected with 422 naming `metatypeIds`

#### Scenario: Assignment limit

- **WHEN** Kurt assigns 200 element metatypes, and then 201
- **THEN** 200 are accepted, and 201 are rejected with 400

#### Scenario: Collection limit

- **WHEN** Kurt creates the 50th collection, and then a 51st
- **THEN** the 50th is stored, and the 51st is rejected with 422 naming the limit

#### Scenario: Deleted metatype

- **WHEN** a metatype assigned to "Arc42 Standard" is deleted
- **THEN** the collection no longer names it

#### Scenario: Without metamodel:write

- **WHEN** a holder of `entity:read` creates a collection
- **THEN** the request is rejected with 403, and the holder can still list the collections

#### Scenario: Stale version and locked instance

- **WHEN** an update or a delete carries a replaced version, no `If-Match`, or the instance is `import-only`
- **THEN** it is rejected with 412, 428 or 403 `metamodel-locked`, and nothing changes

### Requirement: Chapter templates

A collection SHALL hold 0–100 chapter templates in order, each with a `chapterId` (kebab-case, 1–60 characters, unique in the collection), a title of 1–200 characters and a prompt of up to 2000. Saving SHALL store the order as sent and keep the identity of every template whose `chapterId` stays.

Trace: US-070 AC1, AC3, REQ-067

#### Scenario: Reorder

- **WHEN** Kurt moves "Constraints" before "Introduction and Goals" and saves
- **THEN** the collection lists "Constraints" first

#### Scenario: Duplicate chapter ID

- **WHEN** two templates have the `chapterId` "glossary"
- **THEN** the request is rejected with 422 naming the second

#### Scenario: Chapter ID format and limits

- **WHEN** Kurt saves the IDs "a" and one of 60 characters, then "Glossary", "a_b" and one of 61 characters
- **THEN** the first are accepted, the others are rejected with 400

#### Scenario: Title and prompt limits

- **WHEN** Kurt saves a title of 1 and of 200 characters and a prompt of 2000, then a title of 0 or 201 characters or a prompt of 2001
- **THEN** the first are accepted, the others are rejected with 400

#### Scenario: Template limit

- **WHEN** a collection has 100 templates, and then 101
- **THEN** 100 are accepted, and 101 are rejected with 400

### Requirement: Texts per locale

A collection SHALL keep its texts in the locale it was created in. A write in another of `de`, `en`, `fr` and `it` SHALL store the name, description, titles and prompts as labels of that locale; a read in a locale SHALL return its labels, else the base texts.

Trace: US-070, ADR-025, owner decisions 2026-11-29

#### Scenario: Translate a title

- **GIVEN** "Arc42 Standard" was created in English
- **WHEN** Sabine saves the title "Randbedingungen" for "constraints" in German
- **THEN** a German read shows "Randbedingungen", and an English read still shows "Constraints"

### Requirement: Arc42 template

`importDocumentCollectionTemplate` with `arc42` (`metamodel:write`) SHALL create an editable copy named "Arc42 Architecture", or "(2)", "(3)" when taken, with the 12 Arc42 chapters, their titles and prompts in the importer's language and labels for the other of en and de, assigned to no type. The prompts SHALL be OEA's own text.

Trace: US-070 AC2, REQ-067, ADR-043, owner decisions 2026-11-29

#### Scenario: Import Arc42

- **WHEN** Kurt clicks "Import standard Arc42"
- **THEN** "Arc42 Architecture" exists with 12 chapters from "Introduction and Goals" to "Glossary", audited with `cause: template-import`, and Kurt can edit it

#### Scenario: Second import

- **WHEN** Kurt imports Arc42 again
- **THEN** "Arc42 Architecture (2)" is created

#### Scenario: German reader

- **GIVEN** Kurt imported Arc42 in English
- **WHEN** Anna reads the collection in German
- **THEN** she sees "Einführung und Ziele" as the first chapter

#### Scenario: Unknown template

- **WHEN** a template `iso-25010` is imported
- **THEN** the request is rejected with 404

### Requirement: Delete a collection

`metamodel:write` SHALL delete, with `If-Match`, a collection without documentation, with its templates, assignment and labels, audited as `metamodel.document-collection-deleted`. A collection with documentation SHALL be rejected with 422 naming the number of documented entities, and nothing SHALL change. Every read SHALL name that number, which counts deleted entities too.

Trace: REQ-067 AC5, owner decisions 2026-11-29

#### Scenario: Delete

- **WHEN** Kurt deletes "Arc42 Architecture", which has no documentation, with its current version
- **THEN** the collection is gone and `metamodel.document-collection-deleted` is audited

#### Scenario: Collection with documentation

- **WHEN** Kurt deletes a collection with documentation for 3 entities
- **THEN** the request is rejected with 422 naming 3, and the collection stays

#### Scenario: Documentation of a deleted entity

- **WHEN** the only entity documented in a collection is deleted, and Kurt deletes the collection
- **THEN** the request is rejected with 422 naming 1, since the entity can be restored with its documentation

### Requirement: Archive a collection

`metamodel:write` SHALL archive and unarchive a collection with `If-Match`, audited as `metamodel.document-collection-archived` and `-unarchived`. An archived collection SHALL be read-only, SHALL NOT be offered for a metatype and SHALL be listed only on request; its existing documentation SHALL stay readable and read-only.

Trace: REQ-067 AC5, owner decisions 2026-11-29

#### Scenario: Archive

- **WHEN** Kurt archives "Arc42 Architecture" assigned to "Application Component"
- **THEN** it is no longer offered for "Application Component", the list shows it only with archived collections included, and the archiving is audited

#### Scenario: Change an archived collection

- **WHEN** Kurt saves a change to an archived collection, or archives it again
- **THEN** the request is rejected with 409, and nothing changes

#### Scenario: Unarchive

- **WHEN** Kurt unarchives "Arc42 Architecture"
- **THEN** it is offered for "Application Component" again

### Requirement: Section "Document collections"

SCR-030 SHALL list the collections with name, number of chapters and assigned types, archived ones with the filter "Show archived", and offer "New", "Edit", "Archive", "Unarchive", "Delete" (only without documentation) and "Import standard Arc42" to `metamodel:write`, read-only otherwise and in `import-only`. The dialog SHALL reorder chapters by drag and by keyboard.

Trace: US-070, REQ-067

#### Scenario: Reorder by keyboard

- **WHEN** Kurt focuses "Constraints" and presses Alt+ArrowUp
- **THEN** it moves one position up

#### Scenario: Reader

- **WHEN** a holder of `entity:read` without `metamodel:write` opens the section
- **THEN** the collections are listed without "New", "Edit", "Archive", "Delete" and "Import standard Arc42"
