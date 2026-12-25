## MODIFIED Requirements

### Requirement: Navigation tree of the portal

With `portal:read`, the system SHALL answer the navigation tree with the entries of shared catalogs, shared and own dashboards and active entities that a shared catalog lists, in manual order. A folder without such an entry in it or below SHALL be left out, the root included. The answer SHALL NOT contain any other entry, its name, a count, a position or a version.

Trace: US-175 AC2, AC5, US-176 AC4, REQ-220, REQ-221, owner decisions 2026-12-25, D1 of us-175-portal-frame

#### Scenario: Folder without visible content

- **GIVEN** the folder "Project Falcon" holds a solution, a diagram and Kurt's personal catalog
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

- **GIVEN** the tree holds no shared catalog, no entity of one and no dashboard Petra may see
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
