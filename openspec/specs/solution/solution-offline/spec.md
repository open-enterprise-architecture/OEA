# solution/solution-offline Specification

## Purpose

Defines how a person keeps changing a solution without a connection: what is kept on the device and how it is protected, how it is merged when the connection returns, and what happens to changes that cannot be applied.

## Requirements

### Requirement: Saving without connection

When the server cannot be reached or the session has ended, a person with `solution:write` SHALL still save in the dialogs and the properties panel in the state of a solution, retire an entity and remove a delta. The change SHALL be kept on the device and shown as "Not transferred". A rejection by the application SHALL be shown, not kept.

Trace: US-169 AC1, AC5, owner decisions 2026-12-23, 2026-12-25, D1

#### Scenario: Dialog

- **GIVEN** Michael has "Modify entity" of "SAP ERP" open and his connection drops
- **WHEN** he saves the name "SAP S/4"
- **THEN** the dialog closes, "Changes" shows "SAP S/4" as "Not transferred", and the main window says "Offline – 1 change kept on this device"

#### Scenario: Properties panel

- **GIVEN** Michael selected "SAP ERP" in the state of the solution and is offline
- **WHEN** he saves another description in the panel
- **THEN** the change is kept, and the panel shows the description with "Not transferred"

#### Scenario: Retire and remove

- **WHEN** Michael offline retires "CRM-Legacy" and removes the delta of "Billing"
- **THEN** both are kept, the baseline marks "CRM-Legacy" as retiring, and the row "Billing" shows "Removal not transferred"

#### Scenario: Saved twice

- **GIVEN** Michael saved the name of "SAP ERP" offline
- **WHEN** he opens it again and saves a description offline
- **THEN** one change is kept, holding both attributes

#### Scenario: Gateway and application

- **WHEN** a save is answered with 502, 503 or 504 of a gateway or with 401, and another with 422, 429 or a 503 of the application
- **THEN** the first four are kept, and the other three show their message in the open dialog and keep nothing

#### Scenario: Repository

- **WHEN** Michael saves "SAP ERP" in the repository state without a connection
- **THEN** nothing is kept, and the panel says that the server cannot be reached and holds his input

#### Scenario: Reader

- **WHEN** a person without `solution:write` loses the connection
- **THEN** no write action is offered and nothing is kept

### Requirement: Checks before a change is kept

Before a change is kept, the client SHALL check that the name is not blank and has at most 255 characters, the description at most 2,000, every mandatory property has a value and something differs. It SHALL keep at most 5,000 changes per person and solution. A change that fails SHALL NOT be kept, and the input SHALL stay.

Trace: US-169 AC1, D1, D2

#### Scenario: Lengths

- **WHEN** Michael offline saves names of 255 and 256 characters and descriptions of 2,000 and 2,001 characters
- **THEN** the first of each is kept, and the second shows a message at the field

#### Scenario: Mandatory property

- **WHEN** he proposes an application offline without a value for the mandatory "Owner"
- **THEN** the dialog stays open and names "Owner"

#### Scenario: Name of a proposal taken

- **GIVEN** the solution holds or keeps a proposed application "Salesforce"
- **WHEN** Michael proposes the application "salesforce" offline
- **THEN** the dialog stays open with the message of a delta that already exists

#### Scenario: Limit

- **GIVEN** 4,999 changes of the solution are kept
- **WHEN** Michael saves two further entities offline
- **THEN** the first is kept as the 5,000th, and the second is refused with the notice of the limit

### Requirement: Opening without connection

Without a connection the dialogs and the panel SHALL use what this window read before, held in memory only. An entity or metatype not read before SHALL NOT be opened, and the page SHALL say that it needs a connection. Logout, another person and changed permissions SHALL clear what was read.

Trace: US-169 AC1, AC5, D3

#### Scenario: Read before

- **GIVEN** Michael opened "SAP ERP" and the solution showed applications before his connection dropped
- **WHEN** he opens "Modify entity" of "SAP ERP" and "New entity" for an application
- **THEN** both open with their properties

#### Scenario: Not read before

- **WHEN** he offline opens an entity he had not opened in this window
- **THEN** the dialog says that it needs a connection and offers no input

#### Scenario: Another person

- **WHEN** Michael's session ends and Kurt logs in in the same window
- **THEN** nothing Michael read is shown to Kurt

### Requirement: Merge of kept changes

Once the server can be reached, the client SHALL transfer the kept changes in order without an action of the person, also when the solution is not open. An attribute another person saved meanwhile SHALL win, and the kept value SHALL go to "Changes not applied"; the other attributes SHALL be saved. The transfer SHALL NOT extend the idle timeout.

Trace: US-169 AC2, AC3, AC7, REQ-199 AC4, owner decision 2026-12-23, D4

#### Scenario: Different attributes

- **GIVEN** Michael changed the name of "SAP ERP" offline, and Kurt saved another description meanwhile
- **WHEN** Michael's connection returns
- **THEN** the delta holds Michael's name and Kurt's description, and nothing is listed as not applied

#### Scenario: Same attribute

- **GIVEN** Michael changed name and description offline, and Kurt saved another description meanwhile
- **WHEN** Michael's connection returns
- **THEN** Michael's name is saved, Kurt's description stays, and the list names the description with both values and Kurt

#### Scenario: Same value

- **WHEN** both changed the description to the same text
- **THEN** nothing is listed

#### Scenario: Own change elsewhere

- **GIVEN** Michael changed the description offline, and saved another one online on a second device
- **WHEN** the first device reconnects
- **THEN** the description kept on the first device is saved

#### Scenario: Repository changed before the first capture

- **GIVEN** "SAP ERP" has no delta, Michael changed its description offline, and Kurt changed it in the repository meanwhile
- **WHEN** Michael's connection returns
- **THEN** no delta is captured for the description, and the list shows Michael's and the current value

#### Scenario: Captured by both

- **GIVEN** Michael captured a name offline for "SAP ERP", and Kurt captured a description of it meanwhile
- **WHEN** Michael's connection returns
- **THEN** the solution holds one delta with both

#### Scenario: Answer lost

- **GIVEN** the server applied the proposal "Salesforce", and the connection dropped before the answer
- **WHEN** Michael's connection returns
- **THEN** the solution holds "Salesforce" once, and nothing is listed as not applied

#### Scenario: Changed again during the merge

- **WHEN** the update is answered with 412 because Kurt saved between read and write
- **THEN** the client reads, merges and sends again; after 3 attempts the change stays kept for the next run

#### Scenario: Two tabs

- **WHEN** two tabs of Michael reconnect at the same time
- **THEN** every change is sent once

#### Scenario: Saved again during the merge

- **GIVEN** the merge is sending Michael's kept name of "SAP ERP"
- **WHEN** he saves another description of "SAP ERP" before the answer
- **THEN** the name is saved, and the description is kept and transferred in the same run

#### Scenario: Connection drops during the merge

- **GIVEN** 3 changes are kept
- **WHEN** the connection drops after the first was saved
- **THEN** 2 changes stay kept

### Requirement: Merge of retired, removed and proposed entities

A kept removal SHALL be carried out only if no other person edited the delta since; an already removed delta or an entity already retired SHALL count as done. A change whose delta another person removed, a proposal whose name exists, a retirement of an entity with another delta and a change the server rejects SHALL go to "Changes not applied" with the reason.

Trace: US-169 AC5, owner decision 2026-12-25, D4

#### Scenario: Removal

- **GIVEN** Michael removed the deltas of "Billing" and "Portal" offline, and Kurt edited "Portal" meanwhile
- **WHEN** Michael's connection returns
- **THEN** the delta of "Billing" is removed, the one of "Portal" stays, and the list names the removal with Kurt

#### Scenario: Removed or retired already

- **WHEN** Kurt meanwhile removed the delta Michael removed offline, and retired the entity Michael retired offline
- **THEN** nothing is listed as not applied

#### Scenario: Delta removed by another person

- **GIVEN** Michael edited the delta of "SAP ERP" offline, and Kurt removed it
- **WHEN** Michael's connection returns
- **THEN** no delta is captured, and the list holds Michael's values with the reason

#### Scenario: Name taken

- **GIVEN** Michael proposed "Salesforce" offline, and Kurt proposed the same application meanwhile
- **WHEN** Michael's connection returns
- **THEN** Kurt's proposal is unchanged, and the list offers "Edit" with Michael's values

#### Scenario: Rejected

- **WHEN** a kept change is answered with 422, or 403 for a restricted value
- **THEN** it is listed with the message, and the other changes are transferred

### Requirement: Changes not applied in a solution

The page "Solution" SHALL list the changes not applied with entity, reason, person, own and current value until each is applied or discarded, also after a reload. "Apply" SHALL save the own values over the current state, "Edit" SHALL open a rejected change in its dialog, "Discard" SHALL delete the entry. A value the person may not read SHALL NOT be shown.

Trace: US-169 AC3, AC4, D5

#### Scenario: Apply

- **WHEN** Michael chooses "Apply" for the description Kurt had changed
- **THEN** the delta holds Michael's description, and the entry is gone

#### Scenario: Apply a removed change

- **WHEN** he chooses "Apply" for the edit whose delta Kurt removed
- **THEN** a delta with his values is captured

#### Scenario: Apply rejected

- **WHEN** the server rejects the change again
- **THEN** the entry stays with the new reason

#### Scenario: Discard

- **WHEN** he chooses "Discard"
- **THEN** the entry is gone and nothing is sent

#### Scenario: Restricted value

- **GIVEN** Michael lost the read role of "Cost" while offline
- **WHEN** his change of "Cost" is listed
- **THEN** no current value is shown

### Requirement: Kept changes are visible and can be taken back

The list "Changes" and the baseline SHALL show kept changes over the state of the server, and each SHALL offer "Discard" after a confirmation. The main window SHALL show their number and link the solution. "Go live" SHALL be disabled while changes of the solution are kept, and its confirmation SHALL name changes not applied.

Trace: US-169 AC1, AC6, REQ-130, D6

#### Scenario: Discard a kept change

- **GIVEN** the edit of "SAP ERP" is kept
- **WHEN** Michael discards it and his connection returns
- **THEN** the row shows the state of the server, and nothing was sent

#### Scenario: Proposal removed

- **WHEN** he removes a proposal that was not transferred
- **THEN** its row is gone, and nothing is sent

#### Scenario: Go-live

- **GIVEN** the connection is back, and one change of the solution is still kept
- **WHEN** Michael opens the solution
- **THEN** "Go live" is disabled and names the reason until the change is transferred or discarded

#### Scenario: Read by a screen reader

- **WHEN** a change is kept or a merge ends
- **THEN** the status is announced politely, and the badges carry text, not colour alone

### Requirement: Device storage of kept changes

Kept changes and changes not applied SHALL be stored in IndexedDB, encrypted with AES-GCM under the offline key of the person and bound to person, solution and change; the key SHALL NOT be stored. Only the same person SHALL see and transfer them, also after a new login. A logout SHALL delete them after a confirmation naming their number with those of diagrams.

Trace: US-169 AC7, AC8, REQ-203, D2, D7

#### Scenario: New login

- **GIVEN** Michael's session ended with 2 changes kept
- **WHEN** he logs in again and opens the start page
- **THEN** both are transferred without opening the solution

#### Scenario: Unreadable without the login

- **WHEN** the IndexedDB is read
- **THEN** it holds IDs of person, solution, change and key, a count, a time and the ciphertext, and no entity ID, name or value

#### Scenario: Another person

- **WHEN** Kurt logs in in the same browser
- **THEN** he sees no change of Michael and transfers none

#### Scenario: Logout

- **GIVEN** 2 changes of a solution and 3 of a diagram are kept
- **WHEN** Michael logs out
- **THEN** he is asked about 5 changes; "Cancel" keeps them, "Log out" deletes them

#### Scenario: Tampered record

- **WHEN** a record was changed or moved to another solution
- **THEN** it is deleted, and Michael is told that a change could not be read

#### Scenario: Records of diagrams

- **GIVEN** the browser holds changes of a diagram kept by the former version of the application
- **WHEN** Michael opens the new version
- **THEN** they are still merged

#### Scenario: Without key

- **WHEN** no key is available
- **THEN** changes are kept in memory, and the status says that they cannot be kept on this device

### Requirement: Completed solution and withdrawn access

If the solution was completed meanwhile, kept changes SHALL NOT be written and SHALL be listed as not applied with only "Discard". If the person lost `solution:write` or `entity:read`, or the solution does not exist any more, they SHALL be deleted from the device, and the main window SHALL name their number and the reason.

Trace: US-169 AC9, REQ-203 AC4, D4

#### Scenario: Went live meanwhile

- **GIVEN** 2 changes are kept, and Kurt took the solution live
- **WHEN** Michael's connection returns
- **THEN** nothing is written, and the list shows both with "The solution is completed" and only "Discard"

#### Scenario: Permission withdrawn

- **GIVEN** 2 changes are kept, and an administrator withdrew Michael's `solution:write`
- **WHEN** his connection returns
- **THEN** nothing is written, nothing remains on the device, and he reads that 2 changes could not be saved because he may no longer change solutions
