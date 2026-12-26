# Delta for repository/documentation-co-editing

## MODIFIED Requirements

### Requirement: Interrupted session

While the session is interrupted, a person who may write SHALL keep writing in the open page. On reconnect the text SHALL be merged with that of the others. The page SHALL show in a status region whether the text is live, saved, kept on this device or not saved, or why the session ended. Closing the tab SHALL ask first if own text is neither saved within 5 s nor kept.

Trace: US-178 AC8, US-179 AC1, AC9, REQ-199 AC4, REQ-130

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

#### Scenario: Closing with kept text

- **GIVEN** Michael writes without a connection, and the page says "Offline – kept on this device"
- **WHEN** he closes the tab
- **THEN** it closes without a question

#### Scenario: Text that cannot be kept

- **GIVEN** no key is available or the storage of the browser is full
- **WHEN** Michael writes without a connection and closes the tab
- **THEN** the page says "Offline – not saved", and he is asked first

## ADDED Requirements

### Requirement: Kept text of a chapter

Unsaved text, title and alias of a chapter SHALL be kept encrypted on the device with the person's offline key once the connection is lost or the server did not confirm them for 1 s, until they are saved. The key SHALL NOT be stored. Only that person SHALL see or transfer them, also after a new login. At most 200 chapters per person SHALL be kept; a logout SHALL delete them after a confirmation.

Trace: US-179 AC1, AC4, AC8, REQ-203, design D1, D2

#### Scenario: Confirmed but not saved

- **GIVEN** the server confirmed Michael's last words, and his connection broke before they were saved
- **WHEN** he closes the tab
- **THEN** the words stay on the device until a transfer saved them, and the page said "Offline – kept on this device"

#### Scenario: Unreadable without the login

- **WHEN** the IndexedDB is read
- **THEN** it holds IDs of person, record and key, a count, a time and the ciphertext, and no name, title or text

#### Scenario: Another person

- **WHEN** Kurt logs in in the same browser
- **THEN** he sees no text of Michael and transfers none

#### Scenario: Limit

- **WHEN** Michael writes without a connection in the 200th and then in the 201st chapter
- **THEN** the 200th is kept, and the page of the 201st says that its text is not kept

#### Scenario: Logout

- **GIVEN** 2 chapters and 3 changes of a diagram are kept
- **WHEN** Michael logs out
- **THEN** he is asked about 5 changes; "Cancel" keeps them, "Log out" deletes them

#### Scenario: Tampered record

- **WHEN** a record was changed or moved to another person
- **THEN** it is deleted, and Michael is told that a text could not be read

### Requirement: Transfer of kept text

Kept text SHALL be merged with the current one when the person opens the chapter or, without it, when the application is online with a login of that person. No word SHALL appear twice, also if a confirmation was lost. The transfer SHALL pass the checks and the audit of the session and SHALL NOT extend the idle timeout. A kept title or alias SHALL be applied only if nobody changed it meanwhile.

Trace: US-179 AC2, AC3, AC4, AC6, REQ-199 AC4, REQ-203, design D3, D4, D7

#### Scenario: Reload and open

- **GIVEN** Michael wrote a sentence without a connection and reloads the page when it is back
- **WHEN** he opens the chapter, which Anna changed meanwhile
- **THEN** he sees his sentence and Anna's change, each once, and writes on

#### Scenario: Document not opened

- **GIVEN** text of 2 chapters is kept and Michael's session ended
- **WHEN** he logs in again and opens the start page
- **THEN** both are merged, and the main window says so

#### Scenario: Confirmation lost

- **GIVEN** the server stored Michael's last words, and his connection broke before the confirmation
- **WHEN** he reloads and the text is merged
- **THEN** these words are in the chapter once

#### Scenario: No activity

- **GIVEN** text is kept that cannot be saved, and Michael does nothing
- **WHEN** the idle timeout of his session is reached while the application tries the transfer
- **THEN** his session has ended, and the text stays kept for his next login

#### Scenario: Two tabs

- **GIVEN** Michael wrote in the same chapter in two tabs without a connection and closed both
- **WHEN** the connection returns
- **THEN** the text of both is in the chapter once

#### Scenario: Name changed meanwhile

- **GIVEN** Michael renamed "Goals" to "Quality Goals" without a connection, and Anna to "Objectives" online
- **WHEN** his connection returns
- **THEN** the chapter is called "Objectives", his text is merged, and his name is listed as not applied

### Requirement: Texts not applied

Kept text or names whose chapter was deleted, whose document is read-only, that somebody else renamed, that are too long or cannot be merged SHALL NOT be written and SHALL be listed with document, chapter and reason, "Copy text" and "Discard" after a confirmation. If the person may no longer change the document, they SHALL be deleted from the device, and the main window SHALL name the number and the reason.

Trace: US-179 AC5, AC6, AC7, REQ-203 AC4, REQ-130, design D4, D5

#### Scenario: Chapter deleted

- **GIVEN** text of "Quality Goals" is kept, and Anna deleted the chapter
- **WHEN** Michael's connection returns
- **THEN** nothing is written, and the list shows the chapter as deleted with his text to copy

#### Scenario: Solution went live

- **GIVEN** text in the document of "CRM Renewal" is kept, and Kurt took the solution live
- **WHEN** Michael's connection returns
- **THEN** nothing is written, and the list names the document as read-only

#### Scenario: Permission withdrawn

- **GIVEN** text of 2 chapters is kept, and an administrator withdrew Michael's `entity:write`
- **WHEN** his connection returns
- **THEN** nothing is written, no text of these chapters remains on the device, and he reads that 2 chapters could not be saved

#### Scenario: Read by a screen reader

- **WHEN** text is kept, transferred or listed
- **THEN** the status is announced politely

#### Scenario: Too long after the merge

- **GIVEN** the kept text and that of Anna have 100 001 characters together
- **WHEN** Michael's connection returns
- **THEN** nothing is sent, Anna goes on writing and saving, and the list shows his text as too long; with 100 000 characters it is merged

### Requirement: Resolving a text not applied

For a text that is too long or cannot be merged the list SHALL offer to resolve it: the page SHALL show the current and the own text merged line by line, with a conflict block for each overlapping change that takes the own lines, the current lines or both, and free editing. For a name it SHALL offer both values. Only when resolving SHALL a length above 100 000 characters be warned about and saving be disabled.

Trace: US-179 AC10, REQ-199 AC4, REQ-203, design D5

#### Scenario: Line by line

- **GIVEN** the text of "Quality Goals" is listed as not mergeable, and Anna and Michael changed the same line
- **WHEN** Michael resolves it, takes both variants of the line and saves
- **THEN** the chapter holds both lines and all other changes of both, the entry is gone, and the version names Michael

#### Scenario: Marker left

- **WHEN** a conflict block is not resolved
- **THEN** "Save" is disabled, and the page says that conflicts are left

#### Scenario: Length when resolving

- **WHEN** the resolved text has 100 000 and then 100 001 characters
- **THEN** the first can be saved, and for the second "Save" is disabled and the page names the count and by how much it is too long

#### Scenario: Changed again

- **GIVEN** Michael resolves a text, and Anna saves the chapter meanwhile
- **WHEN** he saves
- **THEN** nothing is overwritten, the merge is shown again with her text, and his previous merge stays visible

#### Scenario: Name

- **GIVEN** the list shows Michael's name "Quality Goals", and the chapter is called "Objectives"
- **WHEN** he takes his name and saves
- **THEN** the chapter is called "Quality Goals", and its text is unchanged
