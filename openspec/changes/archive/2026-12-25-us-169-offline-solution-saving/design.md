# Design

## Context

- The dialogs send through `useDeltaEditing.save` (`features/solution/state/deltaEditing.ts`), the properties panel through `sendSolution` (`features/entity/state/entityPanel.ts`), "Retire" through `SolutionPage` and "Remove" through `SolutionDeltas`. Before an edit, both read the delta again (`fetchSolutionDelta`). A failed `fetch` throws and ends in "backend unreachable".
- The dialogs read `listMetatypes`, `getMetatype`, `getSolutionLandscapeEntity` ("Modify entity"), `getSolutionDelta` (an existing delta) and `getSolutionLandscape` (reference choices); the panel reads `getSolutionEntityDetails` and `getMetatype`.
- The three-way merge `mergeDelta` (`shared/editing/merge.ts`) knows base, own and theirs per field. While a person is present, the own value wins after a notice (US-168).
- US-164 keeps changes of a diagram in the IndexedDB `oea-offline` (version 1, store `diagram-changes`), encrypted with a key of `GET /me/offline-key`, per person, diagram and tab, because a canvas has a state per tab. The code is in `features/diagram/offline`; the app shell imports its logout (`AppHeader`, `MainWindow`).
- No global handler reacts to 401. When the event stream reports the end of the session, `refreshSession` clears `session.me`: pages and tabs stay mounted, write actions that test `session.me` disappear, and the panel keeps its inputs in memory (US-174, `panelInputs.ts`).
- `getOfflineKey` needs `entity:write`. The built-in role `solution-architect` holds `entity:write` and `solution:write` (V42), but a role may grant `solution:write` alone, and such a person gets no key.
- The server decides alone: `If-Match` (also on `deleteSolutionDelta`), 412, `DELTA_EXISTS` with `deltaId`, one delta per entity, permissions and audit. `SolutionDeltaChange.lastEditedBy` (delta `modified`) and `fieldEditors` (delta `new`) name the person per attribute, `createdBy` the person who captured it.
- The session filter treats every request with `OEA-Background: true` as no activity, whatever its method (`OeaSessionFilter`); the tests cover reads only.

## Goals / Non-Goals

**Goals:** saving in a solution goes on without a connection; nothing another person saved is overwritten unseen; nothing is lost without notice.

**Non-Goals:** see "Out of Scope" of the proposal.

## Decisions

### D1 – When a change is kept

A write is kept instead of failing when no answer of the application arrives, also for a read the save needs first: `fetch` rejects, or the answer is 502, 503 or 504 without a problem type `urn:oea:problem:…` (a gateway; the application's own 502 and 503 carry one). An answer 401 (the session ended) keeps it as well (owner decision 2026-12-18: kept until the next login of the same person). Every other answer is shown as today; 429 is not offline.

Only a person whose last known permissions hold `solution:write` keeps changes, in a solution known as not completed. After the session ended no new write action is offered, as today; a dialog or panel still open keeps its save. While changes of a target are kept, further saves of the same target go to the kept change, not to the server, until the merge has transferred it.

What the client can check without the server is checked before keeping: name not blank and at most 255 characters, description at most 2,000, mandatory properties filled, at least one difference, and for a proposal no other delta `new` of the same metatype and name (case-insensitive) among the loaded and the kept ones. The other rules are checked by the server at the merge.

### D2 – What is kept

One record per changed target of a solution, in a database of its own, `oea-offline-solution` (version 1, store `changes`). Key `[personId, solutionId, changeId]` with a random UUID. Alternative: version 2 of `oea-offline` with a second store. Rejected: a tab of the former version holds its connection without a `versionchange` handler and blocks the upgrade until it is closed, and once upgraded, its own open with version 1 fails.

In plain text a record holds these IDs, `keyId`, `count` (always 1, so that the logout counts without the key, as in a diagram) and `updatedAt`; everything else, the entity ID included, is in the ciphertext:

- `action`: `modify` (a delta `modified`, existing or not), `propose` (a new delta `new`), `edit-proposal`, `retire`, `remove`;
- the target (entity ID, delta ID or none), name and metatype for the display, the time, a revision that grows with every save;
- `base`: the fields and the version of the delta as last read; for a modification without a delta the values of the baseline as last read (`getSolutionLandscapeEntity`, or `getSolutionEntityDetails` of the panel, which gives the same values without a delta);
- `own`: the fields as the person saved them;
- `state`: `kept` or `not-applied`, with the reason, the person and the current values (D5).

AES-GCM as in US-164, with the additional data `oea-offline-solution-v1|<personId>|<solutionId>|<changeId>`. A record that cannot be decrypted is deleted with the notice "could not be read".

A second save of the same target replaces `own` and keeps `base`. Removing a proposal or a first modification that was never sent deletes its record. Removing an existing delta with a kept edit turns the record into `remove`.

At most 5,000 records per person and solution, as in a diagram; the 5,001st is refused, the dialog stays open with the notice of the limit. A quota error of the browser is shown the same way.

All tabs share the records. A read-modify-write of a record runs under the Web Lock `oea-offline-solution:<personId>:<solutionId>`, held only for that step and never during a request; a `BroadcastChannel` `oea-offline-solution` names the changed record, and the other tabs read that record again. A page decrypts the records of its solution once and keeps them in memory. Alternative: records per tab with takeover as in a diagram. Rejected: a saved change is no state of a tab, and two tabs would hold two versions of the same change.

Without a key (503 of the key endpoint, or the key was never fetched before the connection dropped) the change stays in memory, and the status says that it cannot be kept on this device. The key is therefore fetched in the background when the runner of D4 starts with a session and when a solution page or the panel in the state of a solution opens, not at the first failure. It lives in memory only, for the person it was fetched for.

### D3 – Opening a dialog without a connection

A cache in memory, per person and window, keeps the last successful answers of the reads named in "Context" and answers with them when the request fails, never instead of one. It is a wrapper of the injected `fetchFn`, so the dialogs and the panel keep their calls. It holds at most 500 answers; the least recently used is dropped. It is never written to the device and is cleared by logout, another person and `access_changed`.

The solution page reads ahead, in the background and once per window: the list of metatypes and the details of the metatypes of the shown deltas and baseline rows, at most 20. These 21 reads stay far below the 600 requests per minute of a principal. What was not read before cannot be opened: "Needs a connection: this entity was not opened before."

Reference choices offer the entities of the baseline pages read before, filtered by name in the client, with the text "Offline: only entities known in this window".

### D4 – The merge

A runner in the application, started by the app shell once the session is known, so a change is transferred also when the solution is not open (AC7). It merges in one tab at a time: it holds the Web Lock `oea-offline-solution-merge:<personId>` (taken with `ifAvailable`; another tab skips) and handles the solutions one after another, the changes of each in the order they were made. It starts when the application opens with a session, when the browser reports `online`, when the event stream is back, after a save that succeeds, and by a probe while changes are kept: a background read of the solution after 5, 10, 20, 40, then every 60 s, not while the tab is hidden. A 401 stops it until the next login of the same person.

Every request carries `OEA-Background`, the writes too: none of them is user input, so the idle timeout of the session stays (REQ-165). The runner sends one request at a time and at most 5 per second, so that the person's own requests stay within the rate limit; a 429 waits for `Retry-After`. A lost connection ends the run, the rest stays kept.

Each solution starts with `getSolution`: 404 deletes its records; status `implemented` or `archived` moves all its changes to the list, reason `completed`, without a write. A 403 of a read or write leads to a background read of `/me`: without `solution:write` or `entity:read` the records of the person are deleted, and the status names their number and the reason, as in a diagram; with both, the change goes to the list with the message of the server (a value the person may not write).

Per change, with the rule **what was saved online wins, per attribute**:

- `modify` with a delta, `edit-proposal`: read the delta (`getSolutionDelta`). An attribute changed only by the person is applied, one changed only by others follows them, one changed by both to the same value is done. One changed by both to different values is a conflict and goes to the list, unless its editor (`lastEditedBy` of the change, `fieldEditors` of a delta `new`) is the person themselves (another device; the tabs of a device share the record): then the own value applies, as in a diagram. An attribute taken out of the delta, or without an editor, counts as changed by someone else. The rest is sent with the version just read. 412 repeats this, up to 3 times, then the change stays kept for the next run.
- `modify` without a delta: the values of the baseline are read first (`getSolutionLandscapeEntity`) and compared with `base`. An attribute changed meanwhile is a conflict, with the person unknown; the others are captured. Otherwise the server would record the new value as the before value, and the go-live would overwrite it without a conflict. `DELTA_EXISTS` reads the delta it names and merges as above, with `base` as the before values.
- Delta gone (404): the whole change goes to the list, reason `removed`.
- `propose`: sent; `DELTA_EXISTS` reads the delta it names. If the person captured it and it holds the own values, the change counts as applied (an answer lost); otherwise it goes to the list, reason `exists`.
- `retire`: sent; `DELTA_EXISTS` with a delta `retiring` counts as done, any other goes to the list, reason `exists`.
- `remove`: sent with the version of `base`; 404 counts as done. On 412 the delta is read: if every attribute that differs from `base` names the person as its editor, it is removed with the new version, else it goes to the list, reason `conflict`, with the person.
- 422, 409 `urn:oea:problem:entity-blocked`: the change goes to the list with the message of the server.
- 409 `urn:oea:problem:solution-completed`: all changes of the solution go to the list, reason `completed`.

**Saved again meanwhile:** before a record is deleted after its write, its revision is compared under the lock of D2. If the person saved the target again meanwhile, the record stays with the state just written as `base` and is handled again in the same run.

**Lost answers:** a write may have been applied although no answer came. An edit then finds its own values in the delta and sends nothing; a capture gets `DELTA_EXISTS` and finds them in the delta it names; a removal gets 404. No rule of its own is needed.

A redacted value is never compared or sent; the server keeps it as recorded.

Alternative: a merge on the server with base values. Rejected as in D6 of us-168: a second write path beside `If-Match`. Alternative: the own value wins as in the open dialog. Rejected: nobody is there to see the notice (owner decisions of 2026-12-18 and 2026-12-23).

### D5 – "Changes not applied"

A panel on the solution page above "Changes", one entry per change with entity, reason, person ("someone" when unknown), and per attribute the own and the current value. The current value comes from the last read of the server, so a value the person may not read is not shown.

| Reason | Apply | Edit | Discard |
|---|---|---|---|
| `conflict` (attribute or removal) | yes | – | yes |
| `removed` | yes, captures anew | – | yes |
| `exists` of a proposal | – | yes | yes |
| `exists` of a retirement | – | – | yes |
| rejected by the server (422, 403, 409 `entity-blocked`) | yes | yes | yes |
| `completed` | – | – | yes |

- "Apply" sends the change again with the current values shown as base; now the own value wins, because the person has seen the other one. A value changed again since stays in the list with the new current value. Rejected again, the entry stays with the new reason. Without a connection the entry becomes a kept change with the current values as base.
- "Edit" opens the dialog with the own values; a save replaces the entry.
- "Discard" deletes the entry.

### D6 – Display

- "Changes" lays the kept changes over the loaded deltas: badge "Not transferred", the own name and number of changes, and "Discard" (after a confirmation). A proposal is a row of its own, a removal shows its row struck through with "Removal not transferred". The total stays that of the server, with "+ N not transferred".
- The baseline shows the marker of a kept `retire` or `modify` instead of its actions. A row with a kept removal offers no action until it is discarded or transferred.
- The panel shows the own values over the values read, with the same badge; for an entity whose details cannot be read it uses the cache of D3.
- The main window shows a status while something is kept, not applied or merging: "Offline – N changes kept on this device", "Session ended – …" with "Log in again", "Merging…", "N changes saved, M not applied", with a link per solution. It is a polite live region and never relies on colour alone. The diagram keeps its own status.
- "Go live" of the solution is disabled while changes of the solution are kept or merging, with the reason; entries not applied are named in the confirmation. Assumption: the go-live of a plateau stays as it is; changes kept for one of its solutions end in the list with the reason `completed`, as when another person takes it live.
- The comparison (SCR-062) shows the state of the server and says when changes are kept on this device.

After a merge the views read again through a hint on the local stream (`emitLive`), as the panel does after a save.

### D7 – Module cut

`offlineCrypto` (additional data as a parameter), `offlineStore` (database, store and key path as parameters), the key fetch with the key held in memory, and `logout` with its dialog move from `features/diagram/offline` to `shared/offline`; records of US-164 stay readable. `confirmLogout` takes the stores to count and delete; the app shell passes the store of diagrams and that of solutions, so `shared/offline` knows no feature. `features/solution/offline` holds the records, the merge, the runner, the cache and the status state. The app shell starts the runner and shows the status (`MainWindow`, as `LogoutOfflineDialog` today). The properties panel (`features/entity`) imports `features/solution/offline` as it imports `features/solution/api` and `features/solution/state` today; `features/solution` imports nothing of `features/entity`, so no cycle arises. `shared` imports no feature and no feature imports `app` (`featureBoundaries.spec.ts`).

### D8 – Authorization

`getOfflineKey`: `x-oea-authorization` `{"access": "permission", "anyOfPermissions": ["entity:write", "solution:write"]}`, its description and 403 text adapted; the summary line of the authorization check does not change. The key opens only the own records, and what is in them is what the person typed or had read. Every write of the merge is an ordinary request with the permissions of that moment, and is audited with the time of the merge.

## Data Model

None on the server. In the browser a new database `oea-offline-solution`; `oea-offline` stays at version 1.

## Risks / Trade-offs

- [A change discarded on the device was already applied with a lost answer] → it shows in the list after the reconnect and can be removed there.
- [Values stay on the device until the next login of the person] → encrypted, the key is never stored, the logout deletes them (as US-164).
- [5,000 changes take about 15 to 50 minutes to transfer at 5 requests per second] → the status shows the progress; the person keeps working, and saves of a target in the run go to its record.
- [Moving the store of US-164] → its specs move with it and stay green; a test opens a database of US-164 with a diagram record.

## Implementation Notes

Deviations and technical decisions of the implementation, taken along the design:

- **Diagram code keeps its signatures (D7).** `shared/offline` holds the generic crypto (`sealWith`, `openWith`), the key holder, the device-database helper and the logout. The diagram's `offlineCrypto.ts`, `offlineStore.ts` and `offlineKeeper.ts` stay as thin wrappers over them, so that the diagram specs run unchanged. `logout.spec.ts` stays in `features/diagram/offline/` (a file of `shared` may not import a feature); only its calls changed from `confirmLogout(7, store)` to `confirmLogout(7, [store])`, no assertion changed. `confirmLogout` takes a list of stores, the app shell registers both stores (`app/offlineStores.ts`), and a new hook `onLogout` clears the memory of the solution code. The combined count (2 + 3 = 5) is tested in `app/logoutWithKeptChanges.spec.ts`.
- **Changes held in memory only.** Without a key the change is kept in the window (`memoryOnly`), the status says so, the logout counts it, and every run of the merge first asks for the key again and writes it to the device. A change the device refuses (quota, no storage) is not kept: the dialog or the panel stays open with the notice (D2).
- **Entries of "Changes not applied".** "Edit" is offered for the reasons `exists` and `rejected`, for proposals and modifications (the dialog takes the values over); a kept proposal or first modification that was never sent has "Edit" and "Discard" in its row instead of "Remove" (nothing is sent).
- **Values of reference properties in the list** show the stored ID, because the names of the choices are not stored (nothing the person typed or read is kept in plain text).
- **Key fetch only for writers.** The key request starts for a person with `solution:write` only; `entity:write` alone keeps nothing in solutions (D1).
- **`/me` check of the runner** after a 403 uses a plain `GET /me` through the background fetch, not `fetchMe`, so that the CSRF token of the session is not reset.
- **Gateway detection of cached answers.** The cache of reads answers instead of a failed read when the request rejects, or the answer is 401, or 502, 503 or 504 without `application/problem+json` (the body is not read).
- **Listener on `window`.** `features/solution/offline/host.ts` adds an `online` listener while the main window is mounted; the allow list of `app/tabs/sources.spec.ts` names it with its reason. The ID of the go-live hint comes from `useIds`.
- **Unit tests under load.** The page and dialog specs wait 150 ms for saves that cross IndexedDB and Web Crypto; the browser tests (Chromium and Firefox) run in the Playwright container of the CI.
- **A target with a kept change.** The dialogs and the panel open with the kept values, and their save, like a removal, goes to the kept change also when the connection is back; the runner is started at once. Sent past the merge, a newer value would be overwritten by the older kept one. `own` holds only the attributes that differ from what the person read; an attribute kept before keeps its first base, and an edit set back to its base deletes the record.
- **Attributes the delta does not hold.** The panel reads every attribute, so the base of an attribute outside the delta is the value of the baseline. The merge reads the entity of the baseline for such an attribute and compares it with that value; an attribute taken out of the delta by someone else is found the same way.
- **Saved again during a merge that finds a conflict.** The record stays kept with what was written as its base, except for the attributes in conflict, and is handled again in the same run, so that the later input is not lost with them.
- **Probes.** "Merging" shows only once the server answered, and the views get a hint only when something changed; what stays kept, also after errors of the server, waits longer each time.
- **End of the session.** The status stays visible without a session and offers "Log in again"; every new answer of `/me` proves the session and starts the merge again.
