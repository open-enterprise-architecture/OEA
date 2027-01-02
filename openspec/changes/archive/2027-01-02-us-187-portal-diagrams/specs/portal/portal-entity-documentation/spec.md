# Delta: portal-entity-documentation

## MODIFIED Requirements

### Requirement: Embedded OEA diagrams in the portal

A holder of `portal:read` SHALL read a diagram through `getPortalDiagramView` with the reader's visibility, without shapes of deleted entities; notes SHALL be drawn only while they are released. An unknown or deleted diagram SHALL answer 404, an ID that is no UUID 400. A diagram block SHALL be read-only with pan and zoom, link to SCR-052, and call no work-area operation.

Trace: REQ-229, REQ-242 AC2, US-072 AC5, US-186 AC4, US-187, REQ-160, owner decision 2026-12-10

#### Scenario: Diagram in a chapter

- **GIVEN** a chapter of "CRM System" embeds the diagram "Context View"
- **WHEN** Petra opens the chapter in the portal
- **THEN** "Context View" is drawn with its name, she can pan and zoom, and a click on a shape selects nothing and opens no details; "Open diagram" opens its page in the portal

#### Scenario: Restricted value on a shape

- **GIVEN** the diagram shows a data object whose "Collection" is true and readable only for `enterprise-architect`
- **WHEN** Petra, and then Kurt holding `enterprise-architect` and `portal:read`, read the diagram through the portal
- **THEN** the shape has `collection` false for Petra and true for Kurt

#### Scenario: Deleted diagram or entity

- **WHEN** Petra reads a deleted or unknown diagram, or a diagram with the ID "abc"
- **THEN** the first two answer 404 and the last 400, and the block shows "Diagram not available"

#### Scenario: Without permission

- **WHEN** a person without `portal:read` reads "Context View" through the portal
- **THEN** the request answers 403

#### Scenario: Sticky note in an embedded diagram

- **GIVEN** the embedded diagram has a sticky note, and the notes are not released for the portal
- **WHEN** Petra opens the chapter, and opens it again after the notes are released
- **THEN** the diagram is drawn without the note first, and with it afterwards
