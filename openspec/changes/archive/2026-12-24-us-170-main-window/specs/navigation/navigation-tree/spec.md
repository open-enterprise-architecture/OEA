# Spec Delta

## MODIFIED Requirements

### Requirement: Navigation sidebar

The client SHALL show the explorer of the main window on every page after login, with the tree of expandable folders in its tab "Navigation tree". Choosing a catalog entry SHALL open the catalog. Readers with `viewpoint:manage` SHALL be offered "New folder", "Rename", "Delete" and "Remove from tree", and on the catalog page "Place in navigation".

Trace: US-054 AC1, AC2, AC4, US-132 AC1, UC-13 step 1–2, US-170, owner decisions 2026-11-06, 2026-11-18 and 2026-12-23

#### Scenario: Open a catalog from the tree

- **GIVEN** "Application Inventory" is placed in "IT Landscape" and has the default view "Compact view"
- **WHEN** Franz chooses it in the tab "Navigation tree"
- **THEN** the catalog opens with "Compact view"

#### Scenario: Reader without the right sees no actions

- **WHEN** Franz, holding only `viewer`, opens the tab "Navigation tree"
- **THEN** it offers no "New folder", "Rename", "Delete" or "Remove from tree"

### Requirement: Reorganize in the sidebar

Holders of `viewpoint:manage` SHALL move folders and entries in the sidebar by drag and drop and by "Move up", "Move down" and "Move to…"; a drop under the folder itself or a descendant SHALL be marked as invalid. A click on an entity entry SHALL select it, a double click or Enter open its change history; a solution entry its page. The catalog browser and the solution page SHALL offer "Place in navigation".

Trace: US-095, US-096 AC1, US-170 AC7, UC-13, owner decisions 2026-11-17 and 2026-12-23

#### Scenario: Move with the keyboard

- **WHEN** Kurt chooses "Move up" on "Workday"
- **THEN** "Workday" comes before the entry above it

#### Scenario: Invalid drop target

- **WHEN** Kurt drags "Initiatives" onto its subfolder "Cloud Migration"
- **THEN** the drop target is marked as invalid, and nothing moves

#### Scenario: Place an entity from the catalog

- **WHEN** Kurt chooses "Place in navigation" on the row "SAP ERP" and picks "Finance"
- **THEN** the sidebar lists "SAP ERP" under "Finance"

#### Scenario: Reader

- **WHEN** Franz, holding only `viewer`, opens the sidebar
- **THEN** he can neither drag nor move entries

#### Scenario: Entity in the tree

- **WHEN** Kurt clicks "SAP ERP" under "Finance", and later double-clicks it
- **THEN** the click shows it in the properties panel and keeps the page, and the double click opens the change history of "SAP ERP" in the work area while the panel shows its current state
