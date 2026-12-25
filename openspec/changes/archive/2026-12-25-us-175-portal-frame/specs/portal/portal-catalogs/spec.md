## MODIFIED Requirements

### Requirement: Entity links in portal catalogs

In a shared catalog opened in the portal, the name of an entity in a row SHALL select it for the properties panel by a click and open its portal view (SCR-051) by a double click or Enter, also the name of a joined entity.

Trace: US-175, owner decisions 2026-12-10 and 2026-12-25, SCR-050, SCR-051

#### Scenario: Open an entity from a catalog

- **GIVEN** Petra holds only the role `portal-reader`
- **WHEN** she opens page 2 of the shared catalog "Application Inventory" sorted by name descending and double-clicks "CRM System"
- **THEN** the portal view of "CRM System" opens in a tab of its own, and the catalog keeps page 2 with the same sort in its tab

#### Scenario: Open a joined entity

- **WHEN** Petra double-clicks the joined entity "PostgreSQL" in a row of "Application Inventory"
- **THEN** the portal view of "PostgreSQL" opens
