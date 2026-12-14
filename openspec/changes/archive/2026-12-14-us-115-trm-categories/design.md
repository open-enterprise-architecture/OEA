# Design

## Context

- **Owner decisions 2026-12-14.** S21 is cut into four changes: TRM, content import, technology diversity with export, four-eyes approval. TRM categories are entities of a metatype of the shipped continuum package; their hierarchy is the parent of the entity; the SBB assignments and the classification of entities are connection types (as building blocks in S20, ADR-002). Deleting a category cascades to its subcategories like every entity (realigns REQ-115 AC2). An entity deviates from the TRM standard when it is an instance of an SBB that is neither the preferred standard nor an accepted alternative of a category it is classified in (realigns REQ-116 AC1). OEA ships its own TRM taxonomy instead of the TOGAF 10 TRM (change 2).
- **Continuum package and model.** `oea-starter-continuum` 1.2.0 brings ABB, SBB, pattern and reference architecture with their connection types and the section `continuumModel`; the continuum model (`continuum/continuum-model`, `ContinuumModels`, `ContinuumModelStore`, table `continuum_model`, V66, V68, V69) names nineteen parts, set by `metamodel:write` with `If-Match` and filled by a package only where unset.
- **Rules on every write path (checked against the code).** The refinement cycle rule runs in `io.oea.app.entity.ContinuumRules` (placed in `app.entity` so that `app.continuum`, which writes through `EntityBatch`, creates no package cycle, ADR-028); `EntityBatch` calls it for every new connection (batch, `createConnection`, the connections of a diagram save, `createContinuumBuildingBlock`, the batch restore of a deleted connection), and `EntityUndeletion` for the direct restore of a connection (422) and for the connections of a restored cascade (left deleted with the reason `refinement-cycle`). The industry rule runs in `EntityValidator`. Parent changes run only through `io.oea.app.hierarchy.EntityHierarchy.checkParent` (`setEntityParent`, the diagram nesting through `setParentInTransaction`, `createStructuringAid`) and `EntityUndeletion.resetParent` (a restored element whose parent is deleted or whose subtree gets too deep goes to the top level); the batch rejects a parent (`parentId` `NOT_SUPPORTED`). Solution deltas carry neither a parent nor connections (a delta `retiring` only deletes at the go-live), and a version restore changes neither.
- **Imported entities.** `continuum/imported-building-blocks` marks the origin of an entity and rejects writes to its name, description, package property values, parent, deletion and imported connections with 422 `IMPORTED_READ_ONLY`; own connections and organization property values stay writable. Imported TRM categories arrive with change 2.
- **Notices.** The prohibited notice (`continuum/sbb-governance`) is computed when entity details, portal entity details and catalog pages are read, counts a product only when its status is readable without an override role, and never blocks a write.
- **Screens.** `/continuum` holds the tabs "Library" (SCR-034) and "Conformance analysis" (SCR-036) in `ContinuumTabs.vue`. SCR-033 "TRM configuration" is a legacy mockup (`trm-config-*.svg`).
- **Contract.** `/admin/trm` and `/admin/trm/{id}` (`listTRMEntries`, `createTRMEntry`, `updateTRMEntry`, `deleteTRMEntry`) are `x-oea-status: planned` and model a flat product list with a status.

## Goals / Non-Goals

**Goals:** the TRM category metatype and its connection types, the TRM rules on every write path, the TRM operations and SCR-033 with tree, drag & drop, the form and the review date, the protection of imported categories, and the deviation notice (US-115, US-116, US-117, US-111 AC3).

**Non-Goals:**

- importing categories or any other content (change 2 `us-112-continuum-content-import`, with the own TRM taxonomy);
- technology diversity, the deviation in the drift list, classified entities without SBB, the export (change 3 `us-120-technology-diversity`);
- a classification form on SCR-012: entities are classified like every connection is drawn, on a diagram or through the batch;
- a TRM scope by plateau or solution: the TRM shows the repository; plateau solutions plan TRM categories like other entities;
- uniqueness of names among siblings (D3);
- the TRM in the web portal.

## Decisions

### D1 – Continuum package 1.3.0 and the continuum model parts

`oea-starter-continuum` 1.3.0 adds, with stable UUID v5 IDs as before:

| Element | Content |
|---|---|
| "Evaluation Criteria" | text property, at most 2000 characters, category "Continuum" |
| "Last Reviewed" | date property, category "Continuum" |
| "TRM Category" (TC) | element metatype; optional Evaluation Criteria and Last Reviewed |
| "Preferred Standard" (PS) | connection TRM Category → SBB |
| "Accepted Alternative" (AA) | connection TRM Category → SBB |
| "Deprecated Option" (DO) | connection TRM Category → SBB |
| "Classified In" (CI) | connection from any metatype (empty source list) → TRM Category |
| Viewpoint "Enterprise Continuum" | adds TC as `generic:Box` and PS, AA, DO as `archimate:Association`; CI stays out, as Instance Of |
| Labels | en and de: "TRM-Kategorie", "Bewertungskriterien", "Zuletzt geprüft", "Bevorzugter Standard", "Akzeptierte Alternative", "Auslaufende Option", "Klassifiziert in" |
| `continuumModel` | the seven new parts |

New continuum model parts (migration V70, seven nullable columns of `continuum_model` with `ON DELETE SET NULL`):

| Part | Kind |
|---|---|
| `trmCategory` | element metatype; not equal to `abb`, `sbb`, `pattern`, `referenceArchitecture` |
| `classifiedIn`, `preferredStandard`, `acceptedAlternative`, `deprecatedOption` | connection metatype; the three assignment parts pairwise distinct |
| `evaluationCriteria` | property definition of type `text` or `string` |
| `lastReviewed` | property definition of type `date` |

- **Three connection types instead of one with a status property:** each is drawn and read without a property value; the rules of D3 are simple counts; a fourth state needs a new type, which the TRM does not foresee.
- **No "Level" property:** the level is the depth (D2); storing it would need an update of every descendant on each move (UC-19 A2 step 3).
- **Update path:** 1.2.0 → 1.3.0 adds the elements, keeps every ID, entity and diagram, and fills only the unset new parts (`metamodel/package-import`).
- **Deletions:** a deleted metatype or property definition unsets its part, as for the other parts, unaudited.

### D2 – Hierarchy and level

The parent of a TRM category is its parent category. The level of a category is 1 plus the number of its ancestors; all ancestors are TRM categories by rule:

- **`TRM_PARENT_INVALID`** (422 naming `parentEntityId`): the parent of an entity of the `trmCategory` part (or a subtype) is not an entity of that part, or an entity that is not a TRM category gets a TRM category as parent (a new structuring aid under a category included). Structuring aids are not allowed in the TRM, because they would break the level.
- **`TRM_DEPTH_EXCEEDED`** (422 naming `parentEntityId`): a category would end below level 5 (BO `level` 1–5), checked for the moved subtree as a whole. Level 5 is accepted, level 6 rejected.
- **Cycles** keep the existing 422 of `repository/entity-hierarchy` (a descendant as parent); SCR-033 blocks such drops visually (D7).
- **Where:** `TrmRules.checkParent` (in `io.oea.app.entity`, beside `ContinuumRules`) is called from `EntityHierarchy.checkParent`, which covers `setEntityParent`, the diagram nesting, `createStructuringAid` and `createTrmCategory` (D4) at once. `InvalidHierarchyException` gains an optional code, so that the 422 carries `invalidFields` `parentEntityId` and `errors[].code`. The batch takes no parent, and solution deltas and version restores change no parent.
- **Restore:** `EntityUndeletion.resetParent` also applies the TRM depth: a restored category whose subtree would end below level 5 under its active parent goes to the top level with the reason "Hierarchy too deep", as for the depth of 10 today; a category whose parent is deleted goes to the top level, which is valid. A restore is never rejected for the TRM hierarchy.
- **Part unset:** with `trmCategory` unset, no TRM rule applies; the TRM operations answer as in D4.

### D3 – Assignment rules

- **`TRM_PREFERRED_NOT_UNIQUE`** (422): a category is the source of more than one active "Preferred Standard" connection.
- **`TRM_SBB_NOT_EXCLUSIVE`** (422): an SBB is the target of more than one active connection of the three assignment parts from the same category (the same type twice included).
- **Where:** `ContinuumRules.check` delegates to `TrmRules.checkAssignment` (both in `io.oea.app.entity`), so every call site of the refinement rule gets the assignment rules: the batch, `createConnection`, the connections of a diagram save, the batch restore of a connection, the restores and `updateTrmCategory` (which creates its connections through `EntityBatch`). The check locks the category (the source) against concurrent assignments before it reads, and reads with one statement per checked connection. `Violation` carries its own restore reason.
- **Restores (as the refinement rule):** restoring a deleted assignment directly that would break a rule is rejected with 422 and the code, nothing restored; restoring a deleted entity leaves such an assignment of its cascade deleted, listed with the reason `trm-preferred-not-unique` or `trm-sbb-not-exclusive` (checked in the order the connections were created), and restores the rest. A version restore changes no connection. Solution deltas create no connections.
- **Names among siblings:** not unique (as building block names, S20 D5): entity names are not unique in OEA, and a rule on every write path for one metatype is out of proportion; the tree shows duplicates side by side.
- **The SBB end:** the metatype rule of the connection types (target SBB) already rejects other targets with `TARGET_NOT_ALLOWED`; the rules here need `sbb` unset or set alike.

### D4 – TRM operations

All under the tag "Enterprise Continuum", path `/continuum/trm`. An unset part follows the other continuum operations (no 409, no new problem type): the reads answer 200 with `missingParts` (`listTrmCategories` with `trmCategory` unset: no items; with an assignment, `classifiedIn` or property part unset: that field null or 0); `getTrmCategory` answers 404 while `trmCategory` is unset; the writes answer 422 with `errors[].code` `CONTINUUM_MODEL_INCOMPLETE` and `field` naming each part they need that is unset: `trmCategory` and `lastReviewed` always, `evaluationCriteria` when the request carries a non-empty value, and for `updateTrmCategory` also `preferredStandard`, `acceptedAlternative` and `deprecatedOption`.

| Operation | Method, path | Permission | Behaviour |
|---|---|---|---|
| `listTrmCategories` | `GET /continuum/trm` | `entity:read` | all active categories as a flat list in tree order (depth first, siblings by name, then ID), at most 5000 with `truncated`; per node: `entityId`, `name`, `parentEntityId`, `level`, `origin` (package or null), `preferredStandard` (`TrmSbbRef` or null), `acceptedAlternativeCount`, `deprecatedOptionCount`, `classifiedEntityCount` (active entities with an active "Classified In" to the node), `lastReviewed` (date or null, null when restricted, with `lastReviewedRestricted`), `stale`; query `staleMonths` (1–120, default 12): `stale` is true when `lastReviewed` is null or before today (UTC) minus the months |
| `getTrmCategory` | `GET /continuum/trm/{id}` | `entity:read` | the node fields plus `description`, `evaluationCriteria` (with `evaluationCriteriaRestricted`), `acceptedAlternatives` and `deprecatedOptions` (at most 100 each, with their counts), each `TrmSbbRef` with `entityId`, `name`, `governanceStatus` (null when not readable without an override role, with `governanceStatusRestricted`) and `imported` (the connection is imported), `missingParts`, the entity version as `ETag`; 404 for an unknown, deleted or non-category entity |
| `createTrmCategory` | `POST /continuum/trm` | `entity:write` | `name` (1–255), `description` (0–2000), `parentEntityId` (optional), `evaluationCriteria` (0–2000); creates the entity through `EntityBatch` with "Last Reviewed" today and places it under the parent in the same transaction with the checks of `EntityHierarchy.checkParent` and D2 (as `createStructuringAid`, one version, no `entity.parent-changed`); 201 with the category |
| `updateTrmCategory` | `PUT /continuum/trm/{id}` | `entity:write`; `entity:delete` too when an assignment is removed | `If-Match` (428, 412); `name`, `description`, `evaluationCriteria`, `preferredStandardId` (nullable), `acceptedAlternativeIds`, `deprecatedOptionIds` (0–100 each, unique); writes the entity and creates or soft-deletes the assignment connections in one transaction through `EntityBatch`, sets "Last Reviewed" to today (UTC) on every successful call, also without another change ("Mark as reviewed", UC-19 A3); 200 with the category |

- **Moving and deleting** use `setEntityParent`, `previewEntityDeletion` and `deleteEntity` unchanged, with the rules of D2. Deleting cascades to subcategories and to the connections of all of them, including the assignments and the classifications (owner decision 2026-12-14); the preview already names the children and the connections.
- **Validation of `updateTrmCategory`:** an ID that is not an active SBB → 422 naming the list (or `preferredStandardId`); the same ID in two lists → 422 `TRM_SBB_NOT_EXCLUSIVE` naming the later list; twice in one list or more than 100 → 400 by the request validation (`uniqueItems`, `maxItems`), as the lists of `createContinuumBuildingBlock`. Assignments are compared with the active connections: missing ones created through `EntityBatch`, surplus ones soft-deleted through `io.oea.app.deletion.EntityDeletions` (as `removedConnections` of the diagram save). A value of a role-restricted property ("Evaluation Criteria", "Last Reviewed") needs one of its write roles, and a created or removed connection of a type that is the `scopingConnectionType` of a property needs `visibility-scope:assign`; otherwise 403.
- **Imported categories (US-111 AC3, UC-19 E2):** for an imported category, a changed `name` or `description` or a removed imported assignment gives 422 `IMPORTED_READ_ONLY`; own assignments, `evaluationCriteria` and the review date are writable. The protection of `continuum/imported-building-blocks` gets one exception: the property definitions of the `evaluationCriteria` and `lastReviewed` parts stay writable on an imported entity of the `trmCategory` part (or a subtype), on every write path. Parent and deletion stay locked.
- **Where the exception lives:** the protection decides "package property" by `MetatypeRules.packageProperty` at four places: `ImportedEntities.lockedChanges` (batch, `createConnection`, diagram save), `SolutionDeltas.checkImported` (deltas `modified`), `EntityRestore` (version restore, reason `imported`) and `DiagramViews` (the `writable` flag of the details fields). One method `ImportedEntities.lockedProperty(rules, metatypeId, propertyDefId)` that applies the exception (it reads `ContinuumModelStore`, which `app.entity` already uses) replaces the four calls, so no path is missed; a version restore then restores the two values of an imported category.
- **Why an operation of its own and not the batch:** the form saves four kinds of change (fields, three connection lists) and the review date atomically, with one `If-Match`; the batch would need the client to compute connection diffs and set the date. `createTrmCategory` exists for the same date and to answer the node.
- **Audit:** the batch events (`entity.created`, `entity.updated`, `connection.created`, `entity.deleted` for a connection), each with the actor; no new event.

### D5 – Deviation notice

An active entity E deviates in an active category C when:

1. E is the source of an active "Classified In" connection to C;
2. C is the source of at least one active "Preferred Standard" or "Accepted Alternative" connection (a category without standards defines none);
3. E is the source of an active "Instance Of" connection to an active SBB S, and C has no active "Preferred Standard" or "Accepted Alternative" connection to S.

A deprecated option of C and an SBB not listed in C both deviate (owner decision 2026-12-14). Then:

- **SCR-012 and SCR-051:** the notice "Deviation from TRM standard" naming the categories, at most 20 with their number, below the prohibited notice; never on diagram shapes; never blocking a write.
- **Catalogs:** `trmDeviation` (boolean) on `CatalogRow` of `queryCatalog`, `queryPortalCatalog` and the dashboard table data, and a marker with the text of the notice; `false` for a join result row and for connections.
- **Entity details:** `trmDeviation` on `getEntityDetails` and `getPortalEntityDetail` (`categories` at most 20, `categoryCount`), or null.
- **Read restrictions:** entities and connections are not restricted, so the notice needs no property value and is the same for every reader with `entity:read`; nothing is audited.
- **Metatypes:** each connection counts by its part or a subtype of it, as the prohibited notice.
- **Parts unset:** `trmCategory`, `classifiedIn`, `instanceOf`, or both `preferredStandard` and `acceptedAlternative` unset → no notice, `false`.
- **Query budget:** one statement per details read and one per catalog page (IDs of the page), as `prohibitedProductInUse`.

### D6 – Deletion and restore

Deleting a category is the existing `deleteEntity` with its cascade (owner decision 2026-12-14). SCR-033 opens the existing deletion dialog, adding the warning "N entities are assigned to this category" with the `classifiedEntityCount` of the category and its subcategories, without blocking (UC-19 E3). A restore brings back the cascade; the rules of D2 and D3 run on it (D2, D3).

### D7 – SCR-033 "Technical Reference Model"

The third tab of `/continuum` at `/continuum/trm`, for everyone with `entity:read`, not in the web portal:

- **Tree:** expandable nodes in the order of `listTrmCategories`, each with name, the badge "Imported – <package>" (as SCR-034), the preferred standard or "—", the number of accepted alternatives and of classified entities; expansion state and the selected node kept in the URL (`?node=`).
- **Review filter:** a switch "Last reviewed more than N months ago" with N 6, 12 (default) or 24, kept in the URL (`staleMonths`); when on, stale nodes are highlighted with an amber marker and the tree shows only them and their ancestors (owner decision 2026-12-14: the filter both highlights and filters, extending US-117 AC2); the text "Not reviewed yet" for a null date.
- **Actions (with `entity:write`):** "Add category" (root) and "Add subcategory" on a node, both a dialog with name, description and evaluation criteria; drag & drop of an own node onto another node or the root area. A drop onto the node itself or a descendant, a drop that would exceed level 5, and dragging an imported node are blocked visually (cursor `not-allowed`, no drop highlight); the server rejects them anyway (D2). A move calls `setEntityParent` with the version of the node.
- **Detail panel:** name, description, level, origin, "Last reviewed" (date or "Not reviewed yet"), evaluation criteria, the three lists with the SBB governance status, the number of classified entities, "Show details" opening SCR-012. With `entity:write`: "Edit" opens the form (name and description read-only for an imported category with the hint "Imported – name and position are locked"; a single select for the preferred standard and two multiple selects of up to 100 SBBs from `listContinuumBuildingBlocks` with kind SBB, an SBB chosen in one list disabled in the others), "Save" and "Mark as reviewed". With `entity:delete`: "Delete" with the deletion dialog of D6. A 412 reloads the node with the message "The category was changed meanwhile."; a 422 is shown at its field.
- **Empty and incomplete states:** "No TRM categories yet." with "Add category" for writers; the notice "The continuum model is incomplete" with the missing parts and, with `metamodel:write`, the link to SCR-030; "The TRM shows the first 5000 categories." when `truncated`.
- **Story:** `SCR-033-trm.stories.ts` with light and dark images; the legacy SVGs are deleted.

### D8 – Planned TRM operations removed

`listTRMEntries`, `createTRMEntry`, `updateTRMEntry`, `deleteTRMEntry` and the schemas `TRMEntry`, `TRMEntryWrite` are removed from `api/openapi.yaml`: a product status lives on the SBB (`SBB Governance Status`, S20), and the TRM assigns SBBs to categories (D1). No client uses them.

### D9 – Authorization and audit

| Operation | Permission | Audit |
|---|---|---|
| `listTrmCategories`, `getTrmCategory` | `entity:read` | none |
| `createTrmCategory` | `entity:write` | `entity.created` |
| `updateTrmCategory` | `entity:write`, plus `entity:delete` when an assignment is removed | `entity.updated`, `connection.created`, `entity.deleted` (connection) |
| `getContinuumModel`, `updateContinuumModel` | unchanged | `metamodel.continuum-model-updated` naming the new parts |
| `setEntityParent`, `deleteEntity`, `previewEntityDeletion` | unchanged | unchanged |

`updateTrmCategory` declares the conditional permissions as `saveDiagramView` does: `x-oea-authorization` `{"access": "permission", "permissions": ["entity:write"], "conditions": [{"when": "an assignment is removed", "permissions": ["entity:delete"]}, {"when": "a created or removed connection is of a type used as scopingConnectionType", "permissions": ["visibility-scope:assign"]}]}`; `createTrmCategory` names the role-restricted values in its description, as `createContinuumBuildingBlock`.

Order of answers (ADR-052 and `setEntityParent`): 401, 403 (`entity:read` or `entity:write`), 400 (schema, parameters), 404, 403 (conditional: `entity:delete` for a removed assignment, `visibility-scope:assign`, write roles), 428, 412, 422 `IMPORTED_READ_ONLY`, 409 `entity-blocked` (an open issue of a solution on the category, as every entity write), 422 (other checks, `CONTINUUM_MODEL_INCOMPLETE`, D2, D3).

## Assumptions

- **A1 – Not unique among siblings (D3):** follows S20 D5; revisit if the owner wants the BO rule.
- **A2 – "Last Reviewed" is an ordinary date property outside the TRM form (D4):** a writer can set it on the canvas or through the batch; only the TRM form sets it automatically. A system field would need its own history handling for one property.
- **Owner decision 2026-12-14 (formerly A3) – Deviation needs a standard (D5):** a category without preferred standard and accepted alternatives produces no deviation, even with deprecated options, because there is no standard to deviate from; deprecated products are visible in the drift (S20).
- **A4 – `entity:delete` for removing an assignment (D9):** removing a connection is a deletion everywhere else.
- **A6 – Restores follow the refinement rule (D2, D3):** a restored cascade is never rejected for a TRM rule; it leaves a violating assignment deleted with its reason and moves a category that would end too deep to the top level, as `continuum/building-block-rules` and `repository/entity-delete` do today.
- **A7 – Incomplete model without a new problem type (D4):** reads answer `missingParts`, writes 422 `CONTINUUM_MODEL_INCOMPLETE`, as `listContinuumBuildingBlocks`, `getContinuumCoverage` and the `approved` filter.
- **A5 – Limits:** 5 levels (BO), 100 SBBs per list, 5000 nodes in the tree (the own taxonomy of change 2 has well under 100; an instance with more needs paging later).

- **Implementation notes (deviations decided along the design):**
  - The node field is `sourcePackage` (as on every entity view), not `origin`.
  - `stale` follows the date shown: a date the reader may not read counts as stale, as never reviewed does.
  - A 422 names the bare list field (`acceptedAlternativeIds`), not an index; the SBB's name is not part of the error.
  - The level and the subtree depth of a move come from two queries instead of one.
  - A missing `If-Match` answers 428 before the 404 of an unknown category (the header is checked before the method runs).
  - The package UUIDs of the new types and properties derive from the existing uuid5 namespace of the package.
  - `uniqueItems` is removed from `acceptedAlternativeIds` and `deprecatedOptionIds` of `TrmCategoryUpdate`: the generated `Set` would hide a duplicate, so the controller answers 400 for an ID twice in a list.
  - A created category sets Last Reviewed to today (the form sets it on every save; creation counts as a first review).
  - The number of statements of a tree read is asserted with the test support `SqlRecorder` instead of Mockito.
  - The feature file is tagged `UC-19` (the TRM use case), not UC-18.
  - The frontend blocks a drop in the browser (`trmTree.ts`) with the same rules as the server; the server decides again on every move.

## Data Model

- **`docs/data-model.puml`:** `continuum_model` gains `trm_category_metatype_id`, `classified_in_metatype_id`, `preferred_standard_metatype_id`, `accepted_alternative_metatype_id`, `deprecated_option_metatype_id` (FK `metatypes.id`), `evaluation_criteria_property_id`, `last_reviewed_property_id` (FK `property_definitions.id`), all `ON DELETE SET NULL` (V70), with a note on D1.
- **`business-objects/trm-category.md`:** realigned to an entity of the metatype "TRM Category": `level` derived from the depth, `parentId` as the entity parent, the assignments and the classification as connection types, `lastReviewedAt` as the property "Last Reviewed", `scope` and `sourcePackage` as the origin marking; BR-04 split into D3's two rules; BR-05 replaced by the cascade (owner decision 2026-12-14); the deviation rule (D5).
- **`business-objects/entity.md`:** `trmClassificationIds` replaced by the connection type "Classified In".
- **`business-objects/solution-building-block.md`:** the relations to TRM categories as connection types.

## API Changes (delta to `api/openapi.yaml`)

- **New operations** (tag "Enterprise Continuum", no `x-oea-status`): `listTrmCategories`, `getTrmCategory` (`x-oea-authorization` `{"access": "permission", "permissions": ["entity:read"]}`), `createTrmCategory`, `updateTrmCategory` (`{"access": "permission", "permissions": ["entity:write"]}`, the description of `updateTrmCategory` names the additional `entity:delete`); the conditions of `updateTrmCategory` per D9; parameters and answers per D4 and D9 (`staleMonths` 1–120, `EntityDetailsIdParam`, `IfMatchRequiredHeader`); answers 200/201, 400, 401, 403, 404, 409 (`entity-blocked`, update only), 412, 422, 428, 429 as applicable.
- **New schemas:** `TrmSbbRef`, `TrmCategoryNode`, `TrmCategoryTree` (`items` `maxItems: 5000`, `truncated`, `missingParts`), `TrmCategory` (with `missingParts`), `TrmCategoryCreate` (`name` `minLength: 1`, `maxLength: 255`; `description`, `evaluationCriteria` `maxLength: 2000`), `TrmCategoryUpdate` (as create plus `preferredStandardId` `[integer, 'null']`, `acceptedAlternativeIds` and `deprecatedOptionIds` `maxItems: 100`, `uniqueItems: true`), `TrmDeviation` (`categories` `maxItems: 20`, `categoryCount`).
- **Changed schemas:** `CatalogRow` gains required `trmDeviation`; `EntityDetails` and `PortalEntityDetail` gain `trmDeviation` (`TrmDeviation` or null); the continuum model schemas, the package section `continuumModel` and the enum of `continuumModelFilled` gain the seven parts; the codes `TRM_PARENT_INVALID`, `TRM_DEPTH_EXCEEDED`, `TRM_PREFERRED_NOT_UNIQUE`, `TRM_SBB_NOT_EXCLUSIVE` are named in the descriptions and 422 answers (`ValidationError.code` is a free string, there is no enum): `setEntityParent`, `createStructuringAid` and `saveDiagramView` (nesting) the parent rules, `batchWriteEntities`, `createConnection`, `saveDiagramView` and `restoreDeletedEntity` the assignment rules; the reason enum of the connections not restored (`endpoint-deleted`, `parent-changed`, `refinement-cycle`) gains `trm-preferred-not-unique` and `trm-sbb-not-exclusive`; the description of `restoreDeletedEntity` names them and the TRM depth.
- **Removed:** `/admin/trm`, `/admin/trm/{id}`, `TRMEntry`, `TRMEntryWrite` (D8), and the four `TRMEntryWrite.*` entries of the string-limit baseline in `scripts/check_openapi_conventions.py` (otherwise reported as stale).
- **Unchanged:** no `x-oea-authorization` of an existing operation; `importContinuumPackage` stays planned.

## Security

- **Authorization:** D9; `check_openapi_authorization.py` covers the four new operations and the four removed planned ones: its summary line stays at 326 operations and goes from 36 to 32 planned; its test asserts only the security-scheme part of the line and needs no change.
- **Audit:** the batch events (D4); `docs/audit-event-catalog.md` updates `metamodel.continuum-model-updated` with the seven parts.
- **Information leak:** the tree and the detail show property values (evaluation criteria, last reviewed, SBB governance status) only when readable without an override role, never audited (as SCR-034, S20); the deviation uses no property value (D5); entities and connections are readable with `entity:read` anyway.
- **Imported protection:** D4; the exception covers the two TRM properties only, nothing else of an imported entity.
- **Input limits:** `name` 1–255 (0 and 256 → 400), `description` and `evaluationCriteria` 0–2000 (2001 → 400), `acceptedAlternativeIds` and `deprecatedOptionIds` 0–100 (101 → 400), `staleMonths` 1–120 (0 and 121 → 400), level 5 accepted and 6 rejected (422), tree at most 5000 nodes (5001 → `truncated`).
- **Denial of service:** `listTrmCategories` reads the categories with their counts in a constant number of statements; the existing rate limit (429) applies.

## Risks / Trade-offs

- **Cascade deletion of a subtree:** a deleted category takes its subcategories and the assignments and classifications with it (owner decision); the preview and the classified-entities warning make it visible, and a restore brings everything back.
- **Rules on every write path:** two more rule families in the batch, as the refinement rules; their cost is one statement per new connection of an assignment type, and none for other types.
- **Deviation is the same for every reader:** no read restriction applies, because the rule uses only connections; a reader who cannot read an SBB's status still sees the deviation, which reveals only connections.
