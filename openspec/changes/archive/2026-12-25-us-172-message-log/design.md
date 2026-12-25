# Design

## Context

- Missing mandatory values are computed, not stored (`EntityValueRead.missingMandatory` from `MetatypeRules` and the values of the entity). "Has a value" means a row in `entity_property_values` for entity and property (`DiagramShapeStore.valueProperties`); a cleared value deletes its row. Its names are not filtered by visibility. Missing recommended values (`necessity=warning`) show only as warnings of a write. `entity_mandatory_marks` is bookkeeping of metamodel edits and restores, not the source of incompleteness.
- `MetatypeRules.load` resolves inheritance (a metatype carries the mappings of its base types) and the date of validity (latest `valid_from` not after today); only metatypes of the instance configuration. The structuring aid has no properties (US-136), so it never has a missing value.
- `solution_open_issues` holds the violations a go-live took live: `mandatory-missing`, `invalid-value`, `not-in-metamodel`. `EntityBlocks.holding` evaluates in Java which unresolved ones still hold; today it reads entity and values once per issue. An entity with such an issue is blocked: every write (`EntityBatch`, restore, hierarchy, deletion, deltas) answers 409 `entity-blocked` until the issue is resolved in the dialog "Open issues" of the solution (SCR-064). The dialog lists the pending issues only and is opened by a button that needs `solution:write` or `entity:write`; the page lists every issue with its state. No address parameter opens it.
- `PropertyAccess.Snapshot` answers per property, for `connection-scoped` ones per entity, who may read; `prefetch` answers the scope of many entities with one query per scoping type, and `ScopeStore.inScope(alias, …)` gives the same check as SQL. An override role widens `readableFor`; aggregates use `readableCompletely`, which it does not widen (design D4 of us-056).
- `entity_version_headers.id` is a `BIGSERIAL` primary key, written by every entity write including restores and the removal of values by the metamodel; a deletion and an undeletion write no version (they get a row of their own in `entity_lifecycle_events`, V78, D4). `EntityHistory` holds the rule of what a reader sees of a changed field (`HistoryAccess`: readable, restricted, hidden, the latter per metatype); both are package-private in `app/history`.
- Catalogs list the active entities of exactly their primary metatype, without subtypes; a foreign personal catalog answers 404 (`Catalogs.get`). Diagrams and solutions are readable with `entity:read`; an unknown or deleted diagram answers 404.
- `panelLayout.ts` and `SidePanel.vue` know two side panels and measure only the window width; `persist` writes only their two entries. `PanelResizer.vue` moves a vertical edge, generalized by `EdgeSpec` to any value. `useLiveView` turns hints of the event stream into background reads: the first after 0 to 300 ms, then at most one cycle per 2 s per started five requests; the hub announces a change within 1 s (p95, `LiveLatencyIT`).
- `select` asks first when the properties panel holds unsaved inputs and then returns at once; the answer sets the selection later. `EntityProperties.vue` marks each field with `data-field` (`name`, `description` or the ID of the property) inside a `fieldset` that is disabled without write access; `EntityDetailsPanel.vue` of the canvas has no `data-field`. `DiagramCanvas.selectShape` expands a collapsed sub-process around a hidden shape, which changes the layout for everyone; `centreOn` moves a box into view; a comparing canvas is not interactive.
- The label bundle has the key `enum-value.{id}.label` and is reloaded on `i18n_invalidated`, which only a change of labels sends; adding or removing an enumeration value sends `metamodel_updated`. Except for catalogs and inputs, the client holds the property and the stored text of a value, not the ID of the enumeration value. The web portal loads the same bundle.

## Decisions

### D1: The read of the data problems

`GET /data-problems` (`listDataProblems`, `entity:read`) answers a page of problems with `page` and the total number. It reads only and is not audited: it returns no value, and an override role does not widen it (D2).

| Kind | Severity | Source |
|---|---|---|
| `mandatory-missing` | `error` | an active entity or connection without a value of a mandatory property; also an open issue of this kind |
| `recommended-missing` | `warning` | the same with `necessity=warning` |
| `invalid-value`, `not-in-metamodel` | `error` | an open issue of a solution that still holds |

A row has `severity`, `kind`, `entityId` or `deltaId`, `entityName`, `metatypeId`, `metatypeName`, `field` (`name`, `description` or the property ID), `label` in the language of the caller, and `solution` (ID and name) with `issueId` where one is concerned. The client words the message from `kind` and `label` and translates the metatype with the bundle. A row names no diagram, because an entity can be drawn on many; "Only this view" on a diagram names it by the filter (US-172 AC1).

- An entity a solution only proposes (delta `new` of a solution in `draft`, `proposed`, `approved` or `in-progress`) is listed with its missing values against the current rules, its solution and its `deltaId`; "has a value" is a value of the delta. A proposal of a metatype outside the instance configuration is not checked.
- A missing mandatory value that is also an open issue is one row, that of the issue.
- Deleted entities are not listed; nor are their issues (`holding` already skips them).
- Order: errors first, then name ignoring case, entity or delta ID, label, field; it is total, so that pages do not overlap.
- Filters: `severity` (`error`, `warning`), `metatypeId` (this metatype, not its subtypes, as catalogs), and at most one of `diagramId` (entities and connections drawn on it by shapes and edges), `solutionId` (its open issues, its proposals and the entities it has a delta of), `catalogId` (the active entities of its primary metatype, also a connection metatype; joins, saved filters and views and the filters typed on the page do not apply) and `entityId` (≥ 1). Two of them are answered with 400. An object that its own read answers with 404 (unknown, a deleted diagram, a personal catalog of another person) is answered with 404; an existing deleted entity gives an empty list.
- `pageSize` 1 to 200, default 50; `page` from 0; a page beyond the end is empty.

Packages (ADR-051): `app/dataproblem/DataProblems` (service, filters, visibility, paging, labels, the shared list of D3) and `core/dataproblem/DataProblemStore` (the read of D3 and the entity sets of the filters). It is a read store over several tables, as `CatalogQueryStore` and `LineageStore`; `core/dataproblem` may use `core/catalog.ScopeStore` and `core/entity`, neither of which depends on it, so `CycleRules` hold. `app/dataproblem` uses `app/entity` (`MetatypeRules`, `EntityBlocks`), `app/metamodel` (`PropertyAccess`, `MetamodelLabels`) and `app/catalog` (`Catalogs.get`); none of them uses it. The controller is `api/dataproblem`.

### D2: Nothing hidden

A problem of a property the caller may not read for this entity is neither listed nor counted, also not one of an open issue. Readable means: public, or role-restricted with a read role, or `connection-scoped` with the entity in the caller's scope; for a proposal, a `connection-scoped` property is never readable (no entity can be in a scope, `readableWithoutEntity`). An override role does not widen the log: the log tells for every entity whether a value exists, it is read again on every change, and auditing each read as `property-override-access` would flood the audit log; this follows the rule of aggregates (`readableCompletely`). `PropertyAccess.Snapshot` gets one check for this, readable for the entity without the override. The scope is answered with `prefetch` for the entities in question (one query per scoping type), so that number and pages are right without a query per row.

### D3: Computation, shared by all open logs

**The query.** The unfiltered list is computed in three reads: the unresolved open issues; whether they hold (`EntityBlocks.holding` changed to read the entities, values and referenced entities of all issues at once instead of per issue; the blocking checks use the same code); and one query of `DataProblemStore` that joins the effective rules (metatype, property, necessity, from `MetatypeRules` for today, inheritance resolved, as arrays with `unnest`) with the active entities, anti-joins `entity_property_values` on its unique index (entity, property), and unites the proposals (deltas `new` of open solutions anti-joined with their delta values). No index is missing: `entities_active` (metatype, active only) and `entity_property_values_unique` serve the joins.

**Why shared.** Every write anywhere sends a hint to every open log. With 200 open logs, one query per log means 200 computations of the whole repository within the 2 s of REQ-226, of which the hint already takes up to 1 s and the jitter 300 ms, and again on every further change. That does not hold; so the list is computed once per state of the repository and instance, and each read filters it for its caller.

- **State.** The key is the head of the audit chain, `max(chain_seq)` of `audit.events`, read by the `audit` package (ADR-051: audit SQL stays there) with the date of today. Every change the live views announce is an audit event of the same transaction, and the chain sequence is assigned under the lock of `audit.chain_head` until commit, so it grows in commit order. The head is read before the data: the data can only be newer than its key, never older, and a newer key recomputes. Events without a data change (e.g. a login) only cause a recomputation.
- **Date of validity.** A mapping that becomes valid at midnight changes the key by its date.
- **Several instances.** Each instance holds its own list under the same key from the database; no message between instances is needed.
- **Read your own write.** The client reads after its write has committed, so the head has moved and the list is recomputed.
- **Concurrency.** One computation per key at a time; parallel reads of the same key wait for it. The previous list is dropped when a newer one is ready. The list holds IDs, names and the problem, no labels and no visibility; a list of 10,000 rows takes about 2 MB.
- **Per read.** Visibility (D2), filters (one query for the entity set of a diagram, solution or catalog), the order with the labels of the caller's language, the number and the page are applied in memory.

Targets, confirmed by the owner on 2026-12-25 (REQ-226): first page with number within 500 ms (p95) with 10,000 entities, 1,000 problems and 50 concurrent sessions; a solved problem disappears within 2 s (p95) with 200 sessions. Both are measured (tasks 1.6): the first with a write between the reads, so that the computation is part of the measured times; the second as `LiveLatencyIT` does, with 200 streams (20 sessions with 10 streams), solving writes and, per stream, a read of the first page 0 to 300 ms after its hint, from before the commit to the answer without the row.

*Alternatives:* one query per log, rejected above. A derived table kept by every write must follow each write path, each metamodel change and the date a mapping becomes valid; rejected while the shared list meets the targets. No table is introduced, so the data model is unchanged.

### D4: Recent changes

`GET /recent-changes` (`listRecentChanges`, `entity:read`) answers the latest changes of the repository, newest first, with time, entity (ID, name, metatype, deleted or not), `kind` (`created`, `updated`, `restored-version`, `deleted`, `undeleted`), version, person and the changed fields by the rule of the history: a restricted field is marked and named without a value, a hidden one is left out, and the version stays in the list. Values are not returned, and it is not audited, as the history. Version 1 is the creation, a restored version is shown as a restore. The rows of a deleted entity show it as deleted.

*Deletions and restores (owner decision 2026-12-25, replacing the earlier "not listed"):* a deletion and an undeletion write no version (ADR-019, entity-delete spec), so they are read from a new append-only table `entity_lifecycle_events` (V78: `id`, `entity_id`, `kind` `deleted` or `undeleted`, `changed_by`, `changed_at`, `cascaded_count >= 0`; `oea_app` has SELECT and INSERT only, REVOKE from PUBLIC). The audit log is not the source: only auditors read it. One row per operation, for the entity deleted or restored on its own; the children and connections the cascade took along are only counted (`cascadedCount`, "Deleted, with 7 dependent objects") and get no row. The reason of a deletion is not returned. The row is written in the transaction of the deletion or the restore, directly after the update of `entities` and before the first audit event, in every path: `EntityDeletions` (entity and connection delete, also from the diagram), `EntityDeletion` (go-live retirement, structuring aid, composition connection of a parent change; an entity taken along by `originId` gets no row) and `EntityUndeletion` (restore, also by the batch upsert of a deleted external ID). A rollback leaves no row; a rejected deletion writes none. The migration backfills the entities deleted today (`deleted_at`, `deleted_by`, only those without `deleted_with_entity_id`, with the count of the rows taken along at the same time). Earlier restores cannot be reconstructed, because a restore clears the deletion data; the list therefore knows deletions from before V78 but not their restores.

*Order and cursor:* the two sources are merged in one total order, (`changed_at` desc, source, `id` desc), with the version rows before the deletion and restore rows of the same time. Each source is read by its own index up to the page (`entity_version_headers (changed_at desc, id desc)` is added by V78, `entity_lifecycle_events (changed_at desc, id desc)`), so a page reads at most twice its size and never scans the headers. The cursor (`CatalogCursors`, `maxLength` 2,000 as the history) holds the three keys of the last row; `pageSize` 1 to 100, default 50; no total number, because it only grows; a cursor of another query answers 400 `cursor`. A deletion written with the same time stamp as a version of its transaction therefore keeps one stable position.

`app/history/RecentChanges` reuses the rule and the labels of `EntityHistory` (the per-field mapping is extracted into one package-private method used by both) and builds one `HistoryAccess` per metatype of the page; the scope of the page's entities is prefetched. `EntityHistoryStore` gets the page of rows across entities and the changed fields of the version rows in one query each. A double click opens the history of the entity also for a deletion row.

### D5: The panel

The log lies under the work area, between explorer and properties, on every page with the properties panel (`hasProperties`), so not in the web portal. With two sides it spans both.

| Value | px |
|---|---|
| Default height | 200 |
| Limits | 120 to 480 |
| Work area above it at least | 240 |
| Collapsed strip | 36 |

It is collapsed until the person opens it. Height and state are kept with the widths of the side panels on the device (`oea.layout.v1`, entry `log` with `height` and `collapsed`; damaged or missing values give the default, the entries of the side panels stay as they are). The upper edge is `PanelResizer` with an `orientation` of `horizontal` and an `EdgeSpec`: pointer by its vertical movement, arrow up enlarges and arrow down reduces by 16 px, Home, End, double click for the default; `aria-orientation="horizontal"`. The height shown is the chosen one, reduced to what leaves the work area 240 px of the body under the menu bar (measured on the body element, not the window), and at least the strip; the chosen one is kept. Below 1,024 px width the log lies over the work area at the bottom, opened by a button in the menu bar; explorer, properties and log share the one overlay, so at most one is open, closed by button, Escape or a click beside it. A collapsed or closed log reads nothing.

### D6: The list

Two tabs, "Validation" and "Recent changes". "Validation" is a table with severity (icon and text), entity, type, field, message and solution; above it the filters severity, type and "Only this view" and the number of rows. "Only this view" follows the active tab of the work area: a diagram, a solution, a catalog, or the history of an entity; on a page without its own objects (e.g. the list of solutions) it is disabled and says why. The filters are not kept.

One tab stop for the rows; arrow up and down, Home and End move, Enter jumps. A click selects the entity, as every click on an entity (REQ-210); a proposed entity in the state of its solution. A double click jumps. 50 rows are read, "Load more" adds the next page, up to 1,000 rows; then the log asks to filter. An empty list says that there are no problems, or none for the filter; a failed read says so and offers "Try again"; 429 waits as the other live views.

### D7: Live update

The open log reads again on every hint of entities, solutions or "anything may have changed", on `metamodel_updated` and `access_changed`, by the rules of the other live views (`useLiveView`). It reads again the rows it shows, in pages of 200 (each page counts as a request of the cycle). Scroll position, filters and focus stay; when the focused row is gone, the next one gets the focus. A change of the number is announced politely. A save in the same window triggers the read at once (`emitLive`).

### D8: The jump

A double click or Enter on a problem:

1. selects the entity; with unsaved inputs in the panel the question comes first. The jump waits for the answer: "Stay" ends it, and no tab opens;
2. expands the properties panel, or opens it over the work area in a narrow window;
3. shows the place: if an interactive diagram in view on the active side, else on the other side, draws the entity visibly, its first shape or its edge is selected and moved into view (`centreOn`, for an edge the box of its path) and no tab opens; otherwise the history opens as on every double click;
4. sets the cursor in the field once the panel has read the entity and the tab has rendered. The request holds the subject and the field and ends with another selection, so that a late answer does not take the focus. A field without write access lies in a disabled `fieldset`: its group (`data-field`, `tabindex="-1"`) is marked and focused, and the reason is announced; a field no longer there focuses the panel heading; a deleted entity shows as not available.

A shape hidden in a collapsed sub-process counts as not drawn, because selecting it would expand the sub-process for everyone. A comparing canvas does not count.

**Open issue of a solution:** the entity is blocked, so its field in the panel could not be saved. The jump selects the entity and opens the solution (its tab, or a new one). With `solution:write` or `entity:write` the dialog "Open issues" opens with the cursor in the input of this issue; without, or when the issue is no longer pending, the page scrolls to its list of open issues and focuses the row of the issue, which shows its state. The issue is handed over by the in-memory request of `shared/`, not by the address, because it is a one-time action and not a state to reload. This also serves `not-in-metamodel`, whose property has no field in the panel.

**Proposed entity:** it is selected in the state of its solution, and the history of its delta opens.

A double click or Enter on a recent change opens the history of the entity; the entity is selected.

`shared/` declares the request (subject, field, issue) and the registry of canvases in view (side, whether an entity is drawn visibly, show it); the panels, the canvas and the solution page fulfil it, so that the log imports no feature.

### D9: Enumeration values in every view

The bundle of a locale holds one more key per enumeration value, `property-def.{id}.value.{stored value}`, with the same text as `enum-value.{id}.label`. The stored value is taken as it is (1 to 100 characters, any character, unique per property); the key is no `LabelKey` (`parse` rejects it), so the maintenance neither lists nor accepts it. The ETag follows from the content as before. One function of the client, `enumLabel(propertyDefId, value)`, reads it; without a key it returns the stored value (e.g. a value removed from the metamodel). The application stream also reloads the bundle in the background on `metamodel_updated` (one conditional read, mostly 304), so that an added or removed value or an imported package shows at once.

It is used by: `PropertyInput` (the options), `PropertyValueText`, `fieldValue` of the history, restore and merge views (`VersionState`, `VersionDiff`, `RestoreEntityModal`, `PartialRestoreWizard`, `DeltaMergeDialog`), the notices of concurrent edits (`shownOf`), the properties of the canvas (`EntityDetailsPanel`), the changes and the comparison of a solution (`deltaEditing`, `SolutionDiffPage`), its open issues, history, comparison and restore of a diagram, the table widget of dashboards (its column names the property), the entity page of the web portal, and the message of the metamodel lock (`SolutionDecisions`). The lineage shows no values. Requests, stored data and texts the server renders (exports, documentation) keep the stored value.

*Alternative:* the ID of the enumeration value in every response with a value changes about ten schemas and does not serve history values whose enumeration value is gone.

## Risks

- A new mandatory property on a metatype with many entities gives thousands of rows. Paging and the number hold; the latency is measured with 10,000 rows as well, without a target.
- Events that change no data (logins) recompute the shared list; measured with the 200 streams, the computation must stay well below 500 ms.
- The focus of the jump competes with the tab that opens. The order in D8 is tested in a browser.
- An entity with a missing value that is also blocked by an issue of another field leads to a panel that cannot save; the panel shows the block as today.

## Deviations found during implementation

- **Names.** The controller is `MessageLogController` in `api/dataproblem` (tag "Message Log"); `RecentChanges` lies in `app/history`. `DataProblems.list` is not `@Transactional` (the store reads with one statement per concern and the shared list is its own snapshot). The severity is validated in the service (400 `severity`).
- **Catalog filter.** `metatypeId` combined with a catalog of another metatype answers an empty list, the catalog acting as a metatype filter; an unknown entity answers 404.
- **Recent changes page size.** The frontend reads recent changes with one page size of 100 for every read, because a cursor belongs to the page size it was made for (D6 names 50 for the validation list only). The cursor of the recent changes holds (time, source, ID), not the ID of a header (D4 as changed on 2026-12-25).
- **Deletion rows.** The row of a deletion and of a restore is written by the application services (`EntityDeletions`, `EntityDeletion`, `EntityUndeletion`) through `EntityLifecycleStore`, not inside the SQL helpers of `EntityDeletionStore`/`EntityStore`, so that the count of the cascade is known. A go-live that retires an entity takes its connections along by `originId`: its row counts 0, because the connections are retired by a separate call; the connections get no row. Earlier restores are not reconstructed (see D4).
- **Contract addition for D9.** `CatalogColumn.propertyDefId` (optional, set for enumeration columns only; `CatalogQueries.Column` carries it) so the table widget of the dashboard can translate its enumeration cells; not named in the original design.
- **Tests.** The backend tests are JUnit/MockMvc tests with Testcontainers, not Cucumber scenarios (the Cucumber suite needs Keycloak and a full instance). The latency tests (`DataProblemLatencyIT`, `DataProblemLiveLatencyIT`) have a warm-up round before they measure. The browser behavior of the jump runs as a story of SCR-010 (`LogDoubleClickPutsTheCursorInTheField`, Chromium), the double click beside a diagram as the browser test `logJump.browser.test.ts` (Chromium and Firefox).
- **Layout.** The log panel is `app/LogPanel.vue`, not part of the feature, because the tab source rules forbid fixed IDs and document lookups in `features/`. "Own save at once" uses the existing `emitLive` of the panel; `useLiveView` still waits its 0 to 300 ms jitter.
- **Jump of a proposed entity** also sets a field request with the delta and the solution, so the delta history shows the field.
