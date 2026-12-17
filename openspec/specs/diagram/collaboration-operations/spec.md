# diagram/collaboration-operations Specification

## Purpose

The operations of co-edited diagrams (US-160, ADR-047): the five operation kinds and their limits, their application per attribute in server order with deletions as tombstones, and the client rebase that makes all participants converge, also while a participant drags a shape.

## Requirements

### Requirement: Operations of a co-edited diagram

A co-edited diagram SHALL change through `shape.add`, `shape.move`, `shape.resize`, `shape.delete` and `entity.rename`, each carrying the client and a sequence number per client and writing one attribute: shape, position, size, tombstone or entity name. Positions SHALL lie within ±100000 pt, sizes within 1 to 10000 pt, both with at most two decimals, and names SHALL be non-blank with at most 255 characters; other values SHALL be dropped as invalid.

Trace: US-160, ADR-047, REQ-199

#### Scenario: Limits of a position

- **WHEN** moves to x = −100000, x = 100000, x = −100000.01, x = 100000.01 and x = 12.345 are applied
- **THEN** the first two set the position, and the others are dropped as invalid and change nothing

#### Scenario: Limits of a size

- **WHEN** resizes to a width of 1, of 10000, of 0.99 and of 10000.01 are applied
- **THEN** the first two set the size, and the other two are dropped as invalid and change nothing

#### Scenario: Limits of a name

- **WHEN** renames to a name of 255 characters, of 256 characters and of only blanks are applied
- **THEN** the first sets the name, and the other two are dropped as invalid and change nothing

### Requirement: Application in server order

Operations SHALL be applied in the order the server assigns. A later operation SHALL win over an earlier one on the same attribute, and operations on different attributes SHALL all be kept. A deleted shape SHALL stay deleted: later moves and resizes of it SHALL be dropped and reported to their sender with the reason `deleted`.

Trace: US-160 AC2, REQ-199 AC1, AC2 (final value), AC3, ADR-047 option 3

#### Scenario: Concurrent rename and move

- **WHEN** Franz renames the ERP system and Kurt moves it at the same time
- **THEN** every participant shows the new name and the new position

#### Scenario: Same attribute

- **WHEN** two participants move the same shape at the same time
- **THEN** every participant shows the position of the operation the server ordered last

#### Scenario: Move of a deleted shape

- **WHEN** Michael moves a shape that Kurt deleted before in server order
- **THEN** the shape stays deleted for everyone, and Michael's move is reported to him as dropped with `deleted`

### Requirement: Client rebase and convergence

A participant SHALL show its own operations at once and SHALL apply each operation from the server to its confirmed state, then apply its unconfirmed operations again on top. Once no operation is unconfirmed, all participants SHALL hold the identical state. A shape the participant is dragging SHALL stay under the pointer until the release.

Trace: US-160 AC1, AC3, REQ-202 AC5, ADR-047 validation

#### Scenario: Randomized convergence

- **WHEN** 20 simulated participants apply random operations of all kinds to 150 shapes with random delays, in 200 seeded runs
- **THEN** every run ends with identical states at all participants, equal to the server state

#### Scenario: Drag during remote changes

- **WHEN** Kurt drags a shape while others move it and other shapes
- **THEN** the dragged shape stays under Kurt's pointer, the other shapes move, and after the release all participants show the same position

#### Scenario: Remote delete during a drag

- **WHEN** Michael deletes the shape Kurt is dragging
- **THEN** Kurt's drag ends, the shape disappears for Kurt, and no move of it is sent
