# continuum/reference-architectures Specification

## Purpose

Reference architectures of the Enterprise Continuum: composed of ABBs and patterns by the composed-of connection, with continuum level, maturity and governance status like ABBs, the industry rule on the industry level, the warning for an empty composition, and the protection of imported ones.

## Requirements

### Requirement: Composition of a reference architecture

A reference architecture SHALL be composed of ABBs and patterns by connections of the composed-of metatype of the continuum model. Its continuum level, maturity level and governance status SHALL work like those of ABBs. The library SHALL list its active ABBs and patterns apart, each at most 20 with their number.

Trace: US-110 AC1, REQ-110 AC1, UC-17 A2, owner decision 2026-12-11

#### Scenario: Reference architecture with ABBs and a pattern

- **WHEN** Kurt creates the reference architecture "Cloud-Native Platform" with the level `organization`, the status `approved`, the ABBs "API Gateway", "Identity Provider" and "Event Bus" and the pattern "Sidecar"
- **THEN** the answer is 201 with four "Composed Of" connections, and the library lists it with three ABBs and one pattern

#### Scenario: Composition beyond 20

- **GIVEN** one reference architecture is composed of 20 ABBs and another of 21 ABBs
- **WHEN** Michael lists the reference architectures
- **THEN** the first lists 20 ABBs with the number 20, and the second lists 20 with the number 21

#### Scenario: Composed building block deleted

- **GIVEN** "Cloud-Native Platform" is composed of "Event Bus"
- **WHEN** "Event Bus" is deleted
- **THEN** the library lists two ABBs for "Cloud-Native Platform"

### Requirement: Industry of an industry-level reference architecture

An entity of the reference architecture metatype of the continuum model, or a subtype, whose continuum level is the industry level SHALL have a value of the industry property after every write; otherwise the write SHALL be rejected with 422 `INDUSTRY_REQUIRED` naming the industry property, on every write path.

Trace: US-110 AC3, REQ-110 AC3, reference architecture BR-02, owner decision 2026-12-11

#### Scenario: Target industry missing

- **WHEN** Kurt saves a reference architecture with the continuum level `industry` and without "Industry"
- **THEN** the request is rejected with 422 `INDUSTRY_REQUIRED` naming "Industry", and nothing is stored

#### Scenario: Target industry given

- **WHEN** Kurt saves a reference architecture with the continuum level `industry` and the industry "Banking"
- **THEN** it is stored

#### Scenario: Other level

- **WHEN** Kurt saves a reference architecture with the continuum level `common-systems` without "Industry"
- **THEN** it is stored

#### Scenario: Reference architecture part unset

- **GIVEN** the reference architecture part of the continuum model is unset
- **WHEN** Kurt saves an entity of "Reference Architecture" with the level `industry` and without "Industry"
- **THEN** it is stored

### Requirement: Warning for an empty composition

An active reference architecture of the continuum model, or a subtype, that is the source of no active composed-of connection to an active ABB or pattern SHALL show "Reference architecture without ABBs and patterns is an empty blueprint" in the form, permanently in SCR-012 and as a marker on its card in SCR-034, while both parts are set. Saving SHALL NOT be blocked.

Trace: US-110 AC2, REQ-110 AC2, reference architecture BR-03, UC-17 BR-04, owner decision 2026-12-11

#### Scenario: Saved without composition

- **WHEN** Kurt creates the reference architecture "Draft Platform" without ABBs and patterns
- **THEN** the answer is 201, and its details and its card show the warning

#### Scenario: ABB added later

- **GIVEN** "Draft Platform" shows the warning
- **WHEN** Kurt connects it to the ABB "API Gateway" by "Composed Of"
- **THEN** its details and its card show no warning

#### Scenario: Only building block deleted

- **GIVEN** "Draft Platform" is composed of the pattern "Sidecar" only
- **WHEN** "Sidecar" is deleted
- **THEN** the details of "Draft Platform" show the warning

#### Scenario: Not in the portal

- **WHEN** a portal reader opens "Draft Platform" in the web portal
- **THEN** no warning is shown

#### Scenario: Composed-of part unset

- **GIVEN** the composed-of part of the continuum model is unset
- **WHEN** Michael opens the details of "Draft Platform"
- **THEN** no warning is shown

### Requirement: Imported reference architectures

An imported reference architecture and its imported composed-of connections SHALL be protected like every imported building block; own connections to it and its choice as blueprint SHALL stay allowed.

Trace: US-111 AC1, AC2, REQ-111, ADR-049, owner decision 2026-12-11

#### Scenario: Imported composition

- **GIVEN** the reference architecture "TOGAF Application Platform" and its "Composed Of" connections are imported from the package "TOGAF 10 TRM"
- **WHEN** Kurt deletes one of its "Composed Of" connections
- **THEN** the request is rejected with 422 `IMPORTED_READ_ONLY`, and the connection stays active

#### Scenario: Own composition added

- **WHEN** Kurt connects the imported "TOGAF Application Platform" to his own ABB "Enterprise IAM" by "Composed Of"
- **THEN** the connection is stored as own
