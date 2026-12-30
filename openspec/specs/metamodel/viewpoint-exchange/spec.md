# metamodel/viewpoint-exchange Specification

## Purpose

Defines the export of a single viewpoint as a file and its import into another instance: safe reading, matching of the types, the choice on a conflict, the audit, and the menu and dialog on SCR-031.

## Requirements

### Requirement: Download of a viewpoint

The system SHALL let a person with `viewpoint:manage` download one viewpoint, own or of a package, as YAML (default) or JSON with the same content. The file SHALL hold all fields of the viewpoint, its origin, and the name, kind and package of every type it uses, but no person. An unknown viewpoint SHALL answer 404, an unknown format 400.

Trace: US-079 AC1, AC2, AC5, REQ-059 AC1

#### Scenario: Own viewpoint

- **GIVEN** the own viewpoint "Cloud Security View" with 4 element types, 3 mappings and 2 sizes
- **WHEN** Kurt exports it on 2026-12-30 without choosing a format
- **THEN** the file `oea-viewpoint-cloud-security-view-2026-12-30.yaml` holds the viewpoint with its ID, types, mappings, sizes and course of connections

#### Scenario: Viewpoint of a package

- **WHEN** Kurt exports a viewpoint of the BPMN package as JSON
- **THEN** the file names the scope `imported` and the package with its version

#### Scenario: Without permission

- **WHEN** a person with only `entity:read` exports a viewpoint
- **THEN** the response is 403, and no file is sent

#### Scenario: Unknown viewpoint or format

- **WHEN** an unknown viewpoint is exported, and a known one with the format `xml`
- **THEN** the responses are 404 and 400, and no export is audited

### Requirement: Safe reading of a viewpoint file

The import SHALL read YAML and JSON under the rules of the metamodel file import: a file above the import limit SHALL answer 413; a syntax error, unsafe YAML, an unknown format or version, or a violated limit SHALL answer 422 with line and field of at most 100 errors. A metamodel export SHALL be rejected with a hint to the metamodel import.

Trace: US-079 AC3, REQ-059, REQ-184 AC1, AC2, AC4

#### Scenario: Unsafe YAML

- **WHEN** a file with a global tag or nested aliases is uploaded
- **THEN** the response is 422 within 2 seconds, and nothing is instantiated

#### Scenario: Size of the file

- **WHEN** a file of exactly the configured maximum and one with a byte more are uploaded
- **THEN** the first is read, and the second answers 413

#### Scenario: Unknown format version

- **WHEN** a viewpoint file has the format version `2.0`
- **THEN** the response is 422 naming the version

#### Scenario: Metamodel export

- **WHEN** Kurt uploads an export of the whole metamodel
- **THEN** the response is 422 with the hint to import it on the tab "Import"

### Requirement: Types of the file are found in the instance

Each type the viewpoint uses SHALL be matched with a metatype of the instance configuration of the same kind, by ID, otherwise by the stripped name regardless of case; a metatype SHALL be matched at most once. If one is missing, the preview SHALL name all missing types with their packages, and the import SHALL answer 422 naming them; nothing SHALL be stored.

Trace: US-079, REQ-059 AC3, UC-12 E2, viewpoint BO BR-08

#### Scenario: All types known

- **WHEN** a viewpoint whose types all exist in the target is previewed
- **THEN** no type is missing, and it can be imported

#### Scenario: Own type created in both instances

- **GIVEN** both instances have an own type "Security Zone" with different IDs
- **WHEN** the viewpoint is imported
- **THEN** the preview says that the type was matched by name, and the imported viewpoint allows the type of the target

#### Scenario: Missing types

- **GIVEN** the target lacks "Security Zone" and the package of "User Task"
- **WHEN** the file is previewed and imported nevertheless
- **THEN** the preview names both types and the package, and the import answers 422 and stores nothing

#### Scenario: Two types of the file, one type of the instance

- **GIVEN** the file uses the own types "Zone" with the ID of the type "Zone" of the target and "zone " with another ID
- **WHEN** the file is previewed
- **THEN** "Zone" is matched by ID, and "zone " is missing

#### Scenario: Same name, other kind

- **GIVEN** the file uses the connection type "Flow", and the target has only an entity type "Flow"
- **WHEN** the file is previewed
- **THEN** the connection type "Flow" is missing

### Requirement: Import as an own viewpoint

An imported viewpoint SHALL be an own, editable viewpoint of the organization, whatever origin the file names. It SHALL keep the ID of the file if it was an own viewpoint there and the ID is free; otherwise it SHALL get a new one. The checks of a viewpoint SHALL hold, a taken name SHALL answer 409 (below), and the response SHALL be 201 with the viewpoint.

Trace: US-079 AC3, AC5, REQ-059 AC2, AC5, viewpoint BO BR-10, owner decision 2026-12-30

#### Scenario: Round trip

- **WHEN** Kurt exports "Cloud Security View" and imports the file into another instance that has all its types
- **THEN** the response is 201, and a new export there holds the same viewpoint with the same ID

#### Scenario: Viewpoint of a package

- **GIVEN** the target has the package and its viewpoint "BPMN Process View"
- **WHEN** Kurt imports the file of that viewpoint under the name "Our Process View"
- **THEN** "Our Process View" is an own viewpoint with a new ID that he can edit, and the viewpoint of the package is unchanged

#### Scenario: Locked metamodel

- **GIVEN** the metamodel can only be changed by imports
- **WHEN** Kurt imports a viewpoint
- **THEN** the viewpoint is stored

#### Scenario: Without permission

- **WHEN** a person without `viewpoint:manage` previews or imports a file
- **THEN** the response is 403, and nothing is stored

### Requirement: Conflict with an existing viewpoint

The preview SHALL name an own viewpoint with the ID, otherwise the viewpoint with the name of the file, and propose a free name. The person SHALL overwrite an own one or import under another name. A viewpoint of a package SHALL never be overwritten. An import under a taken name SHALL answer 409 with a free name and store nothing.

Trace: US-079 AC4, REQ-059 AC4, UC-12 A4, viewpoint BO BR-01, BR-02

#### Scenario: Name taken

- **GIVEN** the target has an own viewpoint "Cloud Security View"
- **WHEN** the file is imported as a new viewpoint without another name
- **THEN** the response is 409 with the proposed name "Cloud Security View (2)", and nothing is stored

#### Scenario: Imported under another name

- **WHEN** Kurt imports the file under the name "Cloud Security View (2)"
- **THEN** both viewpoints exist, the existing one unchanged

#### Scenario: Proposed name at the limit

- **GIVEN** a viewpoint with a name of 255 characters exists in the target
- **WHEN** a file with this name is previewed
- **THEN** the proposed name is free and has at most 255 characters

#### Scenario: Name of a package viewpoint

- **GIVEN** a package viewpoint of the target has the name of the file
- **WHEN** the file is previewed
- **THEN** only the import under another name is offered, and a request to overwrite answers 422 and leaves the viewpoint of the package unchanged

#### Scenario: Name held by a third viewpoint

- **GIVEN** the own viewpoint with the ID of the file is named "A", and another viewpoint has the name of the file
- **WHEN** the file is previewed
- **THEN** overwriting is not possible, and the reason names the other viewpoint

#### Scenario: Name compared stripped and regardless of case

- **GIVEN** the target has an own viewpoint "Cloud Security View" with another ID
- **WHEN** a file with the name " cloud security view " is previewed
- **THEN** the preview names "Cloud Security View" as the existing viewpoint

#### Scenario: Concurrent imports

- **WHEN** two persons import the same file as a new viewpoint at the same time
- **THEN** one viewpoint is stored, and the other request answers 409

### Requirement: Overwriting keeps what only the instance has

Overwriting SHALL take the fields the file has, unite the allowed types, and keep the types, mappings and sizes that only the instance has. The request SHALL name the viewpoint and the version of the preview; if either no longer holds, it SHALL answer 409 and store nothing. Overwriting without a difference SHALL change nothing, its version included.

Trace: US-079 AC4, US-033, owner decisions 2026-12-29

#### Scenario: Additional type kept

- **GIVEN** the own viewpoint allows "Application" and "Network Zone" with a size for "Network Zone", and the file allows "Application" and "Interface"
- **WHEN** it is overwritten
- **THEN** it allows all three types, the size of "Network Zone" stays, its version is raised by one, and its diagrams stay

#### Scenario: Field left out

- **GIVEN** the own viewpoint has a description, and the file has none
- **WHEN** it is overwritten
- **THEN** the description stays

#### Scenario: Edited meanwhile

- **GIVEN** Kurt has the preview open
- **WHEN** another person edits the viewpoint and Kurt overwrites it
- **THEN** the response is 409, and the edit of the other person stays

#### Scenario: Number of types after the union

- **WHEN** the union has 500 element types, and in another case 501
- **THEN** the first is stored, and the second answers 422 and stores nothing

#### Scenario: Mapping that no longer fits

- **GIVEN** the viewpoint of the instance maps a type the file does not have to `archimate:Node`, and the file has the notation `bpmn2`
- **WHEN** the file is previewed
- **THEN** overwriting is not possible, and the reason names the mapping

### Requirement: Audited exchange of viewpoints

An export SHALL be audited as `viewpoint.exported` before the file is sent. An import SHALL be audited as `viewpoint.imported` with the action, the changed fields, the file name and the source instance; an import whose file or viewpoint is rejected with 409 or 422 as `viewpoint.import-rejected` with its reason, after the rollback. The preview and an overwrite without a difference SHALL NOT be audited and SHALL change nothing.

Trace: REQ-059, ADR-033

#### Scenario: Import audited

- **WHEN** Kurt overwrites "Cloud Security View" with a file from the instance `acme-corp`
- **THEN** `viewpoint.imported` names Kurt, the action `overwritten`, the changed fields, the file and `acme-corp`, and there is no `viewpoint.updated`

#### Scenario: Export fails without audit

- **GIVEN** the audit event cannot be written
- **WHEN** a viewpoint is exported
- **THEN** the request fails, and no file is sent

#### Scenario: Unchanged overwrite

- **WHEN** Kurt overwrites a viewpoint with the file of its own latest export
- **THEN** the response is 200, the version is unchanged, and no event is audited

#### Scenario: Rejected import

- **WHEN** an import is rejected because a type is missing
- **THEN** `viewpoint.import-rejected` names the reason, and no `viewpoint.imported` exists

### Requirement: Exchange on SCR-031

The section "Viewpoints" SHALL offer holders of `viewpoint:manage` a menu "Export" with YAML and JSON at every viewpoint, also those of packages, and the button "Import viewpoint". Its dialog SHALL show the preview, the missing types, and on a conflict the choice between overwriting, another name and cancelling.

Trace: US-079 AC1, AC4, SCR-031, UC-12 A3, A4

#### Scenario: Export from the menu

- **WHEN** Kurt opens the menu of a viewpoint and chooses "YAML"
- **THEN** the file is downloaded

#### Scenario: Import without a conflict

- **WHEN** Kurt chooses a file, sees the preview and presses "Import"
- **THEN** the viewpoint is in the list without a reload of the page, and a message names it

#### Scenario: Conflict

- **GIVEN** an own viewpoint has the name of the file and is used by 5 diagrams
- **WHEN** Kurt chooses the file
- **THEN** no choice is preselected and "Import" is disabled until he chooses; overwriting names the changed fields and the 5 diagrams, another name is prefilled with the proposal

#### Scenario: Missing types

- **WHEN** the file uses types the instance lacks
- **THEN** the dialog lists them with their packages, and "Import" is disabled

#### Scenario: Changed meanwhile

- **WHEN** the import answers 409
- **THEN** a message says so, and the dialog shows a new preview

#### Scenario: Reader

- **WHEN** a person with only `entity:read` opens the section
- **THEN** neither the export menu nor "Import viewpoint" is shown
