## ADDED Requirements

### Requirement: Create one entity with its connections

`createEntity` (`entity:write`) SHALL create one entity with its values and up to 20 connections in one transaction with the checks and audit events of the batch write. Mandatory values and connections SHALL be required; any error SHALL leave nothing behind. A connection of a scoping type SHALL need `visibility-scope:assign`.

Trace: US-069 AC4, AC8, REQ-066 AC1 to AC3, design D1

#### Scenario: With its connection

- **WHEN** "SAP ERP" is created with "Belongs To" to "Sales"
- **THEN** the answer is 201 with the ID, and the entity and the connection exist with one batch ID in the audit trail

#### Scenario: Missing mandatory information

- **WHEN** the mandatory value or the mandatory connection is missing
- **THEN** the answer is 422 naming `properties` or `connections`, and nothing is written

#### Scenario: Faulty connection

- **WHEN** the connection names an unknown entity or one its type does not allow
- **THEN** the answer is 422 naming `connections[0].entityId`, and the entity does not exist

#### Scenario: Limits

- **WHEN** the name has 255 characters or the request 20 connections, and then 256 or 21
- **THEN** the first is accepted and the second answered with 422

#### Scenario: Not allowed

- **WHEN** a person without `entity:write` calls it, or one without `visibility-scope:assign` names a scoping type
- **THEN** the answer is 403 and nothing is written
