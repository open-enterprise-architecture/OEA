## ADDED Requirements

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

## MODIFIED Requirements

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

## REMOVED Requirements

### Requirement: One refined building block

**Reason**: owner decision 2026-12-11: an ABB may refine any number of ABBs; the rule, the code `REFINEMENT_NOT_UNIQUE` and the restore reason `refinement-not-unique` are dropped, the cycle rule stays (requirement "Multiple refinement").

**Migration**: none; existing single refinements stay valid. A client that handled `REFINEMENT_NOT_UNIQUE` or `refinement-not-unique` drops the handling; neither occurs any more.
