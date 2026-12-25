## MODIFIED Requirements

### Requirement: Categories and counts

"Current state" SHALL have the categories Components (element entities), Connections, Catalogs, Diagrams and Dashboards, without deleted objects; of catalogs and dashboards only shared ones and the reader's own. A solution SHALL have the category Components (its deltas). Each SHALL show its count; an empty one SHALL be greyed out, not hidden.

Trace: US-133 AC1, AC2, US-176 AC1, AC2, REQ-139, REQ-218, owner decisions 2026-11-18 to 2026-12-23

#### Scenario: Categories of the current state

- **GIVEN** 4 element entities, 2 connections and no catalog, and one more element entity that is deleted
- **WHEN** Kurt expands "Current state"
- **THEN** it shows "Components (4)", "Connections (2)" and "Catalogs (0)", the last one greyed out

#### Scenario: Components of a solution

- **GIVEN** "CRM Migration" has a delta `new` "CRM Cloud", a delta `modified` for "SAP ERP" and a delta `retiring` for "Legacy CRM"
- **WHEN** Kurt expands "CRM Migration"
- **THEN** it shows exactly "Components (3)"

#### Scenario: Solution without deltas

- **GIVEN** "ERP Upgrade" has no delta
- **WHEN** Kurt expands "ERP Upgrade"
- **THEN** it shows "Components (0)" greyed out

#### Scenario: Category Diagrams

- **GIVEN** the diagrams "Order to Cash" and "Procure to Pay"
- **WHEN** Kurt expands "Current state"
- **THEN** it shows "Diagrams (2)"

#### Scenario: No diagrams

- **WHEN** Kurt expands "Current state" and there is no diagram
- **THEN** it shows "Diagrams (0)" greyed out

#### Scenario: Dashboards of others

- **GIVEN** two shared dashboards, a personal one of Kurt and a personal one of Michael
- **WHEN** Kurt, who also holds `settings:manage`, expands "Current state"
- **THEN** it shows "Dashboards (3)", and neither the count nor the list reveals the one of Michael

#### Scenario: No dashboards

- **WHEN** Kurt expands "Current state" and there is no dashboard he sees
- **THEN** it shows "Dashboards (0)" greyed out

## ADDED Requirements

### Requirement: Dashboards in the browser

The category Dashboards SHALL list the shared dashboards and the reader's own by name, case-insensitively, then by ID, in pages of 1 to 200 (default 50) with "Load more". A click SHALL open a dashboard and select it for the properties panel. A solution SHALL NOT have the category: reading it SHALL give 422 naming `category`.

Trace: US-176 AC1, AC2, AC3, REQ-218, design D1, D2

#### Scenario: Open a dashboard

- **WHEN** Kurt clicks "IT Costs" under "Dashboards (3)"
- **THEN** the dashboard opens in a tab of the work area, and the properties panel shows its details

#### Scenario: Second page

- **GIVEN** 51 shared dashboards
- **WHEN** Kurt expands "Dashboards (51)" and chooses "Load more"
- **THEN** the first page lists 50 dashboards and the second page the 51st

#### Scenario: Page size at the limits

- **WHEN** Kurt reads the category with `pageSize` 200, 201, 1 and 0
- **THEN** 200 and 1 are accepted, and 201 and 0 give 400

#### Scenario: Category of a solution

- **WHEN** Kurt reads the category `dashboards` of the solution "CRM Migration"
- **THEN** the answer is 422 naming `category`

### Requirement: Explorer follows dashboards

When a dashboard the reader sees is created, renamed, shared or deleted, also by the reader, the browser and the navigation tree SHALL show it within 2 seconds (p95) without a reload, keeping what is expanded and the focus; an open dialog or a drag SHALL defer the read. A collapsed explorer or a tab not shown SHALL read nothing and SHALL read once when shown. An older answer SHALL NOT replace a newer one.

Trace: US-176 AC5, REQ-198, design D4

#### Scenario: Shared meanwhile

- **GIVEN** Kurt has "Dashboards (3)" expanded
- **WHEN** Michael shares his personal dashboard "Cloud Spending"
- **THEN** the category shows 4 and lists it, and it stays expanded

#### Scenario: Deleted meanwhile

- **GIVEN** "IT Costs" is placed in "Finance", and Kurt has the navigation tree open
- **WHEN** Anna deletes "IT Costs"
- **THEN** the entry disappears, and the open folders stay open

#### Scenario: Own change

- **WHEN** Kurt creates the shared dashboard "Run Costs" on the page "Dashboards"
- **THEN** his explorer counts and lists it without a reload

#### Scenario: Personal dashboard of another person

- **WHEN** Michael renames his personal dashboard
- **THEN** the explorer of Franz, who does not hold `settings:manage`, reads nothing, and no explorer shows its name

#### Scenario: Dialog open

- **GIVEN** Kurt has the dialog "Move to…" of the tree open
- **WHEN** a shared dashboard placed in "Finance" is deleted
- **THEN** the tree reads nothing until he closes the dialog, and then reads once

#### Scenario: Collapsed explorer

- **GIVEN** Kurt has collapsed the explorer
- **WHEN** a shared dashboard is created
- **THEN** nothing is read, and expanding the explorer shows the new count

#### Scenario: Answer overtaken by an own move

- **WHEN** Kurt moves an entry while a read after a hint is on its way, and that read answers last
- **THEN** the tree shows his move

#### Scenario: Background read fails

- **WHEN** the read after such a change fails
- **THEN** the explorer keeps what it shows
