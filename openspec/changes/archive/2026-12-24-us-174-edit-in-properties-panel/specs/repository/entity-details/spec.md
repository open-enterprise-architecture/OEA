# repository/entity-details Delta

## ADDED Requirements

### Requirement: The details name what the caller may change

The details of an entity SHALL say whether the caller may change name and description, and per active mapped property whether they may read and change it. In a solution the marks SHALL follow `solution:write`, the state of the solution and of the entity, and the answer SHALL name the delta this solution holds for it. In the web portal everything SHALL be marked as not changeable. Every write SHALL check again.

Trace: US-174 AC2, AC3, REQ-160, design D2

#### Scenario: Writer

- **WHEN** Kurt with `entity:write` reads "SAP ERP"
- **THEN** name and description are marked as changeable, and a property without a write role for him as not changeable

#### Scenario: Reader

- **WHEN** Franz with only `entity:read` reads "SAP ERP"
- **THEN** nothing is marked as changeable

#### Scenario: Imported entity

- **WHEN** Kurt reads an entity imported by a content package
- **THEN** only the properties of the organization are marked as changeable

#### Scenario: Unreadable property

- **WHEN** Kurt reads an entity with a property he may not read
- **THEN** the property is marked as not readable, whether or not it has a value

#### Scenario: Entity in a completed solution

- **WHEN** Michael with `solution:write` reads "SAP ERP" in an implemented solution
- **THEN** nothing is marked as changeable, and the solution is marked as completed
