# portal/portal-entity-documentation Specification

## Purpose

The documentation of an entity in the web portal (tab "Documentation" of SCR-051) for readers with `portal:read`: the documents read-only with Mermaid, PlantUML, Draw.io and embedded OEA diagrams rendered, mentions leading to the portal view, and the portal operations behind it (US-071 AC5, US-072 AC5).

## Requirements

### Requirement: Documentation in the portal

A holder of `portal:read` SHALL list the documents of an entity in the current state and read a document with its chapters and their content, read-only, without offered collections, templates or revising solutions. Solution documentation SHALL NOT be offered. An unknown entity, document or chapter SHALL answer 404; without `portal:read` 403.

Trace: REQ-229, US-071 AC5, REQ-069, owner decision 2026-12-10

#### Scenario: Read a document

- **GIVEN** Petra holds only the role `portal-reader`
- **WHEN** she opens the documentation "Arc42" of "CRM System"
- **THEN** the chapters are listed in their order with their content, and there is no action to edit, move, delete or restore

#### Scenario: Unknown document

- **WHEN** Petra reads a collection in which "CRM System" has no document, or a chapter of another document
- **THEN** the request answers 404

#### Scenario: Solution not revealed

- **GIVEN** the active solution "CRM Renewal" revises the documentation "Arc42" of "CRM System"
- **WHEN** Petra reads that document through the portal
- **THEN** the answer does not name "CRM Renewal" and holds the repository chapters

#### Scenario: Without permission

- **WHEN** a person without `portal:read` reads the documents of "CRM System" through the portal
- **THEN** the request answers 403

### Requirement: Mentions and rendering in the portal

A holder of `portal:read` SHALL resolve the names of mentioned entities through `resolvePortalEntityNames` in the repository, 1 to 200 IDs per request, and SHALL call `getRenderingCapabilities` and `renderPlantuml` with their limits and outbound controls. A mention in the portal SHALL link to the portal view of its entity.

Trace: REQ-229, US-072 AC5, REQ-068, REQ-070, REQ-178

#### Scenario: Name resolution limits

- **WHEN** Petra resolves 1 and 200 IDs, and 0 and 201 IDs
- **THEN** 1 and 200 IDs are answered with the names of the active entities, and 0 and 201 IDs answer 400

#### Scenario: PlantUML in the portal

- **GIVEN** a PlantUML server is configured
- **WHEN** Petra opens a chapter with a PlantUML block
- **THEN** the diagram is shown as sanitized SVG

#### Scenario: Without PlantUML server

- **GIVEN** no PlantUML server is configured
- **WHEN** Petra opens a chapter with a PlantUML block
- **THEN** the block shows its source and the notice that rendering is not configured, without an error

#### Scenario: Follow a mention

- **WHEN** Petra clicks the mention of "PostgreSQL" in a chapter
- **THEN** the portal view of "PostgreSQL" opens, and not the entity details of the work area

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

### Requirement: Tab "Documentation" on SCR-051

SCR-051 SHALL show the tab "Documentation" only when the entity has documents: the documents, the chapter tree and the selected chapter rendered read-only. Tab, document and chapter SHALL be kept in the URL. A reader without `entity:read` who opens a work-area documentation link SHALL be taken to this tab.

Trace: REQ-229, US-071 AC5, US-072 AC5, SCR-051, owner decision 2026-12-10

#### Scenario: No documents

- **WHEN** Petra opens the portal view of an entity without documents
- **THEN** there is no tab "Documentation"

#### Scenario: Link to a chapter

- **WHEN** Petra opens the view with the tab "Documentation", the document "Arc42" and a chapter in the URL
- **THEN** that chapter of that document is shown

#### Scenario: Work-area documentation link

- **WHEN** Petra opens `/entities/{id}/documentation/{collectionId}` of "CRM System"
- **THEN** she is taken to the portal view of "CRM System" with that document in the tab "Documentation"
