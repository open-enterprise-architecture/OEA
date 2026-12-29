# metamodel/change-history Delta

## MODIFIED Requirements

### Requirement: Filtering and import batches

The list SHALL be filterable by kind of change, person, period and import batch. The events of one package import or one import of a metamodel file SHALL carry the same batch ID, so that filtering by it shows the whole import; the kind of imports SHALL include the import of files.

Trace: US-034 AC2, REQ-034 AC2, US-033 AC1, owner decision 2026-11-05

#### Scenario: An import as one batch

- **GIVEN** a package with 5 metatypes was imported
- **WHEN** an administrator lists the metamodel changes of its batch
- **THEN** the list shows the 5 imported metatypes with the same batch ID

#### Scenario: Changes of one person

- **WHEN** an administrator filters the metamodel changes by Lukas
- **THEN** only the changes made by Lukas are listed

#### Scenario: A file import as one batch

- **GIVEN** a file with a package and 3 own types was imported
- **WHEN** an administrator lists the metamodel changes of its batch
- **THEN** the list shows the file import, the package, its metatypes and the 3 own types with the same batch ID
