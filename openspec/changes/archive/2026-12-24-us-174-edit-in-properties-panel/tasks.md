# Tasks

## 1. Contract

- [x] 1.1 `patchEntity` implemented form (D1): `application/json`, `EntityPatch`, `EntityPatchResult`, `If-Match`, `X-Agent-Id`, `X-Agent-Run`, 200/400/403/404/409/412/413/422/428/429 with the order of D1; query parameter `version`, `x-oea-status: planned` and 501 removed
- [x] 1.2 `EntityDetails` and `SolutionEntityDetails` with `nameWritable`, `fields`; `ownDelta` and `solution.completed` (D2)
- [x] 1.3 `updateCatalog` (D3); Redocly lint, conventions, authorization check and their tests (summary lines), generated types

## 2. Backend

- [x] 2.1 Access of the fields in `app.entitydetails` (`EntityFieldAccess`), used by diagram, details and solution details; the portal marks nothing writable (D2); architecture tests pass. Tests: `writable` never without `readable`, `readable: false` with and without a value, permission present and missing, imported, deleted, structuring aid, role-restricted, connection-scoped in and out of scope, retiring, completed solution (`implemented`, `archived`), proposal of another solution, connection in a solution, portal
- [x] 2.2 `patchEntity` (D1). Tests: value, name, description, several, removed value, connection; new version, history entry and one audit event with `agent_label` and `agent_run`; no change: no version, no event; 403 before 404 and 412; 404 unknown and deleted with the same body; 412 stale with `currentVersion`, malformed `If-Match` on a deleted entity 404 without `currentVersion`, 428 missing; 409 with an open issue; 422 imported, wrong value, structuring aid, blank name; mandatory value cleared names `properties[i]`; paths without the prefix `entityUpdates[0].`. Boundaries (422 with `errors[]`): name 1/255 accepted, 0/256 rejected; description 2,000/2,001; properties 500/501
- [x] 2.3 Two concurrent changes of the same version: one succeeds, one gets 412, no deadlock with a diagram save of the same entity
- [x] 2.3a Locks before the first audit event (D10): locks for a change `FOR NO KEY UPDATE`, locks for a deletion stay `FOR UPDATE`; diagram save locks existing parents and automatic composition connections with its entities; plateau go-live locks the entities of all its solutions first. Tests with a barrier, each without 40P01: panel write of an entity while a diagram save updates another entity and adds a shape of it; while a diagram save makes it the parent of an entity; while a diagram save changes the parent of its composition child; while a plateau go-live changes it in its second solution. A deletion that starts while a connection to the entity is created but not committed waits and deletes the connection too (also a retiring go-live)
- [x] 2.4 `updateCatalog` (D3). Tests: instance and personal catalog, 403, 404 for another person's personal catalog, 412, 428, name taken in another case, own name in another case accepted, name stored trimmed, no difference. Boundaries: name 1/255 accepted, 0/256 rejected; description 1,000/1,001
- [x] 2.5 Cucumber scenarios for the new operations; `docs/audit-event-catalog.md`; live hint for both writes

## 3. Shared editing

- [x] 3.1 Move the merge and its state to `shared/editing/` (D5); the specs of both delta dialogs pass unchanged
- [x] 3.2 Guard of the selection with its own pending target, handle of the panel in `confirmInputsLost`, own `beforeunload` while inputs exist (also on `/login`) (D7)
- [x] 3.3 Inputs in memory by subject and person; `refreshSession` keeps selection and inputs when no principal is known or `/me` fails, clears both on logout and before another person is set (D7)

## 4. Panel

- [x] 4.1 Form with the repository adapter (D4, D6): inputs by `fields`, "Restricted", read-only text, messages at the field, focus, "Save", "Discard"
- [x] 4.2 Solution adapter: capture, edit of `modified` and `new`, redacted and not writable changes left out and kept, `If-Match` of the delta read, value set back, nothing left, `DELTA_EXISTS`, completed meanwhile (D4)
- [x] 4.3 Merge with a live hint and on 412, three attempts, unseen conflict, deleted meanwhile, field no longer writable (D5)
- [x] 4.4 Question on another selection: save, failed save, discard, stay, second click while asking, double click, same subject (D7)
- [x] 4.5 Session ends and the same or another person logs in (D7)
- [x] 4.6 `ObjectProperties.vue` for diagram, catalog, dashboard, with and without permission, name taken, concurrent change; a page holding the base version takes over name, description and version (diagram with unsaved shapes, dashboard in edit mode), a page holding another version keeps it (D8)
- [x] 4.7 Lineage live view (not in the portal) and local announcement through `emitLive` after a save; a busy page defers it (D9)
- [x] 4.8 Accessibility: labels, `aria-describedby` of messages and notices, status announcements, keyboard only, 320 px panel width, both color modes
- [x] 4.9 Texts in English and German

## 5. Documentation and stories

- [x] 5.1 Stories: entity editable, restricted and read-only, invalid value, notice, in a solution, question, catalog; not as the first story of a screen file
- [x] 5.2 `docs/screens/SCREENS.md` for SCR-010, SCR-020, SCR-055, SCR-061
- [x] 5.3 Manual in English and German with walkthrough
- [x] 5.4 Status of US-174, REQ-215, REQ-216; sprint plan; `python3 scripts/generate_traceability.py`

## 6. Checks

- [x] 6.1 Backend `verify`, frontend unit, stories, browser tests, type check, build
- [x] 6.2 Contract, OpenSpec strict, links, screens, traceability, Markdown lint, licenses
