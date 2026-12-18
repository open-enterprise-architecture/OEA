## MODIFIED Requirements

### Requirement: Operations of a co-edited diagram

A co-edited diagram SHALL change through the operation kinds of `diagram/collaboration-editing`, each carrying the client and a sequence number per client and writing attributes of one target. Positions SHALL lie within ±100000 pt, sizes within 1 to 10000 pt, both with at most two decimals, and names SHALL be non-blank with at most 255 characters; other values SHALL be rejected as invalid.

Trace: US-160, US-162, ADR-047, REQ-199

#### Scenario: Limits of a position

- **WHEN** moves to x = −100000, x = 100000, x = −100000.01, x = 100000.01 and x = 12.345 are sent
- **THEN** the first two set the position, and the others are rejected as invalid and change nothing

#### Scenario: Limits of a size

- **WHEN** resizes to a width of 1, of 10000, of 0.99 and of 10000.01 are sent
- **THEN** the first two set the size, and the other two are rejected as invalid and change nothing

#### Scenario: Limits of a name

- **WHEN** renames to a name of 255 characters, of 256 characters and of only blanks are sent
- **THEN** the first sets the name, and the other two are rejected as invalid and change nothing
