# continuum/building-block-rules Specification

## Purpose

The integrity rules of the Enterprise Continuum on every write path: refinement between building blocks stays acyclic, a building block refines at most one other, restores obey both rules, and an ABB on the industry level names its industry.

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

### Requirement: One refined building block

An entity SHALL be the source of at most one active connection of the refines metatype or a subtype. A second one SHALL be rejected with 422 `REFINEMENT_NOT_UNIQUE` naming the refined entity, on the same write paths as the cycle check.

Trace: US-107, REQ-107, architecture-building-block (refines n:0..1), owner decision 2026-12-10

#### Scenario: Second refinement

- **GIVEN** "MFA Identity Provider" refines "Identity Provider"
- **WHEN** Kurt connects "MFA Identity Provider" to "Authentication Service" by "Refines"
- **THEN** the request is rejected with 422 `REFINEMENT_NOT_UNIQUE` naming "Identity Provider", and nothing is stored

#### Scenario: Several refining one

- **GIVEN** "MFA Identity Provider" refines "Identity Provider"
- **WHEN** Kurt connects "Federated Identity Provider" to "Identity Provider" by "Refines"
- **THEN** the connection is stored

### Requirement: Refinement rules on restore

Restoring a deleted entity SHALL check the refines connections of its cascade in the order they were created and leave one deleted, named with the reason `refinement-cycle` or `refinement-not-unique`, when it would close a cycle or give its source a second refinement. Restoring such a connection alone SHALL be rejected with 422 and the code, and nothing restored.

Trace: US-107 AC2, REQ-107 AC2, ADR-019

#### Scenario: Cascade with a cycle

- **GIVEN** "B refines A" and then "C refines B" were written, "B" was deleted with both connections, and then "A" was connected to "C" by "Refines"
- **WHEN** Kurt restores "B"
- **THEN** "B" and "B refines A" are restored, and "C refines B" stays deleted with the reason `refinement-cycle`

#### Scenario: Connection restored alone

- **GIVEN** the connection "MFA Identity Provider refines Identity Provider" is deleted, and "MFA Identity Provider" refines "Authentication Service"
- **WHEN** Kurt restores the deleted connection
- **THEN** the request is rejected with 422 `REFINEMENT_NOT_UNIQUE`, and the connection stays deleted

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
