## ADDED Requirements

### Requirement: Dry run

A batch with `dryRun=true` SHALL pass every check of the write and keep nothing: no entity, version or audit event. It SHALL answer 200, also with `atomic=true`, with `dryRun`, the status each item would get, its errors and warnings, the summary, and `valid` = no item has an error. An item that would be created SHALL have no `id`. Permissions and limits SHALL apply as for the write.

Trace: US-141 AC3, US-138 AC3, REQ-154 AC2, REQ-149 AC3, design D1–D4

#### Scenario: Dry run with errors

- **WHEN** 100 new entities, 5 of them without the mandatory property "Version", are sent with `dryRun=true`, with `atomic=false` and with `atomic=true`
- **THEN** both answers are 200 with `valid` false, 95 `created` and 5 errors `MANDATORY_MISSING` naming "Version", and nothing is written or audited

#### Scenario: Same outcome as the write

- **GIVEN** one entity of a batch is changed, one is the same, one is new, and one repeats the new external ID
- **WHEN** the batch is sent with `dryRun=true` and then without
- **THEN** both answers report `updated`, `unchanged`, `created` and `error`; the new entity has an `id` only in the second

#### Scenario: Connections of the batch

- **WHEN** a dry run contains two new entities, a connection between them and a connection to an unknown external ID
- **THEN** the first connection is reported as `created`, the second as `TARGET_NOT_FOUND`

#### Scenario: Deleted entity

- **WHEN** a writer with `entity:restore` tries an upsert of a deleted entity with a child
- **THEN** the item is `updated` with `restored` true, and both stay deleted

#### Scenario: External ID taken meanwhile

- **WHEN** another request creates the external ID of the first item during the dry run
- **THEN** that item fails with `CONCURRENT_WRITE`, and the next item is still tried

#### Scenario: Limits and permission

- **WHEN** a dry run has 500 entities, 501 entities, or comes from a person without `entity:write`
- **THEN** the first is answered with 200, the second with 422, the third with 403

### Requirement: Fields of an item not supported yet

The system SHALL reject an item that sets `parentId` or `lifecycle` as an item error. Connections are written as described in `repository/connection-write`.

Trace: US-141 AC2 (us-036-connection-metatypes), ADR-021

#### Scenario: Batch with connections

- **WHEN** a batch contains entities and connections between them
- **THEN** the entities and the connections are written, and the batch is not rejected for its connections

## REMOVED Requirements

### Requirement: Parts of the batch contract not supported yet

**Reason**: the dry run is implemented; the rest continues in "Fields of an item not supported yet".

**Migration**: none
