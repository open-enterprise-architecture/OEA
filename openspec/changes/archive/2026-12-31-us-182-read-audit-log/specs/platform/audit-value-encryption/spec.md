# platform/audit-value-encryption Specification Delta

## ADDED Requirements

### Requirement: No names of modeled persons in the audit trail

An audit event about an entity of the person metatype SHALL NOT hold its name: neither as the name of the entity, nor as an old or new value, nor in the details. A change of the name SHALL still be recorded as a change of the field `name`, without values. This SHALL also hold for proposed entities of a solution and their go-live.

Trace: ADR-033 §3, REQ-189, owner decision 2026-12-31

#### Scenario: Person created and renamed

- **GIVEN** the person metatype of the instance
- **WHEN** Anna creates the entity "Petra Muster" of this metatype and renames it to "Petra Beispiel"
- **THEN** both events name the entity by its ID, list the field `name` as changed without values, and contain neither name

#### Scenario: Other entity types

- **WHEN** Anna renames "SAP ERP", an entity of another metatype
- **THEN** the event holds the old and the new name as before

#### Scenario: Proposed person in a solution

- **WHEN** Anna proposes a new entity of the person metatype in a solution, renames it, and the solution goes live
- **THEN** no event contains the name
