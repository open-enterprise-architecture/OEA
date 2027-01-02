---
title: Writing entities in batch
covers:
  screens: []
  stories: [US-141, US-138, US-036]
---

# Writing entities in batch

Source systems – a repository scanner, a CMDB export, a script – create and update entities through `POST /api/v1/entities/batch`. In this version, the caller is a person with the permission `entity:write` (role `enterprise-architect`) and a session (see [Log in for administration through the API](../administration/#log-in-for-administration-through-the-api)); service accounts with client credentials follow in a later version.

```bash
curl "${auth[@]}" -X POST "$OEA/entities/batch" \
  -H 'X-Agent-Id: repo-scanner' -H 'X-Agent-Run: 2026-10-16-nightly' \
  -d '{"strategy": "upsert", "entities": [{"name": "CRM System", "metatypeId": "<id>", "externalId": "git:org/crm",
       "properties": [{"propertyDefId": "<id of Status>", "value": "active"}]}]}'
```

`GET /metamodel/metatypes` returns the IDs of the entity types and their properties.

## How items are written

- `externalId` identifies an entity from the source system. With the strategy `upsert`, an unknown ID creates the entity and a known one updates it; `create-only` and `skip-existing` behave as named. The external ID of a deleted entity stays reserved: an `upsert` of a writer who also holds `entity:restore` restores the entity with the items it was deleted with and then updates it (`restored: true` in the result of the item); in every other case the item is rejected with `EXTERNAL_ID_DELETED`, and an atomic batch changes nothing.
- An item that would change the name, the description or the value of a package property of an [imported](./continuum#imported) entity or connection, or would restore it, fails with `IMPORTED_READ_ONLY` (an atomic batch answers `422` naming the item and changes nothing); the values of your own properties are written, and an unchanged upsert stays `unchanged`.
- On update, fields and properties missing in the item stay unchanged; an empty value removes a property value. An unchanged item is reported as `unchanged` and creates no version.
- With `atomic=false` (default), every item is written on its own and the answer reports a status per item. With `atomic=true`, all items are written or none (`422` with the errors per item).
- A request contains at most `oea.entities.batch.max-items` entities (default and maximum 500) and at most 10 MB.
- `X-Agent-Id` and `X-Agent-Run` are stored only as informational fields of the audit events.

Not supported yet: `parentId`, `lifecycle` and properties with restricted visibility (`422` or an error for the item).

Every written entity creates a new version with the previous values of the changed fields and the audit event `entity.created` or `entity.updated`.

## Try a batch first {#dry-run}

With `POST /api/v1/entities/batch?dryRun=true`, OEA checks the batch and writes nothing: no entity, no version, no audit event. The answer has the form of the real one. Every item carries the status it would get, with its errors and warnings. `valid` is `false` as soon as one item has an error.

- The answer is `200` with `atomic=true` too. The real batch would then be rejected as a whole if `valid` is `false`.
- An item that would be created has no `id` yet.
- You need the same permissions as for the real batch.
- Others can change entities between the dry run and the real batch. Check the answer of the real batch as well.

## Connections {#connections}

Connections are entities of a [connection type](../administration/metamodel-editing#connection-types) with one source and one target. Send them in `connections` of the same batch; they are written after the entities, so that they can name entities of the batch by their external ID:

```bash
curl "${auth[@]}" -X POST "$OEA/entities/batch" -d '{"strategy": "upsert", "atomic": true,
  "entities": [{"name": "CRM", "metatypeId": "<id>", "externalId": "cmdb:crm"},
               {"name": "ERP", "metatypeId": "<id>", "externalId": "cmdb:erp"}],
  "connections": [{"connectionMetatypeId": "<id of Data Flow>", "externalId": "flow:crm-erp",
                   "sourceExternalId": "cmdb:crm", "targetExternalId": "cmdb:erp",
                   "properties": [{"propertyDefId": "<id of Protocol>", "value": "sftp"}]}]}'
```

- Name the source and the target either by ID (`sourceId`, `targetId`) or by external ID (`sourceExternalId`, `targetExternalId`), not both. A connection may start or end at another connection if the connection type allows it.
- Without `name`, a new connection is named "source name → target name".
- Source and target cannot change. Sending a known connection with another source or target is an error; send it as a new connection instead. Deleting connections follows in a later version.
- Strategies, atomicity and the limit of 500 apply to connections as to entities. The answer reports connections with `itemType` `connection` and their index in `connections`.
- Error codes of a connection: `SOURCE_REQUIRED`, `SOURCE_AMBIGUOUS`, `SOURCE_NOT_FOUND` and `SOURCE_NOT_ALLOWED` (the same with `TARGET_`), `METATYPE_NOT_CONNECTION` and `ENDPOINT_CHANGE_NOT_SUPPORTED`. An entity of a connection type sent in `entities` is rejected with `METATYPE_IS_CONNECTION`.

A single connection is created with `POST /api/v1/connections` and the same fields; the answer (`201`) contains the connection with its source and target. A missing source or target gives `404`, other errors `422`.

`GET /metamodel/allowed-connections?sourceMetatypeId=…&targetMetatypeId=…` tells you in advance which connection types may connect two entity types.

### Mandatory connections {#mandatory-connections}

An entity type can require a connection, see [Mandatory connections](../administration/metamodel-editing#mandatory-connections). An entity that has none after the batch is an error `MANDATORY_CONNECTION_MISSING` and is not written; with `atomic=true` the whole batch is rejected. Send the connection in the same batch, or make sure it exists. OEA writes such an entity together with its connection: if the connection is faulty, both are errors. Skipped items are not checked.
