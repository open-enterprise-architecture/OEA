# metamodel/metamodel-file-import Specification

## Purpose

Import of a metamodel file: reading an export or a package safely, previewing and choosing its entries, storing own content as editable and packages as read-only in one audited transaction.

## Requirements

### Requirement: Safe reading of a metamodel file

The system SHALL let a person with `metamodel:write` upload an export file or a metamodel package as YAML or JSON. A file above the import limit SHALL be rejected with 413; one with a syntax error, an unsupported format, a schema violation or more than 10,000 entries with 422, naming line and field of at most 100 errors. No type is instantiated, and aliases are refused.

Trace: US-033 AC3, REQ-033 AC3, AC5, REQ-184 AC1, AC2, AC4

#### Scenario: Syntax error

- **WHEN** a YAML file with a wrong indentation in line 12 is uploaded
- **THEN** the answer is 422 with the line and column of the error, and there is no preview

#### Scenario: YAML and JSON

- **WHEN** the same content is uploaded as YAML and as JSON
- **THEN** both previews have the same entries

#### Scenario: Unsafe YAML

- **WHEN** a file with a global tag or with nested aliases is uploaded
- **THEN** it is rejected with 422 within 2 seconds, and nothing is instantiated

#### Scenario: Size of the file

- **WHEN** a file of exactly the configured maximum and one with a byte more are uploaded
- **THEN** the first is read and the second is rejected with 413

#### Scenario: Number of errors

- **WHEN** a file with 100 schema errors and one with 101 are uploaded
- **THEN** the first answer lists 100 errors, the second lists 100 and says that there are more

#### Scenario: Unknown format version

- **WHEN** an export file has the format version `2.0`
- **THEN** it is rejected with 422 naming the version

#### Scenario: Without permission

- **WHEN** a person without `metamodel:write` uploads a file for a preview or an import
- **THEN** the request is rejected with 403

### Requirement: Preview of the entries

The preview SHALL list every own element, addition, model assignment and package of the file as an entry with the status new, changed with the changed fields, unchanged, or not importable with the reason. Elements SHALL be matched by ID, otherwise by name. The preview SHALL change nothing.

Trace: US-033 AC2, AC4, REQ-033, UC-04 A1, E1, E2

#### Scenario: New and changed types

- **GIVEN** a file with 3 own types unknown to the instance and one own type that the instance has with another abbreviation
- **WHEN** the preview is requested
- **THEN** 3 entries are new, one is changed with `abbreviation` as changed field, and nothing is stored

#### Scenario: Name of a built-in or package type

- **GIVEN** a file whose own type has the name of a built-in type, and another the name of a type of an installed package
- **WHEN** the preview is requested
- **THEN** both entries are not importable, with the reasons built-in and other package

#### Scenario: Same name, other ID

- **GIVEN** both instances created an own type `SaaS Application` independently
- **WHEN** the file is previewed
- **THEN** the entry is compared with the type of the instance and not listed as new

#### Scenario: Unknown base type

- **GIVEN** an export of the own content only, whose type extends a type of a package that the instance does not have
- **WHEN** the file is previewed
- **THEN** the entry is not importable, and the reason names the missing package with its version

#### Scenario: Viewpoint without viewpoint:manage

- **GIVEN** a person holds `metamodel:write` but not `viewpoint:manage`
- **WHEN** a file with an own viewpoint is previewed
- **THEN** the viewpoint entry is not importable with the reason that the permission is missing, and the other entries can be chosen

#### Scenario: Unchanged file

- **WHEN** an instance previews its own latest export
- **THEN** every entry is unchanged

### Requirement: Choice of the entries

The person SHALL choose the entries to import. New entries and packages SHALL be preselected, changed own entries not. The import SHALL store exactly the chosen entries, and SHALL reject with 422 a choice that contains an entry that is not importable or lacks an entry that a chosen one needs.

Trace: US-033 AC4, REQ-033 AC4, owner decision 2026-12-29

#### Scenario: Only the new types

- **GIVEN** a file with 3 new types and one changed own type
- **WHEN** the person imports the preselected entries
- **THEN** the 3 types exist, and the changed type is as before

#### Scenario: Required property

- **GIVEN** a new type has a new property
- **WHEN** the import is requested with the type but without the property
- **THEN** it is rejected with 422 naming both, and nothing is stored

#### Scenario: Nothing chosen

- **WHEN** the import is requested without an entry
- **THEN** it is rejected with 422

### Requirement: Own content stays editable and is never deleted

Own content of the file SHALL become content of the organization, editable like content created on the screen. Overwriting SHALL take the fields the file has and keep fields it leaves out, mappings, enumeration values, chapters, allowed connections and assignments that only the instance has. An entry whose import would take a property from a type or delete values SHALL be not importable.

Trace: US-033 AC5, US-078, ADR-002, owner decisions 2026-12-29

#### Scenario: Editable after the import

- **WHEN** a file with 5 own types is imported and an administrator renames one of them on the screen
- **THEN** all 5 have the scope `organization`, and the new name is saved

#### Scenario: Additional property kept

- **GIVEN** the own type `Contract` has the property `Notice Period` with values on 8 entities, and the file has the type without it
- **WHEN** the type is overwritten
- **THEN** the property and the 8 values stay, and the other fields are those of the file

#### Scenario: Field left out

- **GIVEN** the own type `Contract` has the abbreviation `CTR`, and the file has the type with another name and without an abbreviation
- **WHEN** the type is overwritten
- **THEN** it has the name of the file and keeps `CTR`

#### Scenario: Allowed connections united

- **GIVEN** the own connection type `Uses` allows the targets `A` and `B`, and the file allows `B` and `C`
- **WHEN** the type is overwritten
- **THEN** it allows `A`, `B` and `C`

#### Scenario: Base type that takes a property away

- **GIVEN** the file gives an own type another base type, so that its entities would lose values of an inherited property
- **WHEN** the file is previewed
- **THEN** the entry is not importable, and the reason says that the change is possible only on the screen

#### Scenario: Part of the entries

- **GIVEN** the file moves the type `Contract` to the base type `Agreement` and gives `Agreement` the property that `Contract` inherited so far
- **WHEN** only `Contract` is imported
- **THEN** the import is rejected with 422, and `Contract` keeps its base type and the values of its entities

#### Scenario: New mandatory property

- **GIVEN** the file adds a mandatory property to an own type with 4 entities
- **WHEN** the type is overwritten
- **THEN** the 4 entities are marked as incomplete

#### Scenario: Document collection in use

- **GIVEN** a collection of the instance has a chapter that the file does not have, and documentation in it
- **WHEN** the collection is overwritten
- **THEN** the chapter and the documentation stay, after the chapters of the file

### Requirement: Packages from the file

A package whose content the file holds SHALL be installed read-only if the instance does not have it, and brought to the version of the file, also an older one, if the instance has another version. The preview SHALL name both versions and the numbers of entities losing values and of diagrams that are deleted.

Trace: US-033 AC5, REQ-114, ADR-002, ADR-049, owner decisions 2026-12-29

#### Scenario: Missing package

- **GIVEN** an instance without packages
- **WHEN** a complete export with `oea-starter-togaf-classic` and 5 own types based on it is imported
- **THEN** the package content is imported and read-only, the 5 types are editable, and a new export holds the same content

#### Scenario: Other version

- **GIVEN** the instance has version 1.2.0 of a package and the file version 1.1.0 without a property that has values on 12 entities
- **WHEN** the file is previewed
- **THEN** the entry names 1.2.0, 1.1.0 and 12 entities, and after its import the instance has version 1.1.0 and the values are deleted

#### Scenario: Same version

- **GIVEN** the instance has the package in the version of the file
- **WHEN** the file is imported
- **THEN** the package is unchanged and no import of it is recorded

#### Scenario: Package in conflict

- **GIVEN** the instance has an own type with the name of a type of a package in the file
- **WHEN** the file is previewed
- **THEN** the package entry is not importable and names the conflict, and the other entries can be chosen

#### Scenario: Package file

- **WHEN** a metamodel package is uploaded as YAML
- **THEN** the preview has one entry, and its import equals the import of the same package as JSON

### Requirement: One transaction on the previewed state

The import SHALL store all chosen entries in one transaction or nothing. If the file or the metamodel changed since the preview so that an entry would get another result, the import SHALL be rejected with 409. The lock mode `import-only` SHALL NOT block the import.

Trace: REQ-033, UC-04 A1, REQ-035

#### Scenario: Changed meanwhile

- **GIVEN** a person has the preview open in which a type is new
- **WHEN** another person creates a type of the same name and the first one imports
- **THEN** the import is rejected with 409, and nothing is stored

#### Scenario: Edited meanwhile

- **GIVEN** a person has the preview open in which an own type is changed
- **WHEN** another person edits that type and the first one imports
- **THEN** the import is rejected with 409, and the edit of the other person stays

#### Scenario: Limit of the layers

- **GIVEN** the instance has 18 layers
- **WHEN** a file with 2 new layers is imported, and in another instance with 18 layers one with 3
- **THEN** the first import stores 20 layers, and the second is rejected with 422 and stores nothing

#### Scenario: Locked metamodel

- **GIVEN** the metamodel is `import-only`
- **WHEN** a file with own types is imported
- **THEN** the types are stored

### Requirement: Audited import of a file

An import SHALL be audited as `metamodel.file-imported` with a batch ID and the numbers of its entries; each created or changed type and each package SHALL be audited with the same batch ID. A rejected import SHALL be audited as `metamodel.file-rejected` with its reason after the rollback.

Trace: US-033 AC1, REQ-034

#### Scenario: Five types

- **WHEN** a file with 5 own types is imported
- **THEN** the audit trail holds the import and 5 imported types with the same batch ID and the importing person

#### Scenario: Rejected import

- **WHEN** an import is rejected with 409 because the preview is outdated
- **THEN** the audit trail holds `metamodel.file-rejected` with the reason `preview-outdated` and the importing person, and no imported type

#### Scenario: Preview

- **WHEN** a person only previews a file with a changed package
- **THEN** no import, package or type is audited, and the metamodel is as before

### Requirement: Import on the metamodel screen

SCR-030 SHALL offer the tab "Import" to holders of `metamodel:write`: a file is chosen, the entries are listed by kind with status and reason, and the chosen ones are imported. Choosing an entry SHALL choose what it needs. An import that deletes data SHALL ask for a confirmation naming the numbers.

Trace: US-033, UC-04 A1, SCR-030

#### Scenario: Import of the preselection

- **WHEN** a person chooses a file with 3 new types and presses "Import 3 entries"
- **THEN** the types are imported, the result names the numbers, and the list of the entity types shows them without a reload of the page

#### Scenario: Dependent entries

- **GIVEN** a new type and its new property are chosen
- **WHEN** the person removes the property from the choice
- **THEN** the type is removed as well, and a message names it

#### Scenario: Deletion confirmed

- **GIVEN** a chosen package would delete the values of 12 entities
- **WHEN** the person presses the import button
- **THEN** a dialog names the 12 entities, and only its confirmation starts the import

#### Scenario: Outdated preview

- **WHEN** the import is answered with 409 because the preview is outdated
- **THEN** a message says so, and the new preview is shown with the choice that is still possible

#### Scenario: Reader without permission

- **WHEN** a person who only reads the metamodel opens SCR-030
- **THEN** the tab "Import" is not shown
