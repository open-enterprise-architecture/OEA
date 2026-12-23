# Spec Delta

## MODIFIED Requirements

### Requirement: Conflict on the screen

When a save is rejected with 412, the screen SHALL say that someone else changed the resource and offer to reload it. Until the person reloads, what they entered SHALL stay on the screen. The dialog "Modify entity" of a solution SHALL instead merge and save again, and show the notice after 3 rejected attempts in a row.

Trace: #257, UC-04 A5, US-168 AC4, AC5

#### Scenario: Plateau changed meanwhile

- **GIVEN** Kurt has the dialog of "Target 2027" open, and Anna saved the plateau meanwhile
- **WHEN** Kurt saves
- **THEN** the dialog says "Changed by someone else meanwhile" with "Reload", and his input stays until he reloads

#### Scenario: Delta changed meanwhile

- **GIVEN** Kurt has the dialog "Modify entity" of "SAP ERP" open, and Anna saved another attribute of its delta meanwhile
- **WHEN** Kurt saves
- **THEN** the delta holds both changes, and Kurt sees no notice
