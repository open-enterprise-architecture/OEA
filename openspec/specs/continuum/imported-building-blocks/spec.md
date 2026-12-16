# continuum/imported-building-blocks Specification

## Purpose

The origin marking of entities imported from a package and their write protection: package content (name, description, package-property values, parent, deletion, imported connections) answers 422 `IMPORTED_READ_ONLY` on every write path, while organization-own property values, own connections and the documentation stay writable (ADR-049), with the badge "Imported – package name".

## Requirements

### Requirement: Origin marking

An entity or connection MAY carry its source package (ID, version, name), answered as `sourcePackage` (null if own) in the details and the library. Only the content import SHALL set it or move its version, its update of the same package being no organization write; other write paths SHALL create own entities. A deleted entity SHALL keep it.

Trace: US-111 AC1, AC2, US-113 AC3, REQ-111, ADR-002, owner decision 2026-12-10, change us-112-continuum-content-import

#### Scenario: Imported building block

- **GIVEN** the ABB "Identity Provider" is imported from the package "TOGAF 10 TRM" in version 10.0.0
- **WHEN** Michael reads its details
- **THEN** `sourcePackage` names the package ID, the version 10.0.0 and the name "TOGAF 10 TRM"

#### Scenario: Own building block

- **WHEN** Kurt creates the ABB "Enterprise IAM" with the form "New building block"
- **THEN** its details answer `sourcePackage` null

#### Scenario: Origin set by the content import

- **WHEN** Kurt imports the package "OEA Technical Reference Model" 1.0.0
- **THEN** every created entity and connection answers `sourcePackage` with the ID `oea-trm`, the version 1.0.0 and the name "OEA Technical Reference Model"

#### Scenario: Batch with the external ID of a package element

- **WHEN** a batch upserts an entity with the external ID of an element of `oea-trm` that no entity has yet
- **THEN** the entity is created own, with `sourcePackage` null, and a later import of `oea-trm` lists it as a conflict with the reason `own`

### Requirement: Write protection of imported entities

A write changing the name, description or a package property value of an imported entity or connection, or deleting, undeleting, re-parenting or retiring it, SHALL be rejected with 422 `IMPORTED_READ_ONLY` on every write path, also via a cascade; nothing SHALL change. Version restores SHALL skip locked fields (reason `imported`). Unchanged writes SHALL pass.

Trace: US-111 AC1, REQ-111 AC1, UC-17 A5, BR-01, ADR-002, ADR-049, owner decisions 2026-12-10 and 2026-12-11

#### Scenario: Rename in a batch

- **GIVEN** the ABB "Identity Provider" is imported from "TOGAF 10 TRM"
- **WHEN** Kurt renames it to "IdP" in an atomic batch
- **THEN** the batch is rejected with 422 naming the item with `IMPORTED_READ_ONLY`, and the name stays "Identity Provider"

#### Scenario: Value changed on the canvas

- **WHEN** Kurt changes the maturity level of the imported ABB "Identity Provider" in the details panel of a diagram and saves
- **THEN** the save is rejected with 422 naming the entity update with `IMPORTED_READ_ONLY`, and nothing of the save is stored

#### Scenario: Deletion

- **WHEN** Kurt deletes the imported ABB "Identity Provider"
- **THEN** the request is rejected with 422 `IMPORTED_READ_ONLY` naming `entityId`, and the ABB stays active

#### Scenario: Deletion of an own parent

- **GIVEN** the imported ABB "Identity Provider" is a child of the own element "Security Domain"
- **WHEN** Kurt deletes "Security Domain"
- **THEN** the request is rejected with 422 `IMPORTED_READ_ONLY` naming "Identity Provider", and nothing is deleted

#### Scenario: Imported connection deleted

- **GIVEN** the connection "MFA Identity Provider refines Identity Provider" is imported from "TOGAF 10 TRM"
- **WHEN** Kurt deletes the connection
- **THEN** the request is rejected with 422 `IMPORTED_READ_ONLY`, and the connection stays active

#### Scenario: Parent change

- **WHEN** Kurt moves the imported ABB "Identity Provider" below another element
- **THEN** the request is rejected with 422 `IMPORTED_READ_ONLY` naming `entityId`

#### Scenario: Package property value in a batch

- **WHEN** Kurt changes the "Maturity Level" of the imported ABB "Identity Provider", a property of the package, in a batch
- **THEN** the item fails with `IMPORTED_READ_ONLY`, and the value stays

#### Scenario: Version restore

- **WHEN** Kurt restores an earlier version of the imported ABB "Identity Provider" that differs only in its description
- **THEN** the description is not restored, with the reason `imported`, the answer is 422 `nothing-to-restore`, and the version stays

#### Scenario: Partial restore of a locked field

- **WHEN** Kurt selects the description of the imported ABB "Identity Provider" in a partial restore
- **THEN** the request is rejected with 422 `IMPORTED_READ_ONLY` naming `fields`, and the version stays

#### Scenario: Undeletion

- **GIVEN** the deleted entity "Directory Service" is imported from "TOGAF 10 TRM"
- **WHEN** Kurt restores it
- **THEN** the request is rejected with 422 `IMPORTED_READ_ONLY`, and it stays deleted

#### Scenario: Solution deltas

- **WHEN** Michael captures a delta `modified` of the description and then a delta `retiring` of the imported ABB "Identity Provider" in a solution
- **THEN** both are rejected with 422 `IMPORTED_READ_ONLY` naming `entityId`, and no delta is stored

#### Scenario: Locked and organization value together

- **GIVEN** the organization mapped its own property "Owner" to the ABB type (ADR-049)
- **WHEN** Kurt changes "Owner" and the name of the imported ABB "Identity Provider" in one batch item
- **THEN** the item fails with `IMPORTED_READ_ONLY`, and neither value changes

#### Scenario: Unchanged upsert

- **WHEN** a batch upserts the imported ABB "Identity Provider" with its current name, description and values
- **THEN** the item succeeds without a new version

### Requirement: Organization additions to imported entities

The values of organization-own properties of an imported entity or connection – properties whose every mapping entry on its metatype and base types has the scope `organization` (ADR-049) – SHALL stay writable with `entity:write` and the usual property access on every write path, as SHALL its documentation.

Trace: US-111 AC1, AC2, REQ-111, ADR-049, ADR-002, owner decision 2026-12-11

#### Scenario: Organization property filled

- **GIVEN** the organization mapped its own mandatory property "Owner" to the ABB type
- **WHEN** Kurt sets "Owner" of the imported ABB "Identity Provider" to "IAM Team" in a batch
- **THEN** the value is stored with a new version, and the name and the package values are unchanged

#### Scenario: Organization property on the canvas

- **GIVEN** the organization mapped its own property "Owner" to the ABB type
- **WHEN** Kurt changes "Owner" of the imported ABB "Identity Provider" in the details panel of a diagram and saves
- **THEN** the save is stored

#### Scenario: Organization property restored

- **GIVEN** the organization mapped its own property "Owner" to the ABB type, and an earlier version of the imported ABB "Identity Provider" differs in "Owner" and in its description
- **WHEN** Kurt restores that version
- **THEN** "Owner" is restored with a new version, and the description is not, with the reason `imported`

#### Scenario: Organization property in a solution

- **GIVEN** the organization mapped its own property "Owner" to the ABB type
- **WHEN** Michael captures a delta `modified` of the imported ABB "Identity Provider" that changes only "Owner"
- **THEN** the delta is stored

#### Scenario: Necessity override does not make a property own

- **GIVEN** the organization made the package property "Maturity Level" mandatory by an override entry
- **WHEN** Kurt changes "Maturity Level" of the imported ABB "Identity Provider"
- **THEN** the request is rejected with `IMPORTED_READ_ONLY`

#### Scenario: Documentation of an imported entity

- **WHEN** Kurt, holding `entity:write`, starts the Arc42 documentation of the imported ABB "Identity Provider" and saves a chapter
- **THEN** the chapter is stored

### Requirement: Own connections of imported entities

Connections that are not imported SHALL stay writable when an endpoint is imported, and an imported entity MAY be the parent of an own entity, the refined ABB of an own ABB and the implemented ABB of an own SBB.

Trace: US-111, REQ-111, UC-17 A5 step 3, owner decision 2026-12-11

#### Scenario: Own refinement of an imported ABB

- **WHEN** Kurt creates the ABB "Enterprise IAM" refining the imported ABB "Identity Provider"
- **THEN** the answer is 201, and the connection "Enterprise IAM refines Identity Provider" is own

#### Scenario: Own connection deleted

- **GIVEN** the own SBB "Keycloak" implements the imported ABB "Identity Provider"
- **WHEN** Kurt deletes the connection "Keycloak implements Identity Provider"
- **THEN** the connection is deleted, and "Identity Provider" is unchanged

#### Scenario: Own entity with a connection to an imported one deleted

- **WHEN** Kurt deletes the own SBB "Keycloak", which implements the imported ABB "Identity Provider"
- **THEN** "Keycloak" and its connection are deleted, and "Identity Provider" stays active and unchanged

#### Scenario: Retirement of an own entity connected to an imported one

- **WHEN** Michael captures a delta `retiring` of the own SBB "Keycloak" in a solution, which implements the imported ABB "Identity Provider"
- **THEN** the delta is stored

### Requirement: Badge and read-only actions

An imported entity or connection SHALL show the badge "Imported – <package name>" in SCR-012, SCR-051, the canvas details panel and on its SCR-034 card. The client SHALL offer no rename, parent change or repository deletion for it, and editing and restoring for its organization-own properties only.

Trace: US-111 AC2, REQ-111 AC2, UC-17 A5, ADR-049, owner decision 2026-12-11 (refining US-111 AC2)

#### Scenario: Badge in the details

- **WHEN** Kurt opens the details of the ABB "Identity Provider" imported from "TOGAF 10 TRM"
- **THEN** the badge "Imported – TOGAF 10 TRM" is shown

#### Scenario: Read-only on the canvas

- **GIVEN** the organization mapped its own property "Owner" to the ABB type
- **WHEN** Kurt, holding `entity:write` and `entity:delete`, selects the imported ABB "Identity Provider" on the canvas
- **THEN** the details panel shows the badge, the name, the description and the package values read-only and "Owner" editable, the name cannot be edited in place, the context menu offers no "Delete from repository", and he can still move the shape and remove it from the diagram

#### Scenario: No restore in the history

- **WHEN** Kurt, holding `entity:restore`, opens the history of the imported ABB "Identity Provider"
- **THEN** the restore shows the name, the description and the package values as not restored with the reason "Imported – read-only", and offers only the organization-own values

#### Scenario: Badge in the portal

- **WHEN** a portal reader opens "Identity Provider" in the web portal
- **THEN** the badge "Imported – TOGAF 10 TRM" is shown
