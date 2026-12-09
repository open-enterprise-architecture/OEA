## ADDED Requirements

### Requirement: Entity names by ID

`resolveEntityNames` SHALL answer, for 1 to 200 entity and delta IDs, the current name of each resolvable one: active entities with repository names, deltas only once gone live; with `solutionId` the names in the solution's state, including its proposed entities. Unresolvable IDs SHALL be left out, duplicates answered once. It SHALL need `entity:read`, return no property values and not be audited.

Trace: US-073 AC3 AC6, REQ-070 AC4 AC5, REQ-206, owner decisions 2026-12-07

#### Scenario: Resolve names

- **WHEN** Michael resolves the IDs of "CRM-System", of a deleted entity and of an unknown ID
- **THEN** the answer holds only "CRM-System" with its ID

#### Scenario: Renamed entity

- **WHEN** "CRM-System" was renamed to "Salesforce CRM" and its ID is resolved
- **THEN** the answer holds "Salesforce CRM"

#### Scenario: State of a solution

- **GIVEN** the solution "CRM Renewal" renames "CRM-System" to "CRM Cloud" and proposes "Customer Portal"
- **WHEN** Michael resolves the ID of "CRM-System" and the delta of "Customer Portal" with the solution
- **THEN** the answer holds "CRM Cloud" and "Customer Portal"

#### Scenario: Delta without solution

- **WHEN** the delta of "Customer Portal" is resolved without a solution, before and after the go-live of "CRM Renewal"
- **THEN** it is left out before, and answered with "Customer Portal" and its new entity ID after

#### Scenario: Count boundaries

- **WHEN** 1 ID, 200 IDs (entity and delta IDs together), 0 IDs and 201 IDs are resolved
- **THEN** the first two answer 200 and the last two answer 400

#### Scenario: Value boundaries

- **WHEN** the IDs 1 and 2147483647 are resolved, and in other requests 0, 2147483648 and a malformed delta ID
- **THEN** the first request answers 200 and the others 400

#### Scenario: Without permission

- **WHEN** a caller without `entity:read` resolves an ID
- **THEN** the answer is 403 and no name is returned
