## MODIFIED Requirements

### Requirement: Tab "Lineage" of the portal view

SCR-051 SHALL show the tab "Lineage" for an element, not a connection, with the lineage graph from it, direction and depth, read-only with pan, zoom and fit. A node or edge name SHALL select by a click and open its portal view by a double click or Enter. It SHALL offer no "Show details", "Show lineage from here", type filter or data object; its choice SHALL be kept in the URL. Only portal operations SHALL be called.

Trace: US-175, US-065, REQ-062, owner decisions 2026-12-10, 2026-12-25

#### Scenario: Lineage tab

- **WHEN** Petra opens the tab "Lineage" of SAP ERP and selects downstream with depth 2
- **THEN** the graph shows DWH and BI Tool, and a double click on the name DWH opens its portal view

#### Scenario: No lineage

- **WHEN** Petra opens the tab "Lineage" of an element without data flows, or while the lineage model is incomplete
- **THEN** the tab says that there is no lineage, or that the lineage is not configured

#### Scenario: Connection

- **WHEN** Petra opens the portal view of a data flow
- **THEN** there is no tab "Lineage"

#### Scenario: Work-area link

- **WHEN** Petra, without `entity:read`, opens `/lineage?start={id}` of SAP ERP
- **THEN** the portal view of SAP ERP opens with the tab "Lineage"
