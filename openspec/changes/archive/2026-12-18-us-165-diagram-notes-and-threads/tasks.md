# Tasks

## 0. Baseline of the backend unit tests

- [x] 0.1 Measure the job before any change (D8). Record the following in the Implementation Notes of `design.md`:
  - the number of executed tests (Surefire summary) and the duration of `./mvnw -B verify -DskipITs` locally;
  - the ten slowest classes;
  - the number of context starts;
  - the duration of the CI job on #439 (29.2 min).
  - Verification: the numbers are in the design.

## 1. Contract

- [x] 1.1 Note operations and notes in the view (D1, D2):
  - Add `note.add`, `note.set`, `note.remove`, `note.link` and `note.unlink` to `CollaborationOperation.kind`, with the fields `text`, `color`, `hiddenInExport`, `z` and `shapeId` and their limits, and `noteLinks` in the `cascade` of `shape.remove`.
  - Add `notes` to `DiagramView` with the schema `DiagramNote`, and state in `saveDiagramView` that notes are kept and count toward no limit.
  - Verification: Redocly lint, `check_openapi_conventions.py` with its test, `check_openapi_authorization.py` with its test.
- [x] 1.2 Threads (D3, D4):
  - Add `listDiagramThreads`, `getDiagramThread`, `createDiagramThread`, `addThreadComment`, `editThreadComment`, `deleteThreadComment`, `setDiagramThreadStatus` and `listMentionablePersons`, with the schemas `CommentThreadSummary`, `CommentThread`, `ThreadAnchor`, `ThreadComment`, `ThreadCommentInput`, `ThreadStatusChange`, `MentionablePerson` and `ThreadProblem`.
  - Specify the responses 400 (`validation-failed`, with `maxLength` 4000, `maxItems` 20 and `uniqueItems` for mentions), 401, 403, 404, 409 (`urn:oea:problem:invalid-status-transition`), 422 (`urn:oea:problem:anchor-not-found`, `urn:oea:problem:mention-not-allowed` with `persons`, `urn:oea:problem:limit-reached`) and 429.
  - Every operation has `x-oea-authorization` with `entity:read`, and no `x-oea-status`, because it is implemented in this change.
  - Verification: as 1.1.
- [x] 1.3 Server message `CollaborationThreadMessage` (`type: thread`, with the summary and the changed comment, never the whole thread) in the `oneOf` and the discriminator of `getDiagramCollaboration`. Add the four kinds to `Notification.kind`, and `diagramId` and `threadId` to the payload description (D3, D6).
  - Verification: as 1.1.

## 2. Backend

- [x] 2.1 Flyway migration (D1, D3, D6):
  - the tables `diagram_notes`, `diagram_note_links`, `comment_threads`, `thread_comments` and `thread_comment_mentions`, with the checks, foreign keys and cascades of the design;
  - indexes on `diagram_id` and `thread_id`;
  - the grants of the application role like the other diagram tables;
  - the extended checks of `notifications.kind` (`notifications_kind_check`) and `diagram_operations.target_type` (`note`).
  - Verification: a migration test checks the following boundaries:
    - `char_length(text)` 4000 accepted and 4001 rejected, by the `CHECK`;
    - the colour `grey` accepted and `orange` rejected;
    - a comment with `deleted_at` set and text NULL accepted, and with text not NULL rejected;
    - `z_order` 100,000 accepted and 100,001 rejected;
    - an operation row with target type `note` accepted;
    - deleting a shape removes its note links, and updating a shape keeps them;
    - deleting a diagram removes its notes and threads.
- [x] 2.2 Parse note operations in `OperationParser`, with `layoutKind()` covering `note.` (D1).
  - Verification, parameterized unit tests:
    - text of 1 and 4000 code points accepted (also 4000 emoji); empty, white space only and 4001 code points invalid;
    - `z` 0 and 100,000 accepted, -1 and 100,001 invalid;
    - each of the five colours accepted, `orange` invalid;
    - `hiddenInExport` true and false accepted, a string invalid;
    - the position and size boundaries of shapes on both sides (x 100,000 and 100,000.01, width 1 and 0.99, width 10,000 and 10,000.01);
    - `note.link` without `shapeId` invalid;
    - `note.set` without any field, and with an unknown field, invalid.
- [x] 2.3 Apply note operations in `DiagramOperations` through a new `DiagramNoteStore` in `io.oea.core.diagram` (D1):
  - log with target type `note`, old and new value (`link:<shapeId>` for links), audit, layout versions, the raised diagram version, merge per attribute, `deleted` with the person;
  - link checks (same diagram, shown shape, idempotent link and unlink), the limits 20 links and 500 notes (`limit`);
  - `noteLinks` in the cascade of `shape.remove`;
  - inverse operations for undo with the refusal after a change of another person, `forbidden` for readers;
  - no entity or connection touched;
  - `DiagramOperationStore.removedBy` and `changedByOtherSince` for notes.
  - Verification, integration tests for every scenario of "Sticky notes as co-edited elements", "Visual links of notes", "Limits of notes" and "Log, versions, undo and offline of notes":
    - the 20th link accepted and the 21st `limit`;
    - the 500th note accepted and the 501st `limit`;
    - a link to a hidden shape `invalid`;
    - the undo of a shape removal restores the note links;
    - a `saveDiagramView` with the version read before a note operation gets 412;
    - the operation log and audit unchanged after a rejected operation;
    - the entity and connection tables unchanged after note operations;
    - the history labels.
- [x] 2.4 Replay of note groups (US-164 path) grouped per note ID: `DiagramReplay` reads the notes into its snapshot, adds `note:<id>` to the elements, the `shapeId` of a `note.link` to the shape references, maps target type `note` in `readOthers`, and returns the note state in `current` (D1).
  - Verification: a replay test where an offline text change meets an online colour change gives `conflict` with the person, and one without a meanwhile change is applied.
- [x] 2.5 Notes in `getDiagramView` (`DiagramViews.view`), with notes and links kept by `saveDiagramView`, links of removed shapes gone and links of hidden shapes left out (D2).
  - Verification: integration tests of "Notes in the diagram view", including a save that removes a linked shape and a save of 2000 shapes on a diagram with notes.
- [x] 2.6 Thread service in `io.oea.app.diagram.collaboration` and its controller (D3):
  - create, list summaries (`status=open|all`), read one thread, reply (reopens), edit and delete own comment, status change with 409 `invalid-status-transition` on the same status;
  - 403 for other authors, for principals without `entity:read`, for the local system admin account and for service accounts;
  - 404 for unknown and deleted diagrams, threads and comments, and for a deleted comment;
  - 422 `anchor-not-found` for anchors not shown in the diagram;
  - the limits under the row lock of the diagram (422 `limit-reached`);
  - the audit events `comment-thread.created`, `comment.added`, `comment.edited`, `comment.deleted`, `comment-thread.resolved` and `comment-thread.reopened`, without text and mentions.
  - Verification, integration tests for every scenario of the requirements in `comment-threads`, with these boundaries:
    - text 4000 accepted and 4001 rejected, white space only 400;
    - 20 mentions accepted and 21 rejected with 400, a person named twice rejected with 400;
    - the 200th comment accepted and the 201st 422 `limit-reached`, deleted comments counted;
    - the 500th thread accepted and the 501st 422 `limit-reached`;
    - anchor x 100,000 accepted and 100,000.01 rejected with 400;
    - two concurrent replies to a thread with 199 comments: exactly one is accepted;
    - a deleted comment has no text in the database.
- [x] 2.7 Mentions and `listMentionablePersons` with the query "may read the diagram" in `io.oea.core` (local role assignments and the IdP roles of the most recent login session, D4).
  - Verification, integration tests:
    - a person with `entity:read` only through a local assignment, and one only through the IdP roles of an expired session, are mentionable;
    - a person whose IdP group mapping was deactivated since is not;
    - a mention of a person without `entity:read` gives 422 naming the person, adds no comment and sends no notification;
    - an inactive person is rejected the same way;
    - the search returns at most 20 persons with `entity:read`, matched case-insensitively with wildcards taken literally, and without e-mail;
    - a name part of 100 characters accepted and of 101 rejected with 400, an empty one rejected with 400.
- [x] 2.8 Detachment (D5): one hook in `DiagramOperations`, after `DiagramViews.apply` in `submit` and in `save`, compares the stored shapes and edges with the written ones and sets the last position of the threads of the removed ones in the same transaction; `thread` messages for the affected threads go out after the commit with the `applied` messages. Detachment is computed for listing, hidden shapes and edges included.
  - Verification, integration tests:
    - removing an anchored shape by operation, by save, by the removal of its container and by a replay gives the position of its top-right corner and `detached` true;
    - removing an anchored edge, also through the removal of an end shape, gives the midpoint of the centers;
    - an undo attaches the thread again;
    - a deleted entity shows its threads detached, and they are attached again after the entity is restored.
- [x] 2.9 Broadcast `thread` from a `TransactionSynchronization.afterCommit` through `PresenceRegistry.broadcast` to every connection of the diagram session (D3).
  - Verification, a session integration test:
    - two participants; a reply over REST reaches the other participant as `thread`;
    - a rolled-back request sends nothing;
    - a message about a thread with 200 comments of 4000 characters stays below the send buffer of 64 KB.
- [x] 2.10 Notifications (D6): recipients, the precedence of mentions, without the actor and without persons who may no longer read the diagram (D4), once per action, a reply that reopens notified as a reply, written in the transaction of the action, and the payload without text.
  - Verification, integration tests for every scenario of "Notifications of comment threads", including:
    - an edit that adds a mention notifies no one;
    - resolving and reopening notify the authors;
    - a rejected reply notifies no one.
- [x] 2.11 Architecture and authorization checks: the ArchUnit rules hold for the new packages, and `check_openapi_authorization.py` matches the controller annotations.
  - Verification: `./mvnw verify` with ArchUnit and the authorization test of the controllers.

## 3. Frontend

- [x] 3.1 API types regenerated from the contract; the session client handles `thread` messages and the note operations (apply, rebase, undo inverses, offline groups by note ID) (D1, D3).
  - Verification, unit tests:
    - the inverses of each note operation;
    - a remote `note.set` merged per attribute;
    - the offline group of a note with its link;
    - a `thread` message updating the stored summary by ID with the newer `updatedAt`, and the open panel by comment ID;
    - a remote `shape.remove` dropping the note links of the shape.
- [x] 3.2 Note node and links on the canvas (D7):
  - "Add note"; editing with a double click, Enter, Ctrl+Enter and Escape;
  - the context menu with colour, "Hide in exports", "Link to shape", "Remove link" and "Remove from diagram";
  - dashed links; Markdown without HTML;
  - read-only for readers; reachable with Tab, with `aria-label`.
  - Verification, component tests:
    - a script and a `javascript:` link are rendered inert (DOMPurify);
    - readers get no actions;
    - Escape cancels the edit;
    - a text of 4000 code points is sent, and 4001 is blocked in the input with a counter;
    - the link mode is cancelled by Escape.
- [x] 3.3 Thread markers, composer and panel (D7):
  - "Comment" for readers; markers with count and "Detached";
  - "Show resolved";
  - reply, edit and delete of own comments, resolve and reopen;
  - mention suggestions after "@" (debounced, at most 20, keyboard choice);
  - the error messages for 403, 404, 409 and 422 (naming the persons);
  - disabled offline with "Comments need a connection.";
  - opened by the query `thread`.
  - Verification, component tests:
    - a reader comments;
    - resolved threads are hidden until "Show resolved";
    - another person's comment offers no edit or delete;
    - 4000 characters are sent and 4001 blocked;
    - the 422 shows the names;
    - offline disables the actions;
    - the query opens the panel;
    - keyboard navigation of the suggestions.
- [x] 3.4 Notification kinds in the bell and the list, localized in en and de; thread notifications link to the diagram with the thread, the others still to SCR-071 (D6).
  - Verification: unit tests for the four texts, the link of a thread notification and the unchanged link of an approval notification.
- [x] 3.5 Stories `StickyNotes`, `CommentThreads` and `ThreadPanel` in SCR-021, and the new kinds in the notification story, with play functions:
  - add a note as editor;
  - open the panel and reply;
  - toggle "Show resolved".
  - Use unique queries (status region and test IDs) and select shapes by click.
  - Verification: `npx vitest run` with the story project in CI; the axe checks pass.
- [x] 3.6 i18n en and de for all new texts.
  - Verification: the i18n completeness test.

## 4. Faster backend unit tests (D8)

- [x] 4.1 A common annotation with `@DirtiesContext(classMode = AFTER_CLASS)` for the classes with a database of their own; a `TestExecutionListener` drops the retired databases after the context of the class is closed, and the `KEEP` queue of `OeaDatabases` is removed. Use a Hikari `connection-timeout` of 5 s in tests.
  - Verification: no `SQLState: 3D000` and no "Connection is not available" in the Surefire output of a full run, the number of context starts recorded, and the test count unchanged.
- [x] 4.2 A Surefire configuration in `backend/pom.xml` with forks (2, or 3 if measured faster and stable), `reuseForks=true` and a heap limit; the static container holders give each fork its own containers. Run latency tests that fail under parallel load in their own execution.
  - Verification: three consecutive green local runs of `./mvnw -B verify -DskipITs`, durations recorded, the test count unchanged.
- [x] 4.3 Merge needlessly different context configurations; reduce repeated setup in the four expensive classes without fewer cases. Not done because the forks already beat the target and a merge would risk the isolation of the tests; the setup of `ContinuumDiversityTests` and `TestInfrastructureTests` was examined and cannot be shared without fewer cases (see the Implementation Notes).
  - Verification: the number of context starts and the duration before and after recorded; the boundary tests of each touched class still test both sides (listed in the notes).
- [x] 4.4 Update the comment and the measured duration of the job in `.github/workflows/ci.yml` (the timeout stays at 30 minutes).
  - Verification: the CI run of the pull request shows the job at most 18 minutes, or the notes explain the gap.

## 5. Documentation

- [x] 5.1 Data model:
  - update `docs/data-model.puml` with the five tables and the notification kinds;
  - update `business-objects/diagram-note.md` (position and size in the note, link limit 20, at most 500 notes);
  - update `business-objects/comment-thread.md` (detachment computed, limits, notification recipients after the owner decision of 2026-12-18, the audit of every comment).
  - Verification: link validation.
- [x] 5.2 REQ-201 context: the owner decision of 2026-12-18 on recipients and moderation. REQ-200 context: the export switch is evaluated by the later export. Regenerate the traceability.
  - Verification: `generate_traceability.py --check`.
- [x] 5.3 SCREENS.md: extend SCR-021 (notes, threads, panel) and SCR-071 (comment notifications open the diagram).
  - Verification: `check_screens.py`.
- [x] 5.4 Manual: the diagram page in en and de with the sections "Sticky notes" and "Comment threads", with US-165 in the `stories:` front matter.
  - Verification: `check_manual.py`, the manual build and markdownlint.
- [x] 5.5 Set US-165 to done with the acceptance criteria checked, and record the measurements of D8 in the Implementation Notes.
  - Verification: `openspec validate us-165-diagram-notes-and-threads --strict` and `openspec validate --specs --strict`.
