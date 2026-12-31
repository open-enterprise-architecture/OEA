# portal/portal-entity-view Specification

## Purpose

The read-only detail view of one entity in the web portal (SCR-051) for readers with `portal:read`: its properties under the reader's visibility and its connections, the portal operations behind them, and the links from portal catalogs and dashboards that lead to it.

## Requirements

### Requirement: Read an entity in the portal

A holder of `portal:read` SHALL read an entity of the current repository state through `getPortalEntityDetail`: name, metatype, version, last change, description, values and connection counts as in the entity details, a value the reader may not read redacted (REQ-160). A deleted or unknown entity SHALL answer 404, also for `entity:restore`; an ID below 1 400; without `portal:read` 403.

Trace: REQ-229, UC-06, UC-21, REQ-160, owner decision 2026-12-10

#### Scenario: Read an entity

- **GIVEN** Petra holds only the role `portal-reader`
- **WHEN** she reads "CRM System"
- **THEN** the answer holds its name, metatype, version, last change, description, its values and the counts of its connections per type and direction

#### Scenario: Restricted property

- **GIVEN** the property "Annual cost" is `role-restricted` with the read role `enterprise-architect`
- **WHEN** Petra reads "CRM System", and then Kurt, who holds `enterprise-architect` and `portal:read`
- **THEN** Petra's answer has "Annual cost" redacted without a value, and Kurt's has its value

#### Scenario: Override role

- **GIVEN** the override role list contains `migration-support`
- **WHEN** Petra, holding `portal-reader` and `migration-support`, reads "CRM System"
- **THEN** "Annual cost" has its value, and one `property-override-access` event with the channel `portal-entity-details` names it

#### Scenario: Deleted entity

- **WHEN** Petra, or Kurt holding `entity:restore`, reads an entity that was deleted, or an unknown ID
- **THEN** the request answers 404, and nothing is audited

#### Scenario: Entity ID boundary

- **WHEN** Petra reads the entity IDs 0 and 1
- **THEN** ID 0 answers 400, and ID 1 is answered with the entity or 404

#### Scenario: Without permission

- **WHEN** a person without `portal:read` reads "CRM System" through the portal
- **THEN** the request answers 403

### Requirement: Connections in the portal

A holder of `portal:read` SHALL list the active connections of an entity of one connection type and direction in the current state, paged as `listEntityConnections`: pages of 1 to 200 (default 50) from page 0 with a cursor, each with the connection and the entity at the other end. A missing type or direction SHALL answer 400, a type that is no connection type 422.

Trace: REQ-229, owner decision 2026-12-10, UC-06

#### Scenario: Connections

- **GIVEN** "CRM System" serves "Sales Portal" and depends on "PostgreSQL"
- **WHEN** Petra lists its outgoing "serves" and its outgoing "depends on" connections
- **THEN** the first lists "Sales Portal" and the second "PostgreSQL", each with name and metatype

#### Scenario: Page limits

- **WHEN** Petra lists with a page size of 1, 200, 0 and 201, and with page 0 and -1
- **THEN** page size 1 and 200 and page 0 are answered, and page size 0 and 201 and page -1 answer 400

### Requirement: Page SCR-051

The web portal SHALL show an entity on `/portal/entities/:id` with a header (name, metatype, version, last change) and the tabs "Overview" and "Connections", without any action that changes data. The other end of a connection, and the source and target of a connection entity, SHALL be selected by a click and open their portal view by a double click or Enter. The selected tab SHALL be kept in the URL.

Trace: REQ-229, US-175, SCR-051, UC-06, owner decisions 2026-12-10, 2026-12-25

#### Scenario: Open the view

- **GIVEN** Petra holds only the role `portal-reader`
- **WHEN** she opens `/portal/entities/{id}` of "CRM System"
- **THEN** she sees the header, the tab "Overview" with the values she may read, no redacted value, no edit button and no "Open in App"

#### Scenario: Open in App

- **WHEN** Kurt, who holds `entity:read` and `portal:read`, opens the portal view of "CRM System"
- **THEN** the header offers "Open in App", which opens its entity details in the work area

#### Scenario: Follow a connection

- **WHEN** Petra double-clicks "Sales Portal" in the tab "Connections"
- **THEN** the portal view of "Sales Portal" opens in a tab of its own

#### Scenario: Link to a tab

- **WHEN** Petra opens the view of "CRM System" with the tab "Connections" in the URL
- **THEN** the tab "Connections" is shown

#### Scenario: Unknown entity

- **WHEN** Petra opens the portal view of a deleted entity
- **THEN** the page shows "This entity does not exist (anymore)." and a link back to the portal
