## MODIFIED Requirements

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
