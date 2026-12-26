# repository/documentation-co-editing Specification

## Purpose

The live session of a repository or solution document: several persons write the same chapter at the same time, the text is saved continuously, everyone sees where the others are, and access, limits and interruptions are handled without losing text.

## Requirements

### Requirement: Session of a document

A person or the local system admin account that may read a repository or solution document SHALL join its session over a WebSocket. The handshake SHALL get 401 without a session, 403 without `entity:read`, for a service account and for a missing or foreign `Origin`, 404 for an unknown document and 400 without the subprotocol.

Trace: US-178 AC9, AC10, REQ-203, REQ-187, design D1

#### Scenario: Reader joins

- **WHEN** Franz, holding `entity:read` only, opens the documentation of "CRM"
- **THEN** he joins as a reader and follows the text live

#### Scenario: Foreign origin

- **WHEN** a page of another origin opens the connection with a valid session cookie, or the handshake has no `Origin`
- **THEN** the answer is 403 `csrf-rejected`, and nobody sees a participant join

#### Scenario: Document of another solution

- **WHEN** the handshake names a solution and a document that belongs to another solution
- **THEN** the answer is 404

### Requirement: Shared text of a chapter

Participants who may write SHALL edit the same chapter at the same time without locks. All SHALL end with the same text, which holds every character that was typed and not deleted. A chapter opened by several persons at the same moment SHALL hold its text once.

Trace: US-178 AC1, AC5, REQ-199, REQ-202 AC5, design D3, D4, D10

#### Scenario: Same paragraph

- **WHEN** Michael and Anna type in the same paragraph at the same time
- **THEN** both see the same text with all characters of both

#### Scenario: Opened at the same moment

- **WHEN** Michael and Anna open the written chapter "Quality Goals" at the same moment
- **THEN** both see its text once

#### Scenario: Random edits

- **WHEN** simulated participants type, delete, format and undo at random with random delays
- **THEN** all runs end with the same text for all participants and on the server

#### Scenario: Undo

- **WHEN** Michael undoes after Anna wrote in the same chapter
- **THEN** only his own last change is undone

#### Scenario: Drawing changed meanwhile

- **GIVEN** Michael edits a Draw.io block in the Draw.io window
- **WHEN** Anna changes the same block and Michael then saves his drawing
- **THEN** Anna's drawing is not overwritten, and Michael chooses whether his replaces it or is inserted below

### Requirement: Continuous saving

The text SHALL be saved at the latest 1 s after a pause and every 2 s while someone writes, and on leaving a chapter, without a "Save" button. Text that reached the server SHALL NOT be lost when its author disconnects before it is saved. A text of more than 100 000 characters SHALL NOT be saved and SHALL NOT grow; the page SHALL say so until it is shorter.

Trace: US-178 AC2, REQ-199, owner decision 2026-12-25, design D5

#### Scenario: Pause

- **WHEN** Michael stops typing for 1 s
- **THEN** the chapter read through the API holds his text, and the page says "Saved"

#### Scenario: Author disconnects

- **GIVEN** Michael's last words reached the server and are not saved yet
- **WHEN** his browser crashes while Anna has the chapter open
- **THEN** the words are saved through Anna's client; without Anna, the next person who may write and opens the chapter sees and saves them

#### Scenario: Limit

- **WHEN** the shared text has 100 000 characters and then 100 001
- **THEN** the first is saved; for the second the page says that the chapter is too long and not saved, further typing does not lengthen it, and saving goes on once it is shorter

### Requirement: Collaboration switched off

While the operator has switched the collaboration off, the documentation SHALL stay editable by one person at a time with "Save", `If-Match` and a question before unsaved text is lost, and every save SHALL write a version. Without a session for any other reason, the page SHALL NOT offer "Save".

Trace: US-178 AC11, REQ-069, owner decision 2026-12-25, design D11

#### Scenario: Save without collaboration

- **GIVEN** `oea.collaboration.enabled` is `false`
- **WHEN** Michael changes "Quality Goals" and chooses "Save"
- **THEN** the text is saved as a new version, and no participants are shown

#### Scenario: Stale save without collaboration

- **GIVEN** `oea.collaboration.enabled` is `false`
- **WHEN** Michael saves a chapter that Anna saved since he opened it
- **THEN** the save is refused, his text stays in the editor, and the page offers "Reload"

#### Scenario: Session not reachable

- **GIVEN** the collaboration is switched on
- **WHEN** Michael opens the page and the session cannot be reached
- **THEN** the page says that live collaboration is not available and that his text is not saved, and offers no "Save"

### Requirement: Title, alias and structure in the session

A changed title or alias SHALL reach the others when its author leaves the field; the last one SHALL win. A title or alias outside its limits, or an alias taken in the document, SHALL be refused. A created, moved, renamed or deleted chapter SHALL appear in the tree of the others without a reload.

Trace: US-178 AC6, REQ-198, REQ-133, design D2, D5

#### Scenario: Chapter added

- **WHEN** Anna adds the chapter "Risks"
- **THEN** Michael's tree shows it, and his chapter, cursor and text stay

#### Scenario: Alias taken

- **WHEN** Michael sets the alias "context", which another chapter has
- **THEN** it is refused with a message at the field, and nobody sees the alias change

#### Scenario: Chapter deleted while writing

- **WHEN** Anna deletes the chapter Michael writes in
- **THEN** Michael is told that Anna deleted it, and he can copy his text before he leaves it

### Requirement: Writes from elsewhere

A chapter changed outside the session, by a restore, through the API, by the resolution of a documentation conflict or by a go-live, SHALL be merged into the shared text exactly once: the change SHALL appear for all participants, and text that reached the server before it SHALL be kept.

Trace: US-178 AC7, AC10, REQ-199, design D7

#### Scenario: Restore while others write

- **WHEN** Anna restores version 1 of "Quality Goals" while Michael types a word
- **THEN** both see the text of version 1 with Michael's word

#### Scenario: Merging client leaves

- **GIVEN** a write from elsewhere is to be merged by the client of one participant
- **WHEN** this participant disconnects before it is done
- **THEN** another participant's client merges it, once

#### Scenario: Two writes in a row

- **WHEN** two writes through the API change the chapter before the first is merged
- **THEN** the shared text holds the second write and the text typed meanwhile, without the first twice

### Requirement: Presence in a document

Participants SHALL see each other with name and colour, the chapter each one is in, and in the same chapter the mouse pointers; writers SHALL also see the text cursors and selections of the other writers. A pointer SHALL keep its place relative to the paragraph it is over. Presence SHALL disappear within 5 s of a lost connection and SHALL be neither stored nor audited.

Trace: US-178 AC4, REQ-197, owner decision 2026-12-25, design D8

#### Scenario: Cursor and selection

- **WHEN** Anna selects a sentence in the chapter Michael sees
- **THEN** Michael sees the sentence marked in Anna's colour with her name, also after he inserted text above it

#### Scenario: Pointer at another width

- **GIVEN** Anna's window is narrower than Michael's
- **WHEN** she points at a paragraph
- **THEN** Michael sees her pointer at the same paragraph

#### Scenario: Other chapter

- **WHEN** Anna is in "Risks" and Michael in "Context"
- **THEN** Michael's tree marks "Risks" with Anna, and he sees no cursor and no pointer of her

#### Scenario: Pointer without the frame of the text

- **WHEN** Anna's pointer leaves the text or her window loses the focus of the mouse
- **THEN** the others no longer see it

#### Scenario: Reader

- **WHEN** Franz, who may only read, has the chapter open in which Anna writes
- **THEN** he sees Anna's pointer over the read view and her in the tree, and no text cursor

### Requirement: Interrupted session

While the session is interrupted, a person who may write SHALL keep writing in the open page. On reconnect the text SHALL be merged with that of the others. The page SHALL show "Live", "Saved", "Offline – not saved" or why the session ended, in a status region. Closing the tab with own text not saved SHALL ask first, unless it is saved within 5 s.

Trace: US-178 AC8, REQ-199 AC4, REQ-130, design D9

#### Scenario: Reconnect

- **GIVEN** Michael wrote two sentences without a connection and Anna one meanwhile
- **WHEN** his connection returns
- **THEN** both see all three sentences once

#### Scenario: Everybody had left

- **GIVEN** some of Michael's words reached the server before his connection broke, he writes on without it, and all others changed the same paragraph, saved it and left
- **WHEN** his connection returns
- **THEN** his text is merged into the saved text, and none of his words appears twice

#### Scenario: Chapter gone

- **WHEN** Michael reconnects and the chapter was deleted or the document is read-only
- **THEN** nothing is written, and he can copy his text

### Requirement: Access in the session

Every change SHALL be checked against the current permissions, `entity:write` in the repository and `solution:write` in a solution, and the read-only rules of the document. When write access ends or returns, the participant SHALL be told within 5 s. A participant whose login session or read permission ends or whose document is gone SHALL be disconnected within 5 s.

Trace: US-178 AC9, AC10, REQ-203, design D1, D4

#### Scenario: Permission withdrawn

- **WHEN** Michael loses `entity:write` while he types
- **THEN** nothing he sends afterwards is stored, his editor is read-only within 5 s, and he can copy his text

#### Scenario: Reader sends a change

- **WHEN** Franz, who may only read, sends a change, a text or a title
- **THEN** it is rejected `forbidden`, stored nowhere and relayed to nobody

#### Scenario: Solution goes live

- **WHEN** "CRM Renewal" goes live while two persons have its document open, and Michael's last words are not saved yet
- **THEN** the saved text goes live, both see the document read-only within 5 s, and Michael is told that his last words were not saved and can copy his text

### Requirement: Limits of a document session

A document SHALL accept at most 50 participants; the limit of 500 connections of the instance SHALL hold for diagrams and documents together. A frame above 1 048 576 bytes SHALL close the connection, an update above 524 288 bytes SHALL be rejected, and the 10th invalid message SHALL close it. At most 30 pointers, 30 cursors and 20 changes per second and connection SHALL be accepted.

Trace: US-178, REQ-202, REQ-186, design D4

#### Scenario: Full document

- **WHEN** the 50th and the 51st participant join one document
- **THEN** the 50th joins, and the 51st is closed with `document-full` and reads the saved text

#### Scenario: Size of an update

- **WHEN** a participant sends an update of 524 288 bytes and then one of 524 289 bytes
- **THEN** the first is stored, and the second is rejected `too-large`

#### Scenario: Latency

- **WHEN** 20 participants write in one chapter for 10 s
- **THEN** a change reaches the others within 500 ms and a pointer within 150 ms (95th percentile)
