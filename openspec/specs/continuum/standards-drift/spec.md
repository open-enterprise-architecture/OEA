# continuum/standards-drift Specification

## Purpose

The standards drift of the Enterprise Continuum (SCR-036): the entities that use prohibited or deprecated solution building blocks through instance-of connections, with their counts, in the whole repository or in the scope of a plateau or solution, under the read restrictions of the governance notices, and the section "Standards drift" of the page "Conformance analysis".

## Requirements

### Requirement: Entities using prohibited or deprecated products

`listContinuumDrift` SHALL list the active entities that are the source of an active instance-of connection to an active SBB whose governance status is the prohibited or the deprecated value, with these products (at most 20, prohibited first) and their number, and SHALL count the entities per status.

Trace: US-119 AC1, REQ-119, UC-20 section 2, steps 3–4, owner decision 2026-12-11

#### Scenario: Prohibited entities

- **GIVEN** "HR Portal", "Payroll" and "Intranet" are instances of the SBB "Oracle 11g" with the status `prohibited`
- **WHEN** Kurt lists the drift with `status=prohibited`
- **THEN** all three are listed with "Oracle 11g" as prohibited product, and the prohibited count is 3

#### Scenario: Deprecated entities

- **GIVEN** "CRM" is an instance of the SBB "Java 8" with the status `deprecated`
- **WHEN** Kurt lists the drift
- **THEN** "CRM" is listed with "Java 8" as deprecated product, and the deprecated count is 1

#### Scenario: Entity with both statuses

- **GIVEN** "HR Portal" is an instance of the prohibited "Oracle 11g" and of the deprecated "Java 8"
- **WHEN** Kurt lists the drift
- **THEN** "HR Portal" is listed once with "Oracle 11g" before "Java 8", and counts in both counts

#### Scenario: Approved products are no drift

- **GIVEN** "CRM" is an instance of the approved SBB "PostgreSQL" only
- **WHEN** Kurt lists the drift
- **THEN** "CRM" is not listed

#### Scenario: Products beyond 20

- **GIVEN** one entity uses 20 prohibited products and another 21
- **WHEN** Kurt lists the drift
- **THEN** the first lists 20 with the number 20, and the second 20 with the number 21

#### Scenario: Deleted connection or product

- **GIVEN** the instance-of connection of "Payroll" to "Oracle 11g" is deleted, and the deprecated SBB "Java 8" is deleted
- **WHEN** Kurt lists the drift
- **THEN** "Payroll" is not listed for "Oracle 11g", and no entity is listed for "Java 8"

#### Scenario: Deprecated value unset

- **GIVEN** the deprecated value of the continuum model is unset
- **WHEN** Kurt lists the drift
- **THEN** only prohibited products are listed, the deprecated count is 0, and the missing parts name `deprecatedStatus`

### Requirement: Drift filters, scope and paging

The drift list SHALL filter by status and by an entity name part of 0–100 characters, sort by name then ID, page by 1–200 entries with a cursor bound to its query, and take the scope of the coverage analysis with its planned statuses. The counts SHALL cover the whole scope. Invalid parameters SHALL answer 400.

Trace: US-119 AC1, REQ-119, UC-20 A4

#### Scenario: Drift in a plateau

- **GIVEN** the active solution "Oracle Exit" of "Target 2027" retires the connection "HR Portal instance of Oracle 11g"
- **WHEN** Kurt lists the drift for "Target 2027"
- **THEN** "HR Portal" is not listed for "Oracle 11g", and without the filter it is

#### Scenario: Planned prohibition in the scope

- **GIVEN** "CRM" is an instance of the approved SBB "MySQL 5", and a delta `modified` of "DB Standards", which targets "Target 2027", sets "MySQL 5" to `prohibited`
- **WHEN** Kurt lists the drift for "Target 2027" and for the whole repository
- **THEN** "CRM" is listed with "MySQL 5" as prohibited product for "Target 2027", and not for the repository

#### Scenario: Status filter value

- **WHEN** Kurt lists the drift with `status=deprecated` and with `status=obsolete`
- **THEN** the first is answered with 200 listing only deprecated products, and the second with 400

#### Scenario: Name and page limits

- **WHEN** Kurt lists the drift with a name part of 100 and of 101 characters, and with the page sizes 200 and 201
- **THEN** the name part of 100 and the page size 200 are answered with 200, and the others with 400

### Requirement: Drift under read restrictions

A product SHALL count only when the reader may read its SBB governance status without an override role; such reads SHALL NOT be audited. The drift SHALL need `entity:read` only, for every scope, SHALL write nothing and SHALL NOT be part of the web portal.

Trace: US-119, REQ-119, REQ-160, REQ-127, owner decision 2026-12-11

#### Scenario: Status readable through an override role only

- **GIVEN** the governance status of "Oracle 11g" is readable by the role `governance-reader` only, and Michael reads it only through an override role
- **WHEN** Michael lists the drift
- **THEN** no entity is listed for "Oracle 11g", the counts exclude it, and no `property-override-access` event is written

#### Scenario: Without entity:read

- **WHEN** a person with only `portal:read` lists the drift
- **THEN** the answer is 403

### Requirement: Section "Standards drift" on the screen "Conformance analysis"

SCR-036 SHALL show the number of entities with prohibited and with deprecated products as filters, and the table of entities with their entity type and products, "Prohibited" in red and "Deprecated" in amber, each entity a link to its details.

Trace: US-119 AC1, AC3, REQ-119 AC1, AC3, UC-20 steps 3–5

#### Scenario: Prohibited highlighted

- **GIVEN** three entities use the prohibited "Oracle 11g"
- **WHEN** Kurt chooses "Entities with prohibited products" in "Conformance analysis"
- **THEN** the three entities are listed with "Oracle 11g" marked "Prohibited" in red

#### Scenario: Direct link

- **WHEN** Kurt chooses "HR Portal" in the drift table
- **THEN** the details of "HR Portal" open

#### Scenario: No drift

- **GIVEN** no entity uses a prohibited or deprecated product
- **WHEN** Kurt opens "Conformance analysis"
- **THEN** the section shows "No entity uses a prohibited or deprecated product."
