# portal/portal-entity-lineage-history Specification

## Purpose

The change history and the data lineage of an entity in the web portal (tabs "History" and "Lineage" of SCR-051) for readers with `portal:read`: the history like SCR-026 without actions, the lineage graph from the entity with direction and depth, and the portal operations behind them.

## Requirements

### Requirement: History in the portal

A holder of `portal:read` SHALL read the history of an entity in the current state through the portal, with the versions, persons, changed fields, filters, paging and restore markers of `getEntityHistory`, and without open issues. Restricted fields and the history visibility SHALL apply as in the work area. An unknown or deleted entity SHALL answer 404; without `portal:read` 403.

Trace: REQ-229, US-098 AC1 AC2 AC3, REQ-098, REQ-160, owner decision 2026-12-10

#### Scenario: Read the history

- **GIVEN** Petra holds only the role `portal-reader`, and "CRM System" has 3 versions by Michael and Kurt
- **WHEN** she reads the history of "CRM System" through the portal
- **THEN** the versions are listed newest first with time, person and changed fields, and the actors are Michael and Kurt

#### Scenario: Open issues not revealed

- **GIVEN** "CRM System" has an open issue from the solution "CRM Renewal"
- **WHEN** Petra reads its history through the portal
- **THEN** the answer names no open issue and not "CRM Renewal"

#### Scenario: Restricted field

- **GIVEN** Petra may not read "Annual cost" of "CRM System", and a version changed it
- **WHEN** she reads the history through the portal
- **THEN** the field is listed as restricted without value, or left out when her roles hide it

#### Scenario: Filters and page size

- **WHEN** Petra reads the history with page size 200, with 201, and with `from` after `to`
- **THEN** the first is answered, and the second and third are rejected with 400

#### Scenario: Unknown entity or no permission

- **WHEN** Petra reads the history of a deleted entity, or a person without `portal:read` reads the history of "CRM System"
- **THEN** the first answers 404, and the second 403

### Requirement: Versions in the portal

A holder of `portal:read` SHALL read the state and diff of a version and compare two versions of an entity through the portal, with the rules and limits of `getEntityVersion` and `compareEntityVersions`. A value the reader may not read SHALL NOT be returned. A value read only through an override role SHALL be audited as `property-override-access` with the channel `portal-history`.

Trace: REQ-229, US-099, REQ-099, REQ-100, REQ-128, REQ-160, owner decision 2026-12-10

#### Scenario: Diff of a version

- **WHEN** Petra reads version 2 of "CRM System" through the portal
- **THEN** the answer holds its state and the fields changed from version 1 with old and new values

#### Scenario: Version boundaries

- **WHEN** Petra reads versions 1, 3, 4 and 0 of "CRM System" with 3 versions
- **THEN** versions 1 and 3 are answered, version 4 answers 404 and version 0 400

#### Scenario: Compare

- **WHEN** Petra compares "CRM System" with 3 versions from 2 to 3, from 3 to 3, and from 1 to 4
- **THEN** the first answers the net diff, the second is rejected with 400 naming `from`, and the third answers 404

#### Scenario: Override read

- **GIVEN** Petra can read "Annual cost" only through an override role
- **WHEN** she reads a version whose state holds "Annual cost"
- **THEN** the value is returned, and one `property-override-access` event with the channel `portal-history` names the property and the entity

### Requirement: Lineage in the portal

A holder of `portal:read` SHALL query the lineage from an element of the current state through the portal, with a direction (default `both`) and a depth of 1 to 100 (default 50), without type filter or data object. The rules and limits of `queryLineage` SHALL apply, at most 5000 nodes and 10000 edges. An override read of the transformation type SHALL be audited with the channel `portal-lineage`.

Trace: REQ-229, US-065, REQ-062, REQ-160, owner decision 2026-12-10

#### Scenario: Downstream lineage

- **GIVEN** SAP ERP sends "Customer Master" to DWH, and DWH to BI Tool
- **WHEN** Petra queries the lineage of SAP ERP downstream through the portal
- **THEN** DWH at depth 1 and BI Tool at depth 2 are nodes, and each edge names "Customer Master"

#### Scenario: Depth boundaries

- **WHEN** Petra queries with depth 1, 100, 0 and 101
- **THEN** depths 1 and 100 are answered, and depths 0 and 101 are rejected with 400

#### Scenario: Connection, unknown entity, incomplete model

- **WHEN** Petra queries the lineage of a data flow, of a deleted entity, and while the data-flow part of the lineage model is unset
- **THEN** the first answers 422 naming `id`, the second 404, and the third 422 naming `lineageModel`

#### Scenario: Override read of the transformation type

- **GIVEN** Petra can read "Transformation type" only through an override role
- **WHEN** she queries a lineage whose edges carry a transformation type through the portal
- **THEN** the value is returned, and one `property-override-access` event with the channel `portal-lineage` names the start entity

#### Scenario: Without permission

- **WHEN** a person with `entity:read` but without `portal:read` queries the lineage through the portal
- **THEN** the request answers 403

### Requirement: Tab "History" of the portal view

SCR-051 SHALL show the tab "History" for every entity with the timeline of SCR-026, its filters, "Load more", the diff and state of a version and "Compare", read-only. It SHALL offer no restore and no open issues. A restored version SHALL show its marker. The tab and the filters SHALL be kept in the URL. Only portal operations SHALL be called.

Trace: REQ-229, US-098, US-099, owner decision 2026-12-10

#### Scenario: History tab

- **WHEN** Petra opens the tab "History" of "CRM System" and expands version 2
- **THEN** the versions and the diff of version 2 are shown, and there is no "Restore this version" or "Partially restore"

#### Scenario: Restored version

- **GIVEN** version 3 of "CRM System" was restored from version 1
- **WHEN** Petra opens the tab "History"
- **THEN** version 3 shows "Restored from v1" and its reason

#### Scenario: Work-area link

- **WHEN** Petra, without `entity:read`, opens `/entities/{id}/history` of "CRM System" from a catalog link
- **THEN** the portal view of "CRM System" opens with the tab "History" and no period filter

### Requirement: Tab "Lineage" of the portal view

SCR-051 SHALL show the tab "Lineage" for an element, not a connection, with the lineage graph from it, direction and depth, read-only with pan, zoom and fit. A node or edge name SHALL select by a click and open its portal view by a double click or Enter. It SHALL offer no "Show details", "Show lineage from here", type filter or data object; its choice SHALL be kept in the URL. Only portal operations SHALL be called.

Trace: REQ-229, US-175, US-065, REQ-062, owner decisions 2026-12-10, 2026-12-25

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

### Requirement: Diagram session groups in the portal

The history in the portal SHALL name the diagram session group of each version as the app does, without the diagram, and the tab "History" SHALL show consecutive versions of one group as one expandable entry with author, time span and "N versions".

Trace: REQ-229, US-162 AC6, SCR-051, owner decision 2026-12-17, design D7

#### Scenario: Group in the portal

- **WHEN** a portal reader opens the history of "ERP" with a group of 2 versions by Kurt
- **THEN** the response names the group with 2 versions and no diagram, and the tab shows one entry "2 versions" without a diagram name
