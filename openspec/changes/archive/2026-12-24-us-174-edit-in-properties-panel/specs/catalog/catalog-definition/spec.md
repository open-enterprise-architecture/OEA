# catalog/catalog-definition Delta

## ADDED Requirements

### Requirement: Change name and description of a catalog

`updateCatalog` SHALL replace name and description of a catalog with the checks of its creation and the rights of its columns: an instance catalog needs `catalog:manage`, a personal one its creator. `If-Match` SHALL be required (428, 412). The write SHALL be audited as `catalog.updated`; a write without a difference SHALL keep the version and write no event.

Trace: US-174 AC7, REQ-043, REQ-215, design D3

#### Scenario: Renamed

- **WHEN** Kurt with `catalog:manage` renames the catalog "Applications" to "Application Inventory"
- **THEN** the catalog has the new name and a new version, and its columns, joins, filters and views stay

#### Scenario: Name taken

- **WHEN** the new name is that of another catalog in another case
- **THEN** the answer is 422 naming `name`, and nothing changes

#### Scenario: Not permitted

- **WHEN** a person without `catalog:manage` renames an instance catalog
- **THEN** the answer is 403 and nothing changes

#### Scenario: Length of the description

- **WHEN** descriptions of 1,000 and of 1,001 characters are sent
- **THEN** the first is stored and the second is rejected with 422 naming `description`
