---
identifier: architecture-entity
name_de: Architektur-Entität
name_en: Architecture Entity
version: 0.9.0
status: draft
maturity: initial
owner_role: Business Engineer
aliases:
  - Entity
  - Architektur-Element
  - Komponente
  - ArchEntity
related_capabilities: []
references:
  - concept: concept/20-entities/06-core-entity-types.md
  - concept: concept/40-extensibility/14-extensibility.md
  - concept: concept/40-extensibility/15-schema-evolution.md
---

# Business Object: ArchitectureEntity

## Definition

An `ArchitectureEntity` is a concrete, named instance of an entity type in the architecture model – e.g. the application "SAP S/4HANA" as an instance of the type `application-component`. Every entity has a **globally unique, sequential integer ID** (starting at 1, human-readable) and a **mandatory reference to its EntityTypeDefinition** (the meta-type). This link is immutable and structurally enforced.

## Description

ArchitectureEntities are the central content objects of every OEA instance. They form the building blocks of the enterprise architecture: applications, services, processes, interfaces, servers, domains, person roles, etc. The concrete type of each entity – i.e. what an entity *is* – is determined exclusively by its `entityTypeId`.

The ID is a **sequential integer** (1, 2, 3, …) that is unique instance-wide. This makes IDs readable and memorable in URLs, API calls, exports, and manual references. Connections (`isConnection=true`) and elements (`isConnection=false`) share the same number space.

**Two kinds of entities:**

| Kind | Characteristic | Example |
|---|---|---|
| **Element** (node) | `EntityType.isConnection=false` | ApplicationComponent "SAP ERP", BusinessProcess "Invoice Approval" |
| **Connection** (edge) | `EntityType.isConnection=true` | DataFlow "ERP→CRM", SequenceFlow "Step 1 → Step 2" |

Connections are full-fledged entities with their own UUID, their own meta-type, and their own properties. They additionally reference their source and target entities.

---

### Meta-Type Binding

The link between `ArchitectureEntity` and its `EntityTypeDefinition` is the structurally most important invariant of the model:

```yaml
EntityTypeDefinition (in the metamodel)     ArchitectureEntity (instance)
─────────────────────────────────────       ────────────────────────────
id:             application-component  ←── entityTypeId: application-component
name:           ApplicationComponent        id:           42
isConnection:   false                       name:         SAP S/4HANA
propertyDefs:   [investmentCosts, ...]   properties:   [{investmentCosts: "450000"}]
architectureLayerId: application-layer      architectureDomainIds: [finance-domain]
```

The `entityTypeId` determines:

- which **properties** the entity can and must have (PropertyDefinitions with validationMode)
- which **notation element** is used (NotationMapping in viewpoints)
- which **default size** in pt applies on the canvas (ViewpointSize of the viewpoint; 90 × 30 pt for an element shape, a length of 90 pt for a connection, without a stored size)
- whether it appears as a **node or edge** in the diagram (`isConnection`)
- which **architecture layer** it belongs to (via `architectureLayerId` of the EntityTypeDefinition)

---

### Diagram Reference

When an entity is placed in a diagram (viewpoint instance), it is referenced as a shape on the canvas. The shape's presentation (notation element, size, color) is derived from the viewpoint's `NotationMapping` for `entityTypeId`. The entity itself contains no layout information – that resides in the diagram object.

---

## Property Categories

Every entity has two kinds of properties:

### General Category (system-defined, locked)

The `General` category contains the immutable system fields of every ArchitectureEntity. It is always visible first in the UI. No further properties can be added to the `General` category in the metamodel.

| Field | Display Name | Editable |
|---|---|---|
| `id` | ID | no (system-assigned) |
| `name` | Name | yes |
| `description` | Description | yes |
| `entityTypeId` | Type | no (immutable after creation) |
| `isLogical` | Logical | yes |

### Custom Categories (metamodel-configured)

All further properties are defined in `PropertyGroup` categories, which are configured per EntityType in the metamodel (e.g. "Finance", "Governance", "Technical"). These properties are stored as typed values, one per entity and property definition (`entity_property_values`, ADR-022). No custom category may use the reserved name `General`.

---

## Attributes

### ArchitectureEntity

| Attribute | Type | Optional | Default | Constraints | Description |
|---|---|---|---|---|---|
| id | integer | required | | positive integer value ≥ 1; unique instance-wide; sequential; immutable after creation | **[General]** Primary key; assigned by the system on onCreate as the next free sequence number |
| entityTypeId | string | required | | FK → `EntityTypeDefinition.id`; must exist in the instance's MetamodelConfiguration; immutable after creation | **[General]** Meta-type reference; determines type, properties, and notation |
| name | string | required | | not blank; max. 255 characters | **[General]** Display name (e.g. "SAP S/4HANA", "Invoice Approval") |
| description | string | required | `""` | max. 2000 characters; never null | **[General]** Business description; always present, initially empty |
| isLogical | boolean | required | `true` | | **[General]** `true` = logical/conceptual entity (e.g. capability, process, data concept); `false` = physical entity (concrete implementation, e.g. server, database table, application instance). Relevant for plateau presentation (see below) |
| version | integer | required | `1` | ≥ 1; incremented by the system on every update | Optimistic lock counter (ADR-016); the client must send the current version on an interactive update (BR-12); every change that creates a new version increments it |
| stereotypeIds | string[] | optional | `[]` | FK → `StereotypeDefinition.id`; all IDs must exist in the metamodel and be applicable to the `entityTypeId` | Assigned stereotypes (e.g. `saas-application`) |
| properties | PropertyValue[] | optional | `[]` | Keys must correspond to property definitions with an active mapping for the `entityTypeId` type; mandatory properties must be filled | Values of the custom properties (non-General) defined by the meta-type; stored typed per data type (ADR-022) |
| sourceEntityId | integer | conditional | null | REQUIRED if `EntityType.isConnection=true`; FK → an active ArchitectureEntity whose type (or a base type) the connection type allows, also a connection (T-relationship, ADR-010); immutable after creation | Source entity (connections only; `entity_connections`) |
| targetEntityId | integer | conditional | null | REQUIRED if `EntityType.isConnection=true`; same rules as `sourceEntityId` | Target entity (connections only; `entity_connections`) |
| parentEntityId | integer | optional | null | FK → ArchitectureEntity.id; elements only (`isConnection=false`) that are not deleted; no cycles; at most 10 levels (root level = 1); set only by `setEntityParent` and `createStructuringAid`, never by the batch | Parent element in the browser tree of "Current state". Changing it writes a new version of the child (system field `parent_entity_id`, shown as "Parent" in history and diffs; a restore does not restore it) and creates the implicit composition connection if the parent and the child are no structuring aids and the metatype marked as composition allows both (→ ADR-021, REQ-141, REQ-142). A child of a deleted parent is shown at the root level |
| externalId | string | optional | null | unique per instance if set; namespace convention `{system}:{id}`; never generated by OEA; null if created manually | Stable identifier assigned by an external source system for idempotent create/update (ADR-026, REQ-153, UC-22) |
| isStructuralGrouper | boolean | required | `false` | `true` exactly for entities of the built-in metatype "Structuring aid" | `true` = structuring aid, a pure navigation aid in the browser (not an ArchiMate element); has no properties, creates no implicit connection and no connection starts or ends at it; appears with a folder icon; created and deleted only by `createStructuringAid` and `deleteStructuringAid` (deleting moves its children to the root level) |
| autoCreated | boolean | required | `false` | only relevant if `isConnection=true` | `true` = this connection was created automatically by setting `parentEntityId`; it is soft-deleted when the parent is cleared or changed, as long as it is not deleted. A connection written through the batch or `createConnection` is never auto-created |
| createdAt | datetime | required | | ISO 8601, UTC | Time of creation |
| createdBy | reference | required | | target: person | Creating person |
| updatedAt | datetime | optional | null | ISO 8601, UTC | Last change |
| updatedBy | reference | optional | null | target: person | Person who last made a change |
| deletedAt, deletedBy, deletionReason | datetime, reference, string | optional | null | set together; `deletedBy` targets a person | Soft delete (ADR-019): the entity is deleted and leaves catalogs, baselines and diagrams; history and external ID stay |
| deletedWithEntityId | integer | optional | null | FK → ArchitectureEntity.id; only on a deleted entity (V49) | The entity whose deletion took this one along (a child on any level or a connection of it); `null` for the entity deleted itself and for rows deleted before V49. The restore finds its cascade by this origin and the deletion time |

### isLogical — Meaning in the Plateau Context

| Value | Meaning | Plateau Behavior |
|---|---|---|
| `true` (logical) | Conceptual entity (e.g. "CRM capability", "customer master" as a data concept) | Exists across plateau boundaries; lifecycle state changes per plateau |
| `false` (physical) | Concrete implementation (e.g. "SAP CRM 7.0 on server PROD-01", "table customers in PostgreSQL") | Has a clear period of productive existence; typically `active` in baseline, `retired` in target |

`isLogical` can be set on creation and is editable afterwards. The `EntityTypeDefinition` in the metamodel can specify a `defaultIsLogical` value for new instances (e.g. `capability` → `true`; `server` → `false`).

### EntityVersion (version header and deltas)

Every create and every change that modifies at least one field creates a new version (ADR-022, delta versioning). The version header records who changed the entity and when; for each changed system field and each changed property only the value before the change is recorded. Unchanged fields produce no entry. Details: [entity-version](./entity-version.md).

A deletion and a restore of a deleted entity write no version (ADR-019). They are recorded in the append-only table `entity_lifecycle_events` (V78, change us-172-message-log, REQ-224): one row per operation with the entity deleted or restored on its own, the person, the time and `cascadedCount`, the number of dependent objects (children, connections) taken along, which get no row. The rows feed the recent changes of the message log; they are not the audit log. Deletions from before V78 are listed with their time and person, their restores are not.

### PropertyValue (value object)

| Attribute | Type | Optional | Constraints | Description |
|---|---|---|---|---|
| propertyDefId | UUID | required | must reference a property definition with an active mapping for the `entityTypeId` type | Key; references the PropertyDefinition (its name is shown) |
| value | string \| null | required | Serialization format: `integer` as `"42"`, `boolean` as `"true"`/`"false"`, `date` as ISO date, `enum` as enum value string, `reference` as entity ID, text types directly; converted and checked according to the data type of the definition | Value; null or empty = not filled |

## Relationships

| Relationship | Target Object | Cardinality | Optional | Description |
|---|---|---|---|---|
| instanceOf | [metamodel-configuration](./metamodel-configuration.md) → EntityTypeDefinition | n:1 | **no** | Each entity belongs to exactly one meta-type; MANDATORY |
| hasStereotypes | [metamodel-configuration](./metamodel-configuration.md) → StereotypeDefinition | n:0..n | yes | Assigned stereotypes |
| source | ArchitectureEntity (isConnection=false) | 1:0..1 | conditional | Source entity (connections only) |
| target | ArchitectureEntity (isConnection=false) | 1:0..1 | conditional | Target entity (connections only) |
| referencedBy | EntityDelta (in [solution](./solution.md)) | 1:0..n | yes | Solutions that change this entity |
| appearsIn | Diagram[] | 1:0..n | yes | Diagrams in which this entity is placed |
| classifiedIn | [trm-category](./trm-category.md) | n:m | yes | TRM categories in which the entity is classified; a connection of the type *Classified In*, not an attribute of the entity (us-115-trm-categories) |

## Business Rules

| Rule ID | Statement | Trigger | Compliance Reference |
|---|---|---|---|
| BR-01 | Every ArchitectureEntity MUST have an `entityTypeId` that points to an existing `EntityTypeDefinition` in the instance's MetamodelConfiguration | onCreate | – |
| BR-02 | `id` is a sequential integer ≥ 1; it is assigned by the system on creation as the next free sequence number; elements and connections share the same number space; immutable after creation | onCreate | – |
| BR-03 | `entityTypeId` is immutable after creation; a type change is not possible (create a new entity, delete the old one) | onUpdate | – |
| BR-04 | If `EntityTypeDefinition.isConnection=true`: `sourceEntityId` AND `targetEntityId` MUST be set. `sourceEntityId` may point to a connection instance **only if** its meta-type carries `allowsConnectionAsSource=true` (ADR-010 n-connection); otherwise `sourceEntityId` must point to a non-connection instance. `targetEntityId` must always point to a non-connection instance. **Implementation note (change us-065-lineage-model-and-query):** the flag is not implemented as a field; the connection constraint takes its place – a connection metatype whose allowed sources list a connection metatype (for example "Carries Data" from "Data Flow") is the n-connection, and any other source or target answers `SOURCE_NOT_ALLOWED` or `TARGET_NOT_ALLOWED`. The depth stays at one: a new connection whose source or target is a connection that itself starts or ends at a connection is rejected with `CONNECTION_DEPTH_EXCEEDED`, whatever the endpoint lists allow. | onCreate, onUpdate | ADR-010 |
| BR-05 | If `EntityTypeDefinition.isConnection=false`: `sourceEntityId` and `targetEntityId` MUST be null | onCreate, onUpdate | – |
| BR-06 | Property values are only stored for property definitions with an active mapping (latest `validFrom` not after today) for the `entityTypeId` meta-type; a value for a definition without active mapping is ignored with a warning (REQ-149) | onCreate, onUpdate | REQ-149 |
| BR-07 | Properties whose mapping has `necessity=mandatory` MUST have a non-empty value; if the value is missing → 422 (`MANDATORY_MISSING`); `necessity=warning` → saved with a warning; `necessity=optional` → always valid (ADR-022, REQ-149) | onCreate, onUpdate | REQ-149 |
| BR-08 | `stereotypeIds` may only reference stereotypes that are defined for the `entityTypeId` meta-type | onCreate, onUpdate | – |
| BR-09 | `sourceEntityId` and `targetEntityId` are immutable after a connection is created; edge direction cannot be changed | onUpdate | – |
| BR-10 | `description` is always present (never null); initially the empty string `""`; max. 2000 characters | onCreate, onUpdate | – |
| BR-11 | `isLogical` is a boolean; default is `true`; can be changed afterwards | onCreate, onUpdate | – |
| BR-12 | On every update to an ArchitectureEntity, the client MUST send the current `version`; if it does not match the stored value → HTTP 409 Conflict; after a successful update, `version` is incremented by 1 (optimistic locking, ADR-016). Exception: a batch write by `externalId` carries no version; the source system is the authority for the fields it sends and is written last-writer-wins under a row lock (change us-141-entity-batch-upsert, design D3) | onUpdate | ADR-016 |
| BR-13 | Every change MUST write a version header and, for each changed system field and property, the value before the change (delta); history records are append-only. A write that changes nothing creates no version | onUpdate | ADR-022 |
| BR-15 | Deleting an element entity deletes its children on all levels and every connection with the entity or a child as endpoint, with one time and actor (`deletedWithEntityId` = the entity); a connection is deleted alone; a restore (`entity:restore`) brings back exactly that cascade with unchanged versions, leaves connections with a deleted endpoint deleted, and places an element whose parent is deleted at the top level. Open issues on any part block the deletion; the external ID of a deleted entity stays reserved and is only restored by the entity (ADR-019, #70) | onDelete, onRestore | – |
| BR-14 | No `PropertyGroup` in the metamodel may carry the reserved name `general` (case-insensitive); General fields are system-defined and not extensible | metamodel configuration | – |

## Lifecycle

An ArchitectureEntity is **active**, or **deleted** alone or with a cascade (`deletedWithEntityId`), and **restored** to active again (ADR-019, change s17-entity-delete).

ArchitectureEntities have no standalone lifecycle status. Their state within the architecture model (active, retiring, realized) is controlled contextually:

- **Project mode**: Status results from the `EntityDelta.deltaType` values of all `implemented` solutions
- **Plateau mode**: Each plateau has a state (`active`, `retiring`, `retired`) for each contained entity; the state is plateau-specific and stored in the `PlateauEntityMembership` (open; cf. architecture.md Open Questions)

## Examples

**Element entity (ApplicationComponent)**:

```yaml
entity:
  id: 1
  entityTypeId: "application-component"
  name: "SAP S/4HANA"
  description: "Central ERP system of the finance department"
  stereotypeIds:
    - "on-premise-application"
  architectureDomainIds:
    - "finance-domain"
    - "hr-domain"
  properties:
    - propertyName: "investmentCosts"
      value: "450000"
    - propertyName: "operator"
      value: "IT-Operations"
  sourceEntityId: null
  targetEntityId: null
```

**Connection entity (DataFlow)** – ID 5, links entity 1 to entity 3:

```yaml
entity:
  id: 5
  entityTypeId: "data-flow"
  name: "ERP → CRM customer master sync"
  description: "Nightly synchronization of the customer master"
  properties:
    - propertyName: "protocol"
      value: "REST"
    - propertyName: "dataClassification"
      value: "internal"
  sourceEntityId: 1   # SAP S/4HANA
  targetEntityId: 3   # Salesforce CRM
```

**Entity with mandatory property not filled → warning**:

```yaml
entity:
  id: 7
  entityTypeId: "application-component"
  name: "Legacy Interface"
  properties: []   # investmentCosts (validationMode=mandatory) is missing
# → save possible if validationMode=warning; error if validationMode=mandatory
```

## Delimitation

- **NOT** [EntityTypeDefinition](./metamodel-configuration.md): An EntityTypeDefinition is the type (meta-type); an ArchitectureEntity is the instance. Types define what exists; entities are concrete elements.
- **NOT** an [EntityDelta](./solution.md): An EntityDelta describes *what changes* (new/modified/retiring); the ArchitectureEntity is the *object that changes*.
- **NOT** a diagram shape: A shape is the visual representation of an entity in a specific diagram (incl. position, size override); the entity itself has no position.

## Usage in Use Cases

- [UC-05: Describe Architecture Vision of a Change Initiative](../requirements/use-cases/UC-05-describe-architecture-vision.md) – EntityDeltas create new entities or modify existing ones
- Future: UC for direct entity management (create/update/delete without solution context)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-26 | Business Engineer | Initial draft; integer ID; entityTypeId as mandatory meta-type reference; PropertyValue value object; BR-01–BR-10 |
| 0.2.0 | 2026-06-26 | Business Engineer | BR-04 extended: `sourceEntityId` may point to a connection instance if `allowsConnectionAsSource=true` (ADR-010) |
| 0.3.0 | 2026-06-27 | Business Engineer | Added `isLogical: boolean` (General, default true) (BR-12); `description` as mandatory field with default `""` (BR-11); General category formalized (BR-15); `version` attribute for optimistic locking (BR-13); EntityVersion snapshot mechanism (BR-14; ADR-016) |
| 0.4.0 | 2026-10-13 | Lukas Mathis | Added optional `externalId` (ADR-026, REQ-153, UC-22) to match `docs/data-model.puml` |
| 0.5.0 | 2026-10-16 | Lukas Mathis | Aligned with ADR-022 and `docs/data-model.puml` (change us-141-entity-batch-upsert): typed property values instead of JSONB, keyed by `propertyDefId`; version header plus deltas instead of snapshots (BR-13); BR-06 and BR-07 follow REQ-149 (unmapped values ignored with warning, `necessity`); batch writes by `externalId` without version (BR-12); name not blank |
| 0.6.0 | 2026-11-04 | Business Engineer | Connections (change us-036-connection-metatypes): endpoints in `entity_connections`, of any type the connection type allows including connections, fixed after creation; a connection without a name is named after its endpoints |
| 0.7.0 | 2026-11-18 | Change us-135-component-hierarchy | `parentEntityId` as a versioned system field with depth limit; structuring aids (`isStructuralGrouper`) and the auto-created composition connection (`autoCreated`) as implemented |
| 0.8.0 | 2026-11-28 | Change us-065-lineage-model-and-query | BR-04: implementation note – the connection constraint and the depth rule `CONNECTION_DEPTH_EXCEEDED` take the place of `allowsConnectionAsSource` |
| 0.9.0 | 2026-12-25 | Change us-172-message-log | Deletions and restores as rows of their own (`entity_lifecycle_events`, V78, owner decision of 2026-12-25) for the recent changes of the message log |
