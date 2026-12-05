## MODIFIED Requirements

### Requirement: Documentation tab

The tab "Documentation" SHALL list the documents of the entity and its offered collections with progress, and "Open" leading to SCR-069. `entity:write` SHALL get "Start", the only write of the modal. In the state of a solution, "Open" SHALL open the solution's documentation, without "Start". The tab SHALL be hidden for a connection, a deleted entity and without a document or offered collection.

Trace: US-071 AC1 AC4, REQ-206, owner decisions 2026-11-29 and 2026-12-05

#### Scenario: Documentation tab

- **WHEN** Michael opens the details of "CRM", which has a document in "Arc42 Architecture" with 3 of 12 chapters written
- **THEN** the tab "Documentation" lists "Arc42 Architecture" with "3 / 12 written", and "Open" closes the modal and opens SCR-069

#### Scenario: Start from the tab

- **WHEN** Michael, holding `entity:write`, clicks "Start" on the offered collection "Security Review"
- **THEN** the document is started and SCR-069 opens, while a reader sees the offered collection without "Start"

#### Scenario: Hidden tab

- **WHEN** Michael opens the details of a connection, of a deleted entity, or of an entity without a document and without an offered collection
- **THEN** the modal shows no tab "Documentation"

#### Scenario: In the state of a solution

- **WHEN** Michael opens the details of "CRM" from "CRM Renewal", or of the proposed entity "Salesforce"
- **THEN** the tab lists the documents in the state of the solution, and "Open" opens SCR-069 marked "Solution: CRM Renewal"
