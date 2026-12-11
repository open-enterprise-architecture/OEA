# continuum/architecture-patterns Specification

## Purpose

Architecture patterns of the Enterprise Continuum: a pattern needs its problem on every write path (`PROBLEM_REQUIRED`), keeps solution, context and consequences optional, is related to other patterns by the related-to connection, and is protected like every imported building block.

## Requirements

### Requirement: Problem of a pattern

An entity of the pattern metatype of the continuum model, or a subtype, SHALL have a value of the problem property after every write; otherwise the write SHALL be rejected with 422 `PROBLEM_REQUIRED` naming the problem property, on the batch, the canvas, the creation of a building block, restores and solution deltas. Solution, context and consequences SHALL stay optional.

Trace: US-109 AC1, AC2, REQ-109 AC1, AC2, UC-17 A1, owner decision 2026-12-11

#### Scenario: Pattern with problem and solution

- **WHEN** Kurt creates the pattern "Strangler Fig" with a problem and a solution
- **THEN** the answer is 201, and the library lists "Strangler Fig" as a pattern

#### Scenario: Pattern with the problem only

- **WHEN** Kurt creates the pattern "Sidecar" with a problem and without solution, context and consequences
- **THEN** the answer is 201

#### Scenario: Pattern without a problem

- **WHEN** Kurt creates the pattern "API Gateway" without a problem
- **THEN** the answer is 422 `PROBLEM_REQUIRED` naming "Pattern Problem" with the message "Pattern Problem is a mandatory field.", and nothing is stored

#### Scenario: Problem removed

- **GIVEN** the pattern "Strangler Fig" has a problem
- **WHEN** Kurt removes the problem in a batch
- **THEN** the item is rejected with `PROBLEM_REQUIRED` only, and "Strangler Fig" keeps its problem

#### Scenario: New pattern on the canvas

- **WHEN** Kurt creates a pattern on the canvas without a problem and saves
- **THEN** the save is rejected with 422 naming the new entity with `PROBLEM_REQUIRED`, and nothing of the save is stored

#### Scenario: Delta in a solution

- **WHEN** Michael captures a delta `new` of the pattern metatype without a problem
- **THEN** the request is rejected with 422 naming "Pattern Problem", and no delta is stored

#### Scenario: Text limits

- **WHEN** Kurt saves a problem of 3000 and 3001 characters, a solution of 5000 and 5001, a context of 2000 and 2001, and consequences of 2000 and 2001
- **THEN** each first value is stored, each second is rejected with 422 naming the property, and nothing changes

#### Scenario: Problem part unset

- **GIVEN** the problem part of the continuum model is unset
- **WHEN** Kurt creates a pattern without a problem through the batch
- **THEN** the item is rejected with `MANDATORY_MISSING`, not with `PROBLEM_REQUIRED`

### Requirement: Related patterns

A pattern MAY be connected to other patterns by the related-to metatype of the continuum model. The library and the entity details SHALL show the related patterns of a pattern in both directions, active ones only, each once.

Trace: US-109 AC3, REQ-109 AC3, UC-17 A1, owner decision 2026-12-11

#### Scenario: Related patterns linked

- **WHEN** Kurt creates the pattern "CQRS" with "Event Sourcing" and "Event-Driven Architecture" as related patterns
- **THEN** the answer is 201 with two "Related To" connections, and the tab "Connections" of "CQRS" in SCR-012 lists both under "Related To"

#### Scenario: Relation seen from the other pattern

- **GIVEN** "CQRS" is related to "Event Sourcing"
- **WHEN** Michael lists the patterns
- **THEN** "Event Sourcing" lists "CQRS" as related pattern with the number 1

#### Scenario: Related pattern deleted

- **GIVEN** "CQRS" is related to "Event Sourcing" and "Saga"
- **WHEN** "Saga" is deleted
- **THEN** "CQRS" lists "Event Sourcing" only, with the number 1

### Requirement: Imported patterns

An imported pattern and its imported related-to connections SHALL be protected like every imported building block; own connections to it SHALL stay allowed.

Trace: US-111 AC1, AC2, REQ-111, ADR-049, owner decision 2026-12-11

#### Scenario: Problem of an imported pattern

- **GIVEN** the pattern "Strangler Fig" is imported from the package "Cloud Patterns"
- **WHEN** Kurt changes its problem in a batch
- **THEN** the item is rejected with `IMPORTED_READ_ONLY`, and the problem is unchanged

#### Scenario: Own pattern related to an imported one

- **WHEN** Kurt creates the pattern "Branch by Abstraction" related to the imported "Strangler Fig"
- **THEN** the answer is 201, and the new connection is own
