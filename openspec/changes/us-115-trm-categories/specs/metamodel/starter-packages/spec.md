## MODIFIED Requirements

### Requirement: Continuum starter package

`oea-starter-continuum` 1.3.0 SHALL bring the element types ABB, SBB, pattern, reference architecture and TRM category with their properties, the connection types Refines, Implements, Instance Of, Conforms To, Composed Of, Related To, Preferred Standard, Accepted Alternative, Deprecated Option and Classified In, en and de labels, the viewpoint "Enterprise Continuum" and `continuumModel` with the deprecated value and the TRM parts, no entity; importable alone or beside other packages.

Trace: US-107 to US-110, US-115 to US-117, US-119

#### Scenario: Import next to TOGAF

- **GIVEN** `oea-starter-togaf-classic` is imported
- **WHEN** Kurt imports `oea-starter-continuum`
- **THEN** the fifteen metatypes exist with `scope=imported` and the origin `oea-starter-continuum`, no entity is created, and the TOGAF content is unchanged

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
- **WHEN** Kurt chooses "Update to 1.3.0"
- **THEN** the nine new metatypes and the six new properties are added, the IDs of the 1.0.0 elements and of the viewpoint are unchanged, and the entities, their values and the diagram are unchanged without conflicts

#### Scenario: Viewpoint

- **WHEN** Kurt creates a diagram with the viewpoint "Enterprise Continuum"
- **THEN** ABBs, SBBs, patterns, reference architectures and TRM categories can be placed and connected by "Refines", "Implements", "Composed Of", "Related To", "Preferred Standard", "Accepted Alternative" and "Deprecated Option"

#### Scenario: Update from 1.1.0

- **GIVEN** 1.1.0 is imported with ABBs, SBBs and a diagram of "Enterprise Continuum"
- **WHEN** Kurt chooses "Update to 1.3.0"
- **THEN** the five TRM metatypes and the two TRM properties are added, no other element is changed, every ID, entity, value and diagram is unchanged, and the deprecated value and the TRM parts of the continuum model are filled

#### Scenario: Update from 1.2.0

- **GIVEN** 1.2.0 is imported with ABBs, SBBs and a diagram of "Enterprise Continuum"
- **WHEN** Kurt chooses "Update to 1.3.0"
- **THEN** "TRM Category", "Preferred Standard", "Accepted Alternative", "Deprecated Option", "Classified In", "Evaluation Criteria" and "Last Reviewed" are added, every ID, entity, value and diagram is unchanged without conflicts, and the seven TRM parts of the continuum model are filled

#### Scenario: Endpoints of the TRM connection types

- **WHEN** Kurt connects the TRM category "Database Management" to the SBB "PostgreSQL 17" by "Preferred Standard", "Database Management" to the ABB "Relational DBMS" by "Accepted Alternative", the SBB "PostgreSQL 17" to an SBB by "Deprecated Option", and the application component "CRM" to "Database Management" by "Classified In"
- **THEN** the first and the fourth are stored, the second is rejected with 422 `TARGET_NOT_ALLOWED`, and the third with 422 `SOURCE_NOT_ALLOWED`

#### Scenario: Text limit and labels of the TRM types

- **WHEN** Kurt saves "Evaluation Criteria" of 2000 and 2001 characters, and Michael reads the metamodel in German
- **THEN** the first value is stored and the second rejected with 422 naming the property, and "TRM Category", "Preferred Standard", "Accepted Alternative", "Deprecated Option", "Classified In", "Evaluation Criteria" and "Last Reviewed" are labelled "TRM-Kategorie", "Bevorzugter Standard", "Akzeptierte Alternative", "Auslaufende Option", "Klassifiziert in", "Bewertungskriterien" and "Zuletzt geprüft"
