# Design

## Context

- SCR-069 (`EntityDocumentationPage.vue`) edits one chapter at a time: `ChapterEditor.vue` binds `UEditor` of Nuxt UI (TipTap with `@tiptap/markdown`) to a Markdown string through `v-model`, and "Save" sends title, alias and content with `If-Match`. The same page serves the repository and a solution through `DocumentationAdapter`. Chapter references, mentions and accepted spelling suggestions already change the document through editor transactions; the Draw.io paths (a block replaced from the preview, a new block saved from `DrawioEditorModal`) replace the Markdown string, and the latter re-creates the editor (`editorKey`).
- Markdown is the stored form. The go-live (`SolutionDocumentMerge`, also for plateaus), the merge window SCR-070, the portal, chapter references and mentions read it from `entity_document_chapters.content` and `solution_document_chapters.content`. The go-live writes repository chapters directly through `EntityDocumentStore` (`updateChapter`, `insertRepositoryVersion`, `deleteChapter`, `place`) and audits one `documentation.taken-live` per document.
- The number of a chapter version equals the version of the chapter, its `ETag`; every save inserts a row with the primary key `(chapter_id, version)`. The version page uses the number as cursor; restore reads a row by number; `base_version` of a solution chapter and of a removed chapter is compared with the version of the repository chapter (`SolutionDocumentMerge`), never read as a row.
- Repository writes lock the `entity_documents` row; solution writes lock the solution row `FOR SHARE`, the go-live locks it `FOR UPDATE` and the repository documents `FOR UPDATE`.
- US-162 has versions per author with windows (`DiagramVersions`, `CollaborationSettingsStore`; the windows in force are stored with each version, "a change applies to versions opened afterwards" on SCR-038), closed by the sweep and on leaving (`PresenceRegistry.onAuthorLeft`). US-161 and US-168 each have a registry, a connection, a sweep and messages of their own; colours, `Participant` and `CollaborationColours` are in `app.shared`, `PresenceParticipants.vue` and the palette in `frontend/src/shared/presence`.
- The live views take their hints from audit events (`ChangeCollector`; every `documentation.*` event announces its entity and solution) and from application events such as `DiagramUsageChanged`.
- Every package below `io.oea` is a slice of its own for `CycleRules` (ADR-051): `app.documentation.collaboration` may use `app.documentation`, but not the other way round.
- Installed as peer dependencies of Nuxt UI (MIT): `yjs` 13.6.33, `@tiptap/extension-collaboration` 3.35.3, `@tiptap/y-tiptap` 3.3.1 (exports `ySyncPlugin`, `yUndoPlugin`, `yCursorPlugin`, `updateYFragment`, `prosemirrorToYDoc`, `yDocToProsemirror`, the relative position helpers), `y-protocols` 1.0.7 and `lib0`. `node-diff3` 4.0.0 is a direct dependency (SCR-070, per line). There is no maintained Yjs implementation for the JVM; the ports go through native code.

## Goals / Non-Goals

**Goals:** several persons write one chapter without locks and without lost text; the repository keeps plain Markdown with versions that have one author; one backend runtime.

**Non-Goals:** see "Out of Scope" of the proposal.

## Decisions

### D1 – One session per document

Two contract operations, both WebSocket upgrades with the subprotocol `oea.documentation.v1`:

- `GET /entities/{id}/documentation/{collectionId}/collaboration`
- `GET /solutions/{id}/documents/{documentId}/collaboration`

Checks and their order are those of `getDiagramCollaboration`. Both need `entity:read`; writing needs `entity:write` or `solution:write` and a writable document. The local system admin account reads only. `oea.collaboration.enabled=false` answers 404; the page then works as in D11.

The code lies in `app.documentation.collaboration` with a registry of its own, like presence. Only the count of connections of the instance is shared: a small counter in `app.shared`, used by the registries of diagrams and documents (`oea.collaboration.max-connections`, 500). Alternative: one generic registry for diagrams, objects and documents. Rejected here: it rewrites two tested features in a change that is large already.

`app.documentation`, `app.solution` (go-live of a solution and of a plateau) and the sweep of the read-only rules announce written, restored, deleted and read-only chapters with application events after the commit (records in `core.documentation`); the session listens. So the services never call the session, and no package cycle arises.

### D2 – Structure

Creating, moving and deleting chapters stay REST operations with `If-Match` of the document. After the commit the session sends `structure` with the new document version and the person; clients read the document again. In the session, a structure change rejected with 412 reads the document again and is repeated once if its chapters still exist, otherwise the page says so (a MODIFIED delta of `platform/optimistic-locking`). A deleted chapter ends its shared text with `chapter-closed` and the person's name; the shared state goes with the chapter (foreign key, cascade).

### D3 – Yjs, bound to the editor, opaque to the server

The shared text of a chapter is a Yjs document bound to the editor through `@tiptap/extension-collaboration`; it brings undo of the own changes only, and the history of the starter kit (`undoRedo`) is switched off. `UEditor` gets no `v-model` in the session: its watcher would replace the whole document. The packages `yjs`, `@tiptap/extension-collaboration`, `@tiptap/y-tiptap` and `y-protocols` become direct dependencies in the installed versions.

| Option | Assessment |
|---|---|
| **Yjs over the editor's document (chosen)** | Fits the editor in use, no new package, small updates, relative positions for cursors and pointers |
| Automerge | Has a Java binding, but through native code; its editor binding is young, and tables and own nodes would have to be mapped by hand |
| Yjs over the Markdown source | The server could read the text, but the editor shows formatted text, and concurrent formatting would break Markdown marks |
| Steps ordered by the server (`prosemirror-collab`) | No CRDT (deviates from ADR-047), and the server could not read the steps either |

The server therefore cannot check that an update and the Markdown (D5) belong together. This is acceptable: only persons who may write the chapter can send either, each save is attributed, and the Markdown is sanitized when it is shown, as today.

The editor runs with the content check of TipTap (`enableContentCheck`). Without it, y-tiptap deletes from the shared text, for everyone, an element its schema cannot show. With it, the content is reported (`contentError`): the page stops the shared text of the chapter, keeps the text for copying and joins again. In addition, `schema` (an integer, raised with every incompatible change of the editor's nodes or marks) travels in the join; a participant with another number than the running shared state is closed with 4409 `reload-required`, and its page asks for a reload.

Only participants who may write hold the shared text. Readers show the read view of the saved Markdown (D5), which renders Mermaid, PlantUML, Draw.io and OEA diagrams as today.

### D4 – Shared state on the server

Per chapter with an open shared text: an `epoch` (UUID), a gap-free `seq`, and the updates in order. V80 adds `documentation_text_states` and `documentation_text_updates`. A state has two nullable foreign keys, to an entity chapter and to a solution chapter, exactly one set, `ON DELETE CASCADE`; further the epoch, schema, seq, the seq and version covered by the saved text, the pending merge (D7: version and base text), and the highest counter accepted per client. An update row holds epoch, seq, person, client, counter and bytes.

Every message is checked against permission and read-only rules first. An update is then stored in its own transaction under a lock of the state row, acknowledged to its sender and relayed; each connection receives updates and acknowledgements in `seq` order. Updates travel as base64 in the JSON messages; the limits count the decoded bytes.

**Confirmed copy.** Every client keeps, beside the Yjs document of its editor, a copy that holds exactly the updates of the server up to the `seq` it has applied: the updates of others as they arrive, its own when they are acknowledged. The text it hands in (D5), the snapshot of a compaction and every merge (D7, D9) are computed from this copy, never from changes the server has not accepted yet.

- **Join:** joining, leaving and the end of a state are serialized per chapter, so a state never ends while someone joins it. A writer who joins names the epoch and `seq` it holds, if any; it receives the snapshot and the updates after it, or the updates it lacks.
- **Seed:** the first writer who opens a chapter without a state is asked to seed it: its client converts the saved Markdown (`prosemirrorToYDoc` with the editor's schema) and sends the result as update 1, naming the chapter version it read. Its editor stays read-only until the seed is acknowledged. The server accepts one seed per epoch and only of the current chapter version; a seed of an older version is refused and asked again. If the seeding client leaves or does not answer within 5 s, the next one is asked, and a late seed of the first is refused. This keeps two clients from inserting the text twice.
- **Duplicates:** an update carries the client ID of the Yjs document and a counter per client. The server drops an update whose counter it accepted already; one that arrives twice in other ways is harmless, because Yjs ignores what it knows.
- **Compaction:** beyond 500 updates or 1 MiB the server asks one writer who is caught up for the state of its confirmed copy (`Y.encodeStateAsUpdate`) and its `seq`, at most one request at a time, and replaces the updates up to that `seq`. A snapshot may fill a frame. Above 8 MiB further updates are rejected `state-full`; if the saved text covers the last `seq`, the server ends the epoch, and the participants move to a new one as after an interruption (D9).
- **Rejected update:** an update rejected after its sender applied it (`forbidden`, `too-large`, `rate-limited`, `state-full`) leaves the sender's document ahead of the server. The client then discards its document, joins again from the server's state and merges its own text by D9, or keeps it for copying when it may not write. To avoid this, the client checks the size of each update before sending and undoes a local change that would exceed the limit, with a notice, and collects changes for 100 ms.
- **End:** when the last writer leaves the chapter and the saved text covers the last `seq`, the state is deleted. The next opening starts a new epoch from the Markdown. If the saved text is behind, the state stays, and the next writer who opens the chapter catches up and is asked for the text (D5). A document that becomes read-only ends the states of its chapters (D7).
- **Restart:** states and updates are stored; requests that were open (seed, text, merge, compaction) are asked again at the next join or message. Open versions of persons who are not connected again are closed by the sweep (D6).

Limits: frame 1 048 576 bytes (the text of 100 000 characters of Markdown fits, serialized with `JSON.stringify`), update 524 288 bytes, 20 changes per second and connection, 50 participants per document, send buffer 4 MiB. A cursor holds two relative positions of at most 256 bytes each.

### D5 – Continuous saving

A client with own updates not yet covered by the saved text sends `text` with the Markdown of its confirmed copy (serialized with the Markdown extension of the editor's schema, without an editor view) and the `seq` of that copy: 1 s after the last own change, every 2 s while typing, on changing the chapter and on leaving. The server saves it when its `seq` is above that of the saved text and no merge is pending (D7); an older one is answered `superseded`. When updates are not covered 5 s after they arrived, or their author left, the server sends `text-request` to another caught-up writer. A save is attributed to the sender if it covers own updates of the sender, otherwise to the author of the last uncovered update; a save for an author who is not connected closes that author's version at once (D6).

`saved` tells everybody the version, the `seq` and the person. Readers receive the content with it, at most every 2 s per chapter, and show it in the read view.

Opening a chapter must not change it: the Markdown is only handed in after a change by a person, never after a seed.

Title and alias are not part of the shared text. `rename` carries them when the field is left, also from "Rename" in the tree; the rules of the API apply, the last one wins, and it joins the open version.

The client counts the characters of the Markdown at each save. Above 100 000 it does not send the text, shows the notice, and accepts only local changes that do not make the text longer, so the shared text stays near the limit; the server checks again and answers `too-long`, and does not ask other clients for that `seq`.

### D6 – Versions and audit

The version tables of both kinds get `opened_at`, `closed_at` and the windows in force when the version opened (as in diagrams, so a change of the setting applies to versions opened afterwards); `saved_at` is the time of the last save. An open version (no `closed_at`) belongs to one person and chapter; a partial unique index on `(chapter_id, saved_by) WHERE closed_at IS NULL` holds it to one. A save of the session joins the open version of its author while the windows allow it; otherwise that one is closed and a new one opens. It also keeps the fields changed since the version opened, for the audit at its end.

The version of the chapter grows with every save, because it is the `ETag`. The open version takes the new number (an update of its primary key under the lock of the document), so the newest state always has the number of the chapter, and numbers have gaps. No number is used twice: the chapter version only grows. Alternative: a number of its own for the `ETag`. Rejected: the go-live, the merge window and the restore compare both. Consequences:

- `base_version` of solution chapters and removed chapters keeps working: it is only compared with the version of the chapter.
- A version read or restored by a number that moved on answers 404; the panel reads the list again. A cursor of the version page may skip a version that moved up; the list is read again on `saved`.
- The audit event of the opening names the number at the opening; the event of the end names the final number.
- Two persons each have their open row; each save moves only the row of its author.

Versions close with the sweep (idle, maximum), when the person's last connection to the document ends, and, for all persons of the chapter, before a restore and before a write from elsewhere (D7), so a restored or merged number always names a closed version. Before a go-live, the open versions of the chapters of the solution and of the repository chapters the go-live writes are closed. Rows written outside a session are closed from the start; the migration closes the existing ones (`opened_at = closed_at = saved_at`).

Audit: `documentation.chapter-updated` when a version opens (as today), `documentation.chapter-version-closed` with begin, end, reason (`idle`, `max`, `left`, `restore`, `write`, `go-live`, `read-only`), final version and changed fields. No text. Both are `documentation.*` events and announce the entity and the solution to the live views. A save in between announces them through an application event `DocumentationChanged` taken by `ChangeCollector` like `DiagramUsageChanged`, at most once per 5 s per chapter, and at once when the progress or the marker "changed" of a solution chapter changes. So the tab "Documentation" and the web portal follow as with every save today.

### D7 – Writes from elsewhere

`updateDocumentChapter`, `restoreDocumentChapter`, their solution counterparts, the resolution of a documentation conflict and the go-live of a solution or plateau (repository chapters it changes) write the Markdown. When the chapter has a shared state, the write is announced after its commit (D1):

- With no writer in the chapter and nothing unsaved, the state is deleted; the next opening seeds from the new text.
- Otherwise the server keeps the text saved before the write as base and asks one caught-up writer to merge (`merge` with the version, base and new text). Further writes before the merge keep the base and replace the new text; an answer for an earlier version is refused and asked again.
- The client merges three ways per word (`node-diff3` with `excludeFalseConflicts`): base, the text of its confirmed copy, the new text; where both changed the same words, both stay. It applies the result to a copy of its confirmed copy (`updateYFragment`, which changes only the differing nodes and characters), and sends the resulting update marked with the version. It applies the update to its editor only when it is acknowledged.
- The server accepts the first merge for the current version from a client it asked; others are refused, and their clients drop them. After 5 s, or when the client leaves, it asks the next. Texts are refused while the merge is pending and accepted again from its `seq` on, so the write from elsewhere is never overwritten by a text that does not hold it.
- Without a writer, the merge waits in the state for the next one.

Text that had reached the server before the merge is kept. A change still on its way inside a paragraph that the write removes can be lost, as with a concurrent deletion by another person.

**Go-live.** The go-live reads the saved Markdown under the locks it takes today; the shared text does not take part, so its preview and its conflict checks stay as they are. Text typed in the last seconds before it may not be saved yet. After the commit the documents of the solution are read-only: their sessions end with `went-live`, their states are deleted, and a client with own changes not saved says "Not saved before the go-live" and offers "Copy text". A document that becomes read-only for another reason (archived or unassigned collection, retired entity, completed solution) ends the same way with its reason. The repository chapters written by the go-live are merged into their sessions as above.

The same merge function serves D9 and US-179.

### D8 – Presence

`cursor` carries the chapter and two relative Yjs positions. `pointer` carries the chapter, the index of the top-level block under the mouse, for writers also the relative position of that block, and the place in it as fractions from 0 to 1. The receiver resolves both against its own layout; what cannot be resolved is not shown. The server checks chapter, sizes and ranges, adds the participant's ID and relays only to participants in the same chapter; everyone learns the chapter a participant is in. Names and colours come from the server alone.

Cursors and selections of writers are drawn with `yCursorPlugin` of `@tiptap/y-tiptap` over an `Awareness` of `y-protocols` that the client fills from the `cursor` messages; awareness updates are never sent. The name label shows for 3 s after a movement and on hover. The pointer layer follows `CollabPresenceLayer.vue`: hidden from assistive technology, no pointer events, no transition with reduced motion. Readers hold no shared text: they send and see pointers over the read view by the index of the block, and see neither text cursors nor selections. In the preview nothing is sent.

The participant list is `PresenceParticipants.vue` of `shared/presence` (US-168), beside the status region of the page. In the tree, a chapter shows up to 3 avatars and "+N", named for assistive technology.

### D9 – Interrupted session

The client keeps its Yjs document and goes on. On reconnect it names epoch and `seq`; in the same epoch the server sends what it lacks (the snapshot when a compaction passed its `seq`), and the client sends its own updates that were not acknowledged. A page that could not connect when it opened the chapter starts from the saved Markdown it read as its confirmed copy. With another epoch or none, the client joins the current one, seeding it if asked, and merges by D7 locally: base is the text of its confirmed copy, the other side the current shared text, the new side its own text. The base holds everything of the old epoch it had seen, own acknowledged updates included, so these do not appear twice. (The text last saved that it knew would not do: own changes acknowledged but not yet saved would be in both other sides, and next to a change of another person in the same words, the rule "both stay" would duplicate them.)

Status texts: "Live", "Saving…", "Saved", "Offline – not saved", "Chapter too long – not saved", "Read-only" and the reasons for an end. `useUnsavedInputs` holds the tab while own changes are not saved. Closing the tab or leaving the chapter in a live session sends them and waits up to 5 s for `saved` without a question; only then, or while the session is interrupted, the question appears, and its "Save" waits for the connection up to 5 s and then says that it failed. The browser asks on closing while own changes are not saved.

The page leaves the session 60 s after its tab went to the background unless own changes are not saved (`usePageInView`, as diagrams).

### D10 – Editor details

- Chapter references, mentions and accepted spelling suggestions already use editor transactions and stay as they are. A Draw.io block replaced from the preview and a new block saved from `DrawioEditorModal` become transactions on the block instead of replacing the Markdown string and re-creating the editor. When the window opens, the block is held by a relative position and its XML; on saving, a block another person changed or deleted meanwhile is not overwritten: the person is asked whether to replace it or insert the own drawing below. The limit of the content is checked on the Markdown of the result, as today.
- The preview shows the current text and follows the changes of others; the editor stays mounted while it is shown, so undo and cursors survive.
- Code block languages, link targets and the attributes of table cells are attributes; for a concurrent change of the same attribute one value wins, the same for everybody.
- `prosemirror-tables` repairs tables in `appendTransaction`; for changes of others it must not repair on every client, or the repair would be inserted several times. The random tests include concurrent changes of the rows and columns of a table.

### D11 – Collaboration switched off

An operator whose proxy lets no WebSocket pass can set `oea.collaboration.enabled=false`. Documents then stay editable as before this change, with "Save" (owner decision 2026-12-25), unlike diagrams.

- `RenderingCapabilities` gets `documentCollaboration` (required, boolean), which the page reads with every load of a document. Only the answer `false` switches to "Save". A failed upgrade, a full document or instance, or capabilities that could not be read do not: the page stays in the mode of the session ("Offline – not saved" for a writer, D9), because someone else may be in the session and a "Save" beside it would be a second way to write. The page says "Live collaboration is not available." when it could never connect, and keeps trying.
- In this mode the editor holds the Markdown with `v-model` and its own undo history; title, alias and content are saved by `updateDocumentChapter` or `updateSolutionChapter` with `If-Match`; a stale save offers "Reload", leaving a changed chapter asks, and every save writes a closed version (D6). There is no presence and no live text.
- Both modes share the page, the tree, the toolbar and all insertions (D10). What differs is behind one interface (`ChapterText`: content, dirty, status, flush, title and alias) with two implementations, the session and the saved chapter, so the components know no mode.
- A shared state with unsaved text from before the switch stays stored. A save is then a write from elsewhere (D7), merged when the collaboration is switched on again and a writer opens the chapter.

## Data Model Impact

`docs/data-model.puml` and `business-objects/document-collection.md`: the columns of D6 and the open version (a version is immutable once closed), the two tables of D4 as technical state without a business meaning. V80 grants them to `oea_app`.

## API Delta

Two operations (D1) with the message schemas `DocumentationClientMessage` and `DocumentationServerMessage`; `openedAt` and `open` in both version schemas; `documentCollaboration` in `RenderingCapabilities`; descriptions of the update, restore and conflict resolution operations (D7) and of the go-live (sessions end).

## Risks / Trade-offs

- [Saved Markdown is up to 2 s behind the shared text] → the state is stored; the next writer saves it (D5). The go-live takes the saved text (D7, AC10).
- [Opening and saving normalizes Markdown, for example list marks] → only after a change by a person, as today.
- [The server relays bytes it cannot read] → limits, permission per message, schema number, content check, and tests that feed damaged updates to a client. A writer can send a false snapshot; it would show only to those who join later. A writer can delete the text in any case.
- [Two saves of the same Draw.io block within the latency] → both XML texts stay in the block, which shows them as code with an error mark.
- [A documentation conflict is resolved against a repository chapter someone is writing in] → the resolution gets 409 until the writing pauses; SCR-070 keeps the merge and reads the newer text as today.
- [Live hints of the tab "Documentation" and the portal every 5 s while someone writes] → bounded per chapter (D6).
- [Two registries and sweeps more to maintain] → noted for a later refactoring; not part of this change.
- [The change is large] → it stays one pull request, because writes from elsewhere and versions cannot be left out without losing text. If it grows beyond that, the pointers over the read view of readers can follow separately.

## Migration Plan

V80 is additive. A rollback to the former version works on the Markdown; open versions look like ordinary ones to it, and the states are ignored.

## Open Questions

None for the owner. Assumptions of this design, to be named in the pull request: a separate setting for documents is not needed (the windows of SCR-038 apply, and its description names documents); readers follow within about 2 s and see the pointers of others, not their text cursors; above 100 000 characters only changes that do not lengthen the text are accepted; text typed in the last seconds before a go-live is offered for copying, not taken live.

## Implementation Notes

Written by the implementing role while building the change. The design stays binding where it is not named here.

### State of the implementation

Done and tested: the contract (the two operations, the message schemas, `openedAt`/`open`, `documentCollaboration`, the descriptions of the writes from elsewhere); V80 with its stores (also `changed_fields` of the version rows), the data model and the business object; the server session for both kinds of document (shared state with seed, duplicates, snapshots and limits; continuous saving as open versions with audit; writes from elsewhere merged by a writer; cursor and pointer relay; sweep; the permission of the kind, `solution:write` for solution documents; the `structure` message and the end of deleted chapters after the commit); the client protocol core in `features/documentation/collab` with the word-level merge, the codec of the editor (`editorCodec.ts`) and the random runs against a simulated server with the plain codec (strict) and with the codec of the editor (open, see below).

Not done at the end of round 1 (packages 3 and 4 below did most of it; the tasks of the tick list are the state): the editor integration (`ChapterEditor` on the shared text), the page (no "Save", notices, title and alias, status), the mode "Save" behind `ChapterText`, the cursor and pointer display, the WebSocket wrapper per document, the stories of SCR-069 and the browser test, the manual EN and DE, `documentation-co-editing.feature`, `DocumentationEditingLatencyIT` and the result in ADR-047, the `went-live` handling in the client and the tests of tasks 2.1 to 2.7 not named in the test classes `DocumentSessionTests` and `DocumentCoEditingMigrationTests`. The page therefore still saves with "Save" and the feature is not visible to users; US-178 is not `done`.

### Decisions where the design left room or was not enough

1. **A write from elsewhere is detected, not announced (D7).** The state stores `saved_version` and `saved_content`, the chapter version and text of the last save of the session. A chapter whose version differs was written from elsewhere (API, restore, conflict resolution, go-live). The check runs on `enter`, on `text`, and in the sweep once a second, so no application event after the commit is needed and a restart loses nothing. The merge request carries `saved_content` as base and the chapter text as `content`. The accepted merge sets `saved_seq` to the number of the merge update minus 1: the texts of earlier updates stay superseded and the merged text is saved by the first `text` that covers the merge. The merge appears after at most 1 s; a `text` in between is refused `merge-pending` and changes nothing, which the test "a write from elsewhere" shows.
2. **Closing versions before a write from elsewhere** is done in the `save` paths of `EntityDocumentation` and `SolutionDocumentation` and in the go-live of `SolutionDocumentMerge` through `DocumentVersions.closeAll` (reasons `restore`, `write`, `go-live`), in the same transaction as the write.
3. **Updates compacted into a snapshot keep their row without data** (`data` empty), so a message sent again is still recognized by `(client, counter)` after a compaction; the acknowledgement of such a duplicate carries the `snapshotSeq`.
4. **`client` is a sender number of the session, not the Yjs client ID.** The client counts its messages per sender number (`senderId`); the server stores and compares exactly that pair. The seed content travels in `seed-request`.
5. **Only the answer to the last `enter` of a chapter is used.** Two `enter` messages in flight (reconnect storms) give two `state` replies; a join merge is only built from the last one. Without this rule two merges of the same text could be sent.
6. **A rejected join does not loop.** `rate-limited` and `state-full` do not discard the document in a loop: the attempts of joining are counted until the merge of the join is acknowledged, and after five the session stops with the text kept in the editor (`join-failed`, "not saved"). A seed, a merge or a join merge that does not fit a frame (784,896 bytes, `MAX_SEED_BYTES`) is not sent; the server answers a seed above it `too-large` and keeps the chapter read-only in the session without asking again. A merge answers a version of the chapter and is never folded into an update after a resync: the entry is dropped and asked for again. Pending updates are resent merged (`Y.mergeUpdates`) after a reconnect.
7. **A join merge is an ordinary pending update.** After an epoch change the merged text is applied to the new document and sent like every other change; the editor is read-only until it is acknowledged. A merge the server accepted without the acknowledgement arriving is recognized by `(client, counter)` in the new state and counted into the base of the next merge, so it is never added twice.
8. **Tokens of the word merge:** a word with the spaces after it, and every run of white space with a line break as a unit of its own, so deleting the last word of a paragraph does not delete the break behind it. Units are compared by their word (a line break against a space is not a change of the word).
9. **Registry and counter:** the 500 connections of the instance are one counter (`app.shared.ConnectionBudget`) used by the diagram sessions and the document sessions; the document sessions are in `app.documentation.collaboration`, the handshake in `api.documentation.DocumentHandshake`, called from the two existing documentation controllers because the operations belong to their tags.
10. **Rate limit of updates** counts per connection and second by the injected clock (fixed windows), as the diagram session does.

### Review of the page

- The page opens the editor before the session joins, and the join replaces the Yjs document. `ChapterEditor` therefore binds its extensions to `generation`; `EntityDocumentationPage.shared.spec.ts` runs the real page on the simulated server in this order. Tests that connect before they mount the editor do not see a wrong binding.
- An open shared text stays on the page, read-only, when the right or the document ended, until the person opens another chapter; so its text can be copied.
- While the session joins, the page says "Connecting…" and the editor takes no input; the cursor of a person who was in the text is put back afterwards.
- `UnsavedHandle.settle` lets a tab save without a question before it closes; only what stays unsaved after it is asked about. Without a connection the question appears at once.
- Title and alias that could not be sent count as unsaved and go out when the connection returns or the chapter is left.
- `toMarkdown` converts a copy: the conversion of `@tiptap/y-tiptap` deletes from the document it reads whatever the schema does not know, for everybody.
- Two simultaneous deletions can leave a table, row or list without children. `removeEmptied` deletes such a shell in the transaction that applies the other person's change, and the deletion is sent. An element of an unknown kind stays; the editor then becomes read-only with the notice "could not be shown" and sends nothing more.
- A block opened in Draw.io from the preview is held by its position in the shared text, like an inserted one.

### Known limits, to be read as risks

- **A change typed into a paragraph that a write from elsewhere removes can be lost** (accepted in D7; the empty-paragraph reuse reduces it).
- **Deleted words can come back.** In the 200 seeded runs with the plain codec every typed and not deleted word appears exactly once and all copies are equal. A word a person deleted may reappear once when another person typed it offline in an epoch the deletion never saw (D9 keeps what a person typed). The runs count these words and bound them (at most 5 per run, 5 runs and 12 words in 200). Seed 1090, which the first round excluded, passes since paragraphs are matched by a lower similarity (0.2): its cause was a paragraph of the old epoch matched to another paragraph of the merged text, deleted by the merge update while another client had typed into it.
- **Merges are applied word by word, not with `updateYFragment` alone (D7).** `updateYFragment` replaces everything between the first and the last character that differ in a text, so a merge with two changes in a paragraph cut the word another person was typing between them. `editorCodec` (`reconcile`) pairs the blocks, also inside lists and tables, changes single words in the text of a block, and leaves only marks, attributes and inline nodes to `updateYFragment`. The 200 seeded runs with the schema of the chapter lose no typed word and double none.
- **Tables in a merge.** The rule below the head of a table is as long as the column is wide; the word merge ignores its length, otherwise two people who changed one column turned the table into text. When both sides add a column, every row gets the cells of the widest row (`repairTables`).
- **What 1600 further seeds showed (not part of the test run):** in 5 of them a word was lost that somebody typed into a block another person emptied at the same time (the case accepted in D7), in 1 a word appeared twice after a merge in a new epoch. Two people who write at the same place at the same moment may get their words without a space between them, as in every shared text.
- **A list that starts with an empty item** is read by the Markdown extension as a paragraph "- ", with "Save" as well; a merge at that moment treats the item as removed.
- **The sweep asks one writer per second at most for a merge**, so a write from elsewhere reaches the shared text within about 1 s; the design called for immediate asking.

### Package 3: the user interface (tasks 3.3 to 3.6)

Done and tested:

- **Connection** (`collab/connection.ts`): one socket per document for all chapters, the sessions of the chapters it writes and the seats of the chapters it reads; waits of 1, 2, 4, 8, 16, 30 s (the last one repeats) and 30 s after 1013; 4401, 4403, 4404, 4409 and 1008 end it with a reason; the participants (`welcome`, `joined`, `left`, `placed`) and the document messages (`structure`, `renamed`, `rename-rejected`, `access`, `cursor`, `pointer`) go to listeners of the page. `state/useDocumentCollaboration.ts` opens it when the page has a document and the instance does not say `false`, leaves 60 s after the tab went to the background unless own changes are not saved (checked again every 60 s), and joins again when the tab is shown.
- **`ChapterText`** (`state/chapterText.ts`): two implementations, the session and "Save"; only `documentCollaboration === false` selects "Save". A failed upgrade, 1013 and an unreadable answer keep the session (offline writing, "Live collaboration is not available." until it opened once).
- **`ChapterEditor`** with a `session`: no `v-model`, `Collaboration` on `session.doc`, `undoRedo` off (the undo of the binding takes back own changes only), content check on (`contentError` makes the page keep the text for copying), the editor is made again when the session replaces its document. The schema is that of `editorCodec`: `schemaExtensions` builds the list `UEditor` builds (starter kit without `code` and `horizontalRule`, `Code` with `excludes`, rule) plus the nodes of mentions and chapter references; `ChapterEditor.session.spec.ts` compares the two. Preview with `v-show`: the editor stays mounted. Draw.io: a block of the preview is replaced and an inserted drawing is written as a transaction on the block, found by a relative position of the shared text; a block another person changed or removed meanwhile asks "Replace" or "Insert below". Tables: the repair of `prosemirror-tables` (`appendTransaction`) skips transactions that come from the shared text.
- **Page**: no "Save"; status "Connecting…", "Live", "Saving…", "Offline – not saved", "Chapter too long – not saved", "Read-only"; title and alias go as `rename` 600 ms after the last key; the tree follows `structure` and `renamed`; a change of the structure on a stale version reads the document again and repeats once (with "Save" it asks for "Reload" as before); notices with "Copy text" for a deleted chapter (with the person), a withdrawn right, `went-live` and other read-only reasons; leaving a chapter hands the text in and waits up to 5 s, and asks only if it stays unsaved; a reader enters without writing and its read view follows `saved`.
- **Presence** (`collab/presence.ts`, `cursors.ts`, `pointers.ts`, `components/PointerSurface.vue`, `DocumentPointers.vue`, markers in `ChapterTree.vue`): `yCursorPlugin` over an `Awareness` filled from the `cursor` messages, awareness updates never sent, the own cursor at most ten times a second and 256 bytes; the name label shows 3 s after a movement and on hover; pointers of writers by a relative position (moves with insertions above), of readers by the block index, forgotten after 5 s, hidden from assistive technology, without pointer events and without transition; up to 3 avatars and "+N" per chapter in the tree, named for assistive technology; `PresenceParticipants` in the header.

Deviations and decisions:

11. **The colour of a participant is a palette index, not a colour.** The cursor plugin only accepts `#rrggbb`; the awareness carries `color: '#000000'` and `colour` (the index), and the builders draw with the design token `colourVar(colour)`.
12. **The unsaved handle of the tab saves before it asks**: closing a tab flushes the session for up to 5 s (`settle`) and asks only about what stays unsaved. Without a connection it asks at once.
13. **A reader's pointer position** is sent by readers as the block index only (the server removes the position of a reader); a writer's pointer seen by a reader falls back to the block index.
14. **The browser test runs two pages on the simulated server**, not on the real one; the real server is covered by the Java tests with real sockets.

### Package 4: the server and its tests (tasks 2.1 to 2.7, server part of 3.5)

Done and tested: every test named in the tasks 2.1 to 2.7 in the classes `DocumentHandshakeTests`, `DocumentJoinTests`, `DocumentStateTests`, `DocumentSavingTests`, `DocumentMergeTests`, `DocumentPresenceTests`, `DocumentDisabledTests`, `DocumentSessionTests` and `DocumentSessionGoLiveTests` (the last one in `io.oea.app.documentation`, with the go-live of a solution and of a plateau and the resolution of a conflict against real sessions), `ConnectionBudgetTests`, `ChangeCollectorTests`, `documentation-co-editing.feature` with `DocumentCoEditingSteps`, and `DocumentationEditingLatencyIT`. The fixed clock is an injected `MutableClock`; the sweep is called by the test.

Defects found by the tests or by reading the code against the design, and fixed:

15. **The live hints of D6 did not exist.** `DocumentationChanged` (taken by `ChangeCollector`) is now published by the session after a save: at most once per 5 s per chapter, at once when the progress (blank against written) or, in a solution chapter, the marker "changed" changes (`SharedChapters.Saved.urgent`). Entity documents hint with the entity, solution documents with the solution.
16. **Presence was relayed to the whole document**, not to the chapter (D8). A pointer or cursor now goes only to participants who have the chapter open; a text cursor only to writers.
17. **A title above 200 characters and an alias that does not match the pattern were not checked in the session** (the database refused them with a generic `reject invalid`). `rename` now answers `rename-rejected` with the field, as the API does (`EntityDocumentation.checkTitle`, `checkAliasFormat`, also used for solution documents).
18. **When the author of unsaved updates leaves, another writer is asked for the text at once** (D5; before, only after 5 s). The waiting times of text requests and snapshot requests are now "5 s or more", as those of seed and merge requests (a request is repeated at exactly 5.000 s, not 5.001 s).
19. **The hint is published before `saved` is sent**, so a test (and a live view) that reacts to `saved` sees it.
20. **A join that fails to create its connection** gives its place back to the shared counter (finding A15); the same for the diagram registry.

21. **`cursor` and `pointer` relayed every field of the message**, so a participant could put another `participantId` into it and point under the name of somebody else. Only the known fields are relayed now. The own `joined` is no longer sent to the person who joined.

22. **A cursor moved in the moment a change of another person arrived went back to its old place** (found by the browser test on the slow CI runner): the browser reports a moved cursor a moment after the key, and the binding restored the one the editor knew. The session now lets the editor take the cursor the browser shows before it applies a change of others (`collab/caret.ts`, `beforeRemote`).

Deviations and limits:

- **The limits 50 and 500 are tested with the real numbers in `DocumentJoinTests`** (50 and 51 participants, 499, 500 and 501 connections, against the session object with mock sockets); the same limits are tested end to end with real sockets and the limits set to 3 and 6 (`DocumentHandshakeTests`, documents and diagrams mixed in both orders), because 501 sockets in one test add time and no case.
- **A "retired" entity** is an entity that was deleted; its document ends with 4404 `document-deleted` (there is no other retirement of an entity in the model).
- **A connection that does not answer pings** cannot be simulated with the JDK client (it answers); the liveness limit is tested by moving the clock: 2 999 ms without a frame keeps the connection, 3 000 ms closes it.
- **The Cucumber feature** does not revoke roles (the step of the diagram features changes sessions that other features share); the withdrawal of a permission is covered in `DocumentHandshakeTests`.
