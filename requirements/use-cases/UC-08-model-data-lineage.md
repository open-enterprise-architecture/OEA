---
id: UC-08
title: Model and Analyze a Data Flow Map (Data Lineage)
status: draft
priority: should
target_release: v1.0
complexity: large
version: 0.4.0
created: 2026-06-26
last_updated: 2026-12-31
primary_actor: SH-02
secondary_actors:
  - SH-03
  - SH-07
references:
  business_objects:
    - entity
    - metamodel-configuration
    - viewpoint
    - catalog
  concept:
    - concept/20-entities/06-core-entity-types.md
    - concept/30-dynamics/13-business-technology-linking.md
    - concept/40-extensibility/14-extensibility.md
    - concept/40-extensibility/15-schema-evolution.md
    - concept/60-integrations/20-grc-gdpr-isms-integration.md
  related_use_cases:
    - UC-04
    - UC-06
    - UC-07
  adrs:
    - ADR-010
---

# UC-08: Model and Analyze a Data Flow Map (Data Lineage)

## Diagram

```plantuml
@startuml UC-08-DataLineage
left to right direction
skinparam actorStyle awesome

actor "Lukas\n(Data Architect)" as Lukas
actor "Kurt\n(Lead EA)" as Kurt
actor "Sabine\n(Business Engineer)" as Sabine

rectangle "OEA – Data Lineage" {
  usecase "Model Data Object\n(data-object Entity)" as UC_DO
  usecase "Model Data Flow\n(data-flow Connection)" as UC_DF
  usecase "Traverse Lineage Graph\n(upstream / downstream)" as UC_Lineage
  usecase "Perform Impact\nAnalysis" as UC_Impact
  usecase "Derive GDPR Art. 30\nCatalog" as UC_GDPR
  usecase "Show Lineage\nViewpoint" as UC_View
}

Lukas --> UC_DO
Lukas --> UC_DF
Lukas --> UC_Lineage
Lukas --> UC_Impact
Lukas --> UC_GDPR
Kurt --> UC_Lineage
Sabine --> UC_View

UC_DF ..> UC_DO : <<include>>
UC_Lineage ..> UC_View : <<include>>
UC_GDPR ..> UC_Lineage : <<include>>
@enduml
```

## Goal in Context

In every company, data flows between systems: customer master data from the ERP into the CRM, transaction data from point-of-sale systems into the data warehouse, employee master data from the HR system into payroll. These flows are rarely documented completely, become outdated quickly after schema changes and are hardly traceable for business units, data protection officers and auditors.

OEA solves this problem by managing data objects and data flows as first-class entities in the same architecture model as application components. Each data flow explicitly references which data objects it transports. The result is a **traversable lineage graph**: for any data object, OEA can calculate all source and target systems (upstream / downstream) – not only as a diagram, but as a queryable API response.

This UC is the basis for:

- **GDPR Art. 30**: generate the record of processing activities from the model (side flow A3)
- **Impact analysis**: which systems are affected if the schema of data object X changes?
- **Compliance reporting**: which data flows transport personal data without a documented legal basis?

## Persona and Story

**Primary Actor**: [Lukas – Senior Data Architect](../../business-analysis/stakeholders/SH-02-lukas-senior-data-architect.md)
**Other Stakeholders**:

- [Kurt – Lead Enterprise Architect](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md) (approves metamodel extension)
- [Sabine – Business Engineer](../../business-analysis/stakeholders/SH-07-sabine-business-engineer.md) (uses business view of data flows)

**Story**: As a data architect, I want to model data objects and the data flows between systems in the same tool in which the application landscape is maintained – so that I can query at any time which path a certain data object takes through all systems, who transforms it and where personal data is processed.

## Trigger

- Lukas is to document the data flows for a new regulatory audit (e.g., GDPR, ISO 27001)
- A schema change in the ERP raises the question: which target systems are affected?
- Lukas takes over maintenance of the EA model from Avolution and wants to migrate lineage information
- A business unit workshop is to clarify which department is responsible for which data

## Preconditions

- [ ] Lukas is logged in (UC-01) and has permission to create and edit entities
- [ ] The following exist in the metamodel (or are created as part of this UC, basic flow steps 1–3):
  - EntityType `data-object` (`isConnection=false`) with PropertyDefinitions: `dataClassification`, `personalDataCategories`, `dataOwner`, `description`
  - EntityType `data-flow` (`isConnection=true`) with PropertyDefinitions: `protocol`, `frequency`, `transformationDescription`
  - EntityType `carries-data` (`isConnection=true`) from `data-flow` to `data-object`
- [ ] At least two application components (ArchitectureEntities with EntityType `application-component`) already exist or are created in parallel

## Postconditions

### On Success

- At least one `data-object` entity with a stable integer ID exists and is filled with properties
- At least one `data-flow` entity connects two `application-component` entities and carries the data object through a `carries-data` connection ([ADR-010](../../adrs/ADR-010-n-connection-data-lineage.md))
- The lineage query (`queryLineage`, [REQ-062](../req/REQ-062-lineage-graph-api.md)) returns the complete path (sources and consumers)
- A data lineage viewpoint shows the graph visually
- Optional: GDPR catalog shows all data flows with `personalDataCategories ≠ empty`

### On Failure

- No data object or data flow persisted
- Error message with a concrete hint (validation error, missing permission)

## Basic Flow

*Default case: Lukas models the customer master data lineage in an existing instance.*

### Phase 1 – Extend metamodel (one-time)

1. **Lukas**: opens the metamodel configuration (UC-04)
2. **System**: shows existing EntityType definitions
3. **Lukas**: creates EntityType `data-object` (`isConnection=false`):
   - PropertyDefinition `dataClassification` (enum: `public | internal | confidential | restricted`; validationMode=mandatory; category=Governance)
   - PropertyDefinition `personalDataCategories` (varchar(500); validationMode=optional; category=GDPR)
   - PropertyDefinition `dataOwner` (varchar(255); validationMode=warning; category=Governance)
4. **Lukas**: creates EntityType `data-flow` (`isConnection=true`):
   - PropertyDefinition `protocol` (enum: `REST | SOAP | JDBC | FTP | Kafka | SFTP | other`; validationMode=warning; category=Technology)
   - PropertyDefinition `frequency` (enum: `realtime | hourly | daily | weekly | on-demand`; validationMode=optional; category=Technology)
   - PropertyDefinition `transformationDescription` (varchar(1000); validationMode=optional; category=Technology)
   - and EntityType `carries-data` (`isConnection=true`, from `data-flow` to `data-object`), and sets the three types in the lineage model of the instance; the TOGAF package brings the types and fills the lineage model on import
5. **Lukas**: creates a lineage viewpoint (notation: `archimate3`; `allowedEntityTypes: [application-component, data-object]`; `allowedConnectionTypes: [data-flow]`) with matching NotationMappings and default sizes

### Phase 2 – Create data objects

6. **Lukas**: creates ArchitectureEntity `Customer Master` (entityTypeId=`data-object`):
   - `dataClassification`: `confidential`
   - `personalDataCategories`: `Name, Address, Email, Customer Number`
   - `dataOwner`: `CRM team`
   - → System assigns integer ID, e.g., **42**
7. **Lukas**: creates ArchitectureEntity `Order Item` (entityTypeId=`data-object`):
   - `dataClassification`: `internal`
   - → System assigns integer ID, e.g., **43**

### Phase 3 – Model data flows

8. **Lukas**: creates DataFlow connection: `SAP ERP → Data Warehouse` (entityTypeId=`data-flow`):
   - `protocol`: `JDBC`
   - `frequency`: `daily`
   - carries 42 and 43, each through a `carries-data` connection
   - → System assigns integer ID, e.g., **101**
9. **Lukas**: creates DataFlow connection: `Data Warehouse → BI Tool` (entityTypeId=`data-flow`):
   - `protocol`: `REST`
   - `frequency`: `on-demand`
   - carries 42 through a `carries-data` connection
   - → System assigns integer ID, e.g., **102**

### Phase 4 – Query lineage

10. **Lukas**: queries the lineage of 42 in both directions
11. **System**: walks the data flows that carry 42 and returns the systems SAP ERP (origin), Data Warehouse and BI Tool (sink) with their depth, the data flows between them and the path
12. **Lukas**: opens the page "Data lineage"; the graph shows SAP ERP → Data Warehouse → BI Tool with `Customer Master` annotations on the edges
13. **System**: names each data flow by its carried data objects and marks origin, sink and cycles by text

## Alternative Flows

### A1 – Upstream lineage (origin of a data object)

- **Step 10alt**: Lukas queries `direction=upstream` for a data object in the data warehouse
- **System**: traverses backwards along `targetEntityId` of the DataFlows; returns all source systems

### A2 – Impact analysis: schema change

- **Step 10alt**: Lukas queries the lineage of 42 with the direction `impact`
- **System**: returns all systems that consume `Customer Master` directly or transitively; these are potentially affected by a schema change

### A3 – GDPR record of processing activities (side flow)

- After step 9: Lukas opens a catalog (UC-06) with filter `entityTypeId=data-flow` AND `personalDataCategories ≠ empty`
- **System**: lists all data flows with personal data; Lukas exports it as CSV for the data protection officer ([US-181](../user-stories/US-181-export-catalog-csv.md))
- Optional (future): dashboard (UC-07) with `PropertyAggregation` on `data-flow`, grouped by `dataClassification`

### A4 – Import existing Avolution lineage

- **Step 1alt**: Lukas imports a metamodel configuration file (REQ-033) that already contains `data-object` and `data-flow` as EntityTypes
- **Step 6alt**: Lukas imports entities via CSV upload (future; no REQ yet); alternatively manual creation

## Exception Flows

### E1 – EntityType `data-flow` already exists (built-in conflict)

- **Step 4**: Lukas tries to create `data-flow`; the name collides with an existing custom type
- **System**: shows conflict warning with diff (REQ-033); Lukas chooses: rename or use the existing type

### E2 – The lineage model is incomplete

- **Step 10**: no type is set for data object, data flow or carries-data
- **System**: returns no lineage and says that the lineage model is incomplete; a metamodel administrator completes it

### E3 – Lineage query yields a cyclic graph

- **Step 10**: Data flows form a cycle (A→B→C→A)
- **System**: detects the cycle during traversal (depth 1 to 100, 50 by default), visits every node once and returns the complete graph with `cycleDetected`

### E4 – No DataFlow references the DataObject

- **Step 10**: no `carries-data` connection ends at the data object
- **System**: returns an empty result; the page says "No lineage for this entity"

### E5 – The result is too large

- **Step 11**: the walk reaches more than 5,000 nodes or 10,000 edges
- **System**: returns the result up to the limit and says that it is incomplete

## Data Flow

```text
Lukas (SH-02)
  │
  ├──[Step 3–5]──► MetamodelConfiguration: EntityTypeDefinition(data-object, data-flow), Viewpoint
  ├──[Step 6–7]──► ArchitectureEntity(data-object): id=42 (Customer Master), id=43 (Order Item)
  ├──[Step 8–9]──► ArchitectureEntity(data-flow): id=101, id=102 and their carries-data connections
  └──[Step 10]──► Lineage API: traverses DataFlow graph → returns path
```

## Involved Business Objects

| BO | Role in this UC |
|---|---|
| [ArchitectureEntity](../../business-objects/entity.md) | DataObjects (data-object) + DataFlows (data-flow) as entity instances |
| [MetamodelConfiguration](../../business-objects/metamodel-configuration.md) | Defines EntityTypes data-object and data-flow with PropertyDefinitions |
| [Viewpoint](../../business-objects/viewpoint.md) | Lineage viewpoint with NotationMappings for data-object and data-flow |
| [Catalog](../../business-objects/catalog.md) | GDPR filter view on data-flow entities (A3) |

## Acceptance Criteria

**AC1** (data object with stable ID):

- Given: Lukas creates `Customer Master` (data-object)
- When: entity saved
- Then: System assigns integer ID ≥ 1; this ID is immutable; `entityTypeId=data-object` is set

**AC2** (DataFlow carries DataObject):

- Given: DataObject with ID 42 exists
- When: Lukas creates a DataFlow and a `carries-data` connection from it to 42
- Then: the lineage query for ID 42 returns this DataFlow

**AC3** (downstream lineage end-to-end):

- Given: chain SAP ERP →(101)→ DWH →(102)→ BI Tool; both DataFlows carry 42
- When: the lineage of 42 is queried downstream
- Then: Response contains SAP ERP, DWH and BI Tool in the correct order; no system is missing

**AC4** (upstream lineage):

- Given: same chain as AC3
- When: lineage query from BI Tool backwards for ID 42
- Then: SAP ERP and DWH appear as sources

**AC5** (cycle detection):

- Given: data flows A→B, B→C, C→A (cycle) with DataObject 42
- When: lineage query
- Then: Response contains `cycleDetected=true`; no infinite loop

**AC6** (GDPR filter via catalog):

- Given: DataFlow with `personalDataCategories="Name,Address"` and DataFlow without personalDataCategories
- When: Lukas opens catalog with filter `entityTypeId=data-flow` AND `personalDataCategories ≠ empty`
- Then: Only the first DataFlow appears; the second does not

## Out of Scope

- **Column-level lineage** (field-to-field mapping between schemas): too granular for v1.0; extension point for future versions
- **Automatic schema synchronization** from production databases (no pull connector in v1.0)
- **Automatic lineage detection** from code or SQL queries
- **Avolution XMI/ArchiMate import** for lineage data: separate feature (A4 as manual fallback)
- **GDPR Art. 30 report as a generated document**: basis is laid here (AC6), report generation is a separate UC

## Concept References

| Concept Chapter | Relevance |
|---|---|
| §6 Core Entity Types | data-object and data-flow as extension to built-in types |
| §13 Business–Technology Linking | Lineage connects business terms (DataObject) with technical systems |
| §14 Extensibility | data-object / data-flow as custom EntityTypes |
| §15 Schema Evolution | Schema changes → impact analysis (A2) |
| §20 GRC/GDPR/ISMS | `personalDataCategories` + catalog as basis for Art. 30 |

## Implementation Notes

- The lineage query walks the `carries-data` connections and data flows ([REQ-062](../req/REQ-062-lineage-graph-api.md)); the property `carriedDataObjectIds` of the first draft was dropped with [ADR-010](../../adrs/ADR-010-n-connection-data-lineage.md) (option B)

## Realizing Components

- Change `us-065-lineage-model-and-query` (S18, 2026-11-28): TOGAF starter package 1.5.0 with "Data Flow", "Carries Data" and the data properties, the lineage model setting, the depth rule for connections of connections and `POST /views/lineage/query` (AC1 to AC5; AC6 by the catalog filters). The data flow carries its data objects through "Carries Data" (the n-connection of ADR-010), not through the property `carriedDataObjectIds`. The lineage page follows in `us-066-lineage-view`.
- Change `us-066-lineage-view` (S18, 2026-11-28): the page SCR-023 "Data lineage", the entity details modal SCR-012 with its tabs "Connections", "Diagrams" and "Lineage", the n-connection indicator and the connection panel of the canvas (SCR-021). Open: the web portal, "Open in diagram" and the CSV export.

- REQ: [REQ-061](../req/REQ-061-n-connection-carries-data.md) to [REQ-065](../req/REQ-065-n-connection-catalog-join.md)
- US: [US-064](../user-stories/US-064-carries-data-connection.md) to [US-068](../user-stories/US-068-gdpr-catalog-filter.md)

## Open Questions

- [ ] Should the lineage API also traverse transitively through `data-object`-to-`data-object` transformations (e.g., if a DataObject is derived from several others), or only system-to-system paths?
- [ ] How are Avolution data models (XMI/ArchiMate) mapped to `data-object`/`data-flow` EntityTypes? Import mapping must be defined (concept §13).
- [ ] Does `data-flow` need an additional property `transformationRule` for column-level lineage as preparation for v2.0?

## Notes

The difference to a static lineage diagram (as in Avolution) is fundamental: In OEA, lineage is **queryable**, not just visualizable. The combination of stable integer IDs (entity.md), typed connections (isConnection=true in metamodel-configuration.md) and the lineage query makes lineage a first-class feature.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-26 | Requirements Engineer | Initial draft; data lineage as traversable graph; lineage API; GDPR side flow; cycle detection |
| 0.2.0 | 2026-11-28 | Change us-065-lineage-model-and-query | Realizing components: lineage model and query |
| 0.3.0 | 2026-11-28 | Change us-066-lineage-view | Realizing components: lineage page, entity details, indicator and panel |
| 0.4.0 | 2026-12-30 | Change us-181-catalog-csv-export | A3: the CSV export of the catalog (US-181, completes US-068) |
| 0.4.0 | 2026-12-31 | Comparison with the specifications | Flow, exceptions and criteria aligned with ADR-010 (`carries-data` instead of `carriedDataObjectIds`) and the specifications `lineage/*`; E2 and E5 |
