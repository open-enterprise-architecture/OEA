# Design

## Context

**Today's behaviour:**

- The canvas of SCR-021 keeps two states (US-162): the confirmed state (`saved`, `savedEdges`, `savedLines`) and the shown state with the own unconfirmed changes (`shapes`, `edges`, `lines`, `edits`, `parents`, `assignmentEdits`, `nEdits`).
- `flush` sends the difference of the two as operations (`operationsBetween`), in batches of at most 500 (`inBatches`).
- When the session is lost, `submit` answers `connection-lost`, `reset` sets `canEdit` to false, and the canvas becomes read-only. After the reconnect the `welcome` finds `viewSeq` behind `operationSeq`, `resync` reads the view over the page (`emit('reload')`), and the canvas names the lost changes (`lostNames`, US-162 AC10).
- The background read of US-163 (`backgroundRead`, `mergeRead`) only adds the elements the canvas does not know and refreshes display data. It does not change the geometry of known shapes and does not remove anything, because it relies on the `applied` messages having reached the canvas. After an offline phase those messages are missing, so `mergeRead` alone cannot bring the confirmed state up to date (see D4).
- The session client stops on 4401, 4403 and 4404, and on a refused handshake whose diagram read answers 401, 403 or 404. A login is a page navigation (local login page or OIDC redirect): there is no login inside the diagram page.

**What the server has:**

- The operation log `diagram_operations` holds every applied operation with `server_seq`, `kind`, `target_type` (`shape`, `edge`, `line`, `entity`, `connection`), `target_id`, `person_id` and `applied_at`. The log row of a `shape.remove` holds the removed shape with its `entityId` and the cascade (nested shapes, edges with `connectionId`, lines) in `old_value`; the cascade has no rows of its own. A `shape.add` of a shape whose entity is created in the same batch has no `entityId` in `new_value`.
- The current shapes (`diagram_shapes.entity_id`) and edges (`diagram_edges.connection_id`, never null) give the entity of a shape and the connection of an edge.
- An entity changed anywhere (entity form, API, another diagram) gets an entity version with its author and time (`entity_version_headers.changed_by`, `changed_at`). A deleted entity has `deleted_at` and `deleted_by`.
- The `KeyRing` holds the current key-encryption key and the former ones, each with a key ID of 16 hex digits (REQ-188).

**Owner decisions of 2026-12-18:**

- The changes are kept in IndexedDB, encrypted, as long as the login is valid and after a new login of the same person.
- Online wins, and the offline change is reported.
- A list with "Apply" and "Discard" keeps what was not applied.
- Conflicts count per element in diagrams, and per attribute in the other views.
- At most 5,000 operations are kept.
- Undo works offline too, and "Add existing" and "Delete from repository" are available offline (second set of owner decisions of 2026-12-18).
- The waits of the TOTP logins of the tests are removed without lowering the test quality.

**Test run time:** the CI runs of the backend take 20 to 28 minutes. In the Cucumber job, 23 of 1,581 scenarios take 20 to 50 s instead of 1 to 3 s. Thread dumps show the test helper `OidcLogin.unusedTimeStep` sleeping for the next 30-second TOTP step, because Keycloak accepts a code only once and the scenario logs the same privileged person in several times.

## Goals / Non-Goals

**Goals:**

- Editing goes on without connection, and is merged on reconnect (US-164 AC1, AC2).
- The online change of an element wins, and the offline change stays available in a list (AC3, AC4).
- Undo, "Add existing" and "Delete from repository" work offline, and their results pass the same merge (D9, D10).
- Offline changes survive a reload and a new login, unreadable without the login, and are removed by the logout (AC5 to AC7).
- At most 5,000 operations are kept (AC8), and nothing is kept for readers (AC9).
- Shorter test runs with the same tests and the same coverage of the real TOTP login.

**Non-Goals:**

- Offline editing in entity forms, catalogs, dashboards and documents. Their live sessions come with changes 7 and 8, which apply the attribute-level rule of the owner.
- A service worker or an offline start of the application: the diagram page must have been open, or be opened again once online.
- Merging two offline states of the same person in different tabs with each other: each record is replayed on its own.

## Decisions

### D1: What is kept – the base state and the shown state, not a list of operations

**Decision:** the offline state is:

- the **base state**: the confirmed state at the loss of the session, with its `operationSeq` (`baseSeq`);
- the **shown state**: the base state with the own changes not confirmed, pending inputs of incomplete entities included (A4);
- the deletions made offline that the difference of the states does not express: deletions from the repository with the version of their preview, or marked to confirm (D10), and undone creations with their `undoOf` (D9); each counts as one operation;
- the list of changes not applied (D5).

**Why not a list of operations:** it would have to be rebased on every remote change. The difference of the two states is computed at the replay and holds only what is still different. The counter N of the status is the number of operations of `operationsBetween(base, shown)` plus the kept deletions, recomputed after each gesture and undo.

**Session and canvas:**

- The session keeps a flag `offlineEditing`: `canEdit` was true when the socket was lost, and the end was not 4403 or 4404 (nor a refused handshake whose diagram read answers 403 or 404).
- The canvas stays editable while `offlineEditing` is set and the status is `reconnecting`, `unavailable`, `full` or `session-ended`.
- `session-ended` (4401, or 401 of the diagram read): the session client stops as today. The canvas stays editable and keeps the record. The status offers "Log in again", which waits for the pending write of the record and then navigates to the login with the diagram page as return address. The page opened after the login merges the record (D2, D4). There is no reconnect inside the same page.
- 4403 and 4404 (or 403 and 404 of the diagram read): the record is deleted and the canvas names the number of changes and the reason (scenario "Access withdrawn while offline").
- A `welcome` with `canEdit` false (write permission lost while offline): nothing is replayed, the record is deleted, and the canvas shows "N changes made offline could not be saved" with "You can no longer edit this diagram."

**Offline:** every action of the canvas stays available, undo (D9), "Add existing" and "Delete from repository" (D10) included. Only values larger than an inline value (16,384 bytes) wait: they are uploaded at the replay.

**Limit:** a gesture or an undo that would make N greater than 5,000 is taken back as a whole with the notice of the scenario.

**Rejected alternative:** a read-only canvas as today, with the unconfirmed changes merged on reconnect. It does not meet UC-24 E1 ("they keep editing locally").

### D2: Device store

**Database and records:**

- IndexedDB database `oea-offline`, object store `diagram-changes`, with the key `[personId, diagramId, tabId]`. The tab ID is a random UUID in `sessionStorage`, so a reload of the tab keeps it.
- A record is `{ personId, diagramId, tabId, keyId, count, iv, ciphertext, updatedAt }`. `count` is N plus the entries of the list; it is the only plaintext about the content, and lets the logout count without the key (D7).
- The plaintext is the JSON of D1.
- AES-GCM with a 96-bit random IV per write, and the additional data `oea-offline-v1|<personId>|<diagramId>`.

**Writing:**

- 500 ms after the last change while not live, at once at the loss of the session, and after each answer of a replay.
- A record with nothing to send and an empty list is deleted.
- A failed write (quota, private mode) keeps the state in memory and shows "Changes cannot be kept on this device"; the canvas stays editable.

**Reading on open:**

- When the canvas opens with edit access, it reads the records of the person for the diagram.
- The own record of the tab (same tab ID, after a reload) is shown at once: the canvas shows its shown state, not the view the page read, until the replay is done.
- Records of closed tabs are taken over: those whose Web Lock `oea-offline:<tabId>` is free. When the tab has no own record, the newest taken-over record becomes its own (re-keyed to the tab ID) and is shown. Further taken-over records are not shown; they are replayed one after another once the session is live, each with its own `baseSeq`, and their entries not applied join the list.
- A record whose decryption fails, or whose `keyId` the key endpoint no longer knows (404), is deleted with the notice of the scenario "Tampered record".

**Rejected alternatives:**

- `localStorage`: synchronous, about 5 MB, and readable in plain text by any script of the origin.
- A non-extractable `CryptoKey` kept in IndexedDB: it protects nothing on the device, because the browser hands it to any script of the origin without a login.

### D3: Offline key

**Operation:** `GET /me/offline-key` (operation `getOfflineKey`, optional query `keyId` of exactly 16 lowercase hex digits).

**Answer:** `{ keyId, key }`:

- `key` is Base64url of 32 bytes, `HKDF-SHA256(ikm = key-encryption key, salt = "oea-offline-v1", info = "person:" + person ID as decimal)`, computed with the HKDF of the JDK (`javax.crypto.KDF`, Java 25);
- `keyId` is the ID of the key-encryption key used.

**Rules:**

- Authorization `entity:write` (only editors keep offline changes, AC9). A person without it gets 403, a service account (bearer token) 403, the local system admin account (no person) 403, and a request without a session 401.
- `Cache-Control: no-store`.
- A `keyId` that does not have 16 lowercase hex digits gives 400; one the `KeyRing` does not hold gives 404. Without a configured key-encryption key the answer is 503, and the canvas then keeps the offline state in memory only, without a record.
- Not audited: like `getCurrentPrincipal` it reads nothing of others, and the key opens only the caller's own records. The general rate limit of the API applies.
- The derivation lives in `io.oea.infrastructure.secrets` behind a method that returns the derived bytes for a key ID; the key-encryption key itself is never exposed outside the package. HKDF with its own salt and info separates this use from the other uses of the key-encryption key (ADR-033 audit value key).

**Client side:**

- The client fetches the key when the canvas opens with edit access, imports it as a non-extractable `CryptoKey`, and holds it only in memory.
- A record with another `keyId`, after a rotation of the key-encryption key, is decrypted with the key fetched for that `keyId` and written again with the current one.

**Why it holds:**

- The same person gets the same key after a new login, so the store survives the end of a login (owner decision).
- A copy of the browser profile is useless without a valid session of that person.

**Rejected alternative:** a key derived from the password. It does not exist for OIDC logins and passkeys.

### D4: Message `replay` and the conflict check

**Client message:**

```json
{"type":"replay","clientSeq":n,"baseSeq":k,"groups":[{"ops":[…]}]}
```

The client computes `operationsBetween(base, shown)` and groups the operations by element:

- an entity: its `entity.set` and `entity.parent` operations, and the `shape.*` operations of its shapes;
- a connection: its `entity.set` operations, and the `edge.*` operations of its edges (every edge has a connection);
- a hierarchy line: its `line.*` operations.

Groups that depend on each other are merged into one group: a group that references an entity, connection, shape or edge created in another group (a new entity with its `entity.create` and its shapes, a new connection between new entities, an existing shape moved into a new container, a line to a new shape) joins that group. So no group depends on another one, and the order of the groups does not matter.

Message limits on the client: a message holds whole groups, at most 500 operations and at most 262,144 bytes as a frame. A group above either limit alone goes to the list with the reason `limit`. Values above 16,384 bytes are uploaded right before the message that carries them, at most 5 per message (the limit of unused value tokens).

**Server, in this order:**

1. The participant may edit: else `reject` `forbidden`, nothing applied.
2. Message limits, else `reject` `invalid`, nothing applied, and the message counts toward the 10 invalid messages:
   - `baseSeq` is an integer from 0 to the current `operation_seq` of the diagram;
   - 1 to 500 groups, each with at least one operation, at most 500 operations in all;
   - every operation is valid as in an `ops` batch; `undoOf` is allowed only on an `entity.delete` (the undo of an own creation, D9).
3. Rate: the message and its operations count toward the limits of 20 messages and 500 operations per second.
4. The conflict check reads, with a fixed number of queries per message whatever the number of groups:
   - the log rows with `server_seq > baseSeq` and another `person_id`;
   - the entity versions of the entities and connections of the groups written by another person after the base time, and their deletions. The base time is the `applied_at` of the operation `baseSeq`, or the `created_at` of the diagram for `baseSeq` 0.
5. Per group, in the order of the message:
   - **Elements of the group:** for each operation the entity (`entity.*` target, `entity.delete` included, entity of a shape, `entityId` of a `shape.add`, also of an entity added with "Add existing"), the connection (`entity.*` target, connection of an edge, `connectionId` of an `edge.add`), the shape, edge or line it names. New entities and connections are no element of the check. The entity of a shape and the connection of an edge come from the current shapes and edges, or, when removed, from the logged `old_value`.
   - **Elements changed by others:** each log row maps to the same kinds of elements; a `shape.remove` also maps its cascade, and an `entity.delete` its deleted connections.
   - **Conflict:** an element of the group was changed or removed by another person since `baseSeq`, or one of its entities or connections has a version or a deletion by another person after the base time. The group is reported as `conflict` with the last such person and the current values of the attributes the group changes (null for a removed element), filtered per participant like `applied`; nothing of it is applied.
   - **Already applied:** the batch in flight at the loss may have been applied without its `ack`. An add of a shape, edge or line whose ID the same person already added, a remove of a target the same person removed, and the `entity.create` or `connection.create` bound to such a skipped add are skipped and answered as applied, with the existing IDs in `created`. Set operations are applied again with the same values.
   - **Rule:** otherwise the group goes through the path of an `ops` batch: checks (`entity:delete` and `expectedVersion` of an `entity.delete`, `entity-blocked`, the undo checks of an `undoOf`), all or none, the next `serverSeq`, log, audit, versions per author, and `applied` to the other participants. A rejected group is reported with its code and person, and the other groups go on.
6. The answer is `{"type":"replayed","clientSeq":n,"results":[{"index":i,"outcome":"applied","serverSeq":s,"created":{…}} | {"index":i,"outcome":"conflict","person":"Kurt Keller","current":{…}} | {"index":i,"outcome":"rejected","code":"…","person":…}]}`.

"Another person" compares `person_id`: an own change in another tab is no conflict. Agents and API saves count as another person when their person differs.

**Client after a replay:**

- While the replay runs, the canvas is read-only and shows "Merging N changes…". The `applied` messages of others are buffered.
- After the last `replayed`, the canvas reads the view and takes it as the new confirmed state, replacing the confirmed shapes, edges, lines and display data (not `mergeRead`, which keeps known geometry). It then applies the buffered `applied` messages with a `serverSeq` above the `operationSeq` of the read, as the background read of US-163 does. The shown state is the new confirmed state plus the pending inputs of incomplete entities.
- A group not applied goes to the list (D5), with the own values from the shown state and the current values from the answer or the read.
- Several replay messages are paced to stay within the rate.
- On the `welcome` after an offline phase, the `resync` handler does not read the view over the page; it starts this replay. A `resync` while the record has changes does the same.

**Rejected alternatives:**

- Rebasing on the client alone: the client would need every operation since `baseSeq` and the entity versions written outside the diagram, and a check-then-send race would remain.
- The background read before the replay: `mergeRead` keeps the geometry of known shapes and removes nothing, so the confirmed state would stay wrong.
- Applying everything with "last in server order wins": the owner decided that online wins.
- The entity versions the client read, instead of the base time: the view carries no entity versions, and changes made outside the diagram during the live session never reach the canvas.

### D5: Panel "Changes not applied"

**Panel:**

- A panel of the canvas, opened from the status ("2 changes not applied") and from a notice after the replay.
- Per entry: the element name, what changed (moved, resized, renamed, description, property, parent, added, removed), the own value, the current value, the person and the reason (`conflict`, `deleted`, `limit`, or the rejection text of US-162).
- The panel is a list with a heading. "Apply" and "Discard" are buttons named with the element ("Apply ERP").

**"Apply":** sends the own values of the entry, applied to the current confirmed state, as one gesture through `flush`, with the normal path and the normal reasons.

- An element removed meanwhile is added again, with its own geometry. Its shape gets a new shape ID.
- An entity deleted from the repository becomes `entity.create` with the metatype, name, description and values of its last version (`getEntityVersion`, restricted values left out) with the own changes on top, plus a `shape.add` at the own geometry. With a mandatory value missing, the entity is incomplete as in US-162 AC12. Edges to the deleted entity are not restored.

**"Discard":** removes the entry and sends nothing.

**Keeping:** the list is part of the record (D2), and is shown again after a reload until it is empty.

### D6: Status and notices

- **Status region:** "Offline – N changes kept on this device", or "Offline" when N is 0.
- **Session ended:** "Session ended – N changes kept on this device" with "Log in again" (D1).
- **During the replay:** "Merging N changes…".
- **After it:** "N changes saved, M not applied" with a link to the panel.
- **Known entities only:** "Add existing" without network says "Offline: only entities known on this page are listed" (D10).
- **Deletion to confirm:** "Delete from repository" without a preview says "The effects on other diagrams are checked when your changes are merged" (D10).
- The badge `canvas-reconnecting` of US-162 gives way to the offline status while edits are possible. Readers keep "Reconnecting…".

### D7: Logout

- Before `POST /auth/logout`, the logout action sums the `count` of the person's records (D2); it needs no key.
- When the sum is at least one, a dialog asks "N changes made offline will be lost" with "Log out" and "Cancel".
- "Log out" deletes the records of the person, then logs out, also when the logout request fails.
- A session that ends on the server (expiry, revocation) deletes nothing, because the store survives a new login.
- Records of another person on the device stay encrypted. They are removed at that person's logout or replay.

### D8: Reusable TOTP codes in the test realm

**Decision:**

- The Keycloak test container imports the development realm with one test setting, `otpPolicyCodeReusable: true` (`OeaKeycloak.testRealm`). The realm file `dev/keycloak/realm-oea-dev.json` and the development setup are unchanged.
- `OidcLogin` computes the code of the current step and never sleeps. The helper `unusedTimeStep`, which waited up to 30 s for an unused step, is removed.

**Why:** the slow scenarios log the same privileged person in three or more times within 30 s, typically once per fresh application instance. With single-use codes every further login in the same step waited for the next one. A first attempt with the look-ahead step (`[now, now + 1]`) saved only one wait per step and left the Cucumber run unchanged (1,293 s against 1,338 s, still 22 scenarios over 20 s).

**Why the quality stays:**

- Every login still goes through Keycloak with password and a real TOTP code checked against the look-around window.
- The replay protection of TOTP codes at the IdP is a property of Keycloak, not of OEA. No OEA test asserts it. OEA's own TOTP replay protection for persons and the system admin (REQ-170, `PersonTotpTests`, `LocalLoginTests`, `local-login.feature` "Code replay") is checked against OEA and is unaffected.
- No test, scenario or assertion is removed. `OeaKeycloakTests` asserts that the test realm differs from the development realm only in this setting.

**Verification:**

- `OeaKeycloakTests`.
- The full backend suite passes locally, and the times before and after are recorded in the Implementation Notes.

**Rejected alternatives:**

- The look-ahead step of `[now, now + 1]`: tried, too little gain (see above).
- Removing the second factor from the test users: it would lose the coverage of REQ-175 and of the login with a second factor.
- Reusing logins across application instances: every scenario starts a fresh instance and must test its own login flow.
- Running Cucumber in parallel: the shared test database would need isolation.

### D9: Undo offline

**Decision:** the undo history holds the own gestures, confirmed and offline ones, up to 100 together. An undo while offline changes only the shown state; its result is part of `operationsBetween(base, shown)` and passes the conflict check of D4 with the replay.

- **Offline gesture:** the entry keeps the shown state before the gesture; the undo restores it. An offline creation simply disappears, and nothing of it is sent.
- **Confirmed gesture** (from before the loss): its inverse is applied to the shown state locally. A move or rename undone this way is sent as the old values; when another person changed the element since, the group goes to the list ("Changes not applied"), which matches the undo rule of US-162 at element level.
- **Confirmed creation:** the undo removes its shape and edges locally and is kept as `entity.delete` with `undoOf` (the soft deletion of US-162, reason `undo-of-creation`). The replay sends it in the group of the entity. The server applies the undo checks of US-162: used by another person since gives `undo-superseded`, and the group goes to the list.
- **Deletion from the repository:** a confirmed one stays not undoable ("This change cannot be undone."). An offline deletion not sent yet is undone locally: the entity, its shapes and edges show again and nothing is sent.
- **Limit:** an undo that would make N greater than 5,000 is refused with the notice of the limit.
- **After the merge:** the offline entries leave the undo history, because the replay sends groups per element, not gestures, and the answer has no inverse per gesture. Confirmed entries not undone stay. The undo history is not part of the record: after a reload it is empty, as today.

**Rejected alternative:** sending offline undos of confirmed gestures as `undoOf` operations. The server would check them per attribute against the operations since, while the rest of the replay is checked per element; one rule for the whole replay is simpler and is what the owner decided.

### D10: "Add existing" and "Delete from repository" offline

**"Add existing":**

- The search uses the API (`searchDiagramEntities`) whenever HTTP answers, also while the session is `unavailable`, `full` or `reconnecting`.
- Without network (the request fails), it searches the entities this page knows: those shown in the view, and the results of earlier searches of this page kept in memory (not in the record). The dialog says "Offline: only entities known on this page are listed".
- The `shape.add` with the `entityId` is part of the replay, in the group of the entity. An entity deleted or changed by another person since gives `conflict` and goes to the list ("deleted by Kurt"); "Apply" for a deleted one creates it anew (D5).

**"Delete from repository":**

- The dialog shows the last preview of the entity read on this page, if there is one, and confirms with its version. Without a preview it says "The effects on other diagrams are checked when your changes are merged".
- Confirmed, the deletion removes locally the shapes of the entity and of its known children and the edges of their connections, and counts as one operation.
- With a preview: it is kept as `entity.delete` with `expectedVersion` of the preview and sent with the replay. The conflict check (another person changed the entity since) and the normal checks apply: `entity:delete`, `entity-blocked`, and the version (`entity-version-conflict`). A group not applied goes to the list; "Apply" opens the dialog with the current preview.
- Without a preview: the deletion is not sent with the replay. After the merge the dialog opens with the current preview and asks again; "Delete" sends it as today, "Cancel" puts the entity back in the list as "deletion not confirmed". So a deletion is never applied without the person confirming a preview (requirement "Delete from repository on the canvas").

**Deletion pending (owner decision 2026-12-18):**

- From the choice of "Delete from repository" offline until the deletion is applied, rejected or cancelled, the entity is *deletion pending* on this page. The set of pending entity IDs is derived from the kept deletions (with or without a preview) and part of the record, so it survives a reload.
- A pending entity cannot be used in the diagram: its shapes and the edges of its connections are removed from the canvas (as in the deletion itself), "Add existing" lists it greyed out with "Deletion pending" and does not let it be selected, and it cannot be chosen as a connection target, as a parent or in an assignment.
- Entity lists of the application on this device show a pending entity greyed out with "Deletion pending". The explorer (SCR-011) is not implemented yet; the rule is recorded in `docs/screens/SCREENS.md` so that the explorer change applies it.
- A deletion that is rejected or not confirmed (entry in "Changes not applied", "deletion not confirmed") ends the pending state: the entity is usable again, and its shapes return to the canvas unless the entry is discarded. "Apply" on the entry starts the pending state again with the new dialog.
- Without a preview the deletion stays pending until the person confirmed the dialog after the merge; "Cancel" ends it.

## Assumptions

- **A1:** N counts operations, not gestures (one move of three shapes is three). The limit of 5,000 follows the counter.
- **A2:** "As long as the login is valid" is met by keeping the store across the end of a session. The store is removed only by the logout, by a replay that leaves nothing, or when access ends (4403, 4404, write permission lost).
- **A3:** An own change of the same person in another tab is no conflict (D4).
- **A4:** Pending inputs of an incomplete entity (US-162 AC12) stay pending offline, are part of the record, and are not replayed: they stay pending after the merge.
- **A5:** An outside change of an entity after the base time and before the loss also counts as a conflict. The canvas never showed it, so "online wins" holds for it as well; the price is an occasional entry more in the list.
- **A6:** The client sets the base time only through `baseSeq`; a client that sends a wrong `baseSeq` only changes which of its own groups count as conflicts. Every operation still passes the permission, limit and rate checks, so this is no security control.

## Risks / Trade-offs

- **The conflict check reads the operation log since `baseSeq`.** After a long offline phase with much activity this reads many rows: at most the operations since the base, through the index `(diagram_id, server_seq, …)`, once per replay message.
- **Size of the record:** the base and shown state of a diagram of 2,000 shapes is about 2 MB of JSON. IndexedDB holds it, and writing is debounced.
- **Last 500 ms:** a browser closed within 500 ms of the last change while offline loses that change; the loss of the session itself is written at once.
- **Element-level conflicts report more than attribute-level ones would:** for example, Kurt's move blocks Franz's rename of the same entity, and a group merged for a dependency is not applied when one of its elements conflicts. This is the owner decision for diagrams, and "Apply" resolves it in one step.
- **In-flight batch:** connections created without an edge (assignments, n-connections) in the batch in flight at the loss cannot be recognized as already applied; replayed again, they are rejected as `duplicate` and listed.

## Migration Plan

No database migration. The new endpoint and the new messages are additive. Clients of the earlier version never send `replay`.

## Open Questions

None.

## Implementation Notes

Status: all tasks are implemented (contract, backend, session client, offline crypto and store, canvas, replay, panel, undo, add existing and delete offline, logout, stories, i18n, manual, status).

Deviations and decisions:

- Task 2.2 (an invalid operation in a group invalidates the whole message) and task 2.3 (a position of 100,000.01 as a rejected group) contradict each other. D4 and 2.2 were followed: a malformed operation refuses the whole message (`reject invalid`, counted toward the 10 invalid messages); the rule test uses a `shape.add` of an existing shape ID of another person for a `rejected` group.
- After a replay, `applied` goes to the others only; the sender receives `replayed`.
- The undo-of-creation group (`entity.delete` with `undoOf`) bypasses the conflict check and relies on its own checks (`undo-superseded`).
- `current` in a group result is built from one batch read (name, description) plus per-value reads only for `value:` attributes, restricted values reported as `restricted`.
- The base-time check mixes the JVM clock (`applied_at`) and the database clock (`changed_at`); tests with the frozen clock advance it to real time + 5 s.
- Cucumber `@US-164` has three scenarios (merge, online wins per element, reader); the other replay cases are integration tests (`CollaborationReplayTests`).

TOTP (task 4.1, D8): the look-ahead step of the first implementation (`TotpSteps`) did not shorten the run: `CucumberIT` 1,293 s against 1,338 s before, still 22 scenarios over 20 s; thread dumps showed the helper still sleeping, because scenarios log the same person in three or more times within a step. Replaced by reusable codes in the test realm. Measured locally: the two continuum features of the probe (64 scenarios) 130 s before and 62 s after (the 43 s left is the Keycloak start in the first scenario); `MappingMatchTests` 59.8 s to 2.4 s, `LocalAdminAccountTests` 25.1 s to 3.4 s. Full local `verify`: `CucumberIT` 1,338 s before and 677 s after (1,584 scenarios, 2 over 20 s instead of 23, both of them first scenarios after a Keycloak or application start); all 5,861 unit and 1,603 integration tests pass.

Frontend deviations and interpretations (tasks 3.2 to 3.8):

- A confirmed repository deletion is recorded in the undo stack as a non-undoable "blocked" marker, also online, so that "Undo" cannot step over it and answers "This change cannot be undone."
- "A discarded entry brings no shapes back" is read as: shapes of a rejected or cancelled deletion return through the view read after the merge; discarding the entry itself changes nothing on the canvas.
- "Deletion pending" is wired globally through `EntityName.vue` and a shared state (`shared/state/pendingDeletion.ts`); the explorer does not exist yet and takes over the rule when it is built. The state lives in memory per page load and is restored from the record when the diagram opens.
- `returnTo` was added to the local login only; the OIDC login returns to the default page.
- The size of a replay frame is measured with a 10-digit `clientSeq` placeholder.
- The replay of records of other tabs (`replayOthers`) is implemented, but covered by one canvas test only.
- `useOfflineEditing` accepts an optional `createKeeper` in its context so that specs can replace the device store.
- The kept state counts a kept deletion as one change and excludes it from the diff of the canvas.
- `vue-tsc` runs with `-p tsconfig.app.json`; the root `tsconfig.json` has `files: []` and checks nothing.
- The undo records no entry for the commit of a new shape's name or the completion of its unfinished input (`sameBesidesNaming`), and the state kept before a gesture is a deep copy, because shapes are changed in place; both were found by the undo specs.
- `replayOthers` ran only while the merge flag was set, which the end of the own replay cleared; records of closed tabs were therefore never replayed. It now runs after the own replay while the session is live.
- `returnTo` of the login refuses a path that starts with `//` or `/\` (open redirect).

Fixes after the first CI run of the pull request:

- Opening the canvas blocked editing until the offline key and the device store had answered, also when nothing was kept: the palette was missing for a moment, and story play functions that query it right after the first render failed. The canvas is now blocked only while a kept record is read back (`OfflineKeeper.hasRecords`, read without the key).
- Every story gets its own IndexedDB database (`StoreOptions.database`, set in `.storybook/preview.ts`), so a record kept by one story is not read by another in the shared browser of the story tests.
- `offlineHarness.ts` moved to `frontend/src/test/`: as a file under `src/features` it was part of the image build, which excludes the test helpers it imports.

