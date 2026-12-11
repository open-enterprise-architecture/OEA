# Design

## Context

- **Owner decisions.** 2026-12-07: continuum building blocks (ABB, SBB, pattern, reference architecture) are entities of metatypes of a shipped continuum package; refinement, realization and conformance are connection types, so catalogs, history, permissions, diagrams and solutions apply to them (ADR-002, one repository with scope marking); SCR-034 is the library view. 2026-12-10: the package of S20 holds types only (no building block entities); the origin marking with write protection is built now and filled by the content import of S21 (change 5b); the notice of a prohibited SBB appears in SCR-012, the catalog and SCR-051, not on diagram shapes (change 5b); US-111 AC3 (TRM categories) belongs to S21. Answers to the check of the cut (2026-12-10): SCR-034 gets a form "New building block" (UC-17 step 3); offering ABBs in the refinement dropdown that would close a cycle is acceptable as long as the server rejects them; names are not unique per continuum level; an ABB refines at most one ABB.
- **Packages.** Shipped packages live in `packages/*.json` (`classpath:packages/`, `StarterPackages`), are imported with the rules of `metamodel/package-import` (scope `imported`, origin, labels, viewpoints, conflicts) and listed on SCR-030. Instance settings that say which metatype plays which part already exist twice: the organization model (`metamodel/organization-model`) and the lineage model (`lineage/lineage-model`, `LineageModels`, V54). Both are set by `metamodel:write` with `If-Match`, read by `entity:read` or `metamodel:write`, filled by a package section only where unset, unset when a named metatype is deleted, and shown in a section of SCR-030.
- **Write paths.** Entities and connections of the repository are written by `EntityBatch` (the batch, `createConnection`, the diagram save `saveDiagramView`), restored by `EntityUndeletion` (`restoreDeletedEntity`, the batch upsert with `entity:restore`) and `EntityRestore` (version and partial restore), and captured in solutions by `SolutionDeltas`. Field checks of one entity run in `EntityValidator` on all of these paths. A delta `new` of a solution is an element only; solutions create no connections.
- **No entity form.** The client writes entities on the diagram canvas and its details panel (`saveDiagramView`), in solution dialogs and through the batch; there is no generic create or edit form for an entity.
- **Contract.** `/admin/continuum` (`getContinuumConfig`, `updateContinuumConfig`, SCR-034) and `/admin/continuum/import` (`importContinuumPackage`, SCR-035) are `x-oea-status: planned`; the first pair configures "continuum levels" as a structure of their own.
- **Business objects.** `architecture-building-block.md` and `solution-building-block.md` describe the building blocks as objects with their own attributes, `scope` and `sourcePackage`; with the owner decision they become entities, their attributes property definitions and their relations connection types.

## Goals / Non-Goals

**Goals:** the continuum package (types only), the continuum model, the refinement and industry rules on every write path, and the library SCR-034 with the form "New building block" (US-107 AC1–AC3, US-108 AC1).

**Non-Goals:**

- the prohibited notice, the warning for an SBB without ABB, the origin marking, the write protection and the badge: change 5b `us-108-sbb-governance-protection`;
- patterns and reference architectures: change 6; the coverage analysis: change 7; the content import (TOGAF TRM and other building block entities) and TRM categories: S21 (UC-18, UC-19);
- editing or deleting building blocks on SCR-034 (D9); a tree view of the refinement hierarchy;
- the governance warnings of the business objects on use (ABB BR-04, BR-05, SBB BR-01, BR-02): they concern the assignment to landscape entities (UC-17 "Out of Scope", 5b and later);
- uniqueness of names per continuum level (REQ-107): not enforced (owner decision 2026-12-10, D5).

## Decisions

### D1 – The continuum package `oea-starter-continuum` 1.0.0

A shipped package like the three starter packages, importable alone or next to them, with stable IDs (UUID v5 as the other packages):

| Element | Content |
|---|---|
| Property category | "Continuum" |
| "Continuum Level" | enum `foundation`, `common-systems`, `industry`, `organization` |
| "Industry" | string, at most 100 characters |
| "Maturity Level" | enum `experimental`, `emerging`, `established`, `industry-standard` |
| "ABB Governance Status" | enum `proposed`, `approved`, `deprecated` (ABB lifecycle of the BO) |
| "SBB Governance Status" | enum `approved`, `acceptable`, `deprecated`, `prohibited` |
| "Specifications" | text, at most 10000 characters |
| "Vendor" | string, at most 255 characters |
| "Product Version" | string, at most 100 characters ("Version" is a common organization property name, see `metamodel/property-mappings`) |
| "Evaluation Notes" | text, at most 3000 characters |
| "Architecture Building Block" (ABB) | element; mandatory Continuum Level, Maturity Level, ABB Governance Status; optional Industry, Specifications |
| "Solution Building Block" (SBB) | element; mandatory Continuum Level, Maturity Level, SBB Governance Status; optional Vendor, Product Version, Evaluation Notes |
| "Refines" (RF) | connection ABB → ABB |
| "Implements" (IM) | connection SBB → ABB (the "realization" of the owner decision; the name follows the BO relation `implements`) |
| "Instance Of" (IO) | connection from any metatype (empty source list) → SBB |
| "Conforms To" (CT) | connection from any metatype (empty source list) → ABB |
| Viewpoint "Enterprise Continuum" | `archimate3`; ABB and SBB as `generic:Box` with distinct visual hints, "Refines" as `archimate:Specialization`, "Implements" as `archimate:Realization` |
| `continuumModel` | all parts of D2 |
| Labels | en and de for metatypes, category, properties and enum values |

- **Types only** (owner decision 2026-12-10): no building block entity. A package entity section is S21.
- **Two governance properties:** the BO gives ABBs and SBBs different value sets; one shared property would offer "prohibited" for an ABB. The names differ because property names are unique in the instance.
- **"Instance Of" and "Conforms To" with an open source list:** the landscape metatypes belong to other packages, and a package may only name its own or built-in metatypes. They are not in the viewpoint "Enterprise Continuum", whose diagrams show only building blocks; an organization adds them to its own viewpoints, and the batch writes them. Assigning building blocks to landscape entities is not a flow of this change (UC-17 "Out of Scope").
- **The viewpoint** is a type-level element of the package, needed so that building blocks can be drawn and created on diagrams (D6).
- **The description** of a building block is the entity description (at most 2000 characters); the BO's 5000 is realigned.

### D2 – Continuum model setting

An instance setting `continuum_model` (one row with a version, migration V66), served by `io.oea.app.metamodel.ContinuumModels` on the pattern of `LineageModels`. Each part may be unset:

| Part | Kind |
|---|---|
| `abb`, `sbb` | element metatype; not the same |
| `refines`, `implements`, `instanceOf`, `conformsTo` | connection metatype |
| `continuumLevel` | enum property definition |
| `industryLevel` | an enum value of `continuumLevel` |
| `industry` | property definition of type `string` or `text` |
| `governanceStatus` | enum property definition (the SBB governance status) |
| `prohibitedStatus` | an enum value of `governanceStatus` |

- **Operations:** `getContinuumModel` (`GET /metamodel/continuum-model`, `entity:read` or `metamodel:write`, `ETag`) and `updateContinuumModel` (`PUT`, `metamodel:write`, `If-Match` required: 428 without, 412 when stale; 403 `metamodel-locked` in `import-only`). A part of the wrong kind, a value part whose property part is unset or that is not a value of it, and `abb` equal to `sbb` give 422 `validation-failed` naming the part. A change raises the version and audits `metamodel.continuum-model-updated` with the changed parts; an unchanged write keeps the version and audits nothing.
- **Deletions:** a deleted metatype unsets its part; a deleted property definition unsets its part and its value part; a deleted enum value unsets its value part. No audit event for these (as the lineage model).
- **Why a setting and not the package IDs:** the same reason as the lineage model; an organization may play the parts with its own or extended types, and the parts of change 5b, 6 and 7 read the same setting. `governanceStatus` and `prohibitedStatus` are set now so that the package and the setting change once; this change uses `governanceStatus` for the library cards, change 5b `prohibitedStatus` for the notice.
- **Subtypes:** a part that names a metatype also covers its subtypes, as everywhere else.

### D3 – Package section `continuumModel`

A package MAY name its own metatypes, property definitions and enum values per part. A part outside the package or of the wrong kind gives 422 naming `/continuumModel/<part>`, and nothing is stored. The import fills only unset parts, lists them as `continuumModelFilled` in the import result and audits each filling as `metamodel.continuum-model-updated` with the cause `package-import`. A value part is filled only when its property part names, after the import, the property the value belongs to; otherwise it stays unset and is not listed.

### D4 – Rules on the write paths

`io.oea.app.continuum.ContinuumRules` reads the continuum model; a rule whose parts are unset does not apply.

| Rule | Code | Where |
|---|---|---|
| A connection of `refines` (or a subtype) whose target reaches its source along active `refines` connections closes a cycle; a connection from an entity to itself is the cycle "A → A" | `REFINEMENT_CYCLE` on the connection, the message naming the cycle by entity names: "Cycle detected: A → B → A" | `EntityBatch` (batch, `createConnection`, diagram save, `createContinuumBuildingBlock`), `EntityUndeletion` |
| An entity is the source of at most one active `refines` connection (BO cardinality n:0..1, owner decision 2026-12-10) | `REFINEMENT_NOT_UNIQUE` naming the refined entity | as above |
| An entity of `abb` (or a subtype) whose `continuumLevel` value is `industryLevel` needs a value of `industry` | `INDUSTRY_REQUIRED` on `properties[<industry name>]` | `EntityValidator`, so on every entity write: batch, diagram save (also for a new entity, which a missing mandatory property does not block), version and partial restore, solution deltas `new` and `modified` |

- **Single chain:** with at most one refined ABB per entity, the refinement from any ABB is a chain, so the cycle check walks one chain from the target and stops at the source (cycle) or at its end; the walk is bounded by the number of ABBs. The message names at most 20 entities of the cycle and ends with "…" when the cycle is longer.
- **Order in a batch:** items are checked in the order they are written, against the state including the earlier items of the same batch; with `atomic: true` one failing item rejects the batch (422 naming the item), with `atomic: false` the item fails and the others are written, as for every item error.
- **Diagram save:** a rejected new connection answers 422 `DiagramViewProblem` naming `newConnections[i]` with the code; nothing of the save is written.
- **`createConnection`:** 422 `validation-failed` with the code on the target.
- **Restore of a deleted entity:** a `refines` connection that would close a cycle or give its source a second refinement stays deleted and is named with the reason `refinement-cycle` or `refinement-not-unique` (as `endpoint-deleted`); restoring such a connection alone gives 422 with the code.
- **Industry rule as an error, not a necessity:** US-107 AC3 asks for 422 on save; a necessity would let the canvas create the entity incomplete. The rule applies to the state after the write, so removing the industry of an ABB on the industry level is rejected as well. Existing ABBs that violate the rule when the model is set later are not marked; the rule applies at their next write.
- **Version restores:** a restore whose result would violate the industry rule is rejected with 422 `INDUSTRY_REQUIRED`, also when the preview had no warning; endpoints of a connection never change, so the refinement rules do not apply.
- **Solutions:** deltas check the industry rule through `EntityValidator`; they create no connections, so the refinement rules have no solution path. The go-live writes values only through the checked deltas.
- **SBB rules:** none in this change; the warning for an SBB without ABB and the prohibited notice are change 5b.

### D5 – Library operation `listContinuumBuildingBlocks`

`GET /continuum/building-blocks`, `entity:read`, tag "Enterprise Continuum", read-only, the current state of the repository only.

| Parameter | Values |
|---|---|
| `kind` | `abb` or `sbb`; without it both |
| `level` | the ID of an enum value of `continuumLevel`, or `none` for entities without a readable level; 422 naming `level` when `continuumLevel` is unset or the ID is not one of its values |
| `q` | 0–100 characters, case-insensitive part of the name; 101 → 400 |
| `pageSize`, `cursor` | 1–200, default 50; 0 and 201 → 400; a foreign cursor → 400 |

- **Items** sorted by name, then ID; active entities of `abb` or `sbb` and their subtypes; per item `entityId`, `name`, `metatype` (summary), `kind`, `level` (enum value ID and value, or null) with `levelRestricted`, for an SBB `governanceStatus` with `governanceStatusRestricted`, for an ABB `refines` (ID and name of the refined ABB, or null), for an SBB `implements` (at most 20 ABBs by name) and `implementsCount`.
- **Visibility (REQ-160, REQ-127):** values are read with the reader's principal; a level the reader may not read is null with `levelRestricted` true and counts as `none` for the filter, as the catalog filters treat unreadable values as empty; the same for the governance status. Reads through an override role are audited as `property-override-access` with the channel `continuum-library`; nothing else is audited.
- **Incomplete model:** with `abb` and `sbb` unset the answer is an empty page; with `kind=abb` and `abb` unset as well.
- **Names (owner decision 2026-12-10):** REQ-107 asks for unique names per level; entity names are not unique in OEA (two "Identity Provider" ABBs on different levels and versions are legitimate), so the library shows duplicates side by side and the rule is not enforced.

### D6 – SCR-034 "Enterprise Continuum"

`frontend/src/features/continuum/pages/ContinuumLibraryPage.vue`, route `/continuum`, menu entry "Enterprise Continuum" in the app header for holders of `entity:read`:

- **Columns:** one per enum value of `continuumLevel` in enum order with its label, then "No level"; each loads its first page of 50 with `level` and further pages with "Load more".
- **Cards:** the name as `EntityName` with "Show details" (SCR-012), the kind "ABB" or "SBB", for an ABB "Refines <name>", for an SBB "Implements <names>" with "+n" beyond 20 and the governance status; "Restricted" for an unreadable value.
- **Filters:** kind (all, ABB, SBB) and name (at most 100 characters), kept in the URL with the query.
- **States:** "The continuum model is incomplete" when `abb` and `sbb` or `continuumLevel` are unset, with a link to SCR-030 for holders of `metamodel:write`; "No building blocks yet." with "New building block" for holders of `entity:write` without any; loading and error.
- **Actions:** "New building block" (D9) for holders of `entity:write` while the model is complete; no edit or delete action on the page. Building blocks are entities and are edited and deleted where every entity is (diagram canvas and details panel, batch, solutions), so the rules of D4, the history, the permissions and the audit apply unchanged. SCR-012 shows refinements and realizations in its tab "Connections" (Refines, Implements in both directions), which covers "implementedBy" of UC-17 step 10.

### D7 – Planned continuum operations

- `getContinuumConfig` and `updateContinuumConfig` are removed: the levels are the enum values of the continuum level property, set by the package and read through `getMetatype` and the property definitions; a separate level structure would compete with them.
- `importContinuumPackage` stays planned: S21 (UC-18) decides whether content packages use `/admin/continuum/import` or the metamodel package import.
- The tag "Enterprise Continuum" names SCR-034 as implemented.

### D8 – SCR-030 section "Continuum model"

As the section "Lineage model": per part a select (element types, connection types, enum properties, string and text properties, the values of the chosen property), read by everyone who reads the metamodel, saved with `metamodel:write` and the version; a value select is cleared when its property changes; the notice "Changed by someone else meanwhile" with "Reload" on 412 (ADR-052).

### D9 – Form "New building block" and `createContinuumBuildingBlock`

Owner decision 2026-12-10: SCR-034 gets the form of UC-17 step 3. It creates; it does not edit.

- **Operation:** `POST /continuum/building-blocks`, `entity:write` (with the conditions of the batch for restricted properties: a `role-restricted` value needs one of its write roles, 403 otherwise), tag "Enterprise Continuum". Body `ContinuumBuildingBlockCreate`: `kind` (`abb` or `sbb`), `name`, `description`, `properties` (`PropertyWriteValue`, at most 50), for an ABB `refinesId` (an entity ID or null), for an SBB `implementsIds` (0–50 distinct entity IDs). The metatype is the `abb` or `sbb` part of the continuum model, not a subtype. Answer 201 `ContinuumBuildingBlockCreated` with `entityId`, `version` and the IDs of the created connections.
- **One transaction through `EntityBatch`:** the operation builds one atomic batch of the entity and its connections (the connection metatypes `refines` and `implements` of the model, endpoints by ID) and runs it with the checks of the batch: name 1–255 characters and not blank, description at most 2000, values against their definitions, every mandatory property (`MANDATORY_MISSING`), the connection endpoints (`TARGET_NOT_ALLOWED`, `TARGET_NOT_FOUND` for a deleted or unknown ABB) and the rules of D4 (`INDUSTRY_REQUIRED`; a new ABB has no incoming refinement, so `REFINEMENT_CYCLE` cannot occur, and `REFINEMENT_NOT_UNIQUE` cannot either with one `refinesId`). Audit as the batch: `entity.created` for the entity and each connection with one batch ID. Nothing is stored when one check fails.
- **Errors:** 422 `validation-failed` with `errors[].field` mapped to the form: `name`, `description`, `properties[<propertyDefId>]`, `refinesId`, `implementsIds[i]`; 422 naming `kind` when its part (or the connection part a non-empty `refinesId` or `implementsIds` needs) is unset; `refinesId` with `kind=sbb` or `implementsIds` with `kind=abb` → 422 naming the field; 400 for a body against the schema (unknown member, more than 50 implemented ABBs or properties, duplicate IDs); 403 without `entity:write`.
- **Dialog:** "New building block" on SCR-034 with the kind (ABB, SBB), name, description, the mapped properties of the metatype in their order with `PropertyInput` (Continuum Level, Industry, Maturity Level, the governance status, Specifications; for an SBB Vendor, Product Version, Evaluation Notes), for an ABB "Refines" (one ABB, searched by name with `listContinuumBuildingBlocks?kind=abb&q=`), for an SBB "Implements" (up to 50 ABBs, the same search). "Industry" is marked required while the level is "industry". The dialog keeps its input on a 422 and shows each error at its field. After success the card appears in its column and SCR-012 can be opened from it.
- **Dropdown of the refined ABB:** offers every active ABB (owner decision 2026-12-10: acceptable as long as the server rejects a cycle). For a new ABB no choice closes a cycle, so no filter is needed.
- **Editing:** stays where every entity is edited (diagram canvas and its details panel, batch, solutions). An edit form would need an update path by entity ID with optimistic locking and connection replacement, which OEA has only on the canvas; it is not part of this change.
- **Size:** the operation reuses the batch, and the dialog reuses `PropertyInput` and the library search, so the form stays in 5a; 5b is unchanged.

## Data Model

- **`docs/data-model.puml`:** the table `continuum_model` (one row: the eleven part columns as nullable references to `metatypes`, `property_definitions` and `enum_values` with `ON DELETE SET NULL`, `version`), as `lineage_model`.
- **`business-objects/architecture-building-block.md`, `solution-building-block.md`:** a note that the building blocks are realized as entities of the metatypes of `oea-starter-continuum` (D1), the attributes as its property definitions, `refines`, `implementedBy`, `instantiatedAs` and `conformingEntities` as its connection types, and `scope`, `sourcePackage` as the origin marking of change 5b.

## API Changes (delta to `api/openapi.yaml`)

- New: `getContinuumModel`, `updateContinuumModel` (`/metamodel/continuum-model`, tag "Metamodel"), `listContinuumBuildingBlocks` and `createContinuumBuildingBlock` (`/continuum/building-blocks`, tag "Enterprise Continuum"); schemas `ContinuumBuildingBlockCreate`, `ContinuumBuildingBlockCreated`, `ContinuumModel` with `ContinuumModelMetatypePart`, `ContinuumModelPropertyPart`, `ContinuumModelValuePart`, `ContinuumModelWrite`, `ContinuumBuildingBlock`, `ContinuumBuildingBlockPage`.
- Changed: the package schema gains `continuumModel` (`additionalProperties: false`), the import result `continuumModelFilled`; the descriptions of `batchWriteEntities`, `createConnection`, `saveDiagramView` and `restoreDeletedEntity` name `REFINEMENT_CYCLE`, `REFINEMENT_NOT_UNIQUE` and `INDUSTRY_REQUIRED` and the restore reasons `refinement-cycle` and `refinement-not-unique`.
- Removed: `getContinuumConfig`, `updateContinuumConfig`.

## Security

- **Authorization:** `getContinuumModel` and `listContinuumBuildingBlocks` need `entity:read` (the model also `metamodel:write`); `updateContinuumModel` needs `metamodel:write` and is refused in `import-only`; `createContinuumBuildingBlock` needs `entity:write` and the write roles of restricted properties, as the batch. The rules add no permission: every write path keeps its own (`entity:write`, `entity:restore`, `solution:write`). `check_openapi_authorization.py` and its test cover the new operations.
- **Audit:** `entity.created` for a created building block and its connections with one batch ID; `metamodel.continuum-model-updated` for every change of the setting, by an administrator or by a package import (with the cause `package-import`); rejected writes of the rules write nothing; library reads are not audited except override reads (`property-override-access`, channel `continuum-library`).
- **Visibility:** the library never sends a value the reader may not read (restricted level and governance status); the filter by level treats them as empty, so the column of a card does not reveal the value. Names of entities and connections are not restricted, as in catalogs, so the cycle message reveals nothing new.
- **Input limits:** creation: name 1–255 characters and not blank, description at most 2000, at most 50 property values, 0–50 distinct implemented ABBs, the request size limit; `q` 0–100 characters; `pageSize` 1–200; `level` an enum value of the continuum level or `none`; the package property limits (Industry 100, Specifications 10000, Vendor 255, Product Version 100, Evaluation Notes 3000); the continuum model body is checked against the schema (`additionalProperties: false`, UUIDs) under the request size limit. The cycle walk is linear and bounded by the number of ABBs; the cycle message names at most 20 entities.
- **Optimistic locking:** `updateContinuumModel` with `If-Match` (ADR-052).

## Risks / Trade-offs

- **Creation only:** the form creates; editing a building block needs the diagram canvas or the batch. An edit form can be added later with an update path by entity ID.
- **Rules depend on the setting:** an instance without the continuum package or with unset parts has no refinement or industry rule; this is the behavior of the lineage model and lets organizations use their own types.
- **Cycle check under concurrency:** two transactions that each add one half of a cycle could both pass. The check takes the same advisory lock on the refinement graph in both write paths (as the hierarchy lock of `EntityHierarchy`), so they run one after the other.
- **Two changes for one sprint item:** 5a gives building blocks without governance notices and without protection; 5b follows directly.
