# metamodel/viewpoints Specification Delta

## MODIFIED Requirements

### Requirement: Audit of viewpoints

Creating, editing and deleting a viewpoint through its operations SHALL be audited as `viewpoint.created`, `viewpoint.updated` with the changed fields, and `viewpoint.deleted`, each with the name. A rejected write SHALL NOT be audited. The import of a viewpoint file SHALL be audited by its own events instead (metamodel/viewpoint-exchange).

Trace: ADR-033, US-079

#### Scenario: Edit audited

- **WHEN** Kurt changes the description of "Application Landscape"
- **THEN** `viewpoint.updated` is audited naming `description`
