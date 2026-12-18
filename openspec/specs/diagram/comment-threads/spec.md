# diagram/comment-threads Specification

## Purpose

Comment threads of diagrams (UC-24, US-165, REQ-201): opening and answering threads anchored to shapes, edges or positions, their limits, mentions of persons who may read the diagram, editing and deleting own comments, resolving and reopening, detached threads, live updates in the session, audit and the threads on the canvas.

## Requirements

### Requirement: Open and answer comment threads

A person with `entity:read` SHALL open a thread on a shape, an edge or a position of a diagram with a first comment, list its threads, read a thread with its comments and reply. Threads SHALL NOT be part of the content, versions, operation log or exports of the diagram. A principal without a person or `entity:read` SHALL get 403; an unknown or deleted diagram, thread or comment SHALL give 404.

Trace: US-165 AC4, REQ-201 AC1, BR-CT-01, design D3

#### Scenario: Thread on an edge

- **GIVEN** Michael holds `entity:read` and has "CRM migration – target state" open with Kurt
- **WHEN** Michael opens a thread on the edge "CRM → ERP" with "Who owns this interface?"
- **THEN** listing the threads returns it as open with Michael as author of the first comment, Kurt sees its marker at the edge without reloading, and the diagram version and operation log are unchanged

#### Scenario: Thread on a position

- **WHEN** Michael opens a thread at the position (820, 40)
- **THEN** the thread is listed with the anchor `position` at (820, 40)

#### Scenario: Anchor boundary

- **WHEN** Michael opens a thread at the position (100000, 0), and then at (100000.01, 0)
- **THEN** the first is answered with 201, and the second with 400

#### Scenario: Anchor not in the diagram

- **WHEN** Michael opens a thread on a shape ID that the diagram does not have
- **THEN** the response is 422 `urn:oea:problem:anchor-not-found`, and no thread exists

#### Scenario: Without permission

- **WHEN** a principal without `entity:read`, the local system admin account or a service account opens a thread or replies
- **THEN** the response is 403, and nothing changes

#### Scenario: Deleted diagram

- **WHEN** Michael lists the threads of a deleted diagram, or reads a thread ID that the diagram does not have
- **THEN** the response is 404

### Requirement: Limits of comment threads

A comment SHALL have a text of 1 to 4000 characters and at most 20 distinct mentions, else 400. A thread SHALL hold at most 200 comments, deleted ones included, and a diagram at most 500 threads, else 422 `urn:oea:problem:limit-reached`, counted under the lock of the diagram. A request beyond a limit SHALL change nothing.

Trace: REQ-201, design D3

#### Scenario: Text length

- **WHEN** Michael replies with 4000 characters, and then with 4001 characters
- **THEN** the first is answered with 201, and the second with 400

#### Scenario: Empty text

- **WHEN** Michael replies with white space only
- **THEN** the response is 400

#### Scenario: Mentions

- **WHEN** Michael replies mentioning 20 persons, and then 21 persons
- **THEN** the first is answered with 201, and the second with 400

#### Scenario: Comments of a thread

- **GIVEN** a thread holds 199 comments
- **WHEN** Michael replies twice
- **THEN** the 200th comment is added, and the 201st is answered with 422 `urn:oea:problem:limit-reached`

#### Scenario: Concurrent replies at the limit

- **GIVEN** a thread holds 199 comments
- **WHEN** Michael and Kurt reply at the same time
- **THEN** exactly one reply is added, and the other is answered with 422 `urn:oea:problem:limit-reached`

#### Scenario: Threads of a diagram

- **GIVEN** the diagram holds 499 threads
- **WHEN** Michael opens two threads
- **THEN** the 500th is created, and the 501st is answered with 422 `urn:oea:problem:limit-reached`

### Requirement: Mentions

A comment SHALL mention persons by ID. Only active persons who may read the diagram, through a valid local role assignment or the IdP roles of their most recent login, SHALL be mentionable; a comment mentioning another SHALL be rejected with 422 `urn:oea:problem:mention-not-allowed` naming them. A person with `entity:read` SHALL search the mentionable persons by a name part of 1 to 100 characters, at most 20 at a time.

Trace: US-165 AC4, AC8, REQ-201 AC4, BR-CT-03, design D4

#### Scenario: Mention without access

- **GIVEN** Franz may not read the diagram
- **WHEN** Michael replies mentioning Franz
- **THEN** the response is 422 naming Franz, no comment is added, and Franz receives no notification

#### Scenario: Inactive person

- **WHEN** Michael replies mentioning a person whose status is `inactive`
- **THEN** the response is 422 naming the person, and no comment is added

#### Scenario: Logged-out reader

- **GIVEN** Kurt reads diagrams through an IdP group and is logged out
- **WHEN** Michael replies mentioning Kurt
- **THEN** the reply is added with the mention

#### Scenario: Suggestions

- **WHEN** Michael searches the mentionable persons of the diagram for "ku"
- **THEN** Kurt is listed with his ID and name and without e-mail, and Franz, who may not read the diagram, is not

#### Scenario: Wildcards taken literally

- **WHEN** Michael searches for "%"
- **THEN** only persons whose name contains "%" are listed

#### Scenario: Search limit

- **WHEN** Michael searches with a name part of 100 characters, of 101 characters, and with an empty one
- **THEN** the first is answered with 200, and the second and third with 400

### Requirement: Own comments

Only the author SHALL edit or delete a comment; editing SHALL set the time of the edit, deleting SHALL remove its text and mentions and keep a placeholder "Comment deleted" in its place. Another person's attempt SHALL be answered with 403 and change nothing.

Trace: US-165 AC9, REQ-201 AC5, BR-CT-02, owner decision 2026-12-18, design D3

#### Scenario: Edited by the author

- **WHEN** Kurt edits his comment
- **THEN** the thread shows the new text marked "edited"

#### Scenario: Deleted by the author

- **WHEN** Kurt deletes his comment, to which Michael replied
- **THEN** "Comment deleted" stays in its place before Michael's reply, and its text and mentions are no longer stored

#### Scenario: Other person

- **WHEN** Michael edits or deletes Kurt's comment
- **THEN** the response is 403, and the comment is unchanged

### Requirement: Resolve and reopen

A person with `entity:read` SHALL resolve an open thread and reopen a resolved one; a reply to a resolved thread SHALL reopen it. Resolving a resolved or reopening an open thread SHALL be answered with 409 `urn:oea:problem:invalid-status-transition` and change nothing. Resolved threads SHALL be hidden on the canvas until "Show resolved" is chosen.

Trace: US-165 AC6, REQ-201 AC2, design D3, D7

#### Scenario: Resolved and reopened by a reply

- **GIVEN** a thread is open
- **WHEN** Kurt resolves it, and Michael replies afterwards
- **THEN** the thread is resolved by Kurt after Kurt's action, and open after Michael's reply

#### Scenario: Already resolved

- **WHEN** Kurt and Anna resolve the same thread one after the other
- **THEN** Kurt's request resolves it, and Anna's is answered with 409

#### Scenario: Hidden when resolved

- **WHEN** Michael opens a diagram with one open and one resolved thread
- **THEN** only the marker of the open thread is shown, and both after "Show resolved"

### Requirement: Detached threads

A thread anchored to a shape or edge SHALL keep the last position of its element when the element is removed from the diagram by any path, and SHALL be shown there marked "Detached" while the element is not shown, also while it is hidden because its entity is deleted. A shape or edge shown again with the same ID SHALL attach the thread again.

Trace: US-165 AC7, REQ-201 AC3, BR-CT-05, design D5

#### Scenario: Shape removed

- **GIVEN** a thread is anchored to the shape "Legacy CRM" at (200, 300) with a width of 160
- **WHEN** Kurt removes the shape from the diagram
- **THEN** every participant sees the thread at (360, 300) marked "Detached", and the thread and its comments remain

#### Scenario: Removed by a save

- **GIVEN** a thread is anchored to "Legacy CRM"
- **WHEN** an agent saves the layout through the API without that shape
- **THEN** the thread is listed as detached at the top-right corner of the shape

#### Scenario: Edge removed

- **GIVEN** a thread is anchored to the edge "CRM → ERP"
- **WHEN** Kurt removes the shape "CRM", which removes the edge too
- **THEN** the thread is detached at the midpoint between the centers of "CRM" and "ERP"

#### Scenario: Removal undone

- **WHEN** Kurt removes the shape and then presses Ctrl+Z
- **THEN** the thread is attached to the shape again

#### Scenario: Entity deleted and restored

- **GIVEN** a thread is anchored to the shape of "Legacy CRM"
- **WHEN** "Legacy CRM" is deleted from the repository, and later restored
- **THEN** the thread is listed as detached while the entity is deleted, and attached again after the restore

### Requirement: Live updates and audit of threads

Every change of a thread SHALL be sent after its commit to every connection of the diagram session as the message `thread`, with the summary of the thread and the changed comment, never the whole thread. Opening a thread, adding, editing and deleting a comment, resolving and reopening SHALL be audited with the actor, the diagram, the thread and the comment, without text and mentions.

Trace: US-165 AC4, REQ-201, BR-CT-04, REQ-203 AC5, design D3

#### Scenario: Live reply

- **GIVEN** Michael and Kurt have the diagram open
- **WHEN** Kurt replies to Michael's thread
- **THEN** Michael sees the reply and the new count without reloading

#### Scenario: Rejected change

- **WHEN** a reply is rejected
- **THEN** no participant receives a `thread` message

#### Scenario: Audited

- **WHEN** Michael opens a thread, Kurt replies, edits his reply, resolves the thread and deletes his reply
- **THEN** the audit trail holds `comment-thread.created`, `comment.added`, `comment.edited`, `comment-thread.resolved` and `comment.deleted` with their actors and without text

### Requirement: Comment threads on the canvas

The canvas SHALL show a marker with the comment count per visible thread at its anchor and a thread panel with the comments, the author and time, "Reply" with mention suggestions after "@", "Edit" and "Delete" for own comments, and "Resolve" or "Reopen". "Comment" SHALL be offered to readers; while offline, thread actions SHALL be disabled. A notification SHALL open the diagram with its thread.

Trace: US-165 AC4 to AC9, REQ-130, design D7

#### Scenario: Reader comments

- **WHEN** Anna, a reader, chooses "Comment" and clicks a shape
- **THEN** a new thread at the shape takes her first comment

#### Scenario: Mention suggestion

- **WHEN** Michael types "@ku" in a reply
- **THEN** Kurt is suggested, and choosing him inserts "@Kurt Keller" and adds him to the mentions

#### Scenario: Text limit in the input

- **WHEN** Michael types 4000 characters, and then one more
- **THEN** the reply of 4000 characters can be sent, and the input blocks the 4001st with the counter shown

#### Scenario: Offline

- **WHEN** Kurt is offline
- **THEN** "Comment", "Reply", "Resolve" and "Reopen" are disabled with "Comments need a connection."

#### Scenario: Opened from a notification

- **WHEN** Kurt opens a notification about a thread
- **THEN** the diagram opens with the panel of that thread
