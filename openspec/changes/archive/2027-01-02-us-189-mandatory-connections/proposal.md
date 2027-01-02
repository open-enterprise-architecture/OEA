# US-189: Mandatory connections in the metamodel

## Why

Some information is a relation, not a value: the domain of an application, the owner of a process. The metamodel can make a property mandatory, but not a connection, so such gaps are only found in an evaluation (REQ-243).

## What Changes

- A metamodel administrator defines for an entity type that its entities need a connection: connection type, direction and optionally the type at the other end. The rule applies to subtypes.
- Existing entities without the connection stay and are marked as incomplete: in the details, on the diagram and in the message log.
- Changing an incomplete entity requires the connection. The batch write reports `MANDATORY_CONNECTION_MISSING` per item; a connection in the same batch counts.
- The last connection that fulfils a rule cannot be deleted, also not by deleting the entity at its other end.
- The rules are part of the export and the import of the metamodel file.
- **Changed contract:** two operations, `mandatoryConnections` in `MetatypeDetail` and in the metamodel file, the kind `mandatory-connection-missing` of a data problem.

Not included: adding the connection in the details panel and in a row of the catalog (US-069); rules in the format of metamodel packages; recommended connections.

## Capabilities

### New Capabilities

- `metamodel/mandatory-connections`: definition, checks against the connection type, export and import
- `repository/mandatory-connections`: effect on writing, deleting and showing entities

### Modified Capabilities

None. The new capabilities add to the behavior of the batch write, the deletion and the message log.

## Impact

- Contract: `createMandatoryConnection`, `deleteMandatoryConnection`, `MetatypeDetail`, `MetamodelExport`, `DataProblem`
- Schema: table `metatype_mandatory_connections` in `V1__schema.sql`
- Backend: `app/metamodel`, `app/entity`, `app/deletion`, `app/hierarchy`, `app/diagramview`, `app/continuum`, `app/dataproblem`, `app/entitydetails`
- Frontend: metamodel page, message log
- Documentation: US-189, REQ-243, UC-04, metamodel configuration, data model, audit events, manual
