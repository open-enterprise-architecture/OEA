# Spec Delta

## MODIFIED Requirements

### Requirement: Page "Change history"

The page SCR-026 at `/entities/{id}/history` SHALL show the name of the entity, its versions as a timeline, newest first, on the right, and the complete state of the selected version on the left, at first of the newest listed one.

- **Entry:** each entry SHALL show the version number, the time in the local time zone, the person and the labels of the changed fields. A restricted field SHALL carry the badge "Restricted". Version 1 SHALL be shown as "Created".
- **Filters:** a selection of the period and of the person SHALL filter the timeline.

Trace: US-098 AC1, AC2, REQ-098, US-170 AC7, AC9, owner decisions 2026-12-23, change us-170-main-window design D6

#### Scenario: Filter by person on the page

- **WHEN** the reader chooses "Michael" as person
- **THEN** the timeline shows only Michael's versions

#### Scenario: Restricted badge

- **WHEN** a version lists `investmentCost` as restricted
- **THEN** its entry shows the label of `investmentCost` with the badge "Restricted" and no value

#### Scenario: Newest version at first

- **WHEN** Kurt double-clicks "SAP ERP", which is at version 6
- **THEN** the history shows its versions on the right and the state of version 6, marked "Current version", on the left

#### Scenario: Earlier version

- **WHEN** Kurt selects version 3 in the timeline
- **THEN** the left column shows the state of version 3 marked "Earlier version", and the properties panel still shows the current state

#### Scenario: Narrow work area

- **WHEN** the work area is 767 px wide, and then 768 px
- **THEN** the state stands below the timeline at 767 px and beside it at 768 px

### Requirement: Opening the history from the catalog

For readers with `entity:read`, each entity row of the catalog (SCR-020) and of the portal catalog SHALL have the action "History", which opens the page "Change history" of the entity. Readers without it (only `portal:read`) SHALL NOT see the action. The page SHALL link back to the page it was opened from.

Trace: US-098, owner decision 2026-11-14, US-170 AC7

#### Scenario: Open from the catalog

- **WHEN** an enterprise architect chooses "History" on the row of `CRM System` in a catalog
- **THEN** the page "Change history" of `CRM System` opens with its versions, newest first

#### Scenario: Back to the catalog

- **WHEN** the reader follows the back link of the page
- **THEN** the catalog it was opened from is shown again

#### Scenario: Back to another page

- **WHEN** Kurt double-clicks "SAP ERP" on the page of a solution and follows the back link "Back" of the history
- **THEN** the page of the solution is shown again

#### Scenario: Portal reader without entity:read

- **WHEN** a portal reader with only `portal:read` opens a catalog of the portal
- **THEN** the rows have no action "History"

## ADDED Requirements

### Requirement: History of a proposed entity

A proposed entity of a solution SHALL open on `/solutions/{solutionId}/deltas/{deltaId}/history` with exactly one entry and its state, marked "Proposed in <solution>". The entry SHALL show the current content of the delta with its creation time, and the last editor with the time of the last edit only when it was edited; earlier edits SHALL NOT be shown as versions. There SHALL be no restore, comparison or filter.

Trace: US-170 AC9, owner decision 2026-12-23, change us-170-main-window design D6

#### Scenario: Never edited

- **GIVEN** Kurt proposed "CRM Cloud" in "CRM Migration" on 2026-12-01
- **WHEN** Anna double-clicks "CRM Cloud" in the browser
- **THEN** the history shows one entry "Proposed on 2026-12-01 by Kurt" and on the left the name, type, description and values, marked "Proposed in CRM Migration"

#### Scenario: Edited by another person

- **GIVEN** Michael changed "CRM Cloud" on 2026-12-05 after Kurt proposed it
- **WHEN** Anna opens its history
- **THEN** the entry reads "Proposed on 2026-12-01, last changed on 2026-12-05 by Michael", without naming Michael as its creator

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
