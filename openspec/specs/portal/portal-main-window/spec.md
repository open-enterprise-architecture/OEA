# portal/portal-main-window Specification

## Purpose

The frame of the client in the web portal: the read-only explorer, the tabs of the work area and the properties panel for a reader with `portal:read` only. Its explorer lists shared catalogs, their entities and dashboards, and reveals nothing the reader may not see.

## Requirements

### Requirement: Frame of the portal

With `portal:read` and without `entity:read`, every page of the web portal SHALL show the menu bar, the explorer, the work area with tabs and the properties panel at the places they have in the client, with the same panel sizes, keyboard use and behavior in a narrow window. The frame SHALL offer no action that changes data and no message log.

Trace: US-175 AC1, AC4, REQ-219, design D3

#### Scenario: Reader of the portal

- **GIVEN** Petra holds only `portal:read`
- **WHEN** she logs in and opens the shared catalog "Application Inventory"
- **THEN** menu bar, explorer, work area and properties panel are at the same places as in the client, and there is no message log

#### Scenario: Two objects side by side

- **WHEN** Petra opens "Application Inventory" and the dashboard "Portfolio Health" and moves the second tab to the other side
- **THEN** both show side by side, and each tab keeps its page and sort

#### Scenario: Last tab

- **WHEN** Petra closes her last tab
- **THEN** the page "Portal" opens

#### Scenario: Neither permission

- **WHEN** a person without `portal:read` and without `entity:read` logs in
- **THEN** the pages show without explorer and properties panel

### Requirement: Navigation tree of the portal

With `portal:read`, the system SHALL answer the navigation tree with the entries of shared catalogs, diagrams, shared and own dashboards and active entities that a shared catalog lists, in manual order. A folder without such an entry in it or below SHALL be left out, the root included. The answer SHALL NOT contain any other entry, its name, a count, a position or a version.

Trace: US-175 AC2, AC5, US-176 AC4, US-187 AC1, REQ-220, REQ-221, owner decisions 2026-12-25, D1 of us-175-portal-frame

#### Scenario: Folder without visible content

- **GIVEN** the folder "Project Falcon" holds a solution, a deleted diagram and Kurt's personal catalog
- **WHEN** Petra reads the tree of the portal
- **THEN** the answer contains neither "Project Falcon" nor one of its entries

#### Scenario: Folder kept by its subfolder

- **GIVEN** "IT Landscape" holds only the subfolder "Applications", which holds the shared catalog "Application Inventory"
- **WHEN** Petra reads the tree of the portal
- **THEN** it has "IT Landscape" with "Applications" and "Application Inventory"

#### Scenario: Entity in the tree

- **GIVEN** the tree holds "SAP ERP", which "Application Inventory" lists, and "Server 12", which no shared catalog lists
- **WHEN** Petra reads the tree of the portal
- **THEN** it has "SAP ERP" and not "Server 12"

#### Scenario: Deleted entity

- **WHEN** "SAP ERP" is deleted and Petra reads the tree again
- **THEN** its entry is missing

#### Scenario: Own personal catalog

- **WHEN** Kurt reads the tree of the portal, which holds his personal catalog
- **THEN** that catalog is missing, as in the list of the portal

#### Scenario: Nothing visible

- **GIVEN** the tree holds no shared catalog, no entity of one, no diagram and no dashboard Petra may see
- **WHEN** Petra reads the tree of the portal
- **THEN** the answer has no root and no folder name

#### Scenario: Without permission

- **WHEN** a person without `portal:read` reads the tree of the portal
- **THEN** the response is 403

#### Scenario: Dashboards

- **GIVEN** "Finance" holds only the shared dashboard "IT Costs", and "Drafts" only Michael's personal dashboard "Cloud Spending"
- **WHEN** Petra, then Michael, then Kurt, who also holds `settings:manage`, read the tree of the portal
- **THEN** Petra and Kurt get "Finance" with "IT Costs" and nothing of "Drafts", and Michael gets both folders with their dashboard

#### Scenario: Deleted dashboard

- **GIVEN** "Finance" holds only the shared dashboard "IT Costs"
- **WHEN** "IT Costs" is deleted and Petra reads the tree of the portal again
- **THEN** the answer contains neither "Finance" nor the entry

#### Scenario: Open a dashboard of the tree

- **WHEN** Petra clicks "IT Costs" in the navigation tree
- **THEN** the portal view of the dashboard opens, and the properties panel shows it

#### Scenario: Diagram in the tree

- **GIVEN** "Target State" holds only the diagram "Order Process"
- **WHEN** Petra reads the tree of the portal, and again after the diagram is deleted
- **THEN** it has "Target State" with "Order Process" first, and neither of them afterwards

### Requirement: Entities of a shared catalog

With `portal:read`, the system SHALL answer ID and name of the active entities of a shared catalog, ordered by name ignoring case and then ID, page by page with 1 to 200 per page and 50 by default, and with their total. They SHALL be the entities the rows of the catalog show in the portal. A personal or unknown catalog SHALL answer 404.

Trace: US-175 AC2, AC5, REQ-220, owner decision 2026-12-25, design D2

#### Scenario: First page

- **GIVEN** "Application Inventory" has 120 entities
- **WHEN** Petra reads its entities
- **THEN** she gets the first 50 by name and the total 120, without values of properties

#### Scenario: Page limits

- **WHEN** Petra reads them with page size 0, 1, 200 and 201, and with page -1
- **THEN** 1 and 200 are answered, and 0, 201 and the page -1 are rejected with 400

#### Scenario: Personal catalog

- **WHEN** Petra or Kurt reads the entities of Kurt's personal catalog through the portal
- **THEN** the response is 404, as for an unknown ID

### Requirement: Explorer of the portal

The explorer of the portal SHALL have the tabs "Browser", with the shared catalogs, the diagrams and the shared and own dashboards, their numbers, and diagrams and the entities of a catalog in pages of 50, and "Navigation tree", without any action on folders or entries. A click on a catalog, diagram or dashboard SHALL select and open it. The explorer SHALL follow changes of others and keep what is expanded.

Trace: US-175 AC2, US-187 AC1, REQ-220, REQ-130, REQ-198, design D4

#### Scenario: Expand a catalog

- **GIVEN** "Application Inventory" has 51 entities
- **WHEN** Petra expands it in the explorer
- **THEN** 50 entities and "Load more" show, and "Load more" shows the last one

#### Scenario: Number of dashboards

- **GIVEN** two of five dashboards are shared, and none belongs to Petra
- **WHEN** she looks at the category "Dashboards"
- **THEN** it shows the number 2

#### Scenario: Catalog removed meanwhile

- **GIVEN** Petra has "Interfaces" in her explorer
- **WHEN** Kurt deletes this catalog
- **THEN** it disappears from the explorer, and the other catalogs stay expanded

#### Scenario: Nothing in the tree

- **WHEN** Petra opens the tab "Navigation tree" and the tree holds nothing for her
- **THEN** it says so, without the name of a folder

#### Scenario: Diagrams

- **GIVEN** the repository has 51 diagrams
- **WHEN** Petra expands "Diagrams", chooses "Load more" and clicks "Order Process"
- **THEN** the category shows 51, then all of them, and the page of "Order Process" opens and the panel shows it

### Requirement: Select and open in the portal

On a portal page and in the explorer of the portal, a click or Space on the name of an entity SHALL select it and keep the page; a double click or Enter SHALL open its portal view with the tab "Overview" in a tab of the work area. Names in the properties panel SHALL NOT select. Mentions in documentation SHALL stay links to the portal view.

Trace: US-175 AC3, AC4, REQ-219, REQ-210, owner decision 2026-12-25, design D5

#### Scenario: Select

- **WHEN** Petra clicks "SAP ERP" in a catalog of the portal
- **THEN** the properties panel shows "SAP ERP", and page and sort of the catalog stay

#### Scenario: Open

- **WHEN** Petra double-clicks "SAP ERP", or presses Enter on it
- **THEN** the portal view of "SAP ERP" opens with "Overview" in a tab, and the catalog stays in its own

#### Scenario: No context menu

- **WHEN** Petra right-clicks "SAP ERP"
- **THEN** there is no "Show details" and no "Show lineage"

### Requirement: Properties panel of the portal

The properties panel of the portal SHALL show the selected entity, catalog, diagram or dashboard as the portal returns it, with "Open", and without an input or an action that changes data. A value the reader may not read SHALL show as "Restricted". An object no longer available SHALL say so. The panel SHALL follow changes of others and read nothing while collapsed.

Trace: US-175 AC3, US-187 AC3, REQ-219 AC2, REQ-160, REQ-198, design D6

#### Scenario: Restricted value

- **GIVEN** Petra may not read "Cost"
- **WHEN** she selects "SAP ERP"
- **THEN** the panel shows "Cost" as "Restricted", the answer of the server does not contain the value, and there is no input field

#### Scenario: Two quick clicks

- **WHEN** Petra clicks "SAP ERP" and directly afterwards "CRM System", and the answer for "SAP ERP" arrives last
- **THEN** the panel shows "CRM System"

#### Scenario: Deleted meanwhile

- **GIVEN** the panel shows "SAP ERP"
- **WHEN** Kurt deletes "SAP ERP"
- **THEN** the panel says that it is not available

#### Scenario: Diagram

- **WHEN** Petra clicks the empty canvas of "Order Process"
- **THEN** the panel shows its name, description and viewpoint with "Open"

### Requirement: The frame of the portal reads portal operations only

For a person without `entity:read`, the explorer, the menus, the tabs and the properties panel SHALL call only operations this person may call, so that no refused request occurs and no name reaches the browser that the portal does not show. Tabs and selection of another person SHALL NOT show.

Trace: US-175 AC5, REQ-220, design D7

#### Scenario: No refused request

- **WHEN** Petra opens the portal, both tabs of the explorer, a catalog, a dashboard and an entity
- **THEN** no request of the frame is answered with 403

#### Scenario: Another person on the same device

- **GIVEN** Kurt had a solution open in a tab and logged out
- **WHEN** Petra logs in in the same browser
- **THEN** neither the tab nor its name shows
