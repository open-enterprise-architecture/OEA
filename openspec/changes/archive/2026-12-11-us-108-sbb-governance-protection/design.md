# Design

## Context

- **Owner decisions.** 2026-12-10: the origin marking ("imported from package X") with write protection (422) and badge is built now and filled by the content import of S21; US-111 AC3 (TRM categories) belongs to S21; entities that are an instance of a prohibited SBB show "Product in use is prohibited – migration required" in SCR-012, as a marker in the catalog and in SCR-051, not on diagram shapes. 2026-12-11: an ABB may refine any number of ABBs, replacing "an ABB refines at most one ABB" of 5a (`REFINEMENT_NOT_UNIQUE` dropped, the cycle rule stays, the form offers a multiple selection with a technical limit of 50); the write protection covers the imported building block itself (name, properties, deletion and the connections imported with it) while own connections from or to it stay allowed; the warning for an SBB without ABB appears in the form "New building block", in SCR-012 and as a marker in SCR-034. Answers to the check of the cut (2026-12-11): imported entities are handled like the other metamodel content under ADR-049 and ADR-002 – package content stays read-only, organization additions stay writable: the values of organization-own properties (mapping scope `organization`) of an imported entity stay writable with `entity:write`, which refines US-111 AC2 (delete hidden, editing limited to organization properties); the documentation of an imported entity stays writable with `entity:write`.
- **Predecessor 5a** (`openspec/changes/archive/2026-12-11-us-107-continuum-building-blocks/`): building blocks are entities of the metatypes of `oea-starter-continuum`; the continuum model (`ContinuumModels`, V66) names the parts `abb`, `sbb`, `refines`, `implements`, `instanceOf`, `conformsTo`, `continuumLevel`, `industryLevel`, `industry`, `governanceStatus` and `prohibitedStatus`; a rule whose parts are unset does not apply; `ContinuumRules` (in `io.oea.app.entity` to avoid a package cycle, ADR-028) checks refinements in `EntityBatch` and `EntityUndeletion`; `ContinuumLibrary` lists and creates building blocks.
- **A cross-cutting precedent.** `EntityBlocks` (us-153-open-issues) rejects writes of entities with open issues on every write path (`EntityBatch`, `EntityDeletions`, `EntityHierarchy`, `EntityRestore`, `SolutionDeltas`) and marks catalog rows (`CatalogRow.openIssues`) through `CatalogQueryMapping`, which the catalog, the portal catalog and the dashboard table widgets share. The protection and the catalog marker of this change follow it.
- **Reads.** `EntityViews.details` serves `getEntityDetails` (SCR-012) and `getPortalEntityDetail` (SCR-051, `Reach.PORTAL`) with the schema `EntityDetails`, values read with the reader's `PropertyAccess.Snapshot` (REQ-160, REQ-127) and override reads audited per channel. Entities themselves are not restricted: every active entity is readable with `entity:read` or `portal:read`; only values are.
- **Edit and delete actions in the client.** Entities are edited on the canvas (SCR-021: inline rename, details panel, parent changes, "Delete from repository"), restored on the history page (SCR-026) and in the catalog and "Deleted entities" (SCR-068), and moved in the navigation tree. SCR-012 and SCR-034 have no edit or delete action (5a D6).
- **Origin of metamodel content.** Metatypes, property categories and definitions carry `scope` and `source_package_id`, `source_package_version` (V5), exposed as `SourcePackage {packageId, version}`. Entities have no origin yet.

## Goals / Non-Goals

**Goals:** the prohibited notice (US-108 AC2), the warning for an SBB without ABB (US-108 AC3), the origin marking with write protection and badge (US-111 AC1, AC2), and multiple refinement (owner decision 2026-12-11).

**Non-Goals:**

- the content import that sets the origin marking, and TRM categories (US-111 AC3): S21 (UC-18, UC-19);
- a "fork" ("Adopt as own copy", ADR-002) of an imported building block;
- the blocking warning on creating an entity that uses a prohibited SBB (UC-17 BR-03) and the governance warnings of the business objects on assignment (ABB BR-04, BR-05, SBB BR-01, BR-02): UC-17 "Out of Scope", later;
- the notice on diagram shapes (owner decision 2026-12-10), in the state of a solution (`getSolutionEntityDetails`) and in the canvas details panel; the warning for an SBB without ABB in SCR-051;
- a catalog column or filter for the origin or the notice; the badge in catalog rows and in the navigation tree;
- the deletion warning for an ABB with dependent SBBs (UC-17 E2).

## Decisions

### D1 – Prohibited notice

An entity **uses a prohibited product** when it is active and the source of an active connection of the `instanceOf` metatype of the continuum model (or a subtype) whose target is active and has the value `prohibitedStatus` of the property `governanceStatus`. The parts `instanceOf`, `governanceStatus` and `prohibitedStatus` must be set; otherwise no entity uses a prohibited product. The target's metatype is not checked: the connection constraints of "Instance Of" already require an SBB, and the governance status property belongs to the SBB.

- **Computed on read, no job:** the notice is derived when an entity or a catalog page is read, so a status change shows at once and nothing is stored or audited (REQ-108's "asynchronous job" is not needed).
- **`EntityDetails`** (SCR-012, SCR-051) gains `prohibitedProducts` (the prohibited targets as `EntityEnd` – ID, name, metatype –, sorted by name ignoring case, then ID, at most 20) and `prohibitedProductCount` (all of them). Both are empty and 0 for a connection and for a deleted entity.
- **`CatalogRow`** gains `prohibitedProductInUse` (boolean), computed in `CatalogQueryMapping` for the rows of the page, so the catalog (SCR-020), the portal catalog (SCR-050) and the dashboard table widgets answer alike; join results carry no marker. The marker is shown by `CatalogTable` (SCR-020, SCR-050) next to the open issue marker.
- **Component:** `io.oea.app.entity.ContinuumNotices` (beside `ContinuumRules`, for the same package reason) with `prohibited(principal, entityIds)` answering the readable prohibited targets per entity in one query for a page, and `withoutAbbReference(entityIds)` (D3).
- **Text:** "Product in use is prohibited – migration required" (de: "Eingesetztes Produkt ist verboten – Migration erforderlich"), followed in SCR-012 and SCR-051 by the names of the products as `EntityName` (SCR-051: links to the portal view) and "+n" beyond 20; the catalog marker is an icon with this text as label and tooltip.
- **Not on diagram shapes** (owner decision 2026-12-10), not in the canvas details panel and not in the state of a solution.

### D2 – Visibility of the notice

The notice must not reveal a value or an entity the reader may not see:

- **Values:** a target counts only when the reader may read its governance status value without an override role (`snapshot.readableFor` and not `throughOverrideFor`, REQ-160, REQ-127). A status readable only through an override role does not count and is not audited: the notice is derived, and an override read on every catalog page and details read would flood the audit; the holder of an override role reads the status on the SBB itself, audited as before. A reader who may not read the status of any prohibited target sees no notice and no marker, the same as for an entity without one; the answer cannot be told apart.
- **Entities:** deleted connections and deleted targets never count, so no deleted entity is named, in the work area (also for holders of `entity:restore`) and in the portal. Names of active entities are not restricted (as in catalogs, the connections tab and the library), so naming a product reveals nothing the reader cannot already list in the tab "Connections".
- **Portal:** the same rule with the portal reader's principal (`portal:read`); the notice names no solution and carries no open issue.
- **Counts:** `prohibitedProductCount` counts only the readable targets.

### D3 – Warning for an SBB without ABB reference

An entity is an **SBB without ABB reference** when it is active, of the `sbb` metatype of the continuum model (or a subtype), the parts `sbb` and `implements` are set, and it is the source of no active connection of the `implements` metatype (or a subtype) with an active target.

- **`EntityDetails.withoutAbbReference`** (boolean); SCR-012 shows "SBB without ABB reference is only a product catalog entry" (de: "SBB ohne ABB-Bezug ist nur ein Eintrag im Produktkatalog") as a permanent warning in the tab "Overview"; SCR-051 does not show it (Non-Goals).
- **Library:** `ContinuumBuildingBlock.withoutAbbReference` with the same rule; SCR-034 marks such a card with a warning icon labelled with the text.
- **Form:** "New building block" shows the warning while the kind is SBB and no implemented ABB is chosen; saving stays possible (US-108 AC3); the server answers 201 as before and sends no warning.
- **Never blocks** a write. Connections are not restricted, so the warning reveals nothing.

### D4 – Origin marking

Migration **V67 `entity_origin`** adds to `entities`:

| Column | Type | Rule |
|---|---|---|
| `source_package_id` | `TEXT` | the package ID, `^[a-z0-9][a-z0-9-]{1,62}$` (2–63 characters, as `MetamodelPackage.packageId`) |
| `source_package_version` | `TEXT` | 1–32 characters |
| `source_package_name` | `TEXT` | 1–200 characters, the display name of the package at its import (its `packageId` when the package has no name) |

A CHECK requires all three set or all three null. An entity (element or connection) is **imported** when `source_package_id` is set.

- **Columns on `entities`, not a table of their own:** every write path locks or reads the entity row anyway, so the protection costs no extra query; connections are entities, so one marking covers both; the names follow the metatype columns.
- **No `scope` column:** OEA ships no building block entities (owner decision 2026-12-10), so there is no built-in entity; imported is "source package set". A `scope` would repeat the same fact.
- **Who sets it:** only the content import of S21. No request schema has a member for it (`additionalProperties: false` where it exists, ignored members nowhere), no write path copies it to a new entity, and every write path leaves it unchanged; a deleted entity keeps it. In this change only test fixtures set it (SQL in the test support and a Cucumber step "… is imported from the package …").
- **Not versioned:** the origin is not a field of the history or of a version restore, and entity audit events do not carry it.
- **Read:** schema `EntitySourcePackage {packageId, version, name}` as `sourcePackage` (null for own entities) on `EntityDetails`, `DiagramEntityDetails` and `ContinuumBuildingBlock`; `imported` (boolean) on `DiagramShapeEntity` and `DiagramEdgeConnection` for the canvas, filled in every answer that carries these schemas (the diagram view, also in the portal, the connection query and the children of a diagram entity).

### D5 – Write protection

`io.oea.app.entity.ImportedEntities` rejects a write that would change a **locked field** of an imported entity or connection, or would delete, undelete, re-parent or retire it, with code `IMPORTED_READ_ONLY` and the message "<name> is imported from <package name> and cannot be changed." Own entities and own connections are never affected, also when an endpoint or the parent is imported.

**Locked and writable fields (owner decision 2026-12-11, ADR-049):** as for metamodel content, the package content of an imported entity is read-only and the organization's additions are not:

| Field of an imported entity or connection | |
|---|---|
| name, description | locked |
| the value of a **package property**: a property definition that has at least one mapping entry with a scope other than `organization` on the entity's metatype or one of its base types (a necessity override by the organization does not make it organization-own) | locked |
| the value of an **organization-own property**: every mapping entry of the property on the metatype and its base types has the scope `organization` (ADR-049 decision 1, 3) | writable with `entity:write` and the usual property access (REQ-126, REQ-127) |
| parent, deletion, undeletion, retirement | locked |

The scope is evaluated against the mappings valid at the write (the `MetatypeRules` of the path). A write that changes only organization-own values passes with a new version and the usual audit; a write that changes any locked field is rejected as a whole, also when it changes organization-own values as well; a write that changes nothing passes without a version (A4). An organization-own mandatory property can thus be filled on imported building blocks.

| Write path | Protected | Allowed |
|---|---|---|
| Batch (`batchWriteEntities`), item update or upsert | a change of a locked field of an imported entity or connection: item error on `entities[i]` or `connections[i]` (as `OPEN_ISSUES`); an atomic batch rejects with 422 naming the item | an item that changes only organization-own values (new version); an item that changes nothing (no new version, as today); a new connection from or to an imported entity |
| Batch upsert that restores a deleted entity (`entity:restore`) | an imported entity, or a restored set holding one | – |
| `createConnection` | – (a new connection is never imported) | own connections from or to an imported entity |
| `saveDiagramView` | `entityUpdates` that change a locked field, and `parentChanges`, of an imported entity or connection: 422 naming `entityUpdates[i]` or `parentChanges[i]`, with the 422 of a deleted entity (before the 409s); nothing of the save is written | `entityUpdates` of organization-own values only; shapes and edges of imported entities and connections (placing, moving, removing them from the diagram), new connections from or to them |
| `setEntityParent` | the parent of an imported entity: 422 naming `entityId` | an imported entity as the parent of an own entity, with its automatic composition connection |
| `deleteStructuringAid` | an aid with an imported child (moving it is a parent change): 422 naming `entityId` | – |
| `deleteEntity`, `previewEntityDeletion` | an imported entity or connection, or a cascade (children, connections) holding one: 422 naming `entityId`, the message naming the first imported entity of the cascade; the preview answers the same 422 so that the dialog says it before the deletion | an own entity whose cascade deletes only own connections to imported entities |
| `saveDiagramView` `removedConnections` (`EntityDeletions.deleteConnections`) | an imported connection: 422 naming `removedConnections[i]`; nothing of the save is written | own connections |
| `restoreDeletedEntity` | an imported entity, or a restored set holding an imported entity or connection: 422 naming `entityId` | own entities and own connections with imported endpoints |
| `previewEntityRestore`, `restoreEntity` (version and partial restore) | a locked field is never restored: the preview and the full restore mark it `restore: false` with the new reason `imported` (as `write-protected`, REQ-162), a partial restore that selects one gives 422 naming `fields`; with no restorable field left the answer is the existing 422 `nothing-to-restore` | the organization-own values of the target version |
| `createSolutionDelta`, `updateSolutionDelta` | `retiring` of an imported entity or connection, and `modified` with a change of a locked field: 422 naming `entityId` (on update: the changed field) | `new` (never imported); `modified` of organization-own values only; `modified` and `retiring` of own connections from or to imported entities |
| `createContinuumBuildingBlock` | – (creates own entities only) | refined or implemented ABBs that are imported |
| Documentation (`startEntityDocument`, chapters) | – | the documentation of an imported entity (its own tables, not the entity; owner decisions 2026-11-29 and 2026-12-11) |

- **Order:** after 400, 401, 403 of the operation's permission, 404, 428 and 412, before the 409 `entity-blocked`; in the batch per item, in the order of the items.
- **Planned operations:** `createEntity`, `replaceEntity`, `patchEntity`, `upsertEntityByExternalId` stay `x-oea-status: planned`; their descriptions name the rule so that their implementation applies it.
- **Advisory, not database-enforced:** the check runs in the application on the locked rows of each path; the database role keeps its grants, because the S21 import writes imported entities through the same role. A database trigger was rejected: it would also block the import and the deletion of a re-import.
- **Metamodel changes** (a deleted property definition or enum value removes values of all entities, a metatype change) are not entity writes and are not blocked; they act on the type, which the package import owns as well.

### D6 – Error answers

| Operation | Answer |
|---|---|
| `batchWriteEntities` | item error `IMPORTED_READ_ONLY` on `entities[i]` or `connections[i]`; atomic: 422 `validation-failed` naming the item |
| `saveDiagramView` | 422 `DiagramViewProblem` naming `entityUpdates[i]`, `parentChanges[i]` or `removedConnections[i]` with the code |
| `setEntityParent`, `deleteStructuringAid`, `deleteEntity`, `previewEntityDeletion`, `restoreDeletedEntity`, `createSolutionDelta` | 422 `validation-failed`, `errors[0]` with `field` `entityId` and `code` `IMPORTED_READ_ONLY` |
| `restoreEntity` (partial) | 422 `validation-failed` naming `fields` with `IMPORTED_READ_ONLY` |
| `updateSolutionDelta` | 422 `validation-failed` naming the changed locked field (`name`, `description`, `properties[<propertyDefId>]`) with `IMPORTED_READ_ONLY` |
| batch item, `saveDiagramView`, `createSolutionDelta` with a locked value | the message names the locked fields (at most 20, then "…") |

### D7 – Badge and limited editing

- **Badge "Imported – <package name>"** (de: "Importiert – <Paketname>") with the package version as tooltip, from `sourcePackage`: SCR-012 header, SCR-051 header, the canvas details panel (SCR-021) and the cards of SCR-034.
- **Editing limited to organization properties** (owner decision 2026-12-11, refining US-111 AC2): the delete action is hidden; editing stays available, but only for organization-own properties.
- **Canvas (SCR-021):** for an imported entity or connection (`imported`) no inline rename; the details panel shows the badge, name and description read-only, the package properties read-only and the organization-own properties editable – the server marks this per property with `DiagramEntityField.writable` (false for a package property of an imported entity) and with the new `DiagramEntityDetails.nameWritable` (false for an imported entity); no parent change (`NewParentDialog` is not opened for it), no "Delete from repository" in the context menu and no Ctrl+Delete repository deletion; moving, resizing and removing the shape or edge from the diagram stay.
- **History (SCR-026):** the restore dialogs show the locked fields of an imported entity as not restored with the reason "Imported – read-only" (`RestoreField.reason` `imported`), as they show write-protected fields; the partial restore offers only the restorable fields; with none, restore is not offered.
- **Solutions:** the delta dialogs offer no "Retire" for an imported entity and only organization-own properties in a `modified` delta; a 422 is shown at its field.
- **Other entry points** (navigation tree moves, the restore in the catalog and in "Deleted entities") rely on the 422 and show its message; they carry no origin flag, because imported entities cannot be deleted and the tree move is rare.
- **No client-side security alone** (REQ-111): every hidden action is also rejected by the server (D5).

### D8 – Multiple refinement

Owner decision 2026-12-11: an ABB refines any number of ABBs.

- **Removed:** the rule "an entity is the source of at most one active refines connection", the code `REFINEMENT_NOT_UNIQUE`, the restore reason `refinement-not-unique` (the enum of `EntityUndeleteResult.notRestored[].reason` becomes `endpoint-deleted`, `parent-changed`, `refinement-cycle`), `ContinuumRules.NOT_UNIQUE` and `NOT_UNIQUE_REASON`, the frontend mapping of the code and the manual text. Existing data needs no migration: a single refinement is a valid multiple one.
- **Cycle check as a graph search:** the refinements form a directed graph, no longer a chain. The check searches breadth-first from the target along active refines connections (and subtypes) for the source, with a visited set, so each ABB is visited once and the search is bounded by the number of refinements; the shortest path found names the cycle ("Cycle detected: A → B → C → A", at most 20 names, then "…", unchanged). The store answers the successors of a whole level in one query (an overload of `ContinuumStore.activeFrom` for a set of sources), so the number of queries is the depth of the graph, not its size. The advisory lock of the refinement graph stays.
- **Restore:** the cascade connections are checked in creation order for cycles only.
- **`createContinuumBuildingBlock`:** `refinesIds` (array of entity IDs, `maxItems: 50`; 51 or a duplicate → 400; the contract does not declare `uniqueItems`, because the generated model would turn the list into a set and drop a duplicate silently, so the library checks it as it does for `implementsIds`) replaces `refinesId`; every entry must be an active ABB (422 naming `refinesIds[i]`), `refinesIds` with `kind=sbb` gives 422 naming `refinesIds`, a non-empty list with the refines part unset 422 naming `refinesIds`. `connectionIds` follow the order of `refinesIds` or `implementsIds`. A new ABB has no incoming refinement, so no choice closes a cycle. No compatibility member: the operation is not released yet.
- **Library:** `ContinuumBuildingBlock.refines` becomes an array of `ContinuumBuildingBlockRef` (at most 20, by name) with `refinesCount`, as `implements`; the card shows "Refines <names>" with "+n" beyond 20. There is no filter by refined ABB, so no filter changes.
- **Form:** "Refines" becomes a multiple selection of up to 50 ABBs with the library search, as "Implements"; a 51st is refused with a message.
- **Business object:** `refines` n:0..n; the hierarchy is a directed acyclic graph.

### D9 – Audit

No new audit event: rejected writes write nothing (as every 422), the notices and the warning are reads and are not audited (D2), the origin is set only by the S21 import, whose audit S21 defines. `docs/audit-event-catalog.md` stays unchanged.

## Assumptions

- **A3 – Go-live:** deltas `retiring` and deltas `modified` with a locked field of an imported entity are rejected when captured and updated (D5); entities become imported only by creation in the S21 import, so no such delta can exist at a go-live, and the go-live adds no check. S21 revisits this if its import marks existing entities.
- **A4 – Unchanged writes pass:** a write that would not change an imported entity (an identical upsert, an unchanged parent) is accepted without a version, as today, so that repeated external upserts stay idempotent. Combined with the owner decision of 2026-12-11: the check compares per field, so an upsert that repeats the locked fields unchanged and changes organization-own values passes; only a changed locked field is rejected.

## Data Model

- **`docs/data-model.puml`:** `entities` gains `source_package_id`, `source_package_version`, `source_package_name` (nullable, all or none, V67) with a note that they mark an imported entity or connection (D4) and are set only by the content import (S21).
- **`business-objects/architecture-building-block.md`:** `refines` n:0..n (owner decision 2026-12-11), the refinement hierarchy a directed acyclic graph; `scope` and `sourcePackage` realized as the origin marking (D4).
- **`business-objects/solution-building-block.md`:** `scope` and `sourcePackage` as the origin marking (D4); the prohibited notice (D1) and the warning without ABB (D3) as derived reads.

## API Changes (delta to `api/openapi.yaml`)

- **New schema** `EntitySourcePackage` (`packageId`, `version`, `name`, all required).
- **`EntityDetails`:** `sourcePackage` (`EntitySourcePackage` or null), `prohibitedProducts` (`EntityEnd`, `maxItems: 20`), `prohibitedProductCount` (integer ≥ 0), `withoutAbbReference` (boolean); all required; descriptions per D1–D3.
- **`CatalogRow`:** `prohibitedProductInUse` (boolean, required).
- **`RestoreField.reason`:** new value `imported` (a locked field of an imported entity, D5).
- **`DiagramEntityDetails`:** `sourcePackage` and `nameWritable` (boolean, required: false without `entity:write` and for an imported entity, covering name and description); `DiagramEntityField.writable` also false for a package property of an imported entity. **`DiagramShapeEntity`, `DiagramEdgeConnection`:** `imported` (boolean, required).
- **`ContinuumBuildingBlock`:** `refines` an array (`maxItems: 20`) with `refinesCount`; `sourcePackage`; `withoutAbbReference`.
- **`ContinuumBuildingBlockCreate`:** `refinesIds` (`maxItems: 50`, distinct, checked by the library) replaces `refinesId`; `ContinuumBuildingBlockCreated.connectionIds` described for both lists.
- **Codes:** `IMPORTED_READ_ONLY` in the descriptions and 422 answers of `batchWriteEntities`, `saveDiagramView`, `setEntityParent`, `deleteStructuringAid`, `deleteEntity`, `previewEntityDeletion`, `restoreDeletedEntity`, `previewEntityRestore` and `restoreEntity` (reason `imported`, the partial 422), `createSolutionDelta`, `updateSolutionDelta` (each naming the locked and writable fields of D5), and in the descriptions of the planned `createEntity`, `replaceEntity`, `patchEntity`, `upsertEntityByExternalId`.
- **Removed:** `REFINEMENT_NOT_UNIQUE` from the descriptions of `batchWriteEntities`, `createConnection`, `saveDiagramView`, `restoreDeletedEntity` and its 422; `refinement-not-unique` from the restore reason enum.
- **Descriptions:** `getEntityDetails`, `getPortalEntityDetail`, `queryCatalog`, `queryPortalCatalog`, `listContinuumBuildingBlocks`, `createContinuumBuildingBlock` name the new members; the tag "Enterprise Continuum" names change us-108-sbb-governance-protection.
- **Unchanged:** no operation is added or removed, no `x-oea-authorization` and no `x-oea-status` changes.

## Security

- **Authorization:** no new permission. Every write path keeps its own (`entity:write`, `entity:delete`, `entity:restore`, `solution:write`, `visibility-scope:assign`); the protection applies on top of it, to every holder including administrators, because imported content is immutable by design (ADR-002). Reads keep `entity:read` and `portal:read`. `check_openapi_authorization.py` and its test run unchanged and pass.
- **Audit:** none new (D9); a rejected write is not audited, as every 422.
- **Information leak:** the notice counts only governance status values the reader may read without override, never deleted entities, and the count follows the same rule (D2); the warning without ABB and the badge use connections and the origin, which are not restricted. The error message of a protected write names the entity and the package, which the writer can read anyway.
- **Input limits:** `refinesIds` 0–50 distinct (51 and duplicates → 400); `implementsIds` unchanged; the origin columns 2–63 (ID pattern), 1–32 (version) and 1–200 (name) characters, enforced by CHECK constraints for the S21 writer; `prohibitedProducts` at most 20 per answer; the cycle search bounded by the visited set; no new request parameter.
- **Integrity:** the protection is checked on the locked rows inside the write transaction, so a concurrent change cannot slip past it; the client hides actions only for usability (REQ-111).

## Risks / Trade-offs

- **Catalog latency:** the marker adds one query per catalog page (the instance-of connections of the page's entities with the status of their targets); it uses the indexes on `entity_connections(source_entity_id)` and the values; the catalog latency test (`catalog/catalog-query-latency`) must stay green.
- **Nothing in the product is imported yet:** the protection is exercised only by fixtures until S21; the fixtures write the same columns the import will write.
- **Override holders see no notice:** a deliberate choice against audit noise (D2).
- **Graph search on deep hierarchies:** one query per level; refinement hierarchies are shallow in practice (TOGAF levels), and the search ends at the first path to the source.
