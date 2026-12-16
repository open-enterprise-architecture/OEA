# continuum/content-packages Specification

## Purpose

The import of continuum content packages (UC-18): the JSON and YAML format of building blocks and TRM categories against the continuum model, safe parsing with a located error list, validation by the write rules, the preview, conflicts with Skip and Update, the atomic and audited import with origin marking, the shipped package "OEA Technical Reference Model" and the import screen SCR-035.

## Requirements

### Requirement: Content package format

A continuum content package SHALL be a JSON or YAML document with package ID, version, name, publisher, optional source, and elements and connections naming their continuum model part, with stable UUIDs stored as external IDs. Parents (TRM categories only) and endpoints SHALL name elements of the same package. A used part that is unset SHALL fail with `CONTINUUM_MODEL_INCOMPLETE`.

Trace: US-113, REQ-113, UC-18 A2, ADR-002, design D1

#### Scenario: Package against the continuum model

- **GIVEN** the continuum model maps `abb` to the organization's metatype "Capability Block"
- **WHEN** Kurt imports a package with an element of the part `abb`
- **THEN** the element is created as a "Capability Block" whose external ID is the UUID of the element

#### Scenario: Unset part

- **GIVEN** the continuum model has `trmCategory` unset
- **WHEN** Kurt previews a package with TRM categories
- **THEN** the answer is 422 with an error `CONTINUUM_MODEL_INCOMPLETE` naming `trmCategory`, and nothing is stored

#### Scenario: Endpoint outside the package

- **WHEN** a connection of the package names a `targetId` that is no element of the package
- **THEN** the answer is 422 with an error naming the field `/connections/0/targetId` and its line

#### Scenario: Parent on a building block

- **WHEN** an element of the part `abb` names a `parentId`
- **THEN** the answer is 422 naming `/elements/0/parentId`

#### Scenario: Package ID boundaries

- **WHEN** Kurt previews packages whose `packageId` has 2, 63, 1 and 64 characters
- **THEN** the first two are previewed, and the last two are rejected with 422 naming `/packageId`

### Requirement: Safe parsing and error list

An uploaded file above the import limit `oea.metamodel.import.max-size` SHALL be rejected with 413 before it is parsed. Other file types, YAML anchors, aliases, tags and merge keys, duplicate keys, nesting above 20, over 5000 elements or 20000 connections SHALL be errors. A rejected package SHALL answer 422 with at most 100 errors of `line`, `field`, `code` and `message`, and SHALL store nothing.

Trace: US-113 AC2, REQ-113 AC2, REQ-184 AC1, AC2, AC4, UC-18 E1, design D2

#### Scenario: Missing mandatory field

- **WHEN** Kurt uploads a YAML file whose element in line 14 has no `name`
- **THEN** the answer is 422 with the error line 14, field `/elements/2/name` and a message, and no building block is imported

#### Scenario: Element count boundary

- **WHEN** Kurt previews a package with exactly 5000 elements, and then one with 5001
- **THEN** the first is previewed, and the second is rejected with 422 naming `/elements`

#### Scenario: Connection count boundary

- **WHEN** Kurt previews a package with exactly 20000 connections, and then one with 20001
- **THEN** the first is previewed, and the second is rejected with 422 naming `/connections`

#### Scenario: Nesting depth boundary

- **WHEN** Kurt previews a file whose deepest value is nested 20 levels, and then one nested 21 levels
- **THEN** the first passes the parser, and the second is rejected with 422

#### Scenario: YAML alias

- **WHEN** Kurt uploads a YAML file that uses an anchor and an alias
- **THEN** the answer is 422 naming the line of the anchor, and nothing is stored

#### Scenario: File size boundary

- **GIVEN** the import limit is 10 MB
- **WHEN** Kurt uploads a file of exactly 10 MB, and then one of 10 MB and one byte
- **THEN** the first is parsed, and the second is answered with 413 `package-too-large` before it is parsed

#### Scenario: Other file type

- **WHEN** Kurt uploads a file `trm.txt`
- **THEN** the answer is 422 with the error `UNSUPPORTED_FILE_TYPE` on `file`

#### Scenario: Error list capped

- **WHEN** a package has 150 elements without a name
- **THEN** the answer lists 100 errors with `truncated` true

### Requirement: Validation by the write rules

A package SHALL be checked by the rules of the write path: connection metatype rules, property types, enum values, lengths, mandatory properties, the industry rule, `PROBLEM_REQUIRED`, the TRM rules and refinement cycles (`REFINEMENT_CYCLE`). The preview SHALL report the rules checkable on the package, the import also those that depend on the repository. Errors SHALL answer 422 and store nothing.

Trace: US-114 AC1, REQ-114 AC1, UC-18 E2, BR-03, design D3

#### Scenario: Cycle in the refinement graph

- **GIVEN** a package in which "A" refines "B", "B" refines "C" and "C" refines "A"
- **WHEN** Kurt previews or imports it
- **THEN** the answer is 422 with an error `REFINEMENT_CYCLE` whose message reads "Cycle detected: A → B → C → A", and no building block is imported

#### Scenario: Chain without cycle

- **WHEN** a package has "A" refines "B" and "B" refines "C"
- **THEN** the preview reports no error

#### Scenario: Cycle through an own refinement

- **GIVEN** "B" and "A" were imported from `oea-trm` 1.0.0, and the organization added its own connection "B refines A"
- **WHEN** Kurt imports version 1.1.0, which adds "A refines B"
- **THEN** the import is answered 422 with `REFINEMENT_CYCLE` naming the field and line of the new connection, and nothing is stored

#### Scenario: TRM depth in the package

- **WHEN** a package nests TRM categories six levels deep
- **THEN** the answer is 422 with `TRM_DEPTH_EXCEEDED` naming the element on level 6, and a package nesting five levels is accepted

#### Scenario: Two preferred standards

- **WHEN** a category of the package has two `preferredStandard` connections
- **THEN** the answer is 422 with `TRM_PREFERRED_NOT_UNIQUE` naming the second connection

#### Scenario: Wrong connection endpoint

- **WHEN** a package connects a pattern to an ABB with the part `implements`
- **THEN** the answer is 422 with `SOURCE_NOT_ALLOWED` naming the connection

#### Scenario: Unknown enum value

- **WHEN** an element sets `continuumLevel` to "galactic"
- **THEN** the answer is 422 naming `/elements/0/values/continuumLevel`

#### Scenario: Mandatory property of the organization

- **GIVEN** the organization mapped its own mandatory property "Owner" to the ABB metatype
- **WHEN** Kurt imports a package with an ABB without "Owner"
- **THEN** the ABB is created incomplete with "Owner" marked as missing, and the log counts it as incomplete

#### Scenario: Mandatory property of the package

- **WHEN** an ABB of the package has no "Continuum Level", which the package mapping makes mandatory
- **THEN** the answer is 422 with `MANDATORY_MISSING` naming the element

### Requirement: Preview before the import

The preview of a shipped or uploaded package SHALL show the package metadata and source, the imported and the new version, the counts per kind, the first 12 top-level TRM category names, the conflicts with their default "Skip", and the imported entities no longer in the package. It SHALL store nothing and SHALL not be audited.

Trace: US-112 AC1, US-113 AC1, REQ-112 AC1, REQ-113 AC1, UC-18 steps 3–4, design D5

#### Scenario: Preview of the shipped package

- **WHEN** Kurt opens the preview of "OEA Technical Reference Model"
- **THEN** he sees the number of ABBs, TRM categories and connections, the main categories and the source naming the TOGAF Standard, and nothing is stored or audited

#### Scenario: Preview of an uploaded file

- **WHEN** Kurt uploads a valid package with 3 ABBs, 2 SBBs and 1 pattern
- **THEN** the preview shows 3 ABBs, 2 SBBs, 1 pattern and 0 of the other kinds

### Requirement: Conflicts with Skip and Update

An element or connection whose external ID exists SHALL be a conflict, skipped unless named in `update`. Update SHALL be allowed only for active, unblocked content of the same package, metatype and endpoints; naming another conflict SHALL fail with 422 `PACKAGE_UPDATE_NOT_ALLOWED`. Update SHALL replace only the locked package content and keep what the organization may write.

Trace: US-114 AC2, REQ-114 AC2, UC-18 A1, BR-04, ADR-049, design D4

#### Scenario: Three conflicts default to Skip

- **GIVEN** 3 building blocks of the package exist already, imported from the same package
- **WHEN** Kurt previews the package and imports it without choosing Update
- **THEN** the preview lists the 3 conflicts with "Skip", and the import creates the others and leaves the 3 unchanged with their origin version

#### Scenario: Update of the same package

- **GIVEN** the ABB "Identity Provider" was imported from `oea-trm` 1.0.0, and the organization set its own property "Owner"
- **WHEN** Kurt imports version 1.1.0 with a new description and names it in `update`
- **THEN** the description is replaced, "Owner" stays, the origin names version 1.1.0, and the ABB has a new version

#### Scenario: Update without change

- **WHEN** Kurt imports version 1.1.0 naming an ABB whose package content is unchanged
- **THEN** the ABB keeps its entity version, and its origin names version 1.1.0

#### Scenario: Evaluation criteria of the organization kept

- **GIVEN** the organization changed the evaluation criteria of the imported category "Data Management"
- **WHEN** Kurt imports a newer version naming it in `update`
- **THEN** the evaluation criteria of the organization stay

#### Scenario: Update of an own entity refused

- **GIVEN** an own ABB has the external ID of a package element
- **WHEN** Kurt names it in `update`
- **THEN** the answer is 422 `PACKAGE_UPDATE_NOT_ALLOWED` naming the ID, and nothing is stored

#### Scenario: Reasons of conflicts that are not updatable

- **WHEN** the conflicts of a package are an own entity, an entity of another package, a deleted entity, an entity of another metatype, a connection with other endpoints and an entity blocked by an open issue of a solution
- **THEN** the preview marks them not updatable with the reasons `own`, `other-package`, `deleted`, `other-type`, `other-endpoints` and `blocked`

#### Scenario: Connection to a skipped foreign entity

- **GIVEN** an own entity has the external ID of a package ABB
- **WHEN** Kurt imports the package, skipping it
- **THEN** the package connections to that ID are skipped with the reason `endpoint-skipped`, and the rest is imported

#### Scenario: Building block no longer in the package

- **GIVEN** the ABB "Legacy Directory" was imported from `oea-trm` 1.0.0, and version 1.1.0 no longer contains it
- **WHEN** Kurt imports version 1.1.0
- **THEN** "Legacy Directory" stays imported with version 1.0.0 and unchanged, and the log lists it as no longer in the package

#### Scenario: Update list boundary

- **WHEN** Kurt imports with 25000 IDs in `update`, and then with 25001
- **THEN** the first is processed, and the second is rejected with 422 naming `update`

### Requirement: Atomic and audited import

The import SHALL write all elements, parents and connections in one transaction through the write path of entities with the origin set, and SHALL roll back everything on any error. Each import SHALL be stored with package, version, source, SHA-256, person and counts, and audited as `continuum.package-imported` with one batch ID; a rejected import SHALL be audited as `continuum.package-rejected`.

Trace: US-112 AC2, US-113 AC3, US-114 AC3, REQ-114 AC3, UC-18 BR-01, BR-02, REQ-175, design D6

#### Scenario: Import log

- **WHEN** Kurt imports a package with 40 TRM categories and 40 ABBs into an empty continuum
- **THEN** the log reports 40 TRM categories and 40 ABBs created, 0 updated and 0 skipped, and each carries the origin with the package name and version

#### Scenario: Rollback on a database error

- **GIVEN** a package with 50 building blocks
- **WHEN** the database fails after 20 of them were written
- **THEN** the whole import is rolled back, 0 building blocks exist, and no import row is stored

#### Scenario: Imported content is read-only

- **WHEN** Kurt renames an ABB right after importing it
- **THEN** the request is rejected with 422 `IMPORTED_READ_ONLY`

#### Scenario: Other content stays protected during an update

- **GIVEN** an ABB imported from another package refines an ABB of `oea-trm`
- **WHEN** Kurt imports a newer `oea-trm` with updates
- **THEN** the ABB of the other package is unchanged

#### Scenario: Audit with one batch

- **WHEN** Kurt imports a package with 5 elements
- **THEN** the audit trail holds `continuum.package-imported` and the entity events with the same batch ID

#### Scenario: Rejected import audited

- **WHEN** Kurt imports a package with a refinement cycle
- **THEN** the audit trail holds `continuum.package-rejected` with the reason `invalid-package`, and no entity event

#### Scenario: Import without permission

- **WHEN** a person without `metamodel:write` lists, previews or imports a package
- **THEN** the answer is 403, and nothing is stored

### Requirement: Shipped OEA TRM package

OEA SHALL ship the content package "OEA Technical Reference Model" (`oea-trm`) with OEA's own TRM categories in up to three levels and generic ABBs classified in them, structured after the TOGAF TRM with the source and trademark named. The list SHALL show it with its preview and, once imported, "Already imported" with the version.

Trace: US-112 AC1, AC2, AC3, REQ-112, owner decisions 2026-12-14 and 2026-12-16, design D8

#### Scenario: Import with one click

- **GIVEN** `oea-starter-continuum` 1.3.0 is imported
- **WHEN** Kurt clicks "Import" on "OEA Technical Reference Model" without conflicts
- **THEN** the TRM tab shows the categories with the badge "Imported – OEA Technical Reference Model", and the library shows the ABBs

#### Scenario: Already imported

- **WHEN** Kurt opens the package list after importing `oea-trm` 1.0.0
- **THEN** the package shows "Already imported – version 1.0.0" and the note on conflict handling

#### Scenario: Generic ABBs not approved

- **WHEN** the package is imported
- **THEN** its ABBs carry the architecture governance status "proposed", and the coverage analysis does not count them as approved

### Requirement: Import screen SCR-035

SCR-034 SHALL offer "Import package" to holders of `metamodel:write`, opening SCR-035 at `/continuum/import` with the steps Choose (shipped packages or a file upload), Preview (counts or the error table), Conflicts (Skip or Update per row, Update disabled with its reason where not allowed) and Result (the import log).

Trace: US-112, US-113, US-114, UC-18 steps 1–8, A1, A2, design D7

#### Scenario: Error table after upload

- **WHEN** Kurt uploads a file with two schema errors
- **THEN** SCR-035 shows a table with line, field and message for both, and "Choose another file"

#### Scenario: Conflict choices

- **WHEN** the preview has one updatable conflict and one own entity with a package ID
- **THEN** both rows default to "Skip", the first offers "Update", and "Update" of the second is disabled with the reason "Own building block"

#### Scenario: No action without permission

- **WHEN** Michael without `metamodel:write` opens the library
- **THEN** "Import package" is not shown, and `/continuum/import` shows the missing permission
