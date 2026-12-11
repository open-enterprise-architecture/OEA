# continuum/abb-coverage Specification

## Purpose

The ABB coverage analysis of the Enterprise Continuum (SCR-036): which approved architecture building blocks have conforming entities or instances of implementing SBBs, the gap rate, the detail per ABB, the scope of a plateau or solution, the read restrictions and the section "ABB coverage" of the page "Conformance analysis".

## Requirements

### Requirement: Coverage of approved ABBs

`getContinuumCoverage` SHALL list per approved ABB its conforming active entities, its active instances of implementing SBBs (each counted apart), its implementing SBBs and whether it is covered, and the gap rate: approved ABBs without coverage / approved ABBs in percent, one decimal, null without approved ABBs.

Trace: US-118 AC1, REQ-118, UC-20 section 1

#### Scenario: Gap rate

- **GIVEN** five approved ABBs exist, two of them without a conforming entity and without an instance of an implementing SBB
- **WHEN** Kurt opens the coverage analysis
- **THEN** the gap rate is 40.0, the counts are 5 approved and 2 without coverage, and the table lists all five ABBs with their counts

#### Scenario: Covered by direct conformance

- **GIVEN** the application components "HR Portal" and "CRM" conform to the approved ABB "Identity Provider"
- **WHEN** Kurt opens the coverage analysis
- **THEN** "Identity Provider" is covered with 2 conforming entities and 0 entities via SBB

#### Scenario: Covered through an implementing SBB

- **GIVEN** the SBB "Keycloak" implements the approved ABB "Enterprise IAM", and "HR Portal" is an instance of "Keycloak"
- **WHEN** Kurt opens the coverage analysis
- **THEN** "Enterprise IAM" is covered with 0 conforming entities, 1 entity via SBB and the implementing SBB "Keycloak"

#### Scenario: SBB without instances

- **GIVEN** the SBB "RabbitMQ" implements the approved ABB "Message Broker", and no entity conforms to it or is an instance of "RabbitMQ"
- **WHEN** Kurt opens the coverage analysis
- **THEN** "Message Broker" is a gap with 1 implementing SBB

#### Scenario: One entity counted once per count

- **GIVEN** "HR Portal" conforms to "Enterprise IAM" and is an instance of two SBBs implementing it
- **WHEN** Kurt opens the coverage analysis
- **THEN** "Enterprise IAM" has 1 conforming entity and 1 entity via SBB

#### Scenario: Only approved ABBs

- **GIVEN** the ABB "Event Mesh" is `proposed`, and "Legacy ESB" is `deprecated`
- **WHEN** Kurt opens the coverage analysis
- **THEN** neither is listed, and neither counts in the gap rate

#### Scenario: Deleted entities and connections

- **GIVEN** the only entity conforming to "Identity Provider" is deleted, and the only instance-of connection to "Keycloak" is deleted
- **WHEN** Kurt opens the coverage analysis
- **THEN** "Identity Provider" and "Enterprise IAM" are gaps

#### Scenario: Subtypes of the roles

- **GIVEN** the organization's connection type "Certified Conforms To" specializes "Conforms To", and "CRM" is connected by it to the approved ABB "API Gateway"
- **WHEN** Kurt opens the coverage analysis
- **THEN** "API Gateway" is covered with 1 conforming entity

#### Scenario: No refinement inheritance

- **GIVEN** "Enterprise IAM" refines the approved ABB "Identity Provider", and only "Enterprise IAM" has a conforming entity
- **WHEN** Kurt opens the coverage analysis
- **THEN** "Identity Provider" is a gap

#### Scenario: No approved ABB

- **GIVEN** three ABBs exist, none approved
- **WHEN** Kurt opens the coverage analysis
- **THEN** the ABB count is 3, the approved count 0, and the gap rate is null

#### Scenario: Continuum model incomplete

- **GIVEN** the approved value of the continuum model is unset
- **WHEN** Kurt opens the coverage analysis
- **THEN** no ABB is listed, the gap rate is null, and the missing parts name `approvedStatus`

### Requirement: Coverage filters, sort and paging

The coverage list SHALL filter by coverage (`all`, `covered`, `uncovered`) and by a name part of 0–100 characters, sort by name or with gaps first, and page by 1–200 rows with a cursor bound to its query; the summary SHALL ignore filters and paging. Invalid parameters SHALL answer 400.

Trace: US-118 AC1, REQ-118, UC-20 section 1

#### Scenario: Gaps only

- **WHEN** Kurt lists the coverage with `coverage=uncovered`
- **THEN** only gaps are listed, and the gap rate is the one of all approved ABBs

#### Scenario: Gaps first

- **WHEN** Kurt lists the coverage with `sort=gaps`
- **THEN** the gaps come first, then the covered ABBs by the sum of their counts ascending, each by name

#### Scenario: Name filter limits

- **WHEN** Kurt filters with a name part of 100 characters and of 101 characters
- **THEN** the first is answered with 200, and the second with 400

#### Scenario: Page size limits

- **WHEN** Kurt lists with the page sizes 1, 200, 0 and 201
- **THEN** the first two are answered with 200 and at most that many rows, and the others with 400

#### Scenario: Cursor of another query

- **GIVEN** Kurt has the `nextCursor` of a list sorted by name
- **WHEN** he sends it with `sort=gaps`, or a cursor of 2001 characters
- **THEN** both are answered with 400

#### Scenario: Next page

- **GIVEN** 51 approved ABBs exist
- **WHEN** Kurt lists with the page size 50 and then with the `nextCursor`
- **THEN** the first page has 50 rows and a cursor, and the second the last row and no cursor

### Requirement: Coverage detail of an ABB

`getContinuumCoverageDetail` SHALL answer for an active ABB its implementing SBBs with their instance counts, its conforming entities and its entities via SBB, each at most 200 by name with its number, and its approval. An unknown, deleted or non-ABB entity SHALL answer 404. SCR-036 SHALL show each entry as a link to its details.

Trace: US-118 AC2, REQ-118 AC2, UC-20 A1

#### Scenario: Detail with links

- **GIVEN** "Keycloak" and "Okta" implement "Enterprise IAM", "HR Portal" conforms to it, and "CRM" is an instance of "Keycloak"
- **WHEN** Kurt opens "Enterprise IAM" in the analysis table
- **THEN** the detail lists the SBBs "Keycloak" and "Okta", the conforming entity "HR Portal" and the entity "CRM" via "Keycloak", and choosing "CRM" opens its details

#### Scenario: Lists beyond 200

- **GIVEN** 200 entities conform to "API Gateway", and 201 to "Identity Provider"
- **WHEN** Kurt opens both details
- **THEN** the first lists 200 with the number 200, and the second 200 with the number 201 and "+1 more"

#### Scenario: Not an ABB

- **WHEN** Kurt opens the detail of the SBB "Keycloak", of a deleted ABB and of an unknown ID
- **THEN** each is answered with 404

#### Scenario: Detail ID limits

- **WHEN** Kurt opens the detail with the entity IDs 1 and 0
- **THEN** the first is looked up, and the second is answered with 400

### Requirement: Scope of the analysis

The analysis SHALL take either a plateau that is not realized or an active solution. In the scope, entities and connections retired by its solutions SHALL not count, proposed entities SHALL not count, and statuses SHALL be the planned values of the scope. A realized or unknown plateau, a closed or unknown solution SHALL answer 422; both SHALL answer 400.

Trace: UC-20 A4, US-118, owner decision 2026-12-11

#### Scenario: Only entities in a target plateau

- **GIVEN** the active solution "CRM Replacement" of "Target 2027" retires "Legacy CRM", the only entity conforming to "CRM Platform"
- **WHEN** Kurt filters the analysis by "Target 2027"
- **THEN** "CRM Platform" is a gap, and without the filter it is covered

#### Scenario: Retired connection in a solution

- **GIVEN** the active solution "IAM Cleanup" retires the connection "HR Portal instance of Keycloak"
- **WHEN** Kurt filters the analysis by "IAM Cleanup"
- **THEN** "HR Portal" does not count via "Keycloak"

#### Scenario: Predecessor plateau applies

- **GIVEN** "Target 2028" has the basis `predecessor`, and a solution of "Target 2027" retires "Legacy CRM"
- **WHEN** Kurt filters the analysis by "Target 2028"
- **THEN** "Legacy CRM" does not count

#### Scenario: Other solutions of the plateau do not apply

- **GIVEN** the solutions "CRM Replacement" and "ERP Extension" target "Target 2027", and only "ERP Extension" retires "Legacy CRM"
- **WHEN** Kurt filters the analysis by "CRM Replacement"
- **THEN** "Legacy CRM" counts

#### Scenario: Baseline as scope

- **WHEN** Kurt filters the analysis by the baseline
- **THEN** the counts equal those of the whole repository

#### Scenario: Planned approval counts in the scope

- **GIVEN** a delta `modified` of "CRM Replacement", which targets "Target 2027", sets the ABB "Event Mesh" from `proposed` to `approved`
- **WHEN** Kurt opens the analysis for "CRM Replacement", for "Target 2027" and for the whole repository
- **THEN** "Event Mesh" is listed as approved in the first two, and not in the repository

#### Scenario: Invalid scope

- **WHEN** Kurt filters by a realized plateau, by an unknown plateau, by an `implemented` solution, by an `archived` solution, and by a plateau and a solution together
- **THEN** the first two are answered with 422 naming `plateauId`, the next two with 422 naming `solutionId`, and the last with 400

### Requirement: Coverage under read restrictions

An ABB SHALL count as approved only when the reader may read its architecture governance status, repository or planned, without an override role; a level SHALL be shown only under the same condition, else marked restricted. Such reads SHALL NOT be audited, and deleted entities SHALL never be named or counted.

Trace: US-118, REQ-118, REQ-160, REQ-127, owner decision 2026-12-11

#### Scenario: Status readable through an override role only

- **GIVEN** the architecture governance status of "Secret IAM" is readable by the role `governance-reader` only, and Kurt reads it only through an override role
- **WHEN** Kurt opens the coverage analysis
- **THEN** "Secret IAM" is not listed and not counted, the ABB count includes it, and no `property-override-access` event is written

#### Scenario: Planned status under restriction

- **GIVEN** a delta of "CRM Replacement" approves "Secret IAM", whose architecture governance status Michael may not read
- **WHEN** Michael opens the analysis for "CRM Replacement"
- **THEN** "Secret IAM" is not listed and not counted as approved

#### Scenario: Restricted level

- **GIVEN** the continuum level of "Identity Provider" is not readable by Michael
- **WHEN** Michael opens the coverage analysis
- **THEN** "Identity Provider" is listed with its counts and the level shown as restricted

### Requirement: Access to the conformance analysis

The coverage, its detail and the list of plateaus to choose as scope SHALL need `entity:read` only, also for a plateau scope. The analysis SHALL write no audit event, change no data, and SHALL NOT be part of the web portal.

Trace: UC-20 BR-01, BR-02, A4, US-118, owner decisions 2026-12-11

#### Scenario: Reader with entity:read

- **WHEN** a person with only `entity:read` opens the coverage analysis
- **THEN** the answer is 200

#### Scenario: Without entity:read

- **WHEN** a person with only `portal:read` requests the coverage
- **THEN** the answer is 403

#### Scenario: Plateau scope with entity:read only

- **WHEN** a person with only `entity:read` lists the plateaus of the analysis and filters by "Target 2027"
- **THEN** the plateaus that are not realized are listed with name and status, and the filtered analysis is answered with 200

#### Scenario: Read only

- **WHEN** Kurt opens the coverage analysis and an ABB detail
- **THEN** no entity, connection or audit event is written

### Requirement: Screen "Conformance analysis" with the ABB coverage

SCR-036 SHALL be reached by the tab "Conformance analysis" on SCR-034, offer the scope (repository, plateaus, active solutions), and show the approved ABBs, those without coverage, the gap rate and the table with "Show coverage"; without ABBs "No architecture building blocks yet. Create them in the Enterprise Continuum library first."

Trace: US-118 AC1–AC3, UC-20 A4

#### Scenario: Gap rate on the screen

- **GIVEN** five approved ABBs exist, two of them without coverage
- **WHEN** Kurt opens "Conformance analysis"
- **THEN** it shows 5 approved ABBs, 2 without coverage and the gap rate 40%, and the table marks the two as "Gap"

#### Scenario: Empty state

- **GIVEN** no ABB exists
- **WHEN** Kurt opens "Conformance analysis"
- **THEN** it shows "No architecture building blocks yet. Create them in the Enterprise Continuum library first." with the link "Open library"

#### Scenario: Detail panel

- **WHEN** Kurt chooses "Show coverage" on "Enterprise IAM"
- **THEN** a panel lists the implementing SBBs, the conforming entities and the entities via SBB as links

#### Scenario: Scope kept in the URL

- **WHEN** Kurt chooses the plateau "Target 2027" as scope and reloads the page
- **THEN** the analysis is still filtered by "Target 2027"

#### Scenario: Plateaus offered with entity:read

- **GIVEN** Michael holds `entity:read` and no plateau permission
- **WHEN** he opens the scope select
- **THEN** it offers "Whole repository", the baseline, the target and transition plateaus and the active solutions, and no realized plateau

#### Scenario: Incomplete continuum model

- **GIVEN** the approved value of the continuum model is unset
- **WHEN** Kurt opens "Conformance analysis"
- **THEN** it shows "The continuum model is incomplete" naming the missing part
