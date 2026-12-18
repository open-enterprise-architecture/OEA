# Tasks

## 1. Contract

- [x] 1.1 Add `getOfflineKey` (`GET /me/offline-key`, optional query `keyId` of 16 hex digits) with `OfflineKey` (`keyId`, `key` as Base64url of 32 bytes). Answers 200, 400 (`keyId` not 16 lowercase hex digits), 401, 403 (without `entity:write`, service account, local system admin account), 404 (unknown `keyId`), 429 and 503 (no key-encryption key). `x-oea-authorization` is `entity:write`; `x-oea-status` as for the other operations of the change. The description names HKDF, the binding to the person, `no-store` and that it is not audited (D3).
  - Verification: Redocly lint, `check_openapi_conventions.py` with its test, `check_openapi_authorization.py` with its test.
- [x] 1.2 Add `CollaborationReplayMessage` to the client messages and `CollaborationReplayedMessage` to the server messages of `getDiagramCollaboration` (both `oneOf` lists and discriminator mappings) (D4).
  - The replay message has `clientSeq`, `baseSeq` (integer ≥ 0) and `groups` (1 to 500, each 1 to 500 `CollaborationOperation`, `undoOf` only on `entity.delete`, at most 500 operations in all).
  - The result entries have `index`, `outcome` (`applied`, `conflict`, `rejected`), `serverSeq`, `created`, `person`, `code` and `current` (filtered per participant like `applied`).
  - The description states the grouping per element with dependent groups merged, the order of the checks, the base time, the operations already applied, that a group is applied whole or not at all, and the rate counting.
  - Verification: as 1.1.

## 2. Backend

- [x] 2.1 Offline key endpoint (D3): HKDF-SHA256 (`javax.crypto.KDF`) over the key-encryption key of the `KeyRing` (current, or the one of `keyId`), with the salt `oea-offline-v1` and the info `person:<id>`. The derivation is a method of `io.oea.infrastructure.secrets` that returns only the derived bytes and never exposes the KEK itself.
  - Verification, integration tests (every scenario of the requirement "Offline key"):
    - the same key after a new login, with `Cache-Control: no-store`;
    - different keys for two persons;
    - the former `keyId` gives the key of the former KEK, and an unknown `keyId` gives 404;
    - a person without `entity:write`, a service account and the local system admin account get 403, and a request without a session 401;
    - without a KEK the answer is 503;
    - `keyId` of 16 hex digits accepted, of 15 or 17 digits or with a non-hex character 400.
    - Unit tests: the HKDF primitive against RFC 5869 test case 1, and the derivation of D3 against a fixed expected value for a fixed KEK and person ID.
- [x] 2.2 Parse and validate `replay` in `CollaborationMessages` (D4).
  - Verification, unit tests, parameterized:
    - 500 operations in all accepted (one group of 500, and 500 groups of 1), 501 invalid (one group of 501, and two groups of 250 and 251);
    - one group of 1 operation accepted, a group of 0 operations invalid, 0 groups invalid, 501 groups invalid;
    - `baseSeq` −1 invalid, 0 accepted; a non-integer invalid;
    - `undoOf` on an `entity.delete` accepted, on any other kind invalid;
    - an invalid operation inside a group makes the message invalid and counts toward the 10 invalid messages.
- [x] 2.3 Process `replay` in `CollaborationHandler`, in the order of D4: forbidden, `baseSeq` above the current `operation_seq` invalid, rate (one message plus its operations), then per group the conflict check and the path of an `ops` batch; answer `replayed`.
  - Verification, integration tests:
    - Merged without conflict: groups applied with consecutive `serverSeq`, `applied` sent to the others, log, audit and versions per author as for `ops`.
    - Online wins: a group on an entity that another person changed since `baseSeq` (a rename, a move of one of its shapes) is `conflict` with the person and the current values, and nothing of it is applied. A change by the same person in another connection is no conflict.
    - Changed outside the diagram: an entity version written by another person through `updateEntity` after the version read gives `conflict`.
    - Removed: a group on a shape removed since, on a shape nested in a container removed since (cascade), or on an entity deleted from the repository, gives `conflict` naming the person who removed it.
    - Elements: a move of one shape of "ERP" conflicts with another person's move of its other shape; a change of an edge conflicts with another person's rename of its connection; a group of a new entity never conflicts.
    - Base time: with `baseSeq` 0, an entity version by another person after the creation of the diagram gives `conflict`; one before it does not.
    - Current values: a `conflict` on a property the participant may not read reports it restricted.
    - Already applied: a replayed `entity.create` with its `shape.add` whose shape the same person added is answered as applied with the existing entity ID, and no second entity exists; a replayed `shape.remove` of a shape the same person removed is answered as applied.
    - Deletion from the repository: a replayed `entity.delete` with the current `expectedVersion` is applied; with an older one `entity-version-conflict`, without `entity:delete` `forbidden`, with an open issue `entity-blocked`, and after another person's change of the entity `conflict`.
    - Undo of a creation: a replayed `entity.delete` with `undoOf` of an own creation is applied as `undo-of-creation` without `entity:delete`; after another person used the entity it is `undo-superseded`.
    - Add existing: a replayed `shape.add` of an entity another person deleted since is `conflict` naming that person.
    - Dependent groups: a merged group with a new container and an existing shape moved into it is applied whole, or not at all when the existing shape conflicts.
    - Rule: a group with a position of 100,000.01 is `rejected` `invalid`, and the next group is applied.
    - `baseSeq` equal to `operation_seq` accepted, one higher `invalid`, and nothing applied.
    - Rate: a replay of 500 operations followed within the second by one operation, rejected `rate-limited`.
    - A reader and the local system admin account get `forbidden`.
    - The conflict check runs the same number of queries for a replay of 1 group and of 50 groups, asserted with a statement counter.
- [x] 2.4 Cucumber scenarios for US-164 AC2, AC3 and the reader of the replay, tagged `@US-164`.

## 3. Frontend

- [x] 3.1 Session client (D1, D4): `offlineEditing` set when `canEdit` was true at the loss and the end was not 4403 or 4404. `replay(baseSeq, groups)` resolves with the results of `replayed`, or with `connection-lost`.
  - Verification, unit spec:
    - `offlineEditing` after a loss with 1006 and with 4401, and after a refused handshake whose diagram read answers 401; not after 4403 or 4404 (or 403 and 404 of the read), and not for a reader;
    - a `replayed` resolves the matching `clientSeq`;
    - a loss during a replay resolves `connection-lost`.
- [x] 3.2 Offline crypto and store (D2, D3): module `features/diagram/offline/` with `offlineKey` (fetch, import non-extractable, memory only), `seal` and `open` (AES-GCM, random IV, additional data with person and diagram), and the IndexedDB store with records per `[personId, diagramId, tabId]`, Web Locks per tab, and the takeover of records of closed tabs.
  - The record carries the plaintext `count`; a failed write keeps the state in memory with the notice of D2.
  - Verification, unit specs (`fake-indexeddb`, WebCrypto of Node):
    - round trip;
    - a record whose `keyId` the endpoint answers with 404 is deleted with the notice;
    - a quota error on write keeps the state and shows the notice;
    - the own record of the tab is shown, the newest record of a closed tab becomes the own one when the tab has none, and further ones are kept for the replay;
    - a record with a changed byte, or moved to another diagram or person, fails and is deleted;
    - the stored record holds no plaintext name, asserted by a search of the stored bytes;
    - two IVs differ for the same plaintext;
    - a record of a free lock is taken over, one of a held lock is not;
    - with 503 from the key endpoint, nothing is written and the state stays in memory.
- [x] 3.3 Canvas offline editing (D1, D6): editable while not live with `offlineEditing`. The counter N comes from `operationsBetween(confirmed, candidate)`, and the record is written 500 ms after a change and at the loss.
  - The canvas shows the status texts, keeps every action available, applies the limit of 5,000, and does not read the view over the page after the reconnect.
  - Verification, canvas spec:
    - a move and a new entity offline give N = 3, and the status text;
    - 5,000 kept and the 5,001st taken back with the notice;
    - a reader stays read-only, and no record is written;
    - 4403 and 4404 discard the record and show the reason; a `welcome` with `canEdit` false discards it with "You can no longer edit this diagram.";
    - after 4401 the canvas stays editable, shows "Log in again", and the navigation to the login waits for the pending write;
    - a change is written 500 ms after the gesture, not at 499 ms (fake timers);
    - pending inputs of an incomplete entity are part of the record.
- [x] 3.4 Replay (D4): on `welcome` after an offline phase (and on `resync` while changes are kept), compute the groups per element from `operationsBetween(base, shown)`, merge dependent groups, and send them in messages of whole groups with at most 500 operations and 262,144 bytes, paced to the rate. The canvas is read-only with "Merging N changes…" and buffers `applied`. After the last answer it reads the view, takes it as the confirmed state, applies the buffered `applied` above the read's `operationSeq`, and puts the groups not applied into the list.
  - Verification, canvas spec:
    - the grouping: entity with its shapes, connection with its edges, line; a new entity with its shapes, a new connection between two new entities, and an existing shape moved into a new container each end up in one group;
    - 1,200 operations are sent as three messages within the rate;
    - a message of exactly 262,144 bytes is sent, and a group that alone needs 262,145 bytes or 501 operations goes to the list as `limit`;
    - one applied and one `conflict` group give "1 change saved, 1 not applied";
    - a shape another person moved and one another person removed during the offline phase show the read state after the merge;
    - an `applied` received during the merge with a `serverSeq` above the read is applied, one at or below it is not;
    - the page's `load` is not called;
    - the record is deleted when nothing is left.
- [x] 3.5a Undo offline (D9): the undo history holds offline entries (the shown state before the gesture) and confirmed entries (the inverse) up to 100 together. Offline, an offline entry restores its state, a confirmed entry applies its inverse to the shown state, a confirmed creation is removed locally and kept as `entity.delete` with `undoOf`, a confirmed deletion from the repository is refused, and an offline one is dropped. Offline entries leave the history at the merge.
  - Verification, canvas spec:
    - an offline creation undone: N back to its earlier value, nothing in the replay;
    - a confirmed move undone offline: the replay holds the old position in the group of the entity;
    - a confirmed creation undone offline: the replay holds `entity.delete` with `undoOf`;
    - an offline deletion from the repository undone: the shapes return and nothing is sent; a confirmed one: "This change cannot be undone.";
    - 100 undos succeed and the 101st has nothing to undo, with live and offline gestures mixed;
    - an undo whose inverse has 1 operation at 4,999 kept changes is done (5,000), and at 5,000 refused with the notice of the limit;
    - after the merge, the offline entries are gone and a confirmed entry from before the loss still undoes.
- [x] 3.5b "Add existing" and "Delete from repository" offline (D10):
  - The search uses the API while HTTP answers; when the request fails, it searches the entities of the view and the results of earlier searches of the page (kept in memory, with the same filter of at most 255 characters), with the offline notice.
  - The deletion dialog uses the last preview of the entity read on the page and keeps `entity.delete` with its version; without a preview it shows the notice, removes the shapes locally and marks the deletion to confirm; after the merge the dialog opens with the current preview, "Delete" sends it, "Cancel" lists it as "deletion not confirmed".
  - Verification, specs:
    - with a failing fetch, "s" lists the shown entity and the earlier search result, with the notice; with a working fetch while the session is `unavailable`, the server result is listed;
    - a name part of 255 characters is searched offline, one of 256 is refused as online;
    - a deletion with a preview is in the replay with `expectedVersion`; one without is not, and the dialog opens after the merge;
    - "Cancel" in that dialog puts the entry in the list and sends nothing;
    - each deletion counts as one change in N.
  - Deletion pending (D10): the pending IDs come from the kept deletions and are part of the record.
    - Verification, specs:
      - after the deletion, "Add existing" lists the entity greyed out with "Deletion pending" and does not select it; a search for another entity stays selectable;
      - a pending entity is refused as connection target and as parent, and an entity that is not pending is accepted;
      - an entity list on the page shows it greyed out with "Deletion pending", and shows it normally after the deletion is applied;
      - a deletion rejected by the merge, and one cancelled in the dialog after the merge, make the entity usable again with its shapes back; a discarded entry brings no shapes back;
      - 1 pending deletion greys out 1 entity, 2 greys out 2 (both sides of the count), and the state is shown again after a remount with the same record.
- [x] 3.5 Panel "Changes not applied" (D5): the list with the values and the person, "Apply" and "Discard", re-adding a removed element with a new shape ID, and re-creating an entity deleted from the repository. The list is kept in the record.
  - Verification, spec:
    - "Apply" sends the own values as one gesture;
    - an entity deleted from the repository is sent as `entity.create` with the values of its last version and the own changes, plus `shape.add`;
    - "Discard" sends nothing;
    - the list is shown again after a remount with the same record;
    - the buttons carry the name of the element;
    - axe without violations.
- [x] 3.6 Logout (D7): the logout action sums the plaintext `count` of the person's records, asks when the sum is at least one, and deletes them before `POST /auth/logout`. "Cancel" keeps them. Records of another person stay.
  - Verification, spec: 0 records log out without asking; 3 changes ask with "3 changes made offline will be lost"; "Cancel" keeps the records and does not call logout; "Log out" deletes them first.
- [x] 3.7 SCR-021 stories `OfflineEditing` (status with N, "Add existing" with the offline notice) and `ChangesNotApplied` (the panel with two entries). The play functions run in CI.
- [x] 3.8 i18n en and de for the texts of D5 to D7 and D10.

## 4. Test run time

- [x] 4.1 Reusable TOTP codes in the test realm (D8): `OeaKeycloak` imports the development realm with `otpPolicyCodeReusable: true`; `OidcLogin` uses the code of the current step without waiting; `unusedTimeStep` is removed.
  - Verification:
    - `OeaKeycloakTests`: the test realm differs from the development realm only in `otpPolicyCodeReusable`, and the development realm does not set it;
    - the OEA replay tests of REQ-170 (`PersonTotpTests`, `LocalLoginTests`, "Code replay") stay green unchanged;
    - the full backend suite passes locally;
    - record, in the Implementation Notes of this design, the Cucumber scenarios over 10 s and the time of `CucumberIT` before (23 scenarios over 20 s, 22 min locally) and after.

## 5. Documentation and status

- [x] 5.1 Manual (`manual/usage/diagrams.md` and `manual/de/usage/diagrams.md`): offline editing, undo offline, "Add existing" and "Delete from repository" offline, the merge, the list "Changes not applied" with "Apply" and "Discard", and the logout with kept changes. `check_manual.py` passes.
- [x] 5.2 Set US-164 to `done`, add the change to the notes and implementation of REQ-199 (AC4) and REQ-203, update `docs/screens/SCREENS.md` if SCR-021 gains a state, and regenerate the traceability matrix.
