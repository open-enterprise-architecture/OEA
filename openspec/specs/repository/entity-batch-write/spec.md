# repository/entity-batch-write Specification

## Purpose

Defines the batch write of entities (`POST /entities/batch`) through which external systems and import scripts populate the repository: the size limit, the strategies by `externalId`, atomicity and the result per item. Connections are described in `repository/connection-write`.

## Requirements

### Requirement: Batch write by a person with entity:write

The system SHALL accept a batch of entities from a principal holding `entity:write` and reject it otherwise without writing anything.

Trace: REQ-154, ADR-032, US-141 AC1

#### Scenario: Batch without permission

- **WHEN** a person without `entity:write` sends a batch
- **THEN** the request is rejected with 403 and no entity is written

### Requirement: Batch size limit

The system SHALL reject a batch with more entities than the configured limit with 422 without processing any item. The limit SHALL default to 500 and SHALL NOT be configurable above 500.

Trace: REQ-154 AC4, US-141 (technical notes)

#### Scenario: Batch above the limit

- **WHEN** a batch with 501 entities is sent
- **THEN** the request is rejected with 422 and no entity is written

### Requirement: Strategies by externalId

The system SHALL identify an existing entity by its `externalId`, which is unique in the instance. With strategy `upsert` (default) it SHALL create an entity whose `externalId` is unknown and update the existing one otherwise; with `create-only` an existing `externalId` SHALL be an item error; with `skip-existing` an existing entity SHALL be left unchanged and reported as `skipped`. An entity without `externalId` SHALL always be created.

Trace: REQ-153, REQ-154, US-141 AC1, ADR-026

#### Scenario: Upsert of a repository scan

- **WHEN** 200 `Application Component` entities with `externalId` are sent with strategy `upsert`, of which 150 are new and 50 exist with other names
- **THEN** the summary reports 150 created and 50 updated, the 50 entities carry the new names, and no `externalId` exists twice

#### Scenario: Repeated upsert

- **WHEN** the same batch is sent a second time unchanged
- **THEN** the summary reports all items as unchanged and no entity is created

#### Scenario: Create-only with an existing externalId

- **WHEN** a batch with strategy `create-only` contains an `externalId` that exists
- **THEN** that item has status `error` with the code `EXTERNAL_ID_EXISTS` and the existing entity is unchanged

#### Scenario: Skip-existing

- **WHEN** a batch with strategy `skip-existing` contains one existing and one new `externalId`
- **THEN** the existing entity is unchanged and reported as `skipped`, the new one is created

### Requirement: Merge of an update and duplicates

On update, fields and properties not contained in the item SHALL stay unchanged and an empty property value SHALL remove the value. An `externalId` that occurs more than once in a batch SHALL be an error of every later occurrence.

Trace: REQ-153, ADR-026, US-141 AC1 ("no duplicates")

#### Scenario: Partial update by a source

- **WHEN** an existing entity with a `Status` value is upserted with a new name and without properties
- **THEN** the entity carries the new name and keeps its `Status` value

#### Scenario: Duplicate externalId in a batch

- **WHEN** a batch contains the same new `externalId` twice
- **THEN** the first item is created and the second has status `error` with the code `DUPLICATE_EXTERNAL_ID`

### Requirement: Atomicity and results per item

With `atomic=false` (default) the system SHALL write every valid item independently of the others and answer 200 with the status of every item (`created`, `updated`, `unchanged`, `skipped` or `error`), its index, ID, `externalId`, errors and warnings, and a summary of the counts. With `atomic=true` it SHALL write either all items or none and answer 422 with the errors of all faulty items when one item fails.

Trace: REQ-154 AC1, error cases, US-141 AC1

#### Scenario: Partial errors without atomicity

- **WHEN** 100 new entities are sent with `atomic=false`, 5 of them without a value for a mandatory property
- **THEN** the response is 200 with 95 created and 5 errors, and each faulty item has status `error` with the code `MANDATORY_MISSING`

#### Scenario: Error in an atomic batch

- **WHEN** the same 100 entities are sent with `atomic=true`
- **THEN** the response is 422, it lists the errors of the 5 faulty items with their index, and no entity is written

### Requirement: Updates of a blocked entity in a batch

An item of `batchWriteEntities` that updates an entity with an open issue of a solution SHALL fail with the item error `OPEN_ISSUES`, following the atomicity rules of the batch. Creating entities SHALL NOT be affected.

Trace: US-153 AC1

#### Scenario: Update of a blocked entity

- **WHEN** a batch with `atomic: false` updates "Salesforce", which has an open issue, and another entity
- **THEN** the item of "Salesforce" fails with `OPEN_ISSUES` and stays unchanged, and the other item is written

#### Scenario: Atomic batch

- **WHEN** the same batch is sent with `atomic: true`
- **THEN** nothing is written

### Requirement: External ID of a deleted entity

An `upsert` item whose external ID belongs to a deleted entity SHALL restore that entity with its cascade and then update it when the writer holds `entity:restore`, and its result SHALL say so. Without that permission, and always for `create-only` and `skip-existing`, the item SHALL be rejected with `EXTERNAL_ID_DELETED`, and an atomic batch SHALL change nothing. The external ID SHALL never be reused by a new entity.

Trace: US-141, #70, ADR-019, owner decision 2026-11-20

#### Scenario: Restored by the batch

- **GIVEN** the entity with the external ID "sap:erp" is deleted
- **WHEN** an integration with `entity:write` and `entity:restore` upserts "sap:erp" with a new description
- **THEN** the item is `updated` with `restored` true, the entity is restored with its cascade and gets the description in a new version, audited as `entity.undeleted` and `entity.updated`

#### Scenario: Without entity:restore

- **WHEN** an integration with `entity:write` only upserts "sap:erp" in an atomic batch with a second, valid item
- **THEN** the item is rejected with `EXTERNAL_ID_DELETED`, the entity stays deleted, and the second item is not written

#### Scenario: Create-only

- **WHEN** an integration with `entity:write` and `entity:restore` sends "sap:erp" with strategy `create-only`
- **THEN** the item is rejected with `EXTERNAL_ID_DELETED`, and the entity stays deleted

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
