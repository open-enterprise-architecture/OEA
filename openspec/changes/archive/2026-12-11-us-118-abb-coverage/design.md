# Design

## Context

- **Owner decisions** (see the proposal): building blocks are entities of metatypes of `oea-starter-continuum` (2026-12-07), the package holds types only (2026-12-10), multiple refinement and the protection of imported building blocks (2026-12-11), and the decisions of 2026-12-11 for change 7: coverage of an approved ABB by direct conformance or by an instance of an implementing SBB; both counts and the implementing SBBs in the table; the gap rate; the detail with links; the empty state; the coverage of the blueprint's target ABBs in SCR-065; the filter by plateau or solution; the standards drift with prohibited and deprecated SBBs (deprecated as a new continuum model part); technology diversity in S21; `entity:read`, read restrictions like 5b D2, not in the portal.
- **Continuum model** (`ContinuumModels`, `ContinuumModelStore`, V66, V68): eighteen parts; the analysis reads `abb`, `sbb`, `implements`, `instanceOf`, `conformsTo`, `continuumLevel`, `governanceStatus`, `prohibitedStatus`, `architectureGovernanceStatus`, `approvedStatus`, and for the blueprint `referenceArchitecture`, `composedOf`. A rule or read whose parts are unset does not apply (5a). Role metatypes count with their subtypes (`ContinuumNotices.family`).
- **Predecessor 5b** (`ContinuumNotices.prohibited`, D1, D2): an entity uses a prohibited product when it is active and the source of an active instance-of connection (or subtype) to an active entity with the prohibited value; a product counts only when the reader reads its status **without** an override role, such reads are not audited, deleted entities are never named or counted.
- **Predecessor 6** (`PlateauBlueprints`, D7, D10): `getPlateauBlueprint` lists the active composed-of ABBs and patterns of the blueprint (each at most 200) for the plateau read permissions; plateau readers without `entity:read` see the names, not the values.
- **Content of plateaus and solutions** (`PlateauContentStore`, `solution/plateaus` "Content of a plateau", `solution/solution-baseline`): the content of a target or transition plateau is its basis (the catalog, or the content of its predecessor plateaus up to the baseline: `layersOfPlateau`) with the deltas of the active solutions (not `implemented`, not `archived`) that target it; the baseline's content is the catalog. A delta `retiring` marks its entity as retiring, a delta `new` proposes an entity without ID, a delta `modified` overlays values. Connections cannot be proposed (a delta `new` with a connection metatype is rejected), but an existing connection can be retired.
- **Permissions:** solutions and their baselines are read with `entity:read` (`getSolution`, `listSolutionLandscape`); plateaus with `plateau:write`, `plateau:go-live` or `solution:write` (`listPlateaus`, `getPlateau`).
- **Owner answers to the check of the change (2026-12-11):** (1) readers with `entity:read` may filter the analysis by any plateau without a plateau permission; the analysis thereby exposes plateau names and the covered and drifting entities of a plateau to them; `listPlateaus` stays as it is. (2) In a plateau or solution scope the governance statuses (approved, prohibited, deprecated) come from the planned state of the scope, including deltas `modified` that change a status, so within a scope a solution can approve its own ABBs; the repository scope keeps the repository values. A2–A4 stay.
- **Contract:** `getConformanceResult` (`GET /admin/conformance`, planned) checks entities against metamodel rules (`ConformanceViolation` with `ruleId` and `severity`); it is not the analysis of UC-20.
- **Screens:** SCR-036 is a `legacy-mockup` (`docs/screens/conformance-light.svg`, `conformance-dark.svg`); SCR-034 is reached by the header link "Enterprise Continuum" (`/continuum`); SCR-065 lists the target with `PlateauBlueprintInfo`.

## Goals / Non-Goals

**Goals:** the ABB coverage with the gap rate, the table and the detail (US-118 AC1–AC3); the standards drift for prohibited and deprecated SBBs (US-119 AC1, AC3); the filter by plateau or solution (UC-20 A4); the coverage of a blueprint's target ABBs (owner decision 4).

**Non-Goals:**

- technology diversity, the TRM deviation report, "without SBB reference but TRM category set" and the TRM columns (US-119 AC2, US-120, UC-20 section 3, A3): S21;
- the export as PDF or CSV and the executive summary (UC-20 A2), a snapshot or cache, a trend over time;
- the notice "possibly missing TRM assignment" and "Search entities" of UC-20 A1;
- "last changed by whom and when" in the drift list (UC-20 step 4); the entity details (SCR-012) answer it;
- coverage through refinement (an entity conforming to a refining ABB does not cover the refined ABB: "directly", owner decision 1);
- the analysis in the web portal (owner decision 7), a dashboard widget, an audit of the analysis;
- a filter by continuum level or metatype on SCR-036; coverage of patterns (they have no conformance relation);
- planned levels and names in a scope (only the statuses are planned, D2).

## Decisions

### D1 – Coverage rule

For an ABB **A** (an active entity of the `abb` metatype or a subtype) in a scope (D2):

| Count | Definition |
|---|---|
| **conforming entities** | the distinct active entities that are the source of an active connection of the `conformsTo` metatype (or a subtype) whose target is A |
| **implementing SBBs** | the distinct active entities that are the source of an active connection of the `implements` metatype (or a subtype) whose target is A |
| **entities via SBB** | the distinct active entities that are the source of an active connection of the `instanceOf` metatype (or a subtype) whose target is one of the implementing SBBs of A |
| **covered** | conforming entities + entities via SBB > 0 (an entity counted in both counts covers once) |

- **Subtypes count** for the ABB metatype and the three connection metatypes, as in every rule of 5a, 5b and 6 (owner question "whether subtypes of the roles count"): an organization that specializes "Conforms To" expects its subtype to conform.
- **No metatype check of the sources:** "Conforms To" and "Instance Of" have no source constraint in the package (any entity may conform), and "Implements" allows only SBBs as source, so the source of an implements connection is counted as implementing SBB without checking the `sbb` part (as 5b D1 does not check the target of "Instance Of"). An SBB that conforms directly counts as conforming entity.
- **The governance status of the SBB does not matter for coverage:** an entity using a prohibited SBB that implements A still covers A; the drift (D4) shows it.
- **Direct only:** refinement does not propagate coverage (Non-Goals).
- **Approved ABBs** (D7): the coverage table lists only ABBs whose `architectureGovernanceStatus` value is `approvedStatus` – in a plateau or solution scope the planned value of the scope (D2) – readable without an override role. The **gap rate** = uncovered approved ABBs / approved ABBs × 100, rounded half up to one decimal (US-118 AC1: 2 of 5 → 40.0; UC-20: 14 of 52 → 26.9); null without approved ABBs.
- **Missing parts:** with `abb`, `architectureGovernanceStatus` or `approvedStatus` unset there are no approved ABBs (gap rate null); with `conformsTo` unset the conforming count is 0; with `implements` unset the implementing SBBs and the entities via SBB are 0; with `instanceOf` unset the entities via SBB are 0. The answer lists the unset parts it needs in `missingParts` (in the order of the continuum model), and SCR-036 shows "The continuum model is incomplete".

### D2 – Scope: repository, plateau or solution

One rule for the filter of UC-20 A4 and for the blueprint coverage (owner decision 4: "consistent with the A4 filter"):

| Scope | Parameter | Content |
|---|---|---|
| **repository** | neither | every active entity and connection |
| **plateau** P | `plateauId` | the content of P (`solution/plateaus` "Content of a plateau"): for the baseline the catalog, so the same as the repository; for a target or transition plateau its basis layers (`layersOfPlateau(P)`) and P itself, i.e. the deltas of the active solutions of these plateaus apply |
| **solution** S | `solutionId` | the state of S: its baseline (the catalog in project mode or for a plateau with basis `catalog`, otherwise the content of the predecessor plateaus `layers(S)`) and the deltas of S itself; other solutions of the same plateau do not apply |

Within a scope:

- **Retired is absent:** an entity or a connection with a ranked delta `retiring` of a solution of the scope (the CTE `retired` of `PlateauContentStore` without the element filter) does not count – neither as ABB, SBB, conforming entity, instance nor as connection. This is "the entities of the plateau": what the plateau keeps when it goes live. The rule applies to every entity the analysis reads, so an ABB retired in a plateau is not part of that plateau's analysis, and its detail answers 404 in that scope.
- **Proposed entities do not count:** an entity of a delta `new` has no ID and no connection (connections cannot be proposed), so it can neither conform nor be an instance. A proposed ABB is not an ABB of the analysis.
- **Planned statuses (owner decision 2026-12-11):** the values of `architectureGovernanceStatus` and `governanceStatus` are those of the planned state of the scope: for an entity whose status a ranked delta `modified` of the scope changes, the after value of the last ranked delta (layers in order, then the last change; in a solution scope the solution's own delta ranks last), a removed value counts as none; otherwise the repository value. So a delta that approves an ABB lists it as approved in its plateau and solution, but not in the repository; a delta that prohibits an SBB shows drift in the scope. The repository scope reads the repository values. Levels and names stay those of the repository (the owner decision names the statuses; the level is not part of the coverage rule). The blueprint coverage (D8) reads no status.
- **Reading the planned values:** `PlateauContentStore.plannedValues(layers, ownSolutionId, propertyDefIds)`, the bulk form of `overlay`: one statement on the CTE `ranked` (with the own solution's deltas appended at the highest rank) joining `entity_delta_property_values` for the two status properties, `DISTINCT ON (entity_id, property_def_id)` by rank and change; it answers the planned enum values per entity and property, applied in Java over the repository values read before.
- **Deleted is never counted:** deleted entities and connections count in no scope (ADR-019, 5b D2).
- **Realized plateau:** its content cannot be reconstructed (its solutions are implemented, the catalog has moved on): `plateauId` of a realized plateau → 422 naming `plateauId` with "The plateau is realized; its content is the current repository or a later plateau." An unknown plateau → 422 naming `plateauId` ("Unknown plateau."). SCR-036 does not offer realized plateaus.
- **Closed solution:** a solution `implemented` (its deltas are in the repository) or `archived` (discarded) → 422 naming `solutionId` ("The solution is closed."); an unknown one → 422 naming `solutionId` ("Unknown solution."). SCR-036 offers active solutions only.
- **Both parameters** → 400 ("Filter by a plateau or by a solution, not both.").
- **Implementation:** `AnalysisScopes.resolve(plateauId, solutionId)` answers the scope (kind, ID, name, layers, own solution) and the set of retired entity IDs in one query (`PlateauContentStore.retiredIn(layers, solutionId)`, an array of the entity IDs with a ranked `retiring` delta, elements and connections); the analysis queries take this array as a parameter (`NOT (id = ANY(?))`). Retired sets are small (the deltas of a few solutions).

### D3 – `getContinuumCoverage` and `getContinuumCoverageDetail`

**`GET /continuum/coverage`** (`getContinuumCoverage`, tag "Enterprise Continuum"):

| Parameter | Rule |
|---|---|
| `plateauId`, `solutionId` | UUID, optional, at most one (D2); a malformed UUID → 400 |
| `coverage` | `all` (default), `covered`, `uncovered`; another value → 400 |
| `q` | part of the ABB name, ignoring case, 0–100 characters (101 → 400) |
| `sort` | `name` (default: name ignoring case, then ID) or `gaps` (uncovered first, then conforming + via-SBB count ascending, then name, then ID); another value → 400 |
| `pageSize` | 1–200, default 50 (0 and 201 → 400) |
| `cursor` | the `nextCursor` of the same query (same scope, filters and sort), at most 2000 characters; a cursor of another query, a forged or over-long one → 400 |

Answer `ContinuumCoverage`:

- `scope` (`ContinuumAnalysisScope`: `kind` `repository`, `plateau` or `solution`; `id`, `name`, null for the repository);
- `missingParts` (D1);
- `abbCount`: the active ABBs of the scope, whatever their status (for US-118 AC3; ABBs are entities, not restricted);
- `approvedAbbCount`, `uncoveredAbbCount`, `gapRate` (D1), over all approved ABBs of the scope, independent of `q`, `coverage` and paging;
- `items`: `ContinuumCoverageRow` – `abb` (`entityId`, `name`), `metatype`, `level` (`ContinuumLevelValue` or null), `levelRestricted`, `conformingCount`, `viaSbbCount`, `implementingSbbs` (the first 5 by name, then ID, as `ContinuumBuildingBlockRef`: owner decision 1 "it also shows the implementing SBBs"), `implementingSbbCount`, `covered`;
- `nextCursor`.

**`GET /continuum/coverage/{id}`** (`getContinuumCoverageDetail`, `EntityDetailsIdParam`, `plateauId`, `solutionId` as above). Answer `ContinuumCoverageDetail`:

- `abb`, `metatype`, `level`, `levelRestricted`, `approval` (`approved`, `not-approved`, or `unknown` while a part is unset or the status is not readable without an override role; the planned value in a scope), `covered`, `scope`, `missingParts`;
- `implementingSbbs`: `ContinuumCoverageSbb` (`entityId`, `name`, `governanceStatus` string or null, `governanceStatusRestricted`, `instanceCount` – its active instances in the scope), at most 200 by name then ID, with `implementingSbbCount`;
- `conformingEntities`: `ContinuumCoverageEntity` (`entityId`, `name`, `metatype`), at most 200 by name then ID, with `conformingCount`;
- `instances`: `ContinuumCoverageEntity` plus `via` (the implementing SBBs it is an instance of, at most 5 by name, as `ContinuumBuildingBlockRef`) and `viaCount`, at most 200 by name then ID, with `viaSbbCount`.
- **404** for an unknown or deleted entity, an entity that is not of the `abb` metatype (or a subtype), an ABB retired in the scope, and while the `abb` part is unset. The detail serves every active ABB, approved or not (the blueprint target lists unapproved ABBs too, D8); its counts follow D1.
- **AC2:** every listed SBB and entity is a link (`EntityName`, "Show details", SCR-012).

**Limits:** 200 per list as in `getPlateauBlueprint`; the detail is not paged, the counts tell the rest and SCR-036 shows "+n more".

### D4 – `listContinuumDrift`

An active entity of the scope **uses a product with status X** when it is the source of an active connection of the `instanceOf` metatype (or a subtype) whose target is active and has the value X of the `governanceStatus` property – in a plateau or solution scope the planned value (D2) – readable by the reader without an override role (5b D1, D2, applied in the scope of D2). X is `prohibitedStatus` or `deprecatedStatus` (D5).

**`GET /continuum/drift`** (`listContinuumDrift`):

| Parameter | Rule |
|---|---|
| `plateauId`, `solutionId` | as D3 |
| `status` | `prohibited`, `deprecated` or absent (both); another value → 400 |
| `q` | part of the entity name, 0–100 characters (101 → 400) |
| `pageSize` | 1–200, default 50 (0, 201 → 400) |
| `cursor` | as D3 |

Answer `ContinuumDrift`: `scope`, `missingParts` (`instanceOf`, `governanceStatus`, `prohibitedStatus`, `deprecatedStatus` while unset), `prohibitedEntityCount` and `deprecatedEntityCount` (the distinct entities using at least one such product, over the whole scope, independent of `status`, `q` and paging; an entity using both counts in both), `items` (`ContinuumDriftEntry`: `entityId`, `name`, `metatype`, `products` – `ContinuumDriftProduct` with `entityId`, `name`, `status` `prohibited` or `deprecated`, prohibited first, then by name, at most 20 – and `productCount`), `nextCursor`. Sorted by entity name ignoring case, then ID. With `status` only the products of that status are listed and counted in the entry.

- **Without its value part** a status counts nothing (`prohibitedStatus` unset: no prohibited entity; `deprecatedStatus` unset: no deprecated entity).
- **The same rule as the notice of 5b:** an entity of the drift with a prohibited product shows the notice in SCR-012; the counts can differ from the catalog markers only by the scope.

### D5 – Continuum model part `deprecatedStatus` and package 1.2.0

The SBB governance status of `oea-starter-continuum` already has the value `deprecated` (ID `33d3d5cf-c695-5602-aaa4-ffaaa48f73b6`), but no part names it; an instance may use another property or value, so the drift needs a part as for prohibited.

- **Migration V69 `continuum_deprecated_status`:** `continuum_model.deprecated_status_value_id UUID NULL REFERENCES property_enum_values (id) ON DELETE SET NULL`; no new grant (the table grants of `oea_app` cover the column, as in V68 – verified in the migration test).
- **`ContinuumModels.Part.DEPRECATED_STATUS`** (`deprecatedStatus`, `ENUM_VALUE`, `property()` = `GOVERNANCE_STATUS`) after `approvedStatus` (API order: nineteen parts); `ContinuumModelStore`, `ContinuumModel`, `ContinuumModelWrite`, the package section and `continuumModelFilled` follow. The checks of value parts apply: without `governanceStatus` → 422 naming `deprecatedStatus`; a value of another property → 422; deletion of the value or of the property unsets it.
- **Distinct values:** `deprecatedStatus` equal to `prohibitedStatus` → 422 naming `deprecatedStatus` ("The deprecated and the prohibited value must differ."); a product is either prohibited or deprecated.
- **Package 1.2.0:** `packageVersion` 1.2.0, `continuumModel.deprecatedStatus` = the value `deprecated` of "SBB Governance Status", the description names the drift; no other element changes, every ID stays. "Update to 1.2.0" on SCR-030 fills the unset part (the precedent of 1.0.0 → 1.1.0); a fresh import fills nineteen parts. A version number for a change of the continuum model section only: the shipped content changed, and the update must be offered to instances that imported 1.1.0.
- **SCR-030** (group "Governance"): the select "Deprecated value" below "Prohibited value", offering the values of the SBB governance status, cleared when that property changes; the client sends all nineteen parts.
- **Audit:** `metamodel.continuum-model-updated` names `deprecatedStatus` among its parts; a package import that fills it lists it in `continuumModelFilled`.

### D6 – Queries, paging and performance

The analysis is computed on every read (UC-20 BR-02). Query budget per request, independent of the number of ABBs, entities and the page size:

| Operation | Queries |
|---|---|
| `getContinuumCoverage` | the model (1), the metatype bases (1), the enum value texts (1), the scope and its retired set (≤ 2), the planned statuses of a plateau or solution scope (1), the active ABBs of the scope with level and architecture status (1), the counts of all approved ABBs (1, three aggregates in one statement), the names of the implementing SBBs of the page (1), the property access snapshot and its prefetch for a restricted status or level (≤ 2) – at most 12 |
| `getContinuumCoverageDetail` | as above without the ABB list, plus the three lists with their counts (1 each) and the SBB statuses (1) – at most 11 |
| `listContinuumDrift` | the model, bases and value texts (3), the scope (≤ 2), the planned statuses of a plateau or solution scope (1), the instance-of uses of the scope's active SBBs with their repository status (1), the snapshot (≤ 2), the names and metatypes of the page (1) – at most 10 |
| `getPlateauBlueprint` | unchanged plus the retired set (1) and one aggregate for the coverage of the listed and counted ABBs (1) |

- **Coverage:** the active ABBs of the scope with their repository architecture status are read once and the planned values of the scope applied; the readability filter without override runs in Java (as `ContinuumNotices.prohibited`); the counts for all approved ABB IDs come from one statement with three CTEs (conforming, implementing, via SBB) over `entity_connections` by target; the summary, the filters `q` and `coverage`, the sort and the page are computed in memory from these rows. The cursor is an opaque, signed keyset (`CatalogCursors`) of the sort key, the lower-case name and the ID, bound to a hash of the scope, the filters and the sort.
- **Drift:** one statement reads the (source, target, repository value) triples of the scope's active instance-of connections; in a plateau or solution scope the planned values are applied before filtering for the prohibited and deprecated values (a delta can prohibit an SBB whose repository status is approved, so the statement cannot filter by value there; in the repository scope it does); readability is filtered in Java; entities are grouped, counted, filtered by `q` and paged in memory with the same cursor.
- **Scale assumption:** the in-memory step is bounded by the number of ABBs (thousands at most) and of instance-of uses of deprecated or prohibited products (tens of thousands at most); one row is a few dozen bytes.
- **Target:** with 1,000 approved ABBs, 200 SBBs, 10,000 active entities each with one conforms-to and one instance-of connection, and one active solution retiring 100 entities, the 95th percentile of the server-side processing time stays below 1 s for `getContinuumCoverage` (first page and a page through the cursor, repository and plateau scope) and for `listContinuumDrift`, and below 500 ms for `getContinuumCoverageDetail`; measured by an automated test in `mvn verify` like `catalog/catalog-query-latency`, with a query count assertion.
- **Indexes:** none new. The statements use `entity_connections_target` (connections to the ABBs and SBBs), the primary key of `entities` with `entities_active` (active metatype filter), `entity_property_values_unique (entity_id, property_def_id)` (status and level), `solutions_to_plateau` and `entity_deltas_solution` (the retired set and the planned values; `entity_delta_property_values` by `delta_id`). The latency test checks the plans with `EXPLAIN` for index use on `entity_connections`; if a sequential scan on `entity_connections` remains at the test scale, the implementation adds the index in V69 and records it here.

### D7 – Read restrictions

Following 5b D2 and 6 D10 (owner decision 7); the rules apply to the planned values of a scope as to the repository values (the readability of the property on the entity, as for delta values in `solution/solution-deltas`):

- **Architecture governance status:** an ABB is approved for the reader only when its status value is readable **without** an override role (`snapshot.readableFor && !throughOverrideFor`). An ABB whose status the reader cannot read that way is not listed, not counted in `approvedAbbCount` and does not influence the gap rate; it still counts in `abbCount` (entities are not restricted). The detail answers `approval` `unknown`.
- **SBB governance status:** a product counts in the drift only when its status is readable without an override role; otherwise the entity does not use it for this reader. In the detail, the status of an implementing SBB is shown only when readable that way, otherwise null with `governanceStatusRestricted`.
- **Continuum level:** shown only when readable without an override role, otherwise null with `levelRestricted`.
- **No audit:** no value is read through an override role, so no `property-override-access` is written; the analysis is a read of entities and connections, which are not audited (5b D9). An override holder reads the value on the entity itself, audited as before.
- **Entities and connections** are not restricted (catalogs, connections tab, library): naming conforming entities, instances and SBBs reveals nothing a reader with `entity:read` cannot list. Deleted ones are never named or counted.
- **The result depends on the reader:** two readers with different property roles can see different approved ABBs, gap rates and drift counts. SCR-036 says so in a hint below the summary ("Counts include only values you may read.").

### D8 – Coverage of the blueprint's target ABBs (SCR-065)

- **`getPlateauBlueprint`:** each entry of `abbs` becomes `PlateauTargetAbb` (`entityId`, `name`, `covered` boolean or null) and the answer gains `coveredAbbCount` (integer or null, over all target ABBs, also beyond the 200 listed). `covered` follows D1 in the plateau scope of D2 for **every** target ABB, approved or not (the blueprint was approved as a whole; its ABBs are the target whatever their own status), and ignores read restrictions of values because it uses connections only. For a **realized** plateau `covered` and `coveredAbbCount` are null (D2). A target ABB retired in the plateau counts as not covered and stays listed (it is still composed into the blueprint). Patterns get no coverage.
- **Plateau readers without `entity:read`** see `covered` (a flag derived from connections, no entity named, owner decision 2026-12-11 of change 6 on names); the names of the covering entities are only on SCR-036, which needs `entity:read`.
- **SCR-065:** in "Target building blocks" the heading "ABBs (n) – m covered" and per ABB the badge "Covered" or "Gap"; no badges on a realized plateau; the link "Open in conformance analysis" (to `/continuum/analysis?plateau=<id>`) for holders of `entity:read`, who may use every plateau as scope (owner decision 2026-12-11), not for a realized plateau.

### D9 – SCR-036 "Conformance analysis"

- **Route and navigation:** `/continuum/analysis` (name `continuum-analysis`), in the client only, not in the portal; the header link "Enterprise Continuum" stays and leads to SCR-034; SCR-034 and SCR-036 share the tabs "Library" and "Conformance analysis" (de "Bibliothek", "Konformitätsanalyse"), shown with `entity:read`. The state (scope, `q`, `coverage`, `sort`, drift `status` and `q`) is kept in the URL.
- **Scope select** at the top: "Whole repository" (default), the group "Plateaus" (the baseline and the target and transition plateaus from the new `listContinuumAnalysisPlateaus`, for every reader with `entity:read`) and the group "Solutions" (the active solutions from `listSolutions`); a 422 naming the scope parameter shows "The selected plateau or solution is no longer available" and falls back to the repository.
- **Plateaus for the scope select:** `listContinuumAnalysisPlateaus` (`GET /continuum/analysis/plateaus`, `entity:read`) answers `items` of `ContinuumAnalysisPlateau` (`id`, `name`, `status` `baseline`, `target` or `transition`) – the plateaus that are not realized, in the order of `listPlateaus`, not paged (plateaus are few, `maxItems: 500` as a technical bound), nothing else of a plateau, nothing audited. A dedicated operation rather than a change of `listPlateaus` (which stays as it is) or of the analysis answer (the select is needed before the first analysis and also for SCR-065 links); `PlateauStore` provides the list.
- **Notice** "The continuum model is incomplete" with the missing parts and, for `metamodel:write`, the link to SCR-030.
- **Section "ABB coverage":** three figures – "Approved ABBs", "Without coverage", "Gap rate" (as answered, a trailing ".0" dropped: "40%", "26.9%"; "–" without approved ABBs); the hint of D7; the filters name and coverage ("All", "Covered", "Gaps") and the sort ("Name", "Gaps first"); the table "ABB" (`EntityName`), "Level" ("Restricted" when restricted), "Conforming entities", "Entities via SBB", "Implementing SBBs" (the names, "+n" beyond 5), "Coverage" (badge "Covered" or "Gap"); per row the action "Show coverage" opening a slideover with the three lists of D3 as links, "+n more" beyond 200, and the SBB status badges; "Load more".
- **Empty states:** `abbCount` 0 → "No architecture building blocks yet. Create them in the Enterprise Continuum library first." (de "Noch keine Architektur-Bausteine. Lege sie zuerst in der Bibliothek des Enterprise Continuum an.") with the link "Open library" (US-118 AC3, owner decision 3); ABBs but no approved one → "No approved ABBs. The coverage counts approved architecture building blocks only."; no match of the filters → "No ABB matches the filters."
- **Section "Standards drift":** two figures "Entities with prohibited products" (error colour) and "Entities with deprecated products" (warning colour), each a filter toggle; the name filter; the table "Entity" (`EntityName`, US-119 AC3), "Entity type", "Products" (names with the badge "Prohibited" in red or "Deprecated" in amber, US-119 AC1, "+n" beyond 20); "Load more"; empty: "No entity uses a prohibited or deprecated product."
- **No technology diversity section** (S21) and no export.
- **Story** `frontend/src/screens/SCR-036-conformance-analysis.stories.ts` (default with data, empty state, incomplete model, plateau scope, detail open); the generated `SCR-036-light.png` and `-dark.png` replace `conformance-light.svg` and `conformance-dark.svg`, which are deleted; SCREENS.md sets SCR-036 to `implemented` with a description; SCR-034 and SCR-065 descriptions name the tab and the coverage.

### D10 – Planned `getConformanceResult`

It stays `x-oea-status: planned`: it checks entities against metamodel rules (rule IDs, severities, the rule engine of REQ-185), a different analysis with a different shape (`ConformanceResult`, allowlisted in `check_openapi_conventions.py`). Implementing it as the coverage would misname both. Its summary changes from "Conformance analysis (SCR-036)" to "Metamodel rule conformance (planned)", and its description says that the continuum conformance of SCR-036 is served by `getContinuumCoverage` and `listContinuumDrift`. No allowlist entry changes.

### D11 – Authorization and audit

| Operation | Permission | Audit |
|---|---|---|
| `getContinuumCoverage`, `getContinuumCoverageDetail`, `listContinuumDrift`, `listContinuumAnalysisPlateaus` (new) | `entity:read`, also for a plateau scope (owner decision 2026-12-11) | none |
| `getPlateauBlueprint` | unchanged (`plateau:write`, `plateau:go-live`, `solution:write`) | none |
| `getContinuumModel`, `updateContinuumModel` | unchanged | `metamodel.continuum-model-updated` naming `deprecatedStatus` |

- **Plateau scope with `entity:read` (owner decision 2026-12-11):** the analysis and `listContinuumAnalysisPlateaus` expose to readers with `entity:read` the names and statuses of the plateaus that are not realized and, per plateau, the covered and drifting entities and the planned statuses of its building blocks – also to readers without a plateau permission. Plateau dates, descriptions, solutions and deltas stay behind the plateau permissions; `listPlateaus` and `getPlateau` are unchanged.
- **Order of answers:** 401, 403 (`entity:read`), 400 (parameters, cursor), 422 (scope), 404 (detail).
- **Not in the portal:** no `portal:read` operation, no portal route.
- **No new permission, no new audit event.**

## Assumptions

- **Owner decision 2026-12-11 (formerly A1) – Planned statuses in a scope (D2):** a delta that changes a governance status changes the analysis of its plateau and solution; within a scope a solution can approve its own ABBs. The repository scope keeps the repository values.
- **Owner decision 2026-12-11 – Plateau scope with `entity:read` (D11):** every reader with `entity:read` may use every plateau that is not realized as scope.
- **A2 – Blueprint coverage over all target ABBs (D8):** the target ABBs of an approved blueprint are covered or not whatever their own status, because the blueprint is the target as a whole.
- **A3 – Realized plateaus are not a scope (D2):** a realized plateau's content is not stored; analysing it against today's repository would be misleading.
- **A4 – Retired is absent in the scope (D2):** an entity retired by a solution of the scope does not cover an ABB in that scope, because the plateau will not contain it.

## Data Model

- **`docs/data-model.puml`:** `continuum_model` gains `deprecated_status_value_id` (FK `property_enum_values.id`, `ON DELETE SET NULL`, V69) with a note on D5; the relation note "the four value parts (V66, V68, V69)".
- **`business-objects/architecture-building-block.md`:** the coverage (D1) as a derived read: covered, conforming entities, entities via SBB, implementing SBBs; the gap rate.
- **`business-objects/solution-building-block.md`:** the deprecated value as a continuum model part (D5) and the drift (D4) as a derived read.
- **`business-objects/plateau.md`:** the coverage of the blueprint's target ABBs among the entities of the plateau (D8, D2).

## API Changes (delta to `api/openapi.yaml`)

- **New operations** (tag "Enterprise Continuum", `x-oea-authorization` `{"access": "permission", "permissions": ["entity:read"]}`, no `x-oea-status`; 200, 400, 401, 403, 422, 429, and 404 for the detail):
  - `getContinuumCoverage` (`GET /continuum/coverage`): query `plateauId`, `solutionId` (`format: uuid`), `coverage` (enum `all`, `covered`, `uncovered`), `q` (`maxLength: 100`), `sort` (enum `name`, `gaps`), `pageSize` (1–200, default 50), `cursor` (`maxLength: 2000`); answer `ContinuumCoverage`;
  - `getContinuumCoverageDetail` (`GET /continuum/coverage/{id}`, `EntityDetailsIdParam`): query `plateauId`, `solutionId`; answer `ContinuumCoverageDetail`;
  - `listContinuumDrift` (`GET /continuum/drift`): query `plateauId`, `solutionId`, `status` (enum `prohibited`, `deprecated`), `q`, `pageSize`, `cursor`; answer `ContinuumDrift`.
  - `listContinuumAnalysisPlateaus` (`GET /continuum/analysis/plateaus`): no parameter; answer `ContinuumAnalysisPlateauList` (`items` of `ContinuumAnalysisPlateau`: `id` uuid, `name`, `status` enum `baseline`, `target`, `transition`; `maxItems: 500`); 200, 401, 403, 429.
  The descriptions name D1–D4, D7 and D11 (the planned statuses of a scope, the 422 details, the read rule, no audit).
- **New schemas:** `ContinuumAnalysisScope` (`kind` enum `repository`, `plateau`, `solution`; `id` uuid or null; `name` string or null); `ContinuumCoverage` (`scope`, `missingParts` array of the part enum, `abbCount`, `approvedAbbCount`, `uncoveredAbbCount` integer ≥ 0, `gapRate` number 0–100 or null, `items` of `ContinuumCoverageRow`, `nextCursor`); `ContinuumCoverageRow` (`abb` `ContinuumBuildingBlockRef`, `metatype` `MetatypeSummary`, `level` `ContinuumLevelValue` or null, `levelRestricted`, `conformingCount`, `viaSbbCount`, `implementingSbbs` `maxItems: 5`, `implementingSbbCount`, `covered`); `ContinuumCoverageDetail` (D3; arrays `maxItems: 200`, `via` `maxItems: 5`); `ContinuumCoverageSbb`; `ContinuumCoverageEntity`; `ContinuumDrift` (`scope`, `missingParts`, `prohibitedEntityCount`, `deprecatedEntityCount`, `items` of `ContinuumDriftEntry`, `nextCursor`); `ContinuumDriftEntry` (`products` `maxItems: 20`, `productCount`); `ContinuumDriftProduct` (`status` enum `prohibited`, `deprecated`); `PlateauTargetAbb` (`entityId`, `name`, `covered` boolean or null); `ContinuumAnalysisPlateau` and `ContinuumAnalysisPlateauList`. All members required; the paging envelopes use `items` and `nextCursor` (`check_openapi_conventions.py`).
- **`PlateauBlueprint`:** `abbs` items `PlateauTargetAbb`; new required `coveredAbbCount` (`[integer, 'null']`, `minimum: 0`); the description of `getPlateauBlueprint` names the coverage (D8).
- **Continuum model:** `deprecatedStatus` (`ContinuumModelValuePart`) required in `ContinuumModel`, optional in `ContinuumModelWrite` (described "an enum value of the SBB governance status, other than `prohibitedStatus`; needs `governanceStatus`"), in the package section `continuumModel` and in the enum of `continuumModelFilled`; the descriptions of `updateContinuumModel` (nineteen parts, distinct value parts) and of the package section.
- **`getConformanceResult`:** summary and description per D10; `x-oea-status: planned` stays.
- **Tag** "Enterprise Continuum": description names SCR-036 and change us-118-abb-coverage.
- **Unchanged:** no `x-oea-authorization` of an existing operation changes; no planned operation becomes implemented; no operation is removed.

## Security

- **Authorization:** D11; `check_openapi_authorization.py` and its test cover the four new operations (the summary line counts four more implemented operations; the test is adjusted to it).
- **Audit:** none new (D7, D11); `docs/audit-event-catalog.md` updates `metamodel.continuum-model-updated` with `deprecatedStatus`.
- **Information leak:** D7 – statuses (planned or not) and levels only when readable without an override role, never audited; deleted entities never named or counted; plateau names and the analysis per plateau are open to `entity:read` by owner decision (D11), nothing else of a plateau.
- **Input limits:** (`listContinuumAnalysisPlateaus` takes none) `q` 0–100 (101 → 400); `pageSize` 1–200 (0, 201 → 400); `cursor` at most 2000 characters, signed and bound to its query (2001, a forged one or one of another query → 400); `plateauId`, `solutionId` UUIDs (malformed → 400, both → 400); `coverage`, `sort`, `status` enums (another value → 400); the entity ID of the detail ≥ 1 (0 → 400); answer lists at most 200 (detail, blueprint target), 20 (drift products), 5 (`via`).
- **Denial of service:** the query budget of D6 is constant per request; in-memory work is bounded by the ABB and use counts of the instance; the existing rate limit (429) applies.

## Risks / Trade-offs

- **In-memory sorting and paging:** simpler than SQL keyset paging over aggregates and correct under per-entity read restrictions; it reads all approved ABBs and all drift uses on every page. Bounded by D6; if an instance outgrows it, the aggregate can move to SQL for readers without restricted statuses.
- **Results depend on the reader** (D7): deliberate, as for the notices of 5b; the hint on SCR-036 says it.
- **Planned statuses differ from the repository:** a scope can show an ABB as approved that the repository does not; SCR-036 names the scope at the summary so the figures are not mistaken for the repository's.
- **Package 1.2.0 for one part:** an instance that imported 1.1.0 must choose "Update to 1.2.0" or set the part on SCR-030; until then the drift lists prohibited products only and names the missing part.
- **Blueprint coverage for plateau readers without `entity:read`:** they learn whether an ABB is covered in the plateau, not by which entities; accepted as a derived flag.
