## MODIFIED Requirements

### Requirement: Read the tree

A reader with `entity:read` SHALL read the tree from the root "Repository" in its manual order (`sortOrder`). An entry SHALL show its display label, else its target's current name. Another person's personal catalog or dashboard and a missing catalog, dashboard or diagram or a deleted diagram SHALL be left out; a deleted entity's entry SHALL stay, marked as deleted.

Trace: US-054, US-095, US-096 AC2, US-176 AC5, REQ-050, REQ-095, REQ-096, REQ-221, UC-13, owner decisions 2026-11-06 to 2026-12-23

#### Scenario: Catalog under its folder

- **GIVEN** the catalog "Application Inventory" is placed in the folder "IT Landscape"
- **WHEN** Franz reads the tree
- **THEN** "IT Landscape" lists "Application Inventory"

#### Scenario: Another person's personal catalog

- **GIVEN** Kurt placed his personal catalog "Kurt's Candidates" in "IT Landscape"
- **WHEN** Franz reads the tree
- **THEN** "IT Landscape" does not list "Kurt's Candidates", and Kurt's tree does

#### Scenario: Manual order

- **GIVEN** "IT Landscape" holds "SAP ERP", then "Application Inventory" in this order
- **WHEN** Franz reads the tree
- **THEN** the entries come in this order, not by name

#### Scenario: Deleted diagram

- **GIVEN** the diagram "Order to Cash" is placed in "Processes"
- **WHEN** the diagram is deleted and Franz reads the tree
- **THEN** "Processes" no longer lists the entry

#### Scenario: Another person's personal dashboard

- **GIVEN** Michael placed his personal dashboard "Cloud Spending" in "Finance"
- **WHEN** Kurt, who also holds `settings:manage`, reads the tree
- **THEN** "Finance" does not list it, and Michael's tree does

#### Scenario: Deleted dashboard

- **GIVEN** the dashboard "IT Costs" is placed in "Finance"
- **WHEN** it is deleted and Franz reads the tree
- **THEN** "Finance" no longer lists the entry

## ADDED Requirements

### Requirement: Place a dashboard

A person with `viewpoint:manage` and `entity:read` SHALL place a shared or own personal dashboard in a folder with an optional display label, at the end, once per folder. Another person's personal dashboard and an unknown one SHALL get the same 422 naming `referenceId`, as a second entry does. Its page SHALL offer them "Place in navigation"; choosing the entry SHALL open and select it.

Trace: US-176 AC4, REQ-221, REQ-095, REQ-097, design D2, D3

#### Scenario: Dashboard placed

- **WHEN** Kurt places the shared dashboard "IT Costs" in "Finance"
- **THEN** "Finance" lists it as its last entry, `tree-node.item-added` is audited with `itemType` `dashboard` and its `referenceId`, and choosing the entry opens the dashboard and shows it in the properties panel

#### Scenario: Own personal dashboard

- **WHEN** Michael places his personal dashboard "Cloud Spending" in "Drafts"
- **THEN** Michael's tree lists it, and Kurt's tree does not

#### Scenario: Second entry

- **WHEN** Kurt places "IT Costs" in "Finance" again, then in "Management"
- **THEN** the first is rejected with 422 naming `referenceId`, and the second succeeds

#### Scenario: Personal dashboard of another person

- **WHEN** Kurt, who also holds `settings:manage`, places Michael's personal dashboard, then an ID that does not exist
- **THEN** both give the same 422 naming `referenceId` with the same message, nothing is audited, the tree is unchanged, and Michael's dashboard page offers Kurt no "Place in navigation"

#### Scenario: Full folder

- **GIVEN** "Finance" holds 199 entries
- **WHEN** Kurt places two dashboards one after the other
- **THEN** the first succeeds, and the second is rejected with 422 naming `referenceId`

#### Scenario: Reader without viewpoint:manage

- **WHEN** Anna, holding `dashboard:manage` but not `viewpoint:manage`, places "IT Costs"
- **THEN** the response is 403, and the dashboard page offers her no "Place in navigation"
