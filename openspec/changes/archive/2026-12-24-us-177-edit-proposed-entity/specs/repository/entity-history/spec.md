# repository/entity-history – Delta

## MODIFIED Requirements

### Requirement: History of a proposed entity

A proposed entity SHALL open on `/solutions/{solutionId}/deltas/{deltaId}/history` with exactly one entry and its state, marked "Proposed in <solution>". The entry SHALL name who proposed it and when, and after an edit the last editor and the time; earlier edits SHALL NOT be versions. There SHALL be no restore, comparison or filter.

Trace: US-170 AC9, US-177 AC3, REQ-212, owner decision 2026-12-23

#### Scenario: Never edited

- **GIVEN** Kurt proposed "CRM Cloud" in "CRM Migration" on 2026-12-01
- **WHEN** Anna double-clicks "CRM Cloud" in the browser
- **THEN** the history shows one entry "Proposed on 2026-12-01 by Kurt" and on the left the name, type, description and values, marked "Proposed in CRM Migration"

#### Scenario: Edited by another person

- **GIVEN** Michael changed "CRM Cloud" on 2026-12-05 after Kurt proposed it
- **WHEN** Anna opens its history
- **THEN** there is one entry, which reads "Proposed on 2026-12-01 by Kurt, last changed on 2026-12-05 by Michael"

#### Scenario: Restricted value

- **GIVEN** Anna may not read "Cost"
- **WHEN** she opens the history of "CRM Cloud"
- **THEN** "Cost" shows as "Restricted", without its value

#### Scenario: Gone live

- **GIVEN** "CRM Cloud" went live as entity 812
- **WHEN** Anna opens the address of its delta history
- **THEN** the history of entity 812 opens

#### Scenario: Removed delta

- **WHEN** Anna opens the address of a delta that was removed
- **THEN** the page says that the entity does not exist or is not available

### Requirement: Paging and empty state of the page

Above one page, "Load more" SHALL append the next page. An entity with only version 1 SHALL show this version as the entry "Created" with time and person and its state, like every other version, without "Compare" and without a note that nothing changed. This SHALL hold in the client and in the portal.

Trace: US-098 AC3, REQ-098, owner decision 2026-12-24, design D9 of us-177-edit-proposed-entity

#### Scenario: Empty history

- **WHEN** the page of an entity with only version 1, created on 2026-11-02 by Kurt, is opened
- **THEN** it shows one entry "Created" with this time and Kurt, and the state of version 1 marked "Current version"
- **AND** it offers no "Compare"

#### Scenario: Load more

- **WHEN** the history of an entity with 51 versions is opened
- **THEN** the page shows 50 entries and "Load more", which adds version 1
