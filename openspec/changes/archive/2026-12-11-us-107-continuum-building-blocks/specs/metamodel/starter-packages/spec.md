## MODIFIED Requirements

### Requirement: Shipped starter packages with summary

The system SHALL list the starter packages shipped with OEA, each with identifier, name, version, description, the number of metatypes and property definitions, the names of its metatypes, and whether it has been imported into the instance. The packages `oea-starter-togaf-classic`, `oea-starter-bpmn`, `oea-starter-organization` and `oea-starter-continuum` SHALL be shipped.

Trace: REQ-112 AC1, REQ-076, REQ-077, ADR-005, owner decisions 2026-11-27 and 2026-12-07

#### Scenario: Package list of a new instance

- **WHEN** a person with `metamodel:write` lists the starter packages of an instance without metatypes
- **THEN** `oea-starter-togaf-classic` is listed with ten metatypes, among them `Application Component`, `Data Object`, `Data Flow` and `Technology Component`, `oea-starter-bpmn` with its metatypes, among them `Pool`, `User Task` and `Sequence Flow`, `oea-starter-organization` with `Organizational Unit`, `Role` and `Person`, and `oea-starter-continuum` with `Architecture Building Block` and `Solution Building Block`, all as not imported

## ADDED Requirements

### Requirement: Continuum starter package

`oea-starter-continuum` 1.0.0 SHALL bring the element types "Architecture Building Block" and "Solution Building Block" with their properties, the connection types "Refines", "Implements", "Instance Of" and "Conforms To", en and de labels, the viewpoint "Enterprise Continuum" and the section `continuumModel`, and no entity. It SHALL be importable alone or next to the other packages.

Trace: US-107, US-108, REQ-107, REQ-108, ADR-002, owner decisions 2026-12-07 and 2026-12-10

#### Scenario: Import next to TOGAF

- **GIVEN** `oea-starter-togaf-classic` is imported
- **WHEN** Kurt imports `oea-starter-continuum`
- **THEN** the six metatypes exist with `scope=imported` and the origin `oea-starter-continuum`, no entity is created, and the TOGAF content is unchanged

#### Scenario: Create an ABB

- **GIVEN** `oea-starter-continuum` is imported
- **WHEN** Kurt creates the ABB "Enterprise IAM" with the continuum level `organization`, the maturity level `established` and the governance status `proposed`
- **THEN** the ABB is stored

#### Scenario: Create an SBB implementing an ABB

- **WHEN** Kurt creates the SBB "Keycloak" with the governance status `approved` and connects it to "Enterprise IAM" by "Implements"
- **THEN** the SBB and the connection are stored

#### Scenario: Endpoints of the connection types

- **WHEN** Kurt connects an SBB to an SBB by "Refines", an ABB to an ABB by "Implements", and an Application Component to "Keycloak" by "Instance Of"
- **THEN** the first two are rejected with 422 `SOURCE_NOT_ALLOWED`, and the third is stored

#### Scenario: Mandatory governance status

- **WHEN** Kurt creates an SBB through the batch without "SBB Governance Status"
- **THEN** the item is rejected with `MANDATORY_MISSING`

#### Scenario: Text limits

- **WHEN** Kurt saves "Industry" of 100 and 101 characters, "Product Version" of 100 and 101, "Vendor" of 255 and 256, "Evaluation Notes" of 3000 and 3001, and "Specifications" of 10000 and 10001
- **THEN** each first value is stored, and each second is rejected with 422 naming the property, and nothing changes

#### Scenario: Name taken

- **GIVEN** the organization has its own property "Industry"
- **WHEN** Kurt imports `oea-starter-continuum`
- **THEN** the import is rejected with 409 naming "Industry", and nothing is imported

#### Scenario: Viewpoint

- **WHEN** Kurt creates a diagram with the viewpoint "Enterprise Continuum"
- **THEN** ABBs and SBBs can be placed and connected by "Refines" and "Implements"
