## MODIFIED Requirements

### Requirement: Entity details modal

"Show details" SHALL open a large modal over the current view, titled by the entity, with the tabs "Overview", "Connections" (grouped by connection metatype and direction, with "Load more"), "Diagrams" (each opening the diagram), "Lineage" (not for a connection), "Documentation" and "History". A name in the modal SHALL open its details with "Back". The modal SHALL be read-only, keep the focus and close with Escape.

Trace: owner decisions 2026-11-28 and 2026-11-29

#### Scenario: Navigate within the modal

- **WHEN** Lukas opens the details of "SAP ERP", clicks "DWH" in "Connections" and then "Back"
- **THEN** the modal shows "DWH", then "SAP ERP" again, and the view behind it is unchanged

#### Scenario: Close

- **WHEN** Lukas presses Escape
- **THEN** the modal closes, and the focus returns to the name that opened it

#### Scenario: Open a diagram

- **WHEN** Lukas clicks "Landscape" in "Diagrams"
- **THEN** the modal closes and the diagram opens

## ADDED Requirements

### Requirement: Documentation tab

The tab "Documentation" SHALL list the documents of the entity and its offered collections, each with its progress, and "Open" leading to SCR-069. Holders of `entity:write` SHALL get "Start", the only write of the modal, which starts the document and opens SCR-069. The tab SHALL be hidden for a connection, a proposed or deleted entity, in the state of a solution, and without a document or an offered collection.

Trace: US-071 AC1 AC4, owner decision 2026-11-29

#### Scenario: Documentation tab

- **WHEN** Michael opens the details of "CRM", which has a document in "Arc42 Architecture" with 3 of 12 chapters written
- **THEN** the tab "Documentation" lists "Arc42 Architecture" with "3 / 12 written", and "Open" closes the modal and opens SCR-069

#### Scenario: Start from the tab

- **WHEN** Michael, holding `entity:write`, clicks "Start" on the offered collection "Security Review"
- **THEN** the document is started and SCR-069 opens, while a reader sees the offered collection without "Start"

#### Scenario: Hidden tab

- **WHEN** Michael opens the details of a connection, of a proposed or deleted entity, of an entity in the state of a solution, or of an entity without a document and without an offered collection
- **THEN** the modal shows no tab "Documentation"
