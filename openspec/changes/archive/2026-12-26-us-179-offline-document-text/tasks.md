# Tasks

## 1. Session and store

- [x] 1.1 `ChapterSession`: snapshot of its state and restoring from it (D1, D3): `epoch`, `applied`, `confirmed`, `ownSeq`, `savedSeq`, `savedVersion`, `forced` (true while a join runs), pending updates of kind `update` with their sender, `doc`; batch flushed before the snapshot; new sender ID with counters from 1; pending updates of a former sender sent only as one new update of the new sender; changes of `doc` outside `confirmed` and the pending updates added as a pending update; sender and counter compared in `ownSeen`, `dropPending`, acknowledgement, rejection and the wait for a merge; new Yjs client IDs for the restored documents. Tests with the simulated server: same epoch; other epoch; never joined; `forced` after a rejection; snapshot while joining; snapshot with a merge not acknowledged; acknowledgement lost before the snapshot (no word twice); update sent after the last snapshot; one pending update of the former sender followed by a new update (neither taken for a repeat); confirmed but not saved (restored session hands the text in, not deleted before); 200 seeded runs with snapshots at random moments: no typed word that was in a snapshot lost or doubled
- [x] 1.2 Store `oea-offline-document` and keeper (D2, D3): write, delete, claim by lock, list. Tests: plain text holds no name, title or text; 200 kept and the 201st refused; foreign person, moved and changed record deleted with the notice; former key ID; key gone (404) deletes, key not reachable keeps; without key; without Web Locks nothing kept; quota error; two tabs, a free and a held lock; databases of diagrams and solutions untouched

## 2. Page

- [x] 2.1 Keeping (D1): online 999 ms and 1 000 ms without confirmation, at once when the connection is lost with unsaved changes, at most one write per second (999 ms waits, 1 000 ms writes), at once when hidden; deleted when saved, not when only confirmed; title and alias
- [x] 2.2 Resuming on opening the chapter (D3) with the caret and presence of US-178; lock released after 2 s taken, held longer not taken; leaving a chapter releases the lock; back-forward cache with an unchanged and a taken record; kept title and alias under the rule of D4 step 4; closing a tab, `beforeunload` (D6). Tests: kept, not kept, confirmed but not saved asks, "Save" mode unchanged
- [x] 2.3 Status texts in English and German

## 3. Runner and list

- [x] 3.1 Contract and server (D7): optional query parameter `background` of `getEntityDocumentCollaboration` and `getSolutionDocumentCollaboration` in `api/openapi.yaml`; `OeaSessionFilter` does not touch the session for such a handshake; the connection marks no activity. Tests: handshake and messages with `background=true` leave the last activity unchanged, without it they set it; `background=false` and another value count; an expired session is refused with and without it; a session that ends closes the background connection with 4401
- [x] 3.2 Runner (D4) in the app shell, connection with `background=true`. Tests: document not opened; two documents; chapter open in another tab; saved after 30 s and later; 401, 403 with and without `entity:read`, 404; `entity:write` lost for a repository document and `solution:write` lost for a solution document (only the records of that kind deleted); each read-only reason of both kinds of document; during the transfer `chapter-closed` deleted and read-only, 4401, 4403, 4404, `access` not writable; chapter gone; rename with the former and with another online value; `documentCollaboration` false; probes 5, 10, 20, 40, 60, 60 s, none while hidden
- [x] 3.3 Status of the main window (D6) and page SCR-073 "Texts not applied" (D5) in the places of D6; logout question. Tests: actions per reason (`it.each`), copy, discard with confirmation, focus afterwards, live region, session ended with "Log in again", without a connection, a logout with chapters, diagrams and solutions
- [x] 3.4 "Resolve" (D5): labels as parameters of `state/merge.ts`, shared component with SCR-070 (its tests and stories unchanged), title and alias. Tests: own, current, both, edited by hand; marker left; 100 000 and 100 001 characters, also with characters outside the BMP; title 200/201 and blank, alias 60/61 and taken (409); 412 with the previous merge; 404, read-only, 403; repository and solution document; name only
- [x] 3.5 Length before sending (D5): session of the runner sends nothing at 100 001 characters and merges at 100 000, in the same epoch and in another; a text of the server that is already longer and is not lengthened is sent

## 4. Stories, browser test and documentation

- [x] 4.1 Stories of SCR-069 (kept on the device), SCR-010 (status) and SCR-073 (list, resolve, too long), axe without violations; screen inventory
- [x] 4.2 Browser test in Chromium and Firefox: write offline, reload, reconnect, merged with the text of another person; not opened and still merged; chapter deleted
- [x] 4.3 Cucumber or integration test: a session with a new sender ID that repeats updates of a former one stores no text twice, and its next update is stored (not taken for a repeat)
- [x] 4.4 US-179, REQ-199, REQ-203, UC-24, `docs/sprint-plan.md`, SCREENS.md, manual EN and DE with `covers.stories`; traceability

## 5. Checks

- [x] 5.1 All gates of AGENTS.md "Before Pushing" (contract: Redocly, `check_openapi_authorization.py` and its test), `check_manual.py`, build of the manual, stories and browser tests with an empty dependency cache, type check without the generated type files
