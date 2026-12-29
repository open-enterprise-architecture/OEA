---
identifier: metamodel-configuration
name_de: Metamodell-Konfiguration
name_en: Metamodel Configuration
version: 1.19.0
status: draft
maturity: initial
owner_role: Business Engineer
aliases:
  - Metamodell
  - Schema-Konfiguration
  - Instanz-Metamodell
related_capabilities: []
references:
  - concept: concept/20-entities/06-core-entity-types.md
  - concept: concept/40-extensibility/14-extensibility.md
  - concept: concept/40-extensibility/15-schema-evolution.md
  - adr: adrs/ADR-017-architecture-layer-strategy.md
  - adr: adrs/ADR-018-business-rule-engine.md
  - adr: adrs/ADR-034-secured-raw-analytics.md
---

# Business Object: MetamodelConfiguration

## Definition

The `MetamodelConfiguration` is the instance-wide configuration that determines which entity types, stereotypes, and constraint rules are available in an OEA repository. It is the aggregate that bundles all schema elements managed by the architecture team.

## Description

Every OEA instance has exactly one `MetamodelConfiguration`. It consists of two layers:

**Built-in elements (built-in, read-only)**:
The TOGAF-based core entity types from [§6 Core Entity Types](../concept/20-entities/06-core-entity-types.md) are always present:

- Business Architecture: `Actor`, `Role`, `OrganizationUnit`, `BusinessService`, `BusinessFunction`, `BusinessProcess`, `Capability`, `ValueStream`, `InformationObject`
- Data Architecture: `DataEntity`, `LogicalDataComponent`, `PhysicalDataComponent`
- Application Architecture: `ApplicationComponent`, `ApplicationService`, `ApplicationFunction`, `Interface`
- Technology Architecture: `TechnologyComponent`, `Platform`, `Node`, `CommunicationPath`

These types cannot be deleted or changed in their basic structure. They can be extended by stereotypes and optional properties.

**Configurable elements**:
The architecture team can extend the configuration through seven categories (per [§14 Extensibility](../concept/40-extensibility/14-extensibility.md)):

1. **Custom EntityTypes**: new types that are not part of the TOGAF core (e.g. `SecurityZone`, `DataPipeline`); an EntityType can be marked as a **connection type** that models a connection between two entities and enforces start and target (REQ-036); every EntityType can receive any number of **PropertyDefinitions** with data type, validation mode, and category
2. **Stereotypes**: non-breaking extensions of existing types with additional properties (e.g. `SaaSApplication` on `ApplicationComponent`)
3. **ConstraintRules**: declarative expression validation rules for entities (e.g. "every Interface must have an owner")
4. **Viewpoints**: named architecture views that determine which EntityTypes and connection types may appear in a diagram of this type and in which notation it is displayed (ArchiMate 3, UML, or BPMN 2.0); see [viewpoint.md](./viewpoint.md)
5. **ArchitectureLayers**: freely definable architecture layers (e.g. business, application, technology, or domain-specific layers); exactly one layer can be assigned to each EntityType; they control sorting, color coding, and filterability in the Web Portal
6. **MandatoryConnectionConstraints**: declarative rules that enforce a mandatory connection between two EntityTypes (e.g. "every ApplicationComponent must have at least one `runs-on` connection to a TechnologyComponent"); they complement ConstraintRules with structural connection validation

The **edit mode** (`editMode`) controls whether changes to the metamodel are possible via GUI and import or exclusively via import. In lock mode `import-only`, GUI editing is disabled for all users; the YAML file becomes the single source of truth (REQ-035).

**Two-level scoping** (REQ-037): A `MetamodelConfiguration` has a `scope`:

- `scope=instance`: the instance default metamodel (singleton per instance); `editMode` can be controlled here; can be locked
- `scope=solution`: extension configuration for a specific [Solution](./solution.md); inherits all types of the instance configuration (`parentId` points to it); can add its own EntityTypes, stereotypes, and ConstraintRules; has its own `editMode` independent of the parent; solution types are visible only within this solution

The **effective metamodel** of a solution results as the union: instance types ∪ solution-specific types. Solution types cannot override or remove instance types.

Changes to the configuration are versioned and recorded in the audit log.

## Attributes

### MetamodelConfiguration (root object)

| Attribute | Type | Optional | Default | Constraints | Description |
|---|---|---|---|---|---|
| id | string | required | | UUID v4, globally unique | Internal primary key |
| scope | enum | required | `instance` | `[instance, solution]` | Distinguishes instance default (singleton) from solution extension |
| instanceId | reference | required | | target: instance; unique if scope=instance | Link to the OEA instance |
| solutionId | reference | optional | null | target: solution; set exactly if scope=solution; without a foreign key until solutions exist (S10) | Link to the solution (scope=solution) |
| parentId | reference | optional | null | target: MetamodelConfiguration (scope=instance); only set if scope=solution | Parent configuration whose types are inherited |
| name | string | required | `Instance metamodel` for the instance | 1–100 characters; unique across all configurations, case-insensitive | Name shown for the configuration, e.g. the solution "Cloud Migration 2027" |
| version | integer | required | 1 | ≥ 1; grows with every change of `name` or `editMode` | Optimistic locking (`ETag`, `If-Match`), as for EntityTypes (BR-31) |
| schemaVersion | string | required | "1.0" | Semver | Current schema version of the configuration |
| lastModifiedAt | datetime | required | | ISO 8601, UTC | Time of the last change |
| lastModifiedBy | principal | optional | | person or system admin account; empty for changes by the system (e.g. the instance configuration of the initial schema) | Principal who made the last change |
| editMode | enum | required | `gui-and-import` | `[gui-and-import, import-only]` | Controls whether GUI editing of the metamodel (EntityTypes, stereotypes, layers) is allowed; `import-only` = lock mode (REQ-035); applies independently per scope level |
| rulesEditMode | enum | required | `gui-and-import` | `[gui-and-import, import-only]` | Controls GUI editing of `constraintRules` and `mandatoryConnectionConstraints` independently of `editMode`; `import-only` = only JSON import allowed (ADR-018) |
| reimportOrganizationMappings | enum | required | `keep` | `[keep, remove]` | Global setting whether a package re-import removes the organization mappings of imported EntityTypes; applies where the EntityType and its base types say `inherit` (BR-28) |
| entityTypeDefinitions | EntityTypeDefinition[] | required | [] | | List of user-defined entity types |
| stereotypes | Stereotype[] | required | [] | | List of defined stereotypes |
| constraintRules | ConstraintRule[] | required | [] | | List of expression constraint rules |
| viewpoints | ViewpointDefinition[] | required | [] | Contains system-defined (built-in) + user-defined viewpoints | List of viewpoints; see [viewpoint.md](./viewpoint.md) for the full specification |
| architectureLayers | ArchitectureLayerDefinition[] | required | [] | at most 20; stored in the table `architecture_layers` | List of architecture layers of the instance metamodel; empty = no layer categorization |
| mandatoryConnectionConstraints | MandatoryConnectionConstraint[] | required | [] | | Declarative mandatory-connection rules |
| documentCollectionDefinitions | DocumentCollectionDefinition[] | required | [] | | Operator-defined documentation types with chapters (Arc42, third-party, license register, etc.); see [document-collection.md](./document-collection.md) |

### EntityTypeDefinition

| Attribute | Type | Optional | Default | Constraints | Description |
|---|---|---|---|---|---|
| id | string | required | | kebab-case, globally unique | Stable identifier (e.g. `security-zone`) |
| name | string | required | | PascalCase, unique across all types | Display name (e.g. `SecurityZone`) |
| extends | string | optional | null | must be a valid EntityType; no cycles; in a package an EntityType of the same package or a built-in one | Base type (`metatypes.base_metatype_id`); the EntityType inherits the property mappings of all its base types (BR-26); null = no parent type |
| reimportOrganizationMappings | enum | required | `inherit` | `[inherit, keep, remove]`; writable for every scope, never changed by a re-import | Per-type setting whether a package re-import removes organization mappings; `inherit` follows the base type, then the global setting (BR-28) |
| showParallelChanges | boolean | required | false | writable for every scope with `metamodel:write`, also in `import-only`; never changed by a re-import; not inherited | Whether the baseline of a solution marks entities of this type that another active solution changes (`metatypes.show_parallel_changes`, US-044, owner decision 2026-11-13) |
| mentionableBeforeGoLive | boolean | required | false | element types only (422 for a connection type); writable for every scope with `metamodel:write`, also in `import-only`; set by the first import of a package, kept by a re-import; not inherited | Whether the search for entity mentions (`[[`) in the documentation of a solution offers the proposed entities of this type before the go-live (`metatypes.mentionable_before_go_live`, US-073, owner decision 2026-12-07) |
| description | string | optional | | max. 1000 characters | Business description of the type |
| properties | PropertyDefinition[] | required | [] | | Type-specific attributes |
| relations | RelationDefinition[] | required | [] | | Allowed relations to other types |
| scope | enum | required | `organization` | `[built-in, imported, organization]` (ADR-002) | `built-in`: part of the software, read-only; `imported`: from a package, changed only by re-importing the same package (fork creates an `organization` copy); `organization`: maintained by the organization |
| sourcePackage | PackageReference | conditional | null | required iff `scope=imported`: `packageId` and `version` | Package the type was imported from |
| isConnection | boolean | required | false | | Marks the type as a connection type; enforces `source` and `target` on every instance (REQ-036) |
| isComposition | boolean | required | false | only if `isConnection=true`; only in the instance configuration; at most one per instance (unique index); a package marks at most one of its connection types | Marks the connection type of the automatic composition connection that setting the parent of an entity creates (US-135, REQ-142, ADR-021). The starter package 1.3.0 brings "Composition". The built-in element type "Structuring aid" (scope `built-in`, fixed ID, no properties) is read-only, cannot be a base type or an allowed endpoint, and its entities are written only by their own operations |
| allowedSourceTypes | string[] | optional | null | null = any EntityType or connection type permitted | Restriction: which types are allowed as start entity |
| allowedTargetTypes | string[] | optional | null | null = any EntityType or connection type permitted | Restriction: which types are allowed as target entity |
| allowsConnectionAsSource | boolean | optional | false | only meaningful if `isConnection=true` | Allows instances of this type to act as the `sourceEntityId` of a further connection (n-connection, ADR-010); default false |
| architectureLayerId | UUID | optional | null | must reference an ArchitectureLayerDefinition.id of the instance metamodel; also for types of a solution extension (BR-15) | Assignment to the architecture layer; null = no layer assigned. A layer that a type has cannot be deleted |
| creationSteps | CreationStep[] | optional | [] | | Defines the wizard on creation; empty = simple creation form without wizard |
| version | integer | required | 1 | ≥ 1; set by the system | Grows with every change of the type, its mappings or its re-import setting, also by a re-import; writes name it in `If-Match` (BR-31) |

### PropertyDefinition

| Attribute | Type | Optional | Default | Constraints | Description |
|---|---|---|---|---|---|
| name | string | required | | camelCase; unique per EntityType | Technical attribute name (e.g. `investmentCostForecast`) |
| displayLabel | string | optional | | max. 100 characters | Display name in the GUI; overrides `name` if set |
| scope | enum | required | `organization` | as EntityTypeDefinition | Scope of the property definition (ADR-002); property categories carry the same `scope` and `sourcePackage` |
| sourcePackage | PackageReference | conditional | null | required iff `scope=imported` | Package the definition was imported from |
| version | integer | required | 1 | ≥ 1; set by the system | Grows with every change of the definition or its enum values; property categories carry their own `version` (BR-31) |
| retiredAt | datetime | optional | null | set instead of deleting when the entity history references the definition | A retired definition is hidden and cannot be mapped; its name and `sqlColumnName` stay taken |
| sqlColumnName | string | required | derived from `name` (snake_case) | regex `^[a-z][a-z0-9_]{0,62}$`; unique across all property definitions; not one of the reserved entity column names (`id`, `urn`, `metatype_id`, `name`, `description`, `is_logical`, `created_at`, `updated_at`); immutable after creation | Stable column name of the property in the generated reporting views `reporting.<metatype>` (ADR-034 DM-6); keeps analysts' SQL working when `name` or `displayLabel` change |
| dataType | PropertyDataType | required | | | Data type definition (details: PropertyDataType) |
| validationMode | enum | required | `optional` | `[mandatory, warning, optional]` | `mandatory` = error on save if empty; `warning` = notice, but saving allowed; `optional` = no check |
| category | string | required | | max. 100 characters; freely selectable | Category assignment (e.g. `"Costs"`, `"Organization"`, `"Compliance"`, `"Security"`) |
| defaultValue | string | optional | null | must match the dataType definition | Default value as string representation |
| description | string | optional | | max. 500 characters | Business description of the attribute |
| visibilityMode | enum | optional | `public` | `[public, role-restricted, connection-scoped]`; changeable only with `visibility:configure` | Controls who may read and write the value (REQ-124); `public` = all; `role-restricted` = only `readRoles`/`writeRoles`; `connection-scoped` = ABAC via graph traversal |
| readRoles | reference (list) | conditional | [] | target: [authorization-role](./authorization-role.md) IDs (not deleted); required with at least 1 entry if `visibilityMode=role-restricted`; changeable only with `visibility:configure` | Authorization roles that may read the value (REQ-124, ADR-032 DM-9) |
| writeRoles | reference (list) | optional | [] | target: authorization-role IDs; every entry must also be in `readRoles`; changeable only with `visibility:configure` | Authorization roles that may write the value; empty = nobody under `role-restricted` (REQ-124) |
| scopingConnectionType | string | conditional | null | Required if `visibilityMode=connection-scoped`; must reference a valid `isConnection=true` ConnectionType ID; changeable only with `visibility:configure` | Connection type that defines the scope (e.g. `DomainAssignment`); creating, changing or deleting connections of this type requires `visibility-scope:assign` (REQ-161) |

### PropertyDataType

| Attribute | Type | Optional | Default | Constraints | Description |
|---|---|---|---|---|---|
| kind | enum | required | | `[int, varchar, enum]` | Base type: `int` = integer; `varchar` = text with length; `enum` = selection list |
| maxLength | integer | conditional | | only for `kind=varchar`; value range 1–4000 | Maximum number of characters |
| enumValues | string[] | conditional | | only for `kind=enum`; at least 2 entries; unique | Allowed selection values |

### RelationDefinition

| Attribute | Type | Optional | Default | Constraints | Description |
|---|---|---|---|---|---|
| name | string | required | | camelCase | Relation name (e.g. `contains`) |
| target | string | required | | valid EntityType name | Target type of the relation |
| cardinality | string | required | | Format: `min..max` (e.g. `0..n`, `1..1`) | Cardinality |
| description | string | optional | | | Business meaning of the relation |

### Stereotype

| Attribute | Type | Optional | Default | Constraints | Description |
|---|---|---|---|---|---|
| name | string | required | | PascalCase, unique | Stereotype name (e.g. `SaaSApplication`) |
| basedOn | string | required | | valid EntityType name | Base type that is extended |
| properties | PropertyDefinition[] | required | [] | | Additional attributes |
| description | string | optional | | | Business meaning |

### ConstraintRule

| Attribute | Type | Optional | Default | Constraints | Description |
|---|---|---|---|---|---|
| name | string | required | | kebab-case, unique | Rule identifier (e.g. `every-interface-has-owner`) |
| appliesTo | string | required | | valid EntityType name | Scope of applicability: entity type |
| scope | ScopeDefinition | optional | null | null = applies to all instances of the type | Restriction to a subset (§15.2) |
| ruleMode | enum | required | `structured` | `[structured, expression]` | `structured` = GUI builder conditions (compiled to CEL); `expression` = direct CEL expression (ADR-018) |
| conditions | ConditionGroup | conditional | null | REQUIRED if `ruleMode=structured` | Nested AND/OR condition structure; compiled to CEL by the backend |
| expression | string | conditional | null | REQUIRED if `ruleMode=expression`; valid CEL expression | Direct CEL expression (e.g. `entity.owner != null`) |
| severity | enum | required | `warning` | `[hint, warning, error]` | Severity on rule violation |
| message | string | required | | max. 500 characters | Message for the user on violation |

### ConditionGroup

| Attribute | Type | Optional | Description |
|---|---|---|---|
| all | Condition[] | conditional | AND combination; at least one of `all` or `any` must be set |
| any | Condition[] | conditional | OR combination |

### Condition

| Attribute | Type | Optional | Description |
|---|---|---|---|
| property | string | required | Property name of the entity (e.g. `owner`, `criticality`) |
| operator | enum | required | `[notNull, isNull, equals, notEquals, contains, notContains, startsWith, matches, greaterThan, lessThan, between, minCount, maxCount]` |
| value | string \| number | conditional | Comparison value; not needed for `notNull`/`isNull` |
| group | ConditionGroup | optional | Nested subgroup (enables complex AND/OR combinations) |

### ArchitectureLayerDefinition

| Attribute | Type | Optional | Default | Constraints | Description |
|---|---|---|---|---|---|
| id | UUID | required | generated; stable ID of a package layer | unique | Identifier; a package layer keeps the ID of its package |
| name | string | required | | 1–100 characters, stripped; unique in the instance metamodel regardless of case (BR-18) | Display name in the corporate language (e.g. "Business", "Application", "Technology"); translations per locale in `i18n_entries` (key `architecture-layer.{id}.name`) |
| sortOrder | integer | required | | ≥ 0; dense (0, 1, 2, …) | Position in lists and charts (ascending) |
| scope | enum | required | `organization` | `[imported, organization]` | `organization` layers are changed by metamodel administrators; `imported` layers come from a package and are read-only |
| sourcePackage | PackageReference | conditional | null | required iff `scope=imported` | Package the layer comes from |
| version | integer | required | 1 | ≥ 1; set by the system | Grows with every change; writes name it in `If-Match` |

`color` and `description` of earlier drafts are not implemented; they follow when a screen needs them.

**Usage**: Each `EntityTypeDefinition` can be assigned to exactly one layer via `architectureLayerId`. Entity instances inherit the layer of their type. Dashboards group charts by layer (US-057 AC4, REQ-053 BR-04; change `us-056-kpi-and-chart-widgets`). Layers of solution extensions do not exist yet: the types of an extension use the layers of the instance.

### MandatoryConnectionConstraint

Declarative rule that prescribes that every instance of a specific EntityType must have at least one connection of a defined connection type to a target EntityType.

| Attribute | Type | Optional | Default | Constraints | Description |
|---|---|---|---|---|---|
| name | string | required | | kebab-case, unique | Rule identifier (e.g. `appcomp-must-run-on-tech`) |
| sourceEntityType | string | required | | valid EntityType ID (built-in or custom) | Source entity type to which the rule applies |
| connectionType | string | required | | EntityType ID with `isConnection=true` | Connection type required as mandatory connection |
| targetEntityType | string | optional | null | valid EntityType ID or null | Target entity type; null = any target type accepted |
| validationMode | enum | required | `warning` | `[error, warning]` | `error` = saving blocked; `warning` = notice, saving allowed |
| message | string | required | | max. 500 characters | Error message or notice for the user |

### CreationStep

Describes a single page (step) in the creation wizard that is run through when creating an entity of this type. If `EntityTypeDefinition.creationSteps` is not empty, the system automatically opens a multi-page wizard instead of the simple creation form.

| Attribute | Type | Optional | Default | Constraints | Description |
|---|---|---|---|---|---|
| stepId | string | required | | kebab-case; unique within `creationSteps` | Technical identifier of the step |
| title | string | required | | max. 100 characters | Page title in the wizard (e.g. "Basic Data", "Domain Assignment") |
| description | string | optional | null | max. 500 characters | Help text below the title |
| stepType | enum | required | | `[properties, domainAssignment, connectionAssignment]` | Kind of wizard step |
| propertyCategory | string | conditional | null | Required if `stepType=properties` | Shows all `PropertyDefinition` fields of this category on the page |
| connectionType | string | conditional | null | Required if `stepType=connectionAssignment`; must have `isConnection=true` | Connection type that the user is to link here |
| targetEntityType | string | optional | null | only relevant if `stepType=connectionAssignment` | Restricts target selection to this type; null = any type allowed |
| minConnections | integer | optional | 1 | only relevant if `stepType=connectionAssignment`; ≥ 1 | Minimum number of connections; 0 = optional |

**stepType semantics**:

- `properties`: shows all `PropertyDefinitions` of the specified `propertyCategory` as a fillable form
- `domainAssignment`: shows a multi-select of all `ArchitectureDomainDefinition` entries; the user selects membership
- `connectionAssignment`: shows a search field + selection for target entities; creates connection(s) upon completion

**Wizard flow**: N steps → N-1 times "Next" + once "Finish". The entity is persisted atomically only after clicking "Finish" (entity + all specified connections in one transaction). Until then it does not exist in the repository.

## Relationships

| Relationship | Target Object | Cardinality | Optional | Description |
|---|---|---|---|---|
| belongsTo | instance | 1:1 | no | Each instance has exactly one configuration |
| modifiedBy | [person](./person.md) | n:1 | no | The last change is assigned to a person |

**Notes**:

- The `MetamodelConfiguration` is not an EA model element; it is infrastructure that shapes the model.
- Changes to the configuration affect all entities created in the future; existing entities are migrated through schema evolution (§15).
- Built-in EntityTypes (`isBuiltIn=true`) are managed in code, not in the DB-stored configuration. They are visible in the API and UI but not editable.

## Business Rules

| Rule ID | Statement | Trigger | Compliance Reference |
|---|---|---|---|
| BR-01 | An `EntityTypeDefinition.name` must be unique across all types (built-in + custom) | onCreate, onUpdate | – |
| BR-02 | A built-in EntityType (`isBuiltIn=true`) must not be deleted or changed in its basic structure | onDelete, onUpdate | – |
| BR-03 | A custom EntityType can only be deleted if no instance of this type exists in the repository | onDelete | – |
| BR-04 | A `ConstraintRule` with `severity=error` blocks saving of entities that violate the rule | onValidate | – |
| BR-05 | Changes to the `MetamodelConfiguration` require the permission `metamodel:write`, except the visibility fields of `PropertyDefinition` (`visibilityMode`, `readRoles`, `writeRoles`, `scopingConnectionType`), which require `visibility:configure` (ADR-032 §3, SoD-2); a configuration with `scope=solution`, its EntityTypes and their mappings require `solution-metamodel:write` instead (ADR-032 amendment 2026-11-04) | onCreate, onUpdate, onDelete | REQ-157, REQ-161, REQ-037 |
| BR-06 | If `editMode=import-only` for a configuration, every write on its content through the API MUST be rejected (403 `metamodel-locked`), whatever the permissions: for the instance its EntityTypes, mappings, PropertyDefinitions, enum values, categories and labels, for an extension its EntityTypes and mappings; stereotypes and ConstraintRules follow when they exist. Package imports (REQ-033), the re-import settings and `editMode` itself stay changeable. Applies independently per scope level: a solution extension can have `gui-and-import` while the instance configuration is `import-only` | onCreate, onUpdate, onDelete | REQ-035 |
| BR-09 | A `MetamodelConfiguration` with `scope=solution` MUST NOT contain types that are already defined in the parent object (`parentId`) (no overriding, only supplementing): the name of an EntityType of an extension must not exist in the instance or the same extension, and an EntityType of the instance must not take a name used in any extension (case-insensitive). Base types and allowed connection endpoints come from the instance or the same extension; an EntityType keeps its configuration | onCreate, onUpdate | REQ-037 |
| BR-10 | A `MetamodelConfiguration` with `scope=solution` MUST have a valid `parentId` pointing to a `MetamodelConfiguration` with `scope=instance` of the same OEA instance; it is always the instance configuration. An extension can be deleted only while it has no EntityTypes; the instance configuration cannot be deleted | onCreate, onDelete | REQ-037 |
| BR-07 | An instance of a connection type (`isConnection=true`) MUST have exactly one `source` and one `target` reference; both references may point to entities of any EntityType class (including other connection instances), provided the respective `allowedSourceTypes`/`allowedTargetTypes` lists are respected | onCreate, onUpdate | – |
| BR-08 | `allowedSourceTypes`, `allowedTargetTypes`, and `allowsConnectionAsSource` may only be set if `isConnection=true`; for `isConnection=false` they are meaningless and are ignored | onCreate, onUpdate | – |
| BR-11 | `PropertyDefinition.dataType.kind=varchar` requires `maxLength` ≥ 1 | onCreate, onUpdate | – |
| BR-12 | `PropertyDefinition.dataType.kind=enum` requires `enumValues` with at least 2 unique entries | onCreate, onUpdate | – |
| BR-13 | `PropertyDefinition.name` must be unique within an EntityType (case-insensitive) | onCreate, onUpdate | – |
| BR-14 | `PropertyDefinition.category` must not be empty; whitespace-only counts as empty | onCreate, onUpdate | – |
| BR-15 | `EntityTypeDefinition.architectureLayerId`, if set, must reference an `ArchitectureLayerDefinition.id` of the instance metamodel; this holds for the types of the instance and of a solution extension alike (an unknown layer: 422 naming `architectureLayerId`). A layer that a type of any configuration still has cannot be deleted (409 `in-use`) | onCreate, onUpdate, onDelete | US-057 AC4, REQ-053 BR-04 |
| BR-16 | `MandatoryConnectionConstraint.connectionType` must reference an `EntityTypeDefinition` with `isConnection=true` | onCreate, onUpdate | – |
| BR-17 | `MandatoryConnectionConstraint.sourceEntityType` and `targetEntityType` (if set) must be valid EntityType IDs | onCreate, onUpdate | – |
| BR-18 | `ArchitectureLayerDefinition.id` and `ArchitectureDomainDefinition.id` must be unique within the MetamodelConfiguration (shared namespace does not allow conflicts); the `name` of a layer is unique regardless of case and has 1–100 characters (409 `name-taken`); an instance has at most 20 layers; imported layers are read-only; in `import-only` layer writes are rejected (403 `metamodel-locked`) | onCreate, onUpdate, onDelete | US-057 AC4 |
| BR-19 | `CreationStep.stepId` must be unique within the `creationSteps` list of an EntityType | onCreate, onUpdate | – |
| BR-20 | `CreationStep.propertyCategory`, if set, must correspond to an existing `PropertyDefinition.category` value of the associated EntityType | onCreate, onUpdate | – |
| BR-21 | `CreationStep.connectionType`, if set, must be a valid EntityType ID with `isConnection=true` in the same MetamodelConfiguration | onCreate, onUpdate | – |
| BR-22 | When the creation wizard is started (`creationSteps` not empty): the entity is persisted only after clicking "Finish"; a cancellation (ESC or X) creates no entity and leaves no state in the repository | onEntityCreate | – |
| BR-23 | `readRoles` and `writeRoles` reference authorization role IDs, never business roles; an authorization role referenced there cannot be deleted; every entry of `writeRoles` must be contained in `readRoles` | onCreate, onUpdate; onDelete of the role | REQ-124, ADR-032 DM-9 |
| BR-24 | `PropertyDefinition.sqlColumnName` is derived from `name` on creation (lowercase snake_case; on collision a numeric suffix is appended), is unique across all property definitions and never changes afterwards, also not when the property is renamed | onCreate, onUpdate | ADR-034 DM-6 |
| BR-26 | A property is mapped at most once in the base type chain of an EntityType, its base types and its subtypes; the scope of a mapping is the scope of its PropertyDefinition, and organization PropertyDefinitions may be mapped to built-in and imported EntityTypes, whose own content stays read-only | onCreate, onUpdate, onImport | ADR-002, ADR-049 |
| BR-27 | Removing a property from an EntityType (mapping removed, base type changed, enum value deleted, re-import with `remove`) is always possible and deletes the values from the entities of the type and its subtypes, each getting a new version; a new mandatory property marks the existing entities without a value, which are rejected only when written again without it; only properties the writer can change are checked | onUpdate, onDelete, onImport | REQ-032 AC4, REQ-149 |
| BR-28 | A package re-import replaces the mappings of the package and keeps or removes the organization mappings of each re-imported EntityType by its effective `reimportOrganizationMappings` (own value, else that of the base types, else the global value) | onImport | ADR-002, ADR-049 |
| BR-29 | The necessity of a mapping changes only by a further entry with a valid-from date on the EntityType that holds the mapping, also for a package mapping (scope `organization`); the entry with the latest date not after today applies, one entry per date; an entry dated in the future takes effect on its date, when marks are set or cleared | onCreate, onSchedule | REQ-148, ADR-022, ADR-049 |
| BR-30 | The label of an EntityType, category, PropertyDefinition or enum value in a locale (`de`, `en`, `fr`, `it`) is the organization label, else the label of the origin package, else the name in the corporate language; a re-import replaces only the package labels, and deleting an element deletes its labels | onRead, onImport, onDelete | REQ-152, ADR-025, ADR-049 |
| BR-31 | A write on an EntityType, PropertyDefinition or property category, or on its mappings, enum values or re-import setting, that names an older `version` in `If-Match` is rejected and changes nothing; a write without `If-Match` applies | onUpdate, onDelete | UC-04 A5, REQ-032 |
| BR-32 | `isConnection` is set when an EntityType is created and never changes; a connection type lists its allowed source and target types (each with its subtypes; an empty list allows every type, a connection type may be listed), its base type is a connection type and the base type of an element type an element type; a type listed by a connection type cannot be deleted | onCreate, onUpdate, onDelete, onImport | REQ-036, ADR-010 |
| BR-33 | `isComposition` is allowed only on a connection type of the instance configuration and on at most one type per instance; a package import that would mark a second type is rejected | onCreate, onUpdate, onImport | US-135, REQ-142 |
| BR-25 | Every change of EntityTypes or PropertyDefinitions regenerates the affected reporting views `reporting.<metatype>`; every generated column applies the same masking expression as `reporting.property_values` | onCreate, onUpdate, onDelete | ADR-034 §3.1, REQ-160 |

## Examples

**Custom EntityType (YAML representation, §14.1)**:

```yaml
entityType: SecurityZone
id: security-zone
extends: null
description: "Logical network zone with a defined trust level"
architectureLayerId: 9e1b6d22-3a7f-4c94-9f66-2c3d4e5f6a73   # the layer "Technology"
properties:
  - name: trustLevel
    displayLabel: "Trust Level"
    dataType: { kind: enum, enumValues: [public, dmz, internal, restricted] }
    validationMode: mandatory
    category: "Security"
  - name: complianceScope
    displayLabel: "Compliance Scope"
    dataType: { kind: varchar, maxLength: 200 }
    validationMode: optional
    category: "Compliance"
  - name: investmentCostForecast
    displayLabel: "Investment Cost Forecast (CHF)"
    dataType: { kind: int }
    validationMode: warning
    category: "Costs"
relations:
  - name: contains
    target: TechnologyComponent
    cardinality: 0..n
```

**Stereotype (YAML representation, §14.2)**:

```yaml
stereotype: SaaSApplication
basedOn: ApplicationComponent
description: "Software-as-a-Service application without own hosting operations"
properties:
  - name: vendor
    type: string
    required: true
  - name: contractEndDate
    type: date
    required: false
  - name: dataResidency
    type: string
    required: false
```

**Connection EntityType (YAML representation, REQ-036)**:

```yaml
entityType: DataFlow
id: data-flow
isConnection: true
description: "Data flow between two components; start and target are mandatory"
allowedSourceTypes: [ApplicationComponent, ApplicationService, DataFlow]
allowedTargetTypes: [ApplicationComponent, ApplicationService, DataFlow]
properties:
  - name: protocol
    type: enum
    required: false
    enumValues: [REST, gRPC, AMQP, JDBC, SFTP]
  - name: dataClassification
    type: enum
    required: false
    enumValues: [public, internal, confidential, restricted]
```

*T relationship*: `DataFlow.allowedSourceTypes` contains `DataFlow` → a DataFlow can point to another DataFlow, which yields a T connection (e.g. a branch of a data line).

**Constraint rule (YAML representation, §14.3)**:

```yaml
name: every-interface-has-owner
appliesTo: Interface
rule: "entity.owner != null"
severity: error
message: "Every Interface must have an owner ApplicationComponent assigned"
```

**ArchitectureLayer definitions (YAML representation; the package format of ADR-026 carries `id`, `name` and `sortOrder`)**:

```yaml
architectureLayers:
  - id: 5c0f2b3e-6e7b-4f0a-9d21-0a1b2c3d4e51
    name: "Business"
    sortOrder: 0
  - id: 7a9d4c10-2f6e-4b83-8e55-1b2c3d4e5f62
    name: "Application"
    sortOrder: 1
  - id: 9e1b6d22-3a7f-4c94-9f66-2c3d4e5f6a73
    name: "Technology"
    sortOrder: 2
```

**ArchitectureDomain definitions (YAML representation)**:

```yaml
architectureDomains:
  - id: finance
    name: "Finance"
    color: "#9B59B6"
    description: "Financial accounting, controlling, treasury"
  - id: hr
    name: "Human Resources"
    color: "#E74C3C"
  - id: logistics
    name: "Logistics"
    color: "#1ABC9C"
```

**MandatoryConnectionConstraint (YAML representation)**:

```yaml
mandatoryConnectionConstraints:
  - name: appcomp-must-run-on-tech
    sourceEntityType: application-component
    connectionType: runs-on
    targetEntityType: technology-component
    validationMode: warning
    message: "Every ApplicationComponent should have at least one 'runs-on' connection to a TechnologyComponent"
  - name: solution-must-realize-plateau
    sourceEntityType: solution
    connectionType: realizes
    targetEntityType: plateau
    validationMode: error
    message: "Every Solution must be assigned to exactly one Plateau"
```

## Delimitation from Similar Objects

- **NOT** [person](./person.md): The configuration belongs to the instance, not to a person; persons are only editors.
- **NOT** an EA model element: `ApplicationComponent`, `BusinessProcess`, etc. are instances of the types defined by the `MetamodelConfiguration`, not part of the configuration itself.
- **NOT** an ADR: Architecture decisions (which EntityType do we use for Kafka?) are ADRs; the `MetamodelConfiguration` is the technical implementation of this decision.

## Usage in Use Cases

- [UC-04: Configure Metamodel](../requirements/use-cases/UC-04-configure-metamodel.md) (creates and manages MetamodelConfiguration incl. viewpoints)

## Notes

Version 1.17.0 (change `api-2-if-match-shared-resources`, ADR-052): the visibility configuration of all property definitions is one resource with one version (`visibility_settings.property_visibility_version`), separate from the versions of the override roles, the person metatype and the history visibility; saving it does not raise the versions of the property definitions. The re-import policy of the instance counts as a change of the instance configuration and raises its version. The labels of one language have one version (`metamodel_label_versions`), raised by the update of the labels and by a package import that writes the language; every write of the metamodel needs `If-Match` (428 without).

Version 1.3.0 implements ADR-034 DM-6: raw SQL analytics expose one wide view per metatype with one column per property. Deriving column names from `name` at query time would break analysts' queries on every rename, hence a separate, immutable `sqlColumnName` (column `property_definitions.sql_column_name` in `docs/data-model.puml`). Uniqueness is global because property definitions are a shared table that can be mapped to several metatypes. Naming rules for the per-metatype view names are still open (ADR-034 follow-up).

Version 1.4.0 (change `us-033-import-metamodel`) replaces `isBuiltIn` by the three-valued `scope` of ADR-002 and records the origin package of imported content, because package imports must tell their own content apart from organization content and from other packages (REQ-114). Package imports are recorded per import (`metamodel_package_imports` in `docs/data-model.puml`) with the batch ID shared by their audit events.

Version 1.5.0 (change `us-032-metatype-editing`, owner decisions 2026-10-30 and 2026-10-31) brings `extends` into the database as `metatypes.base_metatype_id` with inheritance of mappings, the per-type and global re-import setting, retired property definitions and the marks of entities that miss a new mandatory property (`entity_mandatory_marks` in `docs/data-model.puml`). The re-import setting exists because whether organization properties on imported types should survive a package update depends on the way of working of the organization.

Version 1.6.0 (change `us-137-mapping-effective-date`, ADR-049) stores the scope per mapping entry, because an organization entry can override the necessity of a package mapping and a re-import must replace only the package rows; `effective_applied_at` records when the marks of a future entry were applied.

Version 1.8.0 (change `scr-030-metamodel-configuration`) adds a `version` to EntityTypes, PropertyDefinitions and property categories, because two administrators editing the same element in the metamodel configuration SCR-030 would otherwise overwrite each other unnoticed (UC-04 A5). A version per element rather than per configuration lets administrators edit different elements at the same time.

Version 1.9.0 (change `us-036-connection-metatypes`) stores the allowed endpoints of connection types in `metatype_connection_constraints` instead of `allowedSourceTypes`, `allowedTargetTypes` and `allowsConnectionAsSource`: listing a connection type as allowed source replaces the separate flag, and subtypes are included because a subtype is a kind of its base type.

Version 1.11.0 (change `us-124-property-visibility`) stores `readRoles` and `writeRoles` in `property_visibility_roles`; `visibilityMode` and `scopingConnectionType` are the existing columns of `property_definitions`. The visibility is changed only through security administration and never by a package import, because who may see a value is a decision of the organization, not of a package.

Version 1.14.0 (change `s17-architecture-layers`, owner decisions 2026-11-18) makes the layers real: dashboards group charts by layer (US-057 AC4, REQ-053 BR-04), so the layers are a configurable list of the instance metamodel, not a fixed set. They are rows of `architecture_layers` with a UUID instead of the kebab-case ID, because packages bring their own layers and an ID must stay stable across renames and translations. `metatypes.architecture_layer_id` is a reference to them. A package re-import removes the layers its new version no longer has and clears the assignments to them, organization types included, because rejecting the re-import would block package updates over a cosmetic attribute.

Version 1.15.0 (change `us-075-lane-assignments`, owner decisions 2026-11-27) adds the **organization model**: one setting (`organization_model`) naming the metatypes that play organizational unit, role, person, belongs-to, performs-role and responsible, each unset until set. It is separate from the person metatype of property visibility, because that one drives connection-scoped visibility and belongs to security administration (SoD-2), while the organization model belongs to metamodel administration. A package fills only the parts that are unset and never overwrites a part that is set; a re-import therefore cannot take away the choice of the organization. Without such a setting the canvas would have to recognize the types by name, which are translated and can be changed.

Version 1.16.0 (change `us-065-lineage-model-and-query`, owner decisions 2026-11-28) adds the **lineage model**: one setting (`lineage_model`) naming the metatypes that play data object, data flow, carries-data, data input and data output, each unset until set, like the organization model. A connection part must allow the part it has to reach (carries-data: the data flow as source and the data object as target; data input: the data object as source; data output: the data object as target), unless its list is empty. The TOGAF starter package 1.5.0 fills the first three parts and the BPMN package 1.2.0 the last two; a package fills only unset parts.

Version 1.19.0 (change `us-033-metamodel-file-import`, owner decisions 2026-12-29) lets content with `scope=organization` come from a file of the metamodel export (REQ-033): it is created and changed like content entered on the screen and stays editable. Content of packages stays read-only: a package the instance lacks is installed from the file, a package in another version, also an older one, is brought to the version of the file, with the losses named in the preview. Overwriting an own element changes the fields the file carries and keeps what only the instance has; the import never deletes own content. The packages of one import share its `batchId`, so `metamodel_package_imports` is unique per `(batch_id, package_id)`.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-25 | Business Engineer | Initial draft |
| 0.2.0 | 2026-06-25 | Business Engineer | Added `editMode` (lock mode REQ-035) and connection attributes (`isConnection`, `allowedSourceTypes`, `allowedTargetTypes`) to EntityTypeDefinition (REQ-036); added BR-06/07/08 |
| 0.3.0 | 2026-06-25 | Business Engineer | Introduced two-level scoping (REQ-037): `scope`, `architectureId`, `parentId`; added BR-09/10; `editMode` applies independently per scope level |
| 0.4.0 | 2026-06-25 | Business Engineer | `scope=architecture` → `scope=solution`; `architectureId` → `solutionId`; scope container clarified as solution (plateau principle, option 3) |
| 0.5.0 | 2026-06-26 | Business Engineer | Added viewpoints as fourth configurable category; added `viewpoints: ViewpointDefinition[]` to the root object; reference to viewpoint.md |
| 0.6.0 | 2026-06-26 | Business Engineer | Reworked PropertyDefinition: `type/required` → `dataType (kind: int/varchar/enum)` + `validationMode (mandatory/warning/optional)` + `category`; new sub-object `PropertyDataType`; `architectureLayerId` on EntityTypeDefinition; new sub-objects `ArchitectureLayerDefinition`, `ArchitectureDomainDefinition`, `MandatoryConnectionConstraint`; three new fields in the root object; added BR-11–18; updated YAML examples |
| 0.7.0 | 2026-06-26 | Business Engineer | Added `allowsConnectionAsSource: boolean` (default false) to EntityTypeDefinition (ADR-010, n-connection); extended BR-08 |
| 0.8.0 | 2026-06-26 | Business Engineer | Added `creationSteps: CreationStep[]` to EntityTypeDefinition; new sub-object `CreationStep` with stepTypes properties/domainAssignment/connectionAssignment; added BR-19–22 (REQ-066) |
| 0.9.0 | 2026-06-26 | Business Engineer | Added `arc42Collections: Arc42ChapterCollection[]` to the root object (reference to arc42.md); declared built-in EntityTypes `arc42-meta-object` and `arc42-describes` (REQ-067) |
| 1.0.0 | 2026-06-27 | Business Engineer | `arc42Collections` → `documentCollectionDefinitions`; Arc42-specific naming generalized; Arc42 becomes a template, not a system concept (reference to document-collection.md) |
| 1.1.0 | 2026-06-28 | Business Engineer | Extended `PropertyDefinition` with `visibilityMode`, `allowedRoles`, `scopingConnectionType` (UC-21, REQ-124); three visibility modes: `public` (default), `role-restricted`, `connection-scoped` (ABAC via graph traversal) |
| 1.2.0 | 2026-10-13 | Business Engineer | REQ-124 v0.2.0 / ADR-032 DM-9: `allowedRoles` split into `readRoles`/`writeRoles` referencing authorization role IDs (persisted in `property_visibility_roles`); visibility fields require `visibility:configure`; BR-05 reworded to permissions; BR-23 added. Reason: security review SEC-03 (one list for read and write, self-escalation via metamodel editing) |
| 1.3.0 | 2026-10-13 | Business Engineer | ADR-034 DM-6: `PropertyDefinition.sqlColumnName` (stable, immutable SQL column name for generated reporting views); BR-24, BR-25 added |
| 1.4.0 | 2026-10-16 | Business Engineer | `scope` (`built-in`/`imported`/`organization`, ADR-002) and `sourcePackage` on EntityTypeDefinition, PropertyDefinition and property categories instead of `isBuiltIn`; `lastModifiedBy` may be a system admin account or the system (change `us-033-import-metamodel`) |
| 1.5.0 | 2026-10-31 | Business Engineer | `extends` as stored base type with inherited mappings; `reimportOrganizationMappings` (global and per type); `retiredAt`; BR-26–BR-28 (change `us-032-metatype-editing`) |
| 1.6.0 | 2026-11-04 | Business Engineer | Scope per mapping entry and `effective_applied_at`; BR-29 effective dates (change `us-137-mapping-effective-date`) |
| 1.7.0 | 2026-11-04 | Business Engineer | Labels per locale of EntityTypes, categories, PropertyDefinitions and enum values (`i18n_entries` with scope); BR-30 (change `us-140-dynamic-labels`) |
| 1.8.0 | 2026-11-04 | Business Engineer | `version` of EntityTypes, PropertyDefinitions and property categories for optimistic locking; BR-31 (change `scr-030-metamodel-configuration`) |
| 1.9.0 | 2026-11-04 | Business Engineer | Connection types with allowed endpoints including subtypes and connection types; BR-32 (change `us-036-connection-metatypes`) |
| 1.10.0 | 2026-11-05 | Business Engineer | `name` and `version` of a configuration; `solutionId` without a foreign key until solutions exist; BR-05, BR-06, BR-09 and BR-10 as implemented: lock mode, names and base types of extensions, deleting extensions (change `us-037-solution-extensions-and-lock-mode`) |
| 1.11.0 | 2026-11-07 | Business Engineer | Read and write roles stored in `property_visibility_roles` (change `us-124-property-visibility`) |
| 1.12.0 | 2026-11-13 | Change us-044-conflict-warning | `showParallelChanges` per EntityType: the marker of parallel changes in the baseline of a solution, off by default (owner decision 2026-11-13) |
| 1.13.0 | 2026-11-18 | Change us-135-component-hierarchy | `isComposition` of connection types, the built-in element type "Structuring aid"; BR-33 |
| 1.14.0 | 2026-11-18 | Change s17-architecture-layers | `ArchitectureLayerDefinition` as rows with UUID, `sortOrder`, `scope` and `version`; `architectureLayerId` references a layer; BR-15 and BR-18 aligned; `color` and `description` not implemented |
| 1.15.0 | 2026-11-27 | Change us-075-lane-assignments | The organization model setting (six nullable parts, version) and the package section `organizationModel` that fills the unset parts |
| 1.16.0 | 2026-11-28 | Change us-065-lineage-model-and-query | The lineage model setting (five nullable parts, version) and the package section `lineageModel` that fills the unset parts |
| 1.17.0 | 2026-12-06 | Change api-2-if-match-shared-resources | Versions of the property visibility, the override roles, the person metatype, the history visibility and the labels per language; `If-Match` is required on all writes of the metamodel (ADR-052) |
| 1.18.0 | 2026-12-07 | Change us-073-entity-mentions | `mentionableBeforeGoLive` per element EntityType: the search for entity mentions offers the proposed entities of the type before the go-live, off by default, not inherited, kept by a re-import (owner decision 2026-12-07) |
| 1.19.0 | 2026-12-29 | Change us-033-metamodel-file-import | Own content can come from a file of the export; packages of the file are installed or brought to its version; overwriting keeps what only the instance has; `metamodel_package_imports` unique per `(batch_id, package_id)` |
