# metamodel/mandatory-connections Specification

## Purpose

Connections that the entities of an element type must have: defining and removing the rules, keeping them fulfillable, and carrying them in the metamodel file.

## Requirements

### Requirement: Define a mandatory connection

The system SHALL let a person with `metamodel:write` define for an element type of the instance metamodel that its entities need a connection, named by connection type, direction and optionally the type at the other end, and remove the rule. A type SHALL have at most 20 rules of its own and each rule once in its chain of base types. Both changes SHALL be audited.

Trace: US-189 AC1, REQ-243, design D1, D8

#### Scenario: Rule defined

- **GIVEN** the connection type "Belongs To" allows "Application Component" as source and "Domain" as target
- **WHEN** Kurt makes it mandatory for "Application Component", outgoing, with "Domain" at the other end
- **THEN** the rule is stored, listed with the type and its subtypes, there named as inherited, and `metamodel.mandatory-connection-created` is audited

#### Scenario: Limit of the rules

- **WHEN** a type with 19 rules gets one more, and then another
- **THEN** the 20th is stored and the 21st rejected with 422

#### Scenario: Same rule twice

- **WHEN** a rule is defined that the type or one of its base types has already
- **THEN** it is rejected with 409

#### Scenario: Without permission or locked

- **WHEN** a person without `metamodel:write` defines or removes a rule, or the metamodel is in the lock mode
- **THEN** the request is rejected with 403 and nothing changes

#### Scenario: Older version

- **WHEN** the request names an older version of the type, or none
- **THEN** it is rejected with 412 or 428

#### Scenario: Rule removed

- **WHEN** Kurt removes the rule
- **THEN** it no longer applies, no entity changes and the removal is audited

### Requirement: Rules stay fulfillable

The system SHALL reject a rule whose connection type does not allow the entity type at its end or the named type at the other end, and every later change of the metamodel that would make a rule so. A type that a rule names as connection type or other end SHALL NOT be deletable; the rules of a deleted entity type SHALL be deleted with it.

Trace: US-189 AC1, REQ-243, design D2

#### Scenario: Not allowed by the connection type

- **WHEN** "Belongs To" is made mandatory for "Process", which it does not allow as source
- **THEN** the rule is rejected with 422 naming `connectionMetatypeId`

#### Scenario: Wrong kind of type

- **WHEN** a rule names an element type as connection type, a connection type as entity type, or a type of a solution extension
- **THEN** it is rejected with 422

#### Scenario: Later change of the connection type

- **GIVEN** the rule exists
- **WHEN** "Application Component" is removed from the sources of "Belongs To"
- **THEN** the change is rejected with 409 naming the rule

#### Scenario: Type in use

- **WHEN** "Domain" has no entities and is deleted while the rule names it
- **THEN** the deletion is rejected with 409 `in-use`

### Requirement: Rules in the metamodel file

The export of the metamodel SHALL hold the rules, with both contents. The import SHALL show each rule as an entry, `unchanged` when the instance has the same one, add the chosen ones and delete none. A rule SHALL require the entries of the types it names.

Trace: US-189 AC6, REQ-243 AC4, design D7

#### Scenario: Into another instance

- **WHEN** a metamodel with the rule is exported and imported into an empty instance with all entries
- **THEN** the rule applies there

#### Scenario: Same file again

- **WHEN** the same file is previewed in the instance it came from
- **THEN** the rule is `unchanged`

#### Scenario: Rule without its type

- **WHEN** the rule is chosen without the new type it names
- **THEN** the import is rejected and nothing is written

### Requirement: Mandatory connections on the metamodel screen

The metamodel screen SHALL list the mandatory connections of a type with connection type, direction and other end, inherited ones marked. With `metamodel:write` and an unlocked metamodel it SHALL offer to add a rule from the connection types that allow the type, and to remove an own one.

Trace: US-189 AC1, UC-04 A9, design D1

#### Scenario: Add in the dialog

- **WHEN** Kurt opens "Application Component", chooses "Add mandatory connection", "Belongs To" and "Domain"
- **THEN** the list shows the rule

#### Scenario: Connection type without rules

- **WHEN** Kurt opens a connection type
- **THEN** the section is not shown
