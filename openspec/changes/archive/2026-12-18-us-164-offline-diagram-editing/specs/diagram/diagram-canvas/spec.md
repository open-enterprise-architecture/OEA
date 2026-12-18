## MODIFIED Requirements

### Requirement: Canvas editor

The diagram page SHALL show the canvas (SCR-021) with pan and zoom. Holders of `entity:write` SHALL get the palette of the viewpoint and "Add existing"; new shapes SHALL get the default size. Every change SHALL be sent as an operation when its gesture ends, without "Save". A participant who may edit SHALL keep editing when the connection is lost. Readers SHALL see it read-only.

Trace: US-074 AC1, AC2, US-162 AC1, AC10, US-164 AC1, AC2, UC-10 steps 1–2, 9, SCR-021

#### Scenario: Place a new entity

- **GIVEN** the viewpoint stores 120 × 40 pt for "Application Component" and nothing for "Business Process"
- **WHEN** Anna drags both from the palette and names them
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
- **THEN** he sees the shapes, can pan and zoom, and has no palette, no "Add existing" and cannot move shapes
