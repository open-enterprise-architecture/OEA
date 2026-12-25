## MODIFIED Requirements

### Requirement: Page SCR-051

The web portal SHALL show an entity on `/portal/entities/:id` with a header (name, metatype, version, last change) and the tabs "Overview" and "Connections", without any action that changes data. The other end of a connection, and the source and target of a connection entity, SHALL be selected by a click and open their portal view by a double click or Enter. The selected tab SHALL be kept in the URL.

Trace: US-175, SCR-051, UC-06, owner decisions 2026-12-10, 2026-12-25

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
