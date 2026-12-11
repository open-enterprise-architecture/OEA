# continuum/building-block-rules Specification

## Purpose

The integrity rules of the Enterprise Continuum on every write path: refinement between building blocks stays acyclic while a building block may refine several others, restores obey the cycle rule, and an ABB on the industry level names its industry.

## Requirements

### Requirement: Acyclic refinement

A connection of the refines metatype of the continuum model, or a subtype, whose target reaches its source along active refines connections, or that connects an entity to itself, SHALL be rejected with 422 `REFINEMENT_CYCLE` naming the cycle by entity names, at most 20 of them. The check SHALL apply to the batch, `createConnection`, the diagram save and the creation of a building block; a rejected write SHALL store nothing.

Trace: US-107 AC2, REQ-107 AC2, UC-17 A4, E1, ABB BR-03

#### Scenario: Cycle of two ABBs

- **GIVEN** the ABB "B" refines the ABB "A"
- **WHEN** Kurt connects "A" to "B" by "Refines"
- **THEN** the request is rejected with 422 `REFINEMENT_CYCLE` and the message "Cycle detected: A → B → A", and nothing is stored

#### Scenario: Refinement of itself

- **WHEN** Kurt connects the ABB "A" to itself by "Refines"
- **THEN** the request is rejected with 422 `REFINEMENT_CYCLE` naming "A → A"

#### Scenario: Chain without a cycle

- **GIVEN** "B" refines "A"
- **WHEN** Kurt connects "C" to "B" by "Refines"
- **THEN** the connection is stored, and "C" refines "B"

#### Scenario: Deleted refinement does not count

- **GIVEN** the connection "B refines A" is deleted
- **WHEN** Kurt connects "A" to "B" by "Refines"
- **THEN** the connection is stored

#### Scenario: Long cycle named in part

- **GIVEN** a chain of 20 ABBs and one of 21 ABBs, each refining the previous one
- **WHEN** Kurt connects the first ABB of each chain to its last by "Refines"
- **THEN** both are rejected with `REFINEMENT_CYCLE`, the first naming all 20 ABBs of its cycle, and the second naming 20 followed by "…"

#### Scenario: Cycle inside a batch

- **WHEN** an atomic batch writes "B refines A" and then "A refines B"
- **THEN** the batch is rejected with 422 naming the second connection with `REFINEMENT_CYCLE`, and nothing is stored

#### Scenario: Cycle on the canvas

- **GIVEN** "B" refines "A", both shown in a diagram of "Enterprise Continuum"
- **WHEN** Kurt draws "Refines" from "A" to "B" and saves
- **THEN** the save is rejected with 422 naming the new connection with `REFINEMENT_CYCLE`, and nothing of the save is stored

#### Scenario: Model part unset

- **GIVEN** the refines part of the continuum model is unset
- **WHEN** Kurt writes "A refines B" while "B refines A" exists
- **THEN** the connection is stored

### Requirement: Refinement rules on restore

Restoring a deleted entity SHALL check the refines connections of its cascade in the order they were created and leave one deleted, named with the reason `refinement-cycle`, when it would close a cycle. Restoring such a connection alone SHALL be rejected with 422 `REFINEMENT_CYCLE`, and nothing restored.

Trace: US-107 AC2, REQ-107 AC2, ADR-019, owner decision 2026-12-11

#### Scenario: Cascade with a cycle

- **GIVEN** "B refines A" and then "C refines B" were written, "B" was deleted with both connections, and then "A" was connected to "C" by "Refines"
- **WHEN** Kurt restores "B"
- **THEN** "B" and "B refines A" are restored, and "C refines B" stays deleted with the reason `refinement-cycle`

#### Scenario: Connection restored alone

- **GIVEN** the connection "B refines A" is deleted, and "A" refines "B"
- **WHEN** Kurt restores the deleted connection
- **THEN** the request is rejected with 422 `REFINEMENT_CYCLE`, and the connection stays deleted

#### Scenario: Second refinement restored

- **GIVEN** the connection "MFA Identity Provider refines Identity Provider" is deleted, and "MFA Identity Provider" refines "Authentication Service"
- **WHEN** Kurt restores the deleted connection
- **THEN** the connection is restored, and "MFA Identity Provider" refines both

### Requirement: Industry of an industry-level ABB

An entity of the ABB metatype of the continuum model, or a subtype, whose continuum level is the industry level SHALL have a value of the industry property after every write; otherwise the write SHALL be rejected with 422 `INDUSTRY_REQUIRED` naming the industry property, also for an entity created on the canvas and for version restores and solution deltas.

Trace: US-107 AC3, REQ-107 AC3, ABB BR-02

#### Scenario: Industry missing

- **WHEN** Kurt saves an ABB with the continuum level `industry` and without "Industry"
- **THEN** the request is rejected with 422 `INDUSTRY_REQUIRED` naming "Industry", and nothing is stored

#### Scenario: Industry given

- **WHEN** Kurt saves an ABB with the continuum level `industry` and the industry "Banking"
- **THEN** the ABB is stored

#### Scenario: Other level

- **WHEN** Kurt saves an ABB with the continuum level `organization` and the maturity level `established` without "Industry"
- **THEN** the ABB is stored and is listed in the library under "Organization"

#### Scenario: Industry removed

- **GIVEN** the ABB "Core Banking System" has the level `industry` and the industry "Banking"
- **WHEN** Kurt removes the industry
- **THEN** the request is rejected with 422 `INDUSTRY_REQUIRED`, and the ABB keeps "Banking"

#### Scenario: New entity on the canvas

- **WHEN** Kurt creates an ABB on the canvas with the level `industry` and without "Industry", and saves
- **THEN** the save is rejected with 422 naming the new entity with `INDUSTRY_REQUIRED`

#### Scenario: Delta in a solution

- **WHEN** Michael captures a delta `new` of the ABB metatype with the level `industry` and without "Industry"
- **THEN** the request is rejected with 422 naming "Industry", and no delta is stored

#### Scenario: Not an ABB

- **WHEN** Kurt saves an SBB with the continuum level `industry` and without "Industry"
- **THEN** the SBB is stored

### Requirement: Multiple refinement

An entity MAY be the source of any number of active connections of the refines metatype of the continuum model or a subtype. The cycle check SHALL search all refinements reachable from the target, so a cycle through any of them is rejected with `REFINEMENT_CYCLE` naming the shortest such cycle.

Trace: US-107, REQ-107, UC-17 A4, E1, ABB BR-03, owner decision 2026-12-11

#### Scenario: Second refinement

- **GIVEN** "MFA Identity Provider" refines "Identity Provider"
- **WHEN** Kurt connects "MFA Identity Provider" to "Authentication Service" by "Refines"
- **THEN** the connection is stored, and "MFA Identity Provider" refines both

#### Scenario: Cycle through a second refinement

- **GIVEN** "C" refines "A" and "B", and "B" refines "D"
- **WHEN** Kurt connects "D" to "C" by "Refines"
- **THEN** the request is rejected with 422 `REFINEMENT_CYCLE` and the message "Cycle detected: D → C → B → D", and nothing is stored

#### Scenario: Shared ancestor without a cycle

- **GIVEN** "B" and "C" refine "A"
- **WHEN** Kurt connects "D" to "B" and to "C" by "Refines"
- **THEN** both connections are stored
