# Delta: portal-main-window

## MODIFIED Requirements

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
