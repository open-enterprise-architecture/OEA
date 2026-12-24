# repository/entity-write Delta

## ADDED Requirements

### Requirement: Change one entity by its ID

`patchEntity` SHALL change the sent fields among name, description and property values of an entity or a connection for a caller with `entity:write`, with the checks, history and audit of every write path. Fields not sent SHALL stay, an empty value SHALL remove a value. `If-Match` SHALL be required: 428 without it, 412 for another version. A write without a difference SHALL keep the version.

Trace: US-174 AC1, AC4, REQ-162, ADR-052, design D1

#### Scenario: Two fields changed

- **WHEN** Kurt sends a new description and a new "Owner" with the current version
- **THEN** the entity has one new version with both, its other values stay, and one event `entity.updated` holds old and new values

#### Scenario: Stale version

- **GIVEN** the entity has version 4
- **WHEN** Kurt sends a change with version 3
- **THEN** the answer is 412 and nothing changes

#### Scenario: Protected property

- **WHEN** a caller without the write role sends a value of a role-restricted property
- **THEN** the answer is 403 whatever the version and the value are, and nothing changes

#### Scenario: Deleted entity

- **WHEN** a change is sent for a deleted entity, with a stale or a malformed `If-Match`
- **THEN** the answer is 404, as for an unknown ID, and it names no version

#### Scenario: Length of the name

- **WHEN** names of 255 and of 256 characters are sent
- **THEN** the first is stored and the second is rejected with 422 naming `name`

#### Scenario: No difference

- **WHEN** the current values are sent
- **THEN** the answer is 200 with the same version, without a history entry and an audit event
