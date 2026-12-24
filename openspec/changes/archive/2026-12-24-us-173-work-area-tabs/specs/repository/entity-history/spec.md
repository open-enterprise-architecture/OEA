# Spec Delta

## MODIFIED Requirements

### Requirement: Opening the history from the catalog

For readers with `entity:read`, each entity row of the catalog (SCR-020) and of the portal catalog SHALL have the action "History", which opens the page "Change history" of the entity. Readers without it (only `portal:read`) SHALL NOT see the action. The page SHALL link back to the page it was opened from; when that is open in a tab, the link SHALL activate it as it is.

Trace: US-098, owner decision 2026-11-14, US-170 AC7, US-173 AC3, design D2 of us-173-work-area-tabs

#### Scenario: Open from the catalog

- **WHEN** an enterprise architect chooses "History" on the row of `CRM System` in a catalog
- **THEN** the page "Change history" of `CRM System` opens with its versions, newest first

#### Scenario: Back to the catalog

- **WHEN** the reader follows the back link of the page
- **THEN** the catalog it was opened from is shown again, with the filter it has now

#### Scenario: Back to another page

- **WHEN** Kurt double-clicks "SAP ERP" on the page of a solution and follows the back link "Back" of the history
- **THEN** the page of the solution is shown again

#### Scenario: Portal reader without entity:read

- **WHEN** a portal reader with only `portal:read` opens a catalog of the portal
- **THEN** the rows have no action "History"
