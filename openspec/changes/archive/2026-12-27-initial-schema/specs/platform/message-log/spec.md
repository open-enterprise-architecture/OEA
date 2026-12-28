## ADDED Requirements

### Requirement: Recent changes of the repository

With `entity:read`, the system SHALL answer the latest versions of all entities and connections and their deletions and restores, newest first, with time, entity, changed fields and person, in pages of 1 to 100 by cursor. A deletion and a restore of a deleted entity SHALL be rows of their own, one per operation, counting the dependent objects they took along. The rows of a deleted entity SHALL stay and show it as deleted.

Trace: US-172 AC5, REQ-224, design D4, owner decision 2026-12-27

#### Scenario: Latest change

- **WHEN** Michael changes "Owner" of "SAP ERP" and Kurt opens the tab "Recent changes"
- **THEN** the first row shows the time, "SAP ERP", "Owner" and Michael

#### Scenario: New entity

- **WHEN** Michael creates "Billing"
- **THEN** the first row says that "Billing" was created

#### Scenario: Deleted entity

- **WHEN** Michael changes "Billing" and then deletes it
- **THEN** the first row says that Michael deleted "Billing", the row of the change stays below it, and both show "Billing" as deleted

#### Scenario: Deletion with dependent objects

- **GIVEN** "ERP" has 3 children and 4 connections
- **WHEN** Michael deletes "ERP"
- **THEN** one row says "Deleted, with 7 dependent objects", and the children and connections have no row of their own

#### Scenario: Restore of a deleted entity

- **GIVEN** Michael deleted "ERP" with 7 dependent objects
- **WHEN** Kurt restores "ERP"
- **THEN** a row says that Kurt restored "ERP" after the deletion, with 7 dependent objects, and the row of the deletion stays

#### Scenario: Deleted, restored and deleted again

- **WHEN** Michael deletes "Billing", Kurt restores it and Michael deletes it again
- **THEN** three rows of "Billing" name the deletion, the restore and the deletion, newest first, each with its person

#### Scenario: Rejected deletion

- **WHEN** a deletion of "ERP" is rejected, e.g. for an open issue or a stale version, or fails and is rolled back
- **THEN** no row of "ERP" is added

#### Scenario: Next page

- **WHEN** Kurt loads more while Michael changes further entities
- **THEN** the next page continues after the last row shown, without a repeated or missing row

## REMOVED Requirements

### Requirement: Recent changes

**Reason**: The scenario "Deletion before the rows existed" is about deletions made before they were recorded, which cannot exist.

**Migration**: Replaced by "Recent changes of the repository". No data written before the change exists (owner decision 2026-12-27).
