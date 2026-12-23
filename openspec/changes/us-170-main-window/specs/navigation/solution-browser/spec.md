# Spec Delta

## MODIFIED Requirements

### Requirement: Contents of a category

A category SHALL list its objects by name, case-insensitively, then by ID, in pages of 1 to 200 (default 50) with "Load more". "Components" of "Current state" SHALL list the root level; elements with children SHALL expand. Items SHALL show their metatype abbreviation, a folder icon (structuring aids) or their delta type. A click SHALL select an entity or delta (in its solution), a double click or Enter open its change history; a catalog SHALL open its page.

Trace: US-133 AC1, AC2, US-135 AC1, US-136 AC1, US-170 AC7, REQ-139, REQ-141, owner decision 2026-12-23

#### Scenario: Delta types in a solution

- **GIVEN** the deltas of "CRM Migration" from above
- **WHEN** Kurt expands "Components (3)"
- **THEN** it lists "CRM Cloud" marked new, "Legacy CRM" marked retiring and "SAP ERP" marked modified, in this order

#### Scenario: Second page

- **GIVEN** 51 element entities without a parent
- **WHEN** Kurt expands "Components (51)" of "Current state" and chooses "Load more"
- **THEN** the first page lists 50 entities and the second page the 51st

#### Scenario: Open an entity

- **GIVEN** a catalog is open
- **WHEN** Kurt clicks "SAP ERP" under "Current state"
- **THEN** the properties panel shows "SAP ERP" and the catalog stays open
- **AND** a double click or Enter opens the change history of "SAP ERP"

#### Scenario: Entity of a solution

- **GIVEN** the deltas of "CRM Migration" from above
- **WHEN** Kurt clicks "Legacy CRM" under "Components (3)", and later double-clicks it and the proposed "CRM Cloud"
- **THEN** the panel shows "Legacy CRM" in the state of "CRM Migration", the double click opens the change history of "Legacy CRM" in the repository, and the one of the proposed "CRM Cloud" shows its one entry

#### Scenario: Nested components

- **GIVEN** "Finance module" has the parent "SAP S/4HANA", and "Finance landscape" is a structuring aid holding "Payroll"
- **WHEN** Kurt expands "Components" of "Current state"
- **THEN** the root level lists "Finance landscape" with a folder icon and "SAP S/4HANA", and expanding them shows "Payroll" and "Finance module"

#### Scenario: Child of a deleted parent

- **GIVEN** "Finance module" has the parent "SAP S/4HANA", and "SAP S/4HANA" was deleted
- **WHEN** Kurt expands "Components" of "Current state"
- **THEN** "Finance module" is listed at the root level
