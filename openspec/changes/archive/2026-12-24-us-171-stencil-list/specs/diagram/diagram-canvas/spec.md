# diagram/diagram-canvas Specification Delta

## ADDED Requirements

### Requirement: Latency of the entity search

With 10,000 active entities of one allowed metatype, the 95th percentile of the response time of the search for a name part, restricted to that metatype with a page of 8, SHALL stay below 300 ms, verified by an automated measurement in CI.

Trace: REQ-145 AC3, US-171 AC3, design D1

#### Scenario: Search of the pop-up

- **WHEN** 20 searches for "auth" among the applications run on 10,000 applications
- **THEN** the 95th percentile of their response time is below 300 ms

## MODIFIED Requirements

### Requirement: Search entities for a diagram

A principal with `entity:read` SHALL search, page by page and ordered by name, the element entities not deleted whose metatype the viewpoint allows, filtered by a name part or, with `match=exact`, the whole name (at most 255 characters, ignoring case, wildcards literal), optionally by one allowed metatype. A metatype not allowed SHALL answer 422; a deleted or unknown diagram 404.

Trace: US-074 AC1, US-171 AC5, UC-10 step 2, owner decisions 2026-11-19

#### Scenario: Search by name

- **GIVEN** the entities "SAP ERP", "SAP BW" and "Salesforce" of allowed metatypes, and "SAP Process" of a metatype the viewpoint does not allow
- **WHEN** Anna searches the entities of "Order to Cash" for "sap"
- **THEN** the page has "SAP BW" and "SAP ERP" in this order, and not "SAP Process"

#### Scenario: Filter limit

- **WHEN** an API call searches with a name part of 255 characters, and then of 256 characters
- **THEN** the first is answered with 200 and the second with 400

#### Scenario: Whole name

- **GIVEN** the applications "SAP", "SAP ERP" and "My SAP"
- **WHEN** Anna searches for the whole name " sap ", and then for a blank whole name
- **THEN** the first page has only "SAP", and the second is empty

### Requirement: Canvas editor

The diagram page SHALL show the canvas (SCR-021) with pan and zoom. Holders of `entity:write` SHALL get the stencil list and "Add existing"; new shapes SHALL get the default size. Every change SHALL be sent as an operation when its gesture ends, without "Save". An editor SHALL keep editing when the connection is lost. Readers SHALL see it read-only.

Trace: US-074 AC1, AC2, US-171 AC1, US-162 AC1, AC10, US-164 AC1, AC2, UC-10 steps 1–2, 9, SCR-021

#### Scenario: Place a new entity

- **GIVEN** the viewpoint stores 120 × 40 pt for "Application Component" and nothing for "Business Process"
- **WHEN** Anna drags both from the stencil list and enters their names in the pop-up
- **THEN** the shapes are 120 × 40 pt and 90 × 30 pt, and both entities are saved without "Save"

#### Scenario: Add an existing entity

- **WHEN** Anna chooses "Add existing", searches "SAP" and picks "SAP ERP"
- **THEN** a shape of "SAP ERP" appears with the default size of its metatype and is saved

#### Scenario: Gesture

- **WHEN** Anna drags "SAP ERP" across the canvas and drops it at (300, 80)
- **THEN** one operation with the position (300, 80) is sent

#### Scenario: Unsaved changes

- **WHEN** Anna moves a shape and leaves the page right after the drop
- **THEN** the editor does not ask, because the move was sent when the gesture ended

#### Scenario: Conflict on save

- **WHEN** Kurt moved "SAP ERP" while Anna renamed it
- **THEN** no dialog about a diagram changed by someone else appears; both changes are applied

#### Scenario: Rejected new entity

- **WHEN** the server rejects Anna's new entity because its metatype was removed from the viewpoint meanwhile
- **THEN** the shape is taken back and the editor names the reason

#### Scenario: Connection lost

- **GIVEN** Franz moved "ERP" and the connection dropped before the server confirmed it
- **WHEN** the connection returns
- **THEN** the move of "ERP" is merged as a change made offline, and nobody else changed "ERP" meanwhile, so it is saved

#### Scenario: Reader

- **WHEN** Franz, holding only `entity:read`, opens "Order to Cash"
- **THEN** he sees the shapes, can pan and zoom, and has no stencil list, no "Add existing" and cannot move shapes
