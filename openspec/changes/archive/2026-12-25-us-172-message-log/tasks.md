# Tasks

## 1. Contract and backend

- [x] 1.1 `listDataProblems` and `listRecentChanges` in `api/openapi.yaml` (D1, D4); Redocly lint, conventions, authorization check and its test, generated types
- [x] 1.2 Data problems (D1 to D3) in `app/dataproblem`, `core/dataproblem`, `api/dataproblem`; `EntityBlocks.holding` reads all issues' entities, values and references at once (existing blocking tests stay green, one test counts the queries). Tests: each kind with its severity, inherited mapping, mapping valid from tomorrow not listed, connection, value row removed, structuring aid, proposal of an open and of an implemented solution, proposal of an extension metatype not checked, open issue that holds, was resolved or no longer holds, one row for issue and missing value, deleted entity and its issue, total order over pages, page beyond the end empty. Boundaries: `pageSize` 0/1 and 200/201, `page` -1/0; 403 without `entity:read`, 401
- [x] 1.3 Filters (D1): severity, metatype without subtypes, diagram (shape and edge), solution (issue, proposal, delta), catalog (exact primary metatype, connection catalog, saved filters ignored), entity, number with filter; two views 400, unknown object 404, deleted diagram 404, personal catalog of another person 404, deleted entity empty, unknown severity 400. Boundaries: `entityId` 0/1
- [x] 1.4 Visibility (D2): role-restricted, connection-scoped inside and outside the scope (one scope query per scoping type), connection-scoped of a proposal, override role does not widen and writes no audit event, open issue of an unreadable property; list and number
- [x] 1.5 Recent changes (D4) in `app/history/RecentChanges` with the rule of `EntityHistory` extracted, not copied. Deletions and restores are rows of their own (V78 `entity_lifecycle_events`, written in every path in the transaction, backfill; D4). Tests: order, creation, restore, connection, deleted entity, each deletion and restore path (entity, connection, cascade counted and without own rows, go-live, structuring aid, composition connection, batch upsert of a deleted external ID), delete-restore-delete as three rows, rollback and rejected deletion without a row, order and paging mixed with versions of equal time stamps (every page size), backfill, append-only grants, kind and count of 0/1 and -1 rejected, plan without a scan of the headers, restricted and hidden field (hidden per metatype in one page of two metatypes), connection-scoped in and out of scope, no value in the answer, cursor with writes in between, foreign or damaged cursor 400; `pageSize` 0/1 and 100/101, cursor of 2,000/2,001 characters
- [x] 1.6 Shared list (D3): head of the audit chain read in `audit`; recomputed after a write, after a change of date (clock), after a write of another instance (direct insert into the database); one computation for parallel reads of one key; read your own write. Latency tests (REQ-226, as `LiveLatencyIT`): first page with 50 concurrent sessions, 10,000 entities and 1,000 problems and a write between the reads (p95 500 ms); a solved problem with 200 streams in 20 sessions, a read 0 to 300 ms after each hint, from before the commit to the answer without the row (p95 2 s); 10,000 problems measured without a target; percentiles recorded in REQ-226
- [x] 1.7 Bundle with the key per property and value (D9). Tests: key present with organization, package and no label, value with dots, spaces and umlauts, value of 100 characters, ETag changes with it, not listed and refused by the maintenance

## 2. Panel

- [x] 2.1 Layout and edge (D5): `log` in `panelLayout` (stored entry, height of the body), `PanelResizer` with a horizontal orientation. Tests: height 119/120 and 480/481, work area 239/240 of the body, low window and back, damaged or missing `log` entry with the side panels kept, kept on the device, existing layout tests adapted to the stored `log` entry, arrow up and down, Home, End, double click, `aria-orientation`
- [x] 2.2 `LogPanel` in the main window: collapsed at first, strip, narrow window 1,023/1,024 with one panel at a time, Escape and focus, none in the portal, nothing read while collapsed
- [x] 2.3 Tab "Validation" (D6): columns, filters, "Only this view" for each kind of page and disabled, number, "Load more", empty, failed, 429; keyboard with one tab stop; click selects
- [x] 2.4 Tab "Recent changes" (D4, D6): columns, created, restricted, "Load more"
- [x] 2.5 Live update (D7): solved row, new row, metamodel, access, own save at once, rows shown read again in pages of 200, focus to the next row, scroll and filters stay, collapsed and hidden browser tab read nothing; "Load more" up to 1,000 rows, boundary 1,000/1,001 asks to filter

## 3. Jump

- [x] 3.1 Request for a field and its fulfilment in `EntityProperties` and `EntityDetailsPanel` (D8, `data-field` added there): expanded, narrow window, read only (group focused in the disabled fieldset, reason announced), late answer after another selection, field no longer there, deleted entity
- [x] 3.2 Canvas (D8): shape and edge selected and moved into view, first of several shapes, active side before the other, not drawn, comparing canvas not counted, hidden in a collapsed sub-process without a change sent
- [x] 3.3 Unsaved inputs: save, discard and stay (no tab opens); proposed entity; open issue with the dialog and its input, solution tab already open, without `solution:write` and `entity:write` (list, no dialog), resolved meanwhile (list with its state); recent change
- [x] 3.4 Browser test: double click from a catalog (story `LogDoubleClickPutsTheCursorInTheField`) and from a diagram (`logJump.browser.test.ts`); the cursor is in the field

## 4. Enumeration values (issue #475)

- [x] 4.1 `enumLabel` and its use in every view named in D9; a search for `valueEnum`, `enumValue` and the texts of values shows no further view. Bundle reloaded on `metamodel_updated`. Tests: label, without label, removed value, changed label live, added value live, restricted stays, request with the stored value, table widget, portal entity page

## 5. Stories and documentation

- [x] 5.1 Stories of SCR-010: log expanded, filtered, empty, recent changes, narrow; not as the first story of the file
- [x] 5.2 Texts in English and German; no unused keys
- [x] 5.3 `docs/screens/SCREENS.md` for SCR-010; manual in English and German, `covers.stories` with US-172, placeholders without angle brackets
- [x] 5.4 US-172, REQ-222, REQ-223 (open issue, D8), REQ-224, REQ-226 (values confirmed on 2026-12-25); sprint plan; `python3 scripts/generate_traceability.py`

## 6. Checks

- [x] 6.1 Backend `verify`, frontend unit, stories, browser tests, type check, build
- [x] 6.2 Contract, OpenSpec strict, links, screens, traceability, Markdown lint, licenses, agent configuration, `python3 scripts/check_manual.py`, `npm test` and `npm run build` in `manual/`
