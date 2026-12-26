# Design

## Context

`ChapterSession` (US-178) holds what a merge needs: the confirmed copy with its epoch and sequence number, the own updates the server has not acknowledged, and the document of the editor. It runs without an editor view, a WebSocket or a browser timer. `shared/offline` (US-169) holds the encryption, the key in memory, the database access and the question of the logout.

Facts of the server this design builds on (US-178, unchanged except D7):

- A repeated update is recognized per **state of a chapter**, i.e. per epoch: `DocumentTextStore.seen` takes every counter of a sender that is not above the highest one stored for that sender in the state as a repeat and acknowledges it without storing it (`duplicate`). It is not bound to a connection, so a page that reconnects with the same sender is recognized; a new epoch is a new state row and forgets every sender.
- Updates the server confirmed but whose text was never handed in stay in the state when the last writer leaves (`dropIfUnused` drops only a saved state). They reach the chapter only when a writer enters the chapter again and is asked for the text. If the document became read-only or the chapter was deleted meanwhile, they never reach it.
- The handshake of the document socket and every message of the client count as activity of the login session (`OeaSessionFilter`, `DocumentSessions.handle` → `DocumentSweep`); a browser cannot send the header `OEA-Background` with a WebSocket.

## Decisions

### D1 What is kept and when

A record is written when own changes of a chapter (updates, title or alias) are not saved and either the connection is not live or own updates are not confirmed by the server for 1 s; then at most once per second while that holds, and at once when the page is hidden (`visibilitychange`, `pagehide`). It is deleted only when everything of it is **saved**: no own update pending, none collected, and the saved sequence number covers the own updates (`ChapterSession.unsaved` false), and a kept title and alias are applied. A confirmed update is not enough: its text may never reach the chapter (Context). A tab that crashes on a slow connection loses at most the last second.

Before the first write the page holds the Web Lock of the record (D3). The batch of the session is flushed into the pending updates before a snapshot is taken.

The content is a snapshot of the session, not the Markdown:

| Field | Purpose |
|---|---|
| `epoch`, `applied`, `confirmed` | the state the server confirmed; the base of the merge |
| `ownSeq`, `savedSeq`, `savedVersion` | which own updates the server accepted and which are saved; without them a restored session takes confirmed text for saved and deletes the record |
| `pending` (sender, counter, update) | own updates not acknowledged, of kind `update` only (a merge answer is dropped on a disconnect anyway), to recognize those the server took although the acknowledgement was lost |
| `forced` | the next join must merge instead of catching up (after a rejected update or an ended epoch); recorded as true also while a join runs |
| `doc` | the editor's document as the difference to `confirmed`; covers a page that never joined (`epoch` null) and changes that are in no pending update |
| `schema` | number of the editor's schema |
| `title`, `alias` with their former values | a rename not confirmed |
| document reference, names of document, chapter and subject | for the transfer and the list |

*Alternative:* keep base and own Markdown and merge with `mergeWords`. Rejected: an update whose acknowledgement was lost would be merged a second time.

### D2 Device store

IndexedDB database `oea-offline-document`, version 1, store `chapters`, key `[personId, recordId]`; a database of its own, as with solutions, because a tab of the former version holds the others open. Plain text: person, record, key ID, count (always 1), time of the last write. Everything else is in the ciphertext, AES-GCM with the additional data `oea-offline-document-v1|<personId>|<recordId>`. The key comes from `GET /me/offline-key` (`entity:write` or `solution:write`) and stays in memory. At most 200 records per person; the 201st chapter is not kept and the page says so, as without a key, without Web Locks or with a full quota.

A record that does not open, whose key is gone (404 of the key) or whose content is malformed is deleted and counted in a notice. A key that cannot be fetched now leaves the record as it is.

The store is registered with the logout (`app/offlineStores.ts`). The question then names the sum of diagrams, solutions and chapters.

### D3 One owner per record

A record has one owner at a time: the page session that writes it, or the runner. Ownership is a Web Lock `oea-offline-document:<recordId>`, held as long as the chapter is open in the page or the transfer runs. A lock that is free means that no page and no runner holds the record. There is no ID of the tab: a record ID is random per chapter session of a page. Without Web Locks (outside a secure context, where the key cannot be used either) nothing is kept.

- **Opening a chapter** takes the newest record of it whose lock it gets within 2 s, so that the page unloaded by a reload has released it, and restores the session from it before it connects. Further records of the same chapter (two tabs were offline) stay for the runner. A record held longer (the runner transfers it) is not waited for: its text reaches the open page through the session.
- **Leaving a chapter** or closing the page releases the lock; a record that is not saved stays for the runner.
- **Back-forward cache:** on `pagehide` with `persisted` the page writes its record and releases the lock; on `pageshow` with `persisted` it takes the lock again with `ifAvailable` and goes on only if the record is unchanged (same time of the last write). Otherwise another owner took it, and the page loads the chapter again instead of writing its former state.
- **Restoring** creates a new sender ID; the counter of the new sender starts at 1. The former sender may have used counters after the last write, and the server takes every counter up to the highest one of a sender as a repeat (Context): reusing the sender would lose the next update. A pending update of a former sender is never sent under its old counter: at the catch-up the pending updates are sent as one update of the new sender, also when there is only one. The changes of `doc` that are in neither `confirmed` nor a pending update are added as a pending update of the new sender. Each pending update carries the sender it was made under; `ownSeen`, `dropPending`, the acknowledgement, the rejection and the wait for a merge compare sender and counter.
- The documents of a restored session get new Yjs client IDs, also in the tests with their fixed `docFactory`: an editor that wrote under the client ID of the former session would create items the server may already hold under the same ID.
- After that nothing is new: the same epoch catches up, another epoch or `forced` merges with the confirmed copy as base (US-178 D9), a page that never joined merges with the text it had read.
- A record with another `schema` is not restored into the editor: it is merged as Markdown only if the codec reads it without loss, otherwise it is listed ("made with another version").
- A kept title and alias are applied by the page under the rule of D4 step 4.

### D4 Runner

Started by the app shell after `/me`, as that of solutions; it works after the login, on `online`, and with probes after 5, 10, 20, 40 and then every 60 s while records exist whose lock is free, not while the tab is hidden. One document at a time, one tab at a time (`oea-offline-document-merge:<personId>`, `ifAvailable`):

1. Read the document with `OEA-Background` (`getEntityDocument`, `getSolutionDocument`). 404: the entries are listed as "deleted". `readOnly` true (reasons `archived`, `not-assigned`, `retiring`, `solution-completed`, `not-in-baseline`): listed as read-only. 401: stop until the next login. 403: `/me` is read; without `entity:read` (`solution:read`) the records of this kind of document are deleted, else the entries are listed as read-only. A missing write permission after `/me` (`entity:write` for documents of the repository, `solution:write` for solution documents): the records of this kind of document are deleted from the device and counted (as US-169 D4, REQ-203).
2. A chapter that is not in the document any more is listed as deleted.
3. Open one `DocumentConnection` as a background connection (D7), restore the session per chapter without an editor, wait until it reports everything saved, at most 30 s; then delete the record and release the lock. If the time is up, the record is written with the new state and stays. During the transfer: `chapter-closed` with `deleted` or close code 4404 lists as deleted; `chapter-closed` with another reason lists as read-only; close code 4401 stops until the next login; 4403, `access` not writable or a `forbidden` rejection reads `/me` and continues as step 1.
4. Title and alias: sent as `rename` if the current value is still the one the person started from; otherwise the online value stays and the own one is listed.

The person appears as a participant in the chapter during the transfer; that is what happens. The runner opens nothing while `documentCollaboration` is `false`: the records stay, and the chapter offers the kept text for copying.

### D5 Texts not applied

Owner decision 2026-12-26: a name changed meanwhile and a text that is too long or cannot be merged come into the list too, and are resolved line by line, taken or completed, as on GitHub; the length is checked and warned about only when resolving.

A listed record keeps, in place of the session, the reason, the own Markdown, the Markdown it started from (the confirmed copy), and own and former title and alias.

| Reason | Actions |
|---|---|
| chapter or document deleted | "Copy text", "Discard" |
| document read-only | "Copy text", "Discard" |
| renamed by somebody else | "Resolve", "Discard" |
| longer than 100,000 characters after the merge | "Resolve", "Copy text", "Discard" |
| cannot be merged (the merge does not fit a message, made with another version of the editor) | "Resolve", "Copy text", "Discard" |

The list is a page of its own in a tab of the work area (SCR-073, route `/documentation/kept-texts`), opened from the status of the main window: the entries on the left, the selected one on the right. "Discard" asks first.

**Resolve** is the merge window of SCR-070 with other sides. `mergeTexts`, `conflictBlocks`, `hasMarkers` and `acceptBlock` get the labels of both sides as parameters; the block bar, the text field and the previous merge become a component both pages use. The chapter is read when the entry is selected; the text shown is the line-based three-way merge of base, current text and own text, with a conflict block for every overlapping change and "Accept own text", "Accept current text", "Accept both" and free editing. Title and alias offer both values. An entry for a name only shows title and alias, because its text was merged already.

"Save" is enabled when no marker is left, title and alias are valid and the text has at most 100,000 characters, counted as the server does; above it the page shows the count and by how much it is too long. It writes with `updateDocumentChapter` or `updateSolutionDocumentChapter` and the version read, so it passes the permission checks and the audit, and people who write in the chapter get it as a write from elsewhere (US-178 D7). 412: the chapter is read again, the previous merge stays visible. 404 and a read-only document change the reason of the entry; 403 follows D4 step 1. After saving, the record is deleted. Without a connection the page shows the entries, and "Resolve" is disabled with the reason.

To be able to list a text that is too long, the runner must not have sent it: the shared text of everybody would be too long. The session of the runner therefore compares the merged text before it sends anything; if it has more than 100,000 characters and is longer than the text of the server, it sends nothing and reports it. The session of a page stays as in US-178.

A withdrawn permission is no reason of the list: the record is deleted (REQ-203 AC4), and an open page still offers its text for copying. The notice of an open page (US-178) stays; the same text is in the list, so closing the page loses nothing.

*Alternative:* a dialog with "Copy text" and "Discard" only. Rejected by the owner decision: the person would have to merge by hand in another window.

### D6 Display

- Chapter status: "Offline – kept on this device" when the last write succeeded, "Offline – not saved" otherwise.
- `settle` and the unsaved handle of the tab ask only when own changes are neither saved nor kept. Changing the chapter follows the same rule.
- Main window: number of chapters waiting, "Session ended" with "Log in again" while records wait for a login (as US-169), "transferred", the list, the notice of deleted records. The status of solutions exists already; both share the place, one line each, in one polite live region.
- `beforeunload` asks under the same rule as closing the tab.

Places, within the feature boundaries (`test/featureBoundaries.spec.ts`: `shared` imports no feature and no app shell, no feature imports the app shell): store, keeper, runner and host in `features/documentation/offline/`; the page uses them from `features/documentation/pages`; the status line of the main window in `app/` next to `SolutionOfflineStatus.vue`; the page SCR-073 in `features/documentation/pages/`; the logout registration in `app/offlineStores.ts`.

### D7 A transfer is no activity

The idle timeout of the login session must not be extended by the runner (as US-169: "The transfer SHALL NOT extend the idle timeout"). The runner opens the document socket with the query parameter `background=true`. For a handshake with it, `OeaSessionFilter` authenticates without touching the session, and the connection marks no activity for its messages. Every other check of the handshake and the session stays: an expired session is refused, and a session that ends closes the connection with 4401 within 5 s. The page never sets the parameter.

The parameter only lowers what counts as activity; it grants nothing. It is a change of the contract of `getEntityDocumentCollaboration` and `getSolutionDocumentCollaboration` (optional query parameter), not of the messages.

*Alternative:* no server change and a runner that opens a socket only once per login. Rejected: a record that stays (30 s passed, a merge refused) would either keep the session alive with every probe or wait for the next login.

### Security

- Nothing is written without the checks of the session: the runner uses the same WebSocket with the same permission checks and the same audit as the page.
- The record holds text of the document, which the person was allowed to read; it is unreadable without the login of this person. The key is never stored.
- Additional data bind a record to its person; a moved or changed record is deleted.
- A background connection extends no session (D7); it cannot be used to keep a session alive or to skip a check.

### Limits and boundary values

| Limit | Last valid | First invalid |
|---|---|---|
| Records per person | 200 | 201 not kept |
| Delay before keeping (online, not confirmed) | 999 ms: no record | 1 000 ms: record |
| Writes per record | second write after 1 000 ms | one after 999 ms waits |
| Wait of the runner per chapter | saved after 30 s: deleted | later: stays |
| Length when resolving and before the runner sends | 100 000 characters | 100 001: "Save" disabled, not sent |
| Wait for the lock on opening | released after 2 s: restored | held longer: not restored by the page |

## Risks

- [The whole confirmed state is written every second while typing offline] → up to 8 MiB for a large chapter; a write that takes longer than a second delays the next one, never the typing.
- [Two tabs hold the same chapter offline] → two records, merged one after the other; words typed in both appear once each.
- [The runner and a page meet in one chapter] → the lock separates records, not sessions; two sessions of one person are ordinary participants.
- [A record that can never be saved] → a text too long or not mergeable is listed at the first attempt; a transfer that only runs out of time is tried again with every probe.
- [A logout in another tab] → the tabs of the person learn of it through a message between the tabs (BroadcastChannel); until it arrives they could write the record again. The keeper forgets the key and stops writing when the person logs out, in this or another tab (as US-164, US-169). The end of the login session does not stop it: the person goes on typing, and the text stays kept with the key in memory until the next login of the same person (US-179 AC4).
- [A word typed in two places at once is lost or doubled across epochs, also without this change] → when the epoch ends while a session holds an update the server accepted and the saved chapter text already contains that word, the merge by words of US-178 D9 sees both sides insert it. Random runs show it with the code of US-178 as well (former editor spec, 1,200 seeds: 1135 lost, 1544 doubled; restore runs: 3 of 2,000). Known limit, not fixed here.
- [A repeated update under a new sender] → stored a second time and counted against the 8 MiB of the state; Yjs applies it as nothing new, the saved text is unchanged and no version is created.

## Notes of the implementation

Package 1 (tasks 1.1, 1.2, 3.1, 3.5 and 4.3).

- **Snapshot** (`ChapterSession.snapshot()`, `ChapterSession.restore(options, snapshot)`): JSON-ready, Yjs states as Base64. Besides the fields of D1 it holds `wrote` and `detached` (a page that never joined has changes); `forced` is also true after a join or merge that failed (`unmerged`). New getter `saved` (no unsaved change, no join, no forced join, no failed merge): only then may a record be deleted; `unsaved` alone is not enough after a rejection (the pending updates are gone, the editor is ahead). `restore` throws `SchemaMismatchError` for another schema and a `RangeError` for a sender that is not new.
- **Senders:** every pending update carries its sender; `dropPending`, acknowledgement, rejection, `ownSeen` (keys `sender:counter`) and the wait for a merge compare both. `trySend` never sends an update of a former sender; the catch-up sends all pending updates as one of the new sender whenever one of them is of a former sender or there are several. Updates of a former sender that the server holds and that were in no snapshot (written after it) are taken as updates of others; their words are in the chapter once.
- **Restore** creates `doc` and `confirmed` with a new Yjs client ID each (`SessionOptions.clientId`, random by default; the simulation draws it from its seed). The test world gets `SimClient.restoreFrom` and `World.freshClientId`.
- **Random runs:** `session.restore.random.spec.ts` (200 runs, real codec, snapshots every second per page with a phase of its own, 1 to 4 restarts per run). The edit helper moved to `simulationEditor.ts`, shared with `session.editor.random.spec.ts`; `edit` got a parameter `keep` (words a line keeps after a deletion; default 1 as before, so the former runs are unchanged). The new runs pass `keep` = number of people: a heading or paragraph emptied by two concurrent deletions is removed by the next Markdown round trip of a third person, together with a word typed into it meanwhile. That loss exists without any restore (seed 34 and 47 of this stream fail with the session code of US-178 as well) and is a property of the edits of the tests, not of the session.
- **Length guard (3.5):** `SessionOptions.guardLength` for the session of the runner. In the catch-up of the same epoch and in the join of another one the session compares code points of the merged text with those of the server's; more than 100,000 and more than the server's: nothing is sent (no update, no merge, no text, no later retry), the event `merge-too-long` (`characters`, `current`) is raised, `saved` stays false and the snapshot has `forced`. In another epoch the session may still seed the chapter with the saved text, which is not its own. Events of the other outcomes: `join-failed` has a `reason` (`merge-too-large` the merge does not fit a message, `seed-too-large`, `attempts`); another schema is `SchemaMismatchError`.
- **Keeper** (`features/documentation/offline/documentKeeper.ts`, `documentStore.ts`, `keptContent.ts`): database `oea-offline-document` version 1. Plain text: IDs, key ID, count 1, time. The chapter ID is in the ciphertext, so opening a chapter (`claim`) decrypts the records of the person (up to 200) to find those of the chapter. The limit is checked and the record written under the Web Lock `oea-offline-document-count:<personId>`, so two tabs cannot both take the 200th place. `write` needs the lock of the record (`hold`/`acquire`), throttles to one write per second and record (999 ms waits and is replaced by a later call, 1,000 ms writes, `immediate` at once). `release(recordId, session)` deletes only if `session.saved`. `leave(recordId, content?)` is the way to leave a record: it writes what waits for its second, awaits the queue, then releases the lock; every waiting promise resolves. `letGo` drops a waiting write (`unavailable`) and is for the end only. A listed record (`kind: 'listed'`, `writeListed`) holds reason, own and base Markdown, title and alias with their former values, document reference and names instead of the snapshot, counts like any record, and is never claimed.
- **End of the session:** the keeper stops (forgets the key, cancels waiting writes, releases locks) on `onLogoutAnywhere` (new in `shared/offline/logout.ts`: this tab, and another tab of the browser through the BroadcastChannel `oea-offline-logout`, which carries the person ID only; the announcing tab ignores its own message) only. The event `session_ended` does not stop it (the person goes on typing; the text stays kept with the key in memory until the next login). It does not watch `session.me`: a failed read of `/me` while offline would stop it.
- **3.1:** the parameter is `background` (string, at most 16 characters, so that "any other value counts" holds instead of a 400 for `banana`; longer is 400). `OeaSessionFilter` does not touch the session for the two document handshakes with `background=true`; `DocumentHandshake` passes the flag to the connection, whose `active()` then marks nothing. Authentication, origin, permission, expiry and the 4401 are untouched. The tests that move the clock by half an hour restore it in `DocumentHandshakeTests` (`MutableClock.set`), because later tests create sessions at the real time.
- **4.3:** `DocumentSessionTests.aSessionWithANewSenderThatRepeats...` (the integration level of this server does not read updates; it shows that the new sender's counters 1 to 3 are stored as new updates, the text and the version stay, and the next update is stored).

Package 2 (tasks 2.1, 2.2, 2.3 and 3.2).

- **Corrections of the keeper:** `leave(recordId, content?)` is the way to leave a record (page and runner use only it): it writes what waits for its second (or `content`), awaits the queue, lets go of the lock; every waiting promise resolves. `letGo` is for the end and answers a waiting write `unavailable`. The keeper does not stop on `session_ended`, only on a logout in this or another tab; `stamp(recordId)` gives the time of the last write (back-forward cache).
- **Page** (`pages/EntityDocumentationPage.vue`, decisions in `offline/chapterKeeping.ts`, one instance per page): with a keeper (mode `session`, `entity:write` or `solution:write` for the kind of document, a person in the session) the page claims the record of the chapter before it creates the session, and shows the read-only view until the claim is decided (no key: no wait, the claim ends after the fetch of the key). A restored session is created with `restore`; kept title and alias go to the draft when the online value is still the one the person started from, are dropped when it is the own one, and are listed as "renamed" otherwise. `evaluate()` runs with every change (tick, rename): record when not saved and (connection not live, tab hidden, or own changes not confirmed for 1,000 ms, a rename counts as not confirmed), then once a second while it holds (the keeper throttles); deleted when `session.saved` and no rename is pending. A chapter closed by the server is listed (`deleted`, `read-only`) with own and base Markdown, a withdrawn permission deletes the record. New getter `ChapterSession.unconfirmed`.
- **Asking:** the page asks (leave dialog, `useUnsavedInputs`) only when `dirty` and the last write did not keep the chapter (`unprotected`). A person who confirms to discard drops the record (`leave(session, true)`). `pagehide` writes at once; with `persisted` it also releases the lock and takes the time of the record; `pageshow` with `persisted` takes the lock with `ifAvailable` and goes on only if the time is unchanged, else (also if the time was not taken) the chapter is read again (`taken`).
- **Runner** (`offline/runner.ts`, `offline/transfer.ts`, `offline/documentHost.ts`): `useDocumentOfflineHost` in `MainWindow.vue` after `useSolutionOfflineHost`. One keeper per person is shared by the pages and the runner (`currentDocumentKeeper`); a record held by this keeper (an open chapter of this tab) is never touched. The codec, sessions and connection are in `transfer.ts`, loaded by `import('./transfer')` only when a record needs them; the entry chunk grew by 5.5 KB raw and 1.9 KB gzip (runner, keeper, store; 4,410,369 to 4,415,858 bytes, gzip 1,270,211 to 1,272,065), `transfer` is a chunk of 4.7 KB; Yjs and the editor schema are not in the entry. Listing with the codec is also done for a deleted or read-only document, so the runner loads `transfer.ts` for it too. A record of another schema is listed as `other-version`; own and base Markdown are read with the codec of this version and may be empty.
- **Status for the main window:** `documentTransfer` in `runner.ts` (reactive): `waiting` chapters kept, `merging`, `transferred` and `listed` since the person looked, `sessionEnded` (401 or `session_ended`; `resume()` on the next `/me` of the same person), `withdrawn {count, reason: 'permission'}`, `notApplied` (listed records), `unreadable`; `resetDocumentTransfer()`.
- **Tests:** `chapterKeeping.spec.ts` (31, composable on the simulated server), `chapterKeeping.transfer.spec.ts` (4, page logic, keeper and runner together), `runner.spec.ts` (48), `documentHost.spec.ts` (5), `EntityDocumentationPage.keeping.spec.ts` (9), extended `documentKeeper.spec.ts` (46) and `logoutWithKeptChanges.spec.ts`. Harness: `src/test/documentOfflineHarness.ts`, `src/test/simulationSocket.ts` (a socket on `SimServer`, virtual time).

### Corrections after the review of package 2

- **One owner in one window:** `hold` and `acquire` of the keeper succeed only for the caller that takes the lock; a second taker in the same window (a page, the runner, a leave under way) gets `false`, and `claim` waits for the holder up to 2 s as for another tab. `chapterKeeping` keeps its own knowledge that it holds the record (`owns`).
- **One object per opened chapter** (`Slot` in `chapterKeeping.ts`): session, target, record, written, listed, kept and holding are captured by `leave`, `write` and `removeRecord`; a chapter opened in the same turn changes nothing of a leaving one.
- **The page never decides on a withdrawn permission:** `deleted` is listed as deleted, a closed reason that is not a permission reason (`access`, `forbidden`, `permission`, `access-withdrawn`) as read-only with the reason; everything else is written, the lock let go, and the runner (option `handOver`) reads document and `/me`.
- **Runner:** locks are let go in `finally` (`processGroup`, `transferChapters`), the connection is closed in `finally`, one failing document does not stop the others, and a record that does not restore is listed as `other-version`.
- **Renamed:** the listed record overwrites the record of the chapter (same ID); on the page the name stays in the session record (`carry`) until the listed record is written.
- **Counts:** the keeper reports changes of its records (`watch`); the host calls `runner.notify()`, which counts `waiting` and `notApplied` and arms a probe when a free session record exists. A change in another tab comes with the next pass or when the tab is shown.

### Package 3 (list, resolve, status, stories, documentation)

- **Status:** `OfflineStatus.vue` holds the one polite live region and shows `SolutionOfflineStatus.vue` and the new `DocumentOfflineStatus.vue` (prop `region` false inside it; alone, each still announces itself, so the specs and test IDs of the solution status stay). One `<p>` per line; counts come from `documentTransfer` (`notApplied` is new: the listed records on the device, read by `runner.notify()` and at every `trigger`, also offline).
- **List (SCR-073):** `KeptTextsPage.vue`, route `/documentation/kept-texts`, name `kept-texts`. It reads the keeper of the window (`currentDocumentKeeper`), lists only `listed` records and follows `keeper.watch`; a change in another tab shows with the next read when the tab is shown. "Discard" asks inline, takes the lock of the record (`acquire`, no wait) and deletes it; with the lock held elsewhere the page says so. Online state comes from `shared/offline/connection.ts` (`online` and `offline` of the window) and `live.interrupted`.
- **Resolve:** `components/KeptTextResolve.vue` and the shared `components/MergeEditor.vue` (block bar, text field, previous merge), which `DocumentationConflictsPage.vue` uses too with unchanged test IDs and texts. `state/merge.ts` takes the label of the own side as a last optional parameter (`Solution` stays the default); the list uses `Your text` and `Current text` in the markers. Rules (character count in code points, limits, markers) are in `offline/keptTexts.ts`. The chapter is read when "Resolve" is chosen, not when the entry is selected (nothing is requested while only reading the list, which also works without a connection). The record stays locked while "Save" runs; 404, a read-only 409 and 403 rewrite the record under that lock (403 reads `/me` as D4 step 1), 412 reads the chapter again and shows the previous merge.
