# metamodel/metamodel-export Specification

## Purpose

Defines the export of the metamodel configuration of an instance as a YAML or JSON file: its content with the origin of every element, its permission and audit, and the tab on the metamodel screen.

## Requirements

### Requirement: Download of the metamodel

The system SHALL let a person with `metamodel:write` download the metamodel of the instance as YAML (default) or JSON, both with the same content, under the name `oea-metamodel-<instance slug>-<date>` with the extension of the format. An unknown format or content SHALL be rejected with 400. The lock mode SHALL NOT block the export.

Trace: US-078, REQ-058 AC1, AC2, AC4

#### Scenario: Export as YAML

- **WHEN** a person with `metamodel:write` exports the metamodel of the instance `acme-corp` on 2026-12-29 without choosing a format
- **THEN** the file `oea-metamodel-acme-corp-2026-12-29.yaml` is downloaded and starts with a comment naming the instance, the time of the export and the OEA version

#### Scenario: JSON equals YAML

- **WHEN** the same metamodel is exported as YAML and as JSON
- **THEN** both files hold the same data, apart from the time of the export

#### Scenario: Texts that look like other values

- **WHEN** a metatype is named `No` and an enumeration value is `1.0`
- **THEN** both are read back from the YAML file as texts

#### Scenario: Without permission

- **WHEN** a person without `metamodel:write` calls the export
- **THEN** the request is rejected with 403 and no file is sent

#### Scenario: Unknown format or content

- **WHEN** the export is requested with the format `xml` or with the content `own`
- **THEN** the request is rejected with 400 as `application/problem+json`, and nothing is audited as exported

#### Scenario: Locked metamodel

- **GIVEN** the metamodel can only be changed by imports
- **WHEN** a person with `metamodel:write` exports it
- **THEN** the file is downloaded

### Requirement: Complete content with origin

By default the file SHALL hold the whole metamodel of the instance: layers, categories, properties with their values, entity and connection types with constraints and mappings with past and future entries, viewpoints, model assignments, document collections and labels. Every element SHALL name its scope and, if imported, its package. Retired properties SHALL be left out.

Trace: US-078, REQ-058 AC1, ADR-002, owner decision 2026-12-29

#### Scenario: Own and imported types

- **GIVEN** the starter package is imported and the organization created 5 entity types, 2 layers and 3 viewpoints
- **WHEN** the metamodel is exported
- **THEN** the file holds the 5 types, 2 layers and 3 viewpoints with the scope `organization`, the content of the starter package with `imported` and its package ID, and the built-in types with `built-in`

#### Scenario: Document collections

- **GIVEN** a document collection with 12 chapter templates is assigned to an entity type, and another one is archived
- **WHEN** the metamodel is exported
- **THEN** the file holds both collections with their chapters, assigned types and labels, the second marked as archived

#### Scenario: Mapping entries by date

- **GIVEN** a property of an own type was optional from 2026-01-01 and becomes mandatory from 2027-03-01
- **WHEN** the metamodel is exported on 2026-12-29
- **THEN** the type holds both entries with their dates

#### Scenario: Retired property

- **GIVEN** a property was deleted and is kept as retired for the history
- **WHEN** the metamodel is exported
- **THEN** the file does not hold it, and no reference in the file names it

#### Scenario: Extension of a solution

- **GIVEN** a solution extends the metamodel with an entity type of its own
- **WHEN** the metamodel is exported
- **THEN** the file does not hold this type

### Requirement: Additions to packages

Property mappings and necessity overrides that the organization made on built-in or imported types SHALL be exported apart from the package mappings, and labels of the organization apart from the package labels, with either content.

Trace: REQ-058, ADR-049, owner decision 2026-12-29

#### Scenario: Override on a package type

- **GIVEN** an administrator mapped `Cost Center` to an imported type and made its package property `Status` mandatory from 2026-07-01
- **WHEN** the metamodel is exported
- **THEN** both entries are listed as additions to this type, and the mappings of the package are unchanged in the type

#### Scenario: Own label of a package type

- **GIVEN** the organization replaced the German label of an imported type
- **WHEN** the metamodel is exported
- **THEN** the file holds the label of the package and the label of the organization separately

### Requirement: Own content only

With the choice "own content" the file SHALL hold only the content of the organization, its additions to packages, the model assignments and the document collections, and SHALL list the packages with their versions that this content refers to.

Trace: US-078, REQ-058 AC5, owner decision 2026-12-29

#### Scenario: Base type of a package

- **GIVEN** the own type `SaaS Application` has a type of `oea-starter-togaf-classic` as its base type, and the BPMN package is imported but not referred to
- **WHEN** the own content is exported
- **THEN** the file holds `SaaS Application`, no imported and no built-in element, and lists `oea-starter-togaf-classic` with its version, but not the BPMN package

#### Scenario: No own content

- **WHEN** the own content of an instance without own content and without packages is exported
- **THEN** a valid file with empty lists is downloaded

### Requirement: Comparable files

Two exports of an unchanged metamodel SHALL differ only in the time of the export. An export SHALL show one state of the metamodel, never a part of a change made meanwhile.

Trace: REQ-058 (versioning in Git)

#### Scenario: Exported twice

- **WHEN** the metamodel is exported twice without a change in between
- **THEN** the files are equal except for the time of the export

### Requirement: Audited export without personal data

Every export SHALL be audited as `metamodel.exported` with format, content and the numbers of exported elements before the file is sent. The file SHALL NOT hold persons, creators or visibility rules of properties.

Trace: REQ-175, owner decision 2026-12-29

#### Scenario: Audit of an export

- **WHEN** a person exports the own content as JSON
- **THEN** the audit trail holds one `metamodel.exported` with the format `json`, the content `organization` and the numbers of the elements

#### Scenario: Audit fails

- **GIVEN** the audit event cannot be written
- **WHEN** the metamodel is exported
- **THEN** the request fails and no file is sent

#### Scenario: Restricted property

- **GIVEN** a property is visible to one role only
- **WHEN** the metamodel is exported
- **THEN** the file holds the property without its visibility

### Requirement: Export on the metamodel screen

SCR-030 SHALL offer the tab "Export" to holders of `metamodel:write`, with the choice of the content (everything preselected) and the format (YAML preselected) and the button "Export metamodel". A failed export SHALL show a message and download nothing.

Trace: US-078, SCR-030

#### Scenario: Export with the preselection

- **WHEN** a person presses "Export metamodel" without changing the choices
- **THEN** the whole metamodel is downloaded as YAML, and the tab names the file

#### Scenario: Reader without permission

- **WHEN** a person who only reads the metamodel opens SCR-030
- **THEN** the tab "Export" is not shown

#### Scenario: Too many requests

- **WHEN** the export is answered with 429
- **THEN** a message asks to try again later, and nothing is downloaded

### Requirement: Publisher of each package

The export file SHALL name the publisher of each listed package beside its ID and version, so that the import can install the package from the file.

Trace: REQ-058, US-033, owner decision 2026-12-29

#### Scenario: Publisher of a starter package

- **GIVEN** `oea-starter-togaf-classic` is imported
- **WHEN** the metamodel is exported
- **THEN** `packages` names its ID, its version and its publisher as recorded at the last import
