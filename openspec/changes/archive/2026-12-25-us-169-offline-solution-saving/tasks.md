# Tasks

## 1. Contract and backend

- [x] 1.1 `getOfflineKey` with `x-oea-authorization` `anyOfPermissions` `entity:write`, `solution:write` in `api/openapi.yaml`, its description (diagram or solution) and its 403 text (D8); Redocly lint, authorization check and its test (summary line unchanged), generated types, generated API reference of the manual (`npm run generate:api` in `manual/`)
- [x] 1.2 `OfflineKeyTests` and the features: `solution:write` without `entity:write` 200, `entity:write` alone 200, neither 403, service account 403, local admin 403, no session 401; the derived key is the same for both permissions. `BackgroundReadTests`: a write (`PATCH` of a delta) with `OEA-Background: true` keeps the last activity and is audited, the same write without it moves it

## 2. Device store

- [x] 2.1 Move crypto, store, key fetch with the key in memory and logout with its dialog to `shared/offline` (D7); additional data, database, store and key path as parameters; `confirmLogout` takes the stores from the app shell; diagram code and its specs use them unchanged in behavior; `featureBoundaries.spec.ts` stays green
- [x] 2.2 Database `oea-offline-solution` version 1 with the store `changes` (D2). Tests: a database `oea-offline` of US-164 with a diagram record stays at version 1 and readable; the logout counts 2 solution and 3 diagram records as 5 and deletes both, records of another person stay
- [x] 2.3 Records in `features/solution/offline` (D2): write, merge into an existing record with a growing revision, discard, shared by tabs with the lock (never held during a request) and the channel naming the record. Tests: plain text of a stored record holds no entity ID, name or value; tampered, foreign solution, foreign change and foreign person fail to open and are deleted with the notice; former key ID; without key in memory; 5,000 accepted and 5,001 refused; quota error reported; another tab reads only the named record

## 3. Saving without connection

- [x] 3.1 Detection (D1) as one function used by all writes and the reads before them. Tests (`it.each`): rejected fetch, 401, and 502, 503, 504 without a problem type keep; 400, 403, 404, 409, 412, 422, 429, 500, and 502 and 503 with a problem type `urn:oea:problem:…` do not; a failed read of the delta before an edit keeps
- [x] 3.2 Cache of reads as a wrapper of `fetchFn` and read-ahead with `OEA-Background` (D3). Tests: answers only after a failed request; 500 answers held, the 501st drops the least recently used; 20 metatypes read ahead, the 21st not, none twice in a window; cleared by logout, another person, `access_changed`; not stored on the device; reference choices filtered from the baseline pages read
- [x] 3.3 Dialogs "New entity", "Modify entity", "Edit proposed entity" keep the change; local checks. Tests: name 255/256 and blank, description 2,000/2,001, mandatory property, no difference, a proposal name held by a loaded or kept delta `new` of the same metatype (other case refused, other metatype kept); second save of the same target; a person without `solution:write` keeps nothing; after a 401 no new write action is offered
- [x] 3.4 Properties panel in the state of a solution, for an entity and a proposed entity; repository state unchanged. Tests: both, the draft is dropped after keeping, the panel shows the own values
- [x] 3.5 "Retire" and "Remove". Tests: unsent proposal and unsent first modification removed without a request, kept edit turns into a removal

## 4. Merge

- [x] 4.1 Merge per change as a function without user interface (D4). Tests: every scenario of "Merge of kept changes" and "Merge of retired, removed and proposed entities"; 412 accepted at the 3rd attempt and kept after the 3rd rejection; an attribute taken out of the delta or without editor counts as changed by someone else; the own editor on another device applies the own value; a proposal answered `DELTA_EXISTS` with the own values counts as applied, with other values listed; a removal after 412 with only own edits is removed, with an edit of another person listed; 409 `entity-blocked` and 422 listed, 409 `solution-completed` lists all changes of the solution; a redacted change neither compared nor sent; person unknown
- [x] 4.2 Runner in the application, started by the app shell (D4, D7): triggers, probe intervals 5, 10, 20, 40, 60 s, merge lock with `ifAvailable`, order, at most 5 requests per second (the 5th within a second sent, the 6th waits), 429 with `Retry-After`, background header on reads and writes, hidden tab, 401 stops until the next login, `getSolution` first (404 deletes, `implemented` and `archived` list without a write), 403 followed by `/me` (permission lost deletes, permission held lists), revision changed during a write keeps the record. Tests with two tabs: every change sent once
- [x] 4.3 "Changes not applied" (D5): panel, "Apply", "Edit", "Discard". Tests (`it.each` over the table of D5): per reason the offered actions; apply without a connection; rejected again; a value changed again since stays listed with the new current value; a value the person may not read not shown
- [x] 4.4 Display (D6): list, baseline, panel, status of the main window, go-live, comparison; texts in English and German. Tests: badges with text, live region, focus after "Discard" and "Apply"

## 5. Stories, browser test and documentation

- [x] 5.1 Stories of SCR-061 (kept changes, changes not applied) and SCR-010 (status), not first of their file; axe without violations
- [x] 5.2 Browser test in Chromium and Firefox: save offline, reload, reconnect, merged; conflict listed and applied; logout question
- [x] 5.3 US-169, REQ-199 (AC4), REQ-203, REQ-040, `docs/sprint-plan.md` (decisions of 2026-12-25), SCREENS.md, manual EN and DE: `usage/solutions`, `usage/interface`, `usage/diagrams` (logout), with `covers.stories`; `api/reference/identity` regenerated by 1.1; traceability

## 6. Checks

- [x] 6.1 Backend `verify`, frontend unit, stories, browser tests, type check, build, content security policy
- [x] 6.2 Contract, OpenSpec strict, links, screens, traceability, Markdown lint, licenses, agent configuration, `check_manual.py`, `npm test` and `npm run build` in `manual/`, `update-readme-stats.py --code`
