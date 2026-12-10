## ADDED Requirements

### Requirement: Entity links in portal catalogs

In a shared catalog opened in the portal, the name of an entity in a row SHALL link to its portal view (SCR-051), also the name of a joined entity, instead of the plain name.

Trace: owner decision 2026-12-10, SCR-050, SCR-051

#### Scenario: Open an entity from a catalog

- **GIVEN** Petra holds only the role `portal-reader`
- **WHEN** she opens page 2 of the shared catalog "Application Inventory" sorted by name descending and clicks "CRM System"
- **THEN** the portal view of "CRM System" opens, and "Back" returns to the catalog at page 2 with the same sort

#### Scenario: Open a joined entity

- **WHEN** Petra clicks the joined entity "PostgreSQL" in a row of "Application Inventory"
- **THEN** the portal view of "PostgreSQL" opens
