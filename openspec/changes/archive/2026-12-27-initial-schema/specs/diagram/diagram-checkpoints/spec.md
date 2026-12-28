## ADDED Requirements

### Requirement: Complete operation log

Every operation through a diagram SHALL be logged with the old value of every attribute it writes, the full old state of a removed element and of everything its removal takes along, and the time of a repository deletion, also for `saveDiagramView`. The state at every position of a diagram SHALL be readable.

Trace: US-166 AC4, AC5, REQ-199, REQ-204 AC2, AC3, design D2, D7, owner decision 2026-12-27

#### Scenario: Reconstructed at every position

- **GIVEN** a recorded sequence of 30 operations of the session and of `saveDiagramView`: shapes, nested shapes, edges, hierarchy lines, notes, note links, entity renames, parent changes, creations and deletions
- **WHEN** the state is reconstructed at each of its positions
- **THEN** it equals the view read at that position

#### Scenario: Removal through a save

- **WHEN** an agent removes a container with a nested shape, an edge and a hierarchy line through `saveDiagramView`, and Anna compares the state before it
- **THEN** the comparison lists the four elements as removed with their earlier geometry

#### Scenario: Every state offered

- **GIVEN** a diagram whose first version Franz created and that has a checkpoint after it
- **WHEN** Anna opens the history and compares the first version
- **THEN** every version and the checkpoint offer "Compare", and the comparison lists the differences since the end of Franz's version

## REMOVED Requirements

### Requirement: Reconstructable operation log

**Reason**: The scenario "Before the complete log" is about operations logged without old values, which cannot exist.

**Migration**: Replaced by "Complete operation log". No data written before the change exists (owner decision 2026-12-27).
