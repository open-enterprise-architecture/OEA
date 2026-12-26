# Delta: platform/optimistic-locking

## MODIFIED Requirements

### Requirement: Conflict on the screen

When a save is rejected with 412, the screen SHALL say that someone else changed the resource and offer to reload it, keeping what was entered until then. The dialog "Modify entity" of a solution SHALL instead merge and save again, with the notice after 3 rejected attempts in a row; a structure change of a document in its session SHALL read the document again and be repeated once.

Trace: #257, UC-04 A5, US-168 AC4, AC5, US-178 AC6, design D2 of us-178-document-co-editing

#### Scenario: Plateau changed meanwhile

- **GIVEN** Kurt has the dialog of "Target 2027" open, and Anna saved the plateau meanwhile
- **WHEN** Kurt saves
- **THEN** the dialog says "Changed by someone else meanwhile" with "Reload", and his input stays until he reloads

#### Scenario: Delta changed meanwhile

- **GIVEN** Kurt has the dialog "Modify entity" of "SAP ERP" open, and Anna saved another attribute of its delta meanwhile
- **WHEN** Kurt saves
- **THEN** the delta holds both changes, and Kurt sees no notice

#### Scenario: Chapter moved while another was added

- **GIVEN** Michael and Anna have the same document open
- **WHEN** Michael moves "Risks" under "Context" just after Anna added a chapter
- **THEN** "Risks" lies under "Context", and Michael sees no notice
