## MODIFIED Requirements

### Requirement: Continuum starter package

`oea-starter-continuum` 1.2.0 SHALL bring the element types ABB, SBB, pattern and reference architecture with their properties, the connection types Refines, Implements, Instance Of, Conforms To, Composed Of and Related To, en and de labels, the viewpoint "Enterprise Continuum" and `continuumModel` with the deprecated value, no entity; importable alone or beside other packages.

Trace: US-107 to US-110, US-119

#### Scenario: Import next to TOGAF

- **GIVEN** `oea-starter-togaf-classic` is imported
- **WHEN** Kurt imports `oea-starter-continuum`
- **THEN** the ten metatypes exist with `scope=imported` and the origin `oea-starter-continuum`, no entity is created, and the TOGAF content is unchanged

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

#### Scenario: Endpoints of the new connection types

- **WHEN** Kurt connects a reference architecture to an ABB and to a pattern by "Composed Of", a reference architecture to an SBB by "Composed Of", a pattern to a pattern by "Related To", and an ABB to a pattern by "Related To"
- **THEN** the first two and the fourth are stored, the third is rejected with 422 `TARGET_NOT_ALLOWED`, and the fifth with 422 `SOURCE_NOT_ALLOWED`

#### Scenario: Composed Of is no composition

- **WHEN** Kurt connects "Cloud-Native Platform" to the ABB "API Gateway" by "Composed Of"
- **THEN** the parent of "API Gateway" is unchanged

#### Scenario: Mandatory governance status

- **WHEN** Kurt creates an SBB through the batch without "SBB Governance Status"
- **THEN** the item is rejected with `MANDATORY_MISSING`

#### Scenario: Text limits

- **WHEN** Kurt saves "Industry" of 100 and 101 characters, "Product Version" of 100 and 101, "Vendor" of 255 and 256, "Evaluation Notes" of 3000 and 3001, and "Specifications" of 10000 and 10001
- **THEN** each first value is stored, and each second is rejected with 422 naming the property, and nothing changes

#### Scenario: Labels of the new types

- **WHEN** Michael reads the metamodel in German
- **THEN** "Architecture Pattern", "Reference Architecture", "Composed Of", "Related To" and "Pattern Problem" are labelled "Architekturmuster", "Referenzarchitektur", "Besteht aus", "Verwandt mit" and "Problem", and "ABB Governance Status" is labelled "Architektur-Governance-Status"

#### Scenario: Name taken

- **GIVEN** the organization has its own property "Industry"
- **WHEN** Kurt imports `oea-starter-continuum`
- **THEN** the import is rejected with 409 naming "Industry", and nothing is imported

#### Scenario: Update from 1.0.0

- **GIVEN** 1.0.0 is imported with ABBs, SBBs and a diagram of "Enterprise Continuum"
- **WHEN** Kurt chooses "Update to 1.2.0"
- **THEN** the four new metatypes and the four new properties are added, the IDs of the 1.0.0 elements and of the viewpoint are unchanged, and the entities, their values and the diagram are unchanged without conflicts

#### Scenario: Viewpoint

- **WHEN** Kurt creates a diagram with the viewpoint "Enterprise Continuum"
- **THEN** ABBs, SBBs, patterns and reference architectures can be placed and connected by "Refines", "Implements", "Composed Of" and "Related To"

#### Scenario: Update from 1.1.0

- **GIVEN** 1.1.0 is imported with ABBs, SBBs and a diagram of "Enterprise Continuum"
- **WHEN** Kurt chooses "Update to 1.2.0"
- **THEN** no element is added or changed, every ID, entity, value and diagram is unchanged, and the deprecated value of the continuum model is filled
