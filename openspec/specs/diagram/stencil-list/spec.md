# diagram/stencil-list Specification

## Purpose

Defines the stencil list beside the canvas of a diagram and its pop-up: the element types of the viewpoint, the search for existing entities by name, and placing an existing or a new entity.

## Requirements

### Requirement: Stencil list beside the canvas

While a diagram may be edited, a list beside the canvas SHALL show the symbol and name of every element type its viewpoint allows, in a `bpmn2` diagram in groups. A search SHALL keep the types whose name contains the text, ignoring case. A reader, a comparison and an embedded diagram SHALL have no list.

Trace: US-171 AC1, REQ-144, SCR-021, design D2

#### Scenario: Types of the viewpoint

- **GIVEN** the viewpoint of "Order to Cash" allows "Application" and "Interface", but not "Server"
- **WHEN** Kurt, holding `entity:write`, opens the diagram
- **THEN** the list shows "Application" and "Interface" with their symbols, and not "Server"

#### Scenario: Search a type

- **WHEN** Kurt types "inter" and then "xyz" into the search of the list
- **THEN** the list shows only "Interface", and then the text that no type matches

#### Scenario: Reader

- **WHEN** Franz, holding only `entity:read`, opens the diagram
- **THEN** there is no stencil list

### Requirement: Collapse and resize the stencil list

The list SHALL collapse to a strip with a button to expand it. Its edge SHALL change its width by mouse and arrow keys between 160 and 360 px, a double click SHALL restore 200 px, and the canvas SHALL keep at least 280 px. With less than 440 px for both, the list SHALL lie over the canvas, closed at first. Width and state SHALL be kept on the device.

Trace: US-171 AC1, REQ-144 AC3, AC4, REQ-208, design D3

#### Scenario: Collapse the list

- **WHEN** Kurt collapses the list, closes the browser and opens another diagram on this device
- **THEN** the list is a strip with the button to expand it, and the canvas has the space

#### Scenario: Limits of the width

- **WHEN** Kurt drags the edge of the list to 100 px and then to 500 px in a wide window
- **THEN** it is 160 px and then 360 px wide

#### Scenario: Little space

- **WHEN** list and canvas have 440 px together, and then 439 px
- **THEN** the list stands beside the canvas at 440 px, and at 439 px it is closed and opens over the canvas

### Requirement: Pop-up for the name

A stencil dropped on the canvas SHALL open a pop-up at that place, with the cursor in the name field. A click or Enter on a stencil SHALL open it for the center of the visible canvas. Until the person chooses, no shape, entity or operation SHALL exist; "Cancel" and Escape SHALL leave nothing. A name SHALL have 1 to 255 characters without spaces around it.

Trace: US-171 AC2, AC6, AC8, REQ-145 AC4, AC7, REQ-130, design D4

#### Scenario: Drop

- **WHEN** Kurt drags the stencil "Application" onto the canvas
- **THEN** the pop-up opens at that place with the cursor in the field, and nothing is sent

#### Scenario: Cancelled

- **GIVEN** the pop-up is open with the name "CRM"
- **WHEN** Kurt presses Escape
- **THEN** the pop-up closes, neither a shape nor an entity exists, and the focus is on the stencil

#### Scenario: Keyboard

- **WHEN** Kurt moves to "Application" with the arrow keys, presses Enter, types "CRM Cloud" and presses Enter
- **THEN** the shape "CRM Cloud" stands in the visible part of the canvas, is selected, and the arrow keys move it

#### Scenario: Length of the name

- **WHEN** Kurt enters a name of only spaces, of 1 and of 255 characters, and tries a 256th
- **THEN** "Create" is disabled for the first, possible for the next two, and the 256th character is not taken

### Requirement: Existing entities in the pop-up

While a name is typed, the pop-up SHALL offer at most 8 entities of the type whose name contains the text, marked as existing, and none the person may not read. Choosing one SHALL place it at the drop without creating an entity; in a container it SHALL be nested like a moved shape. An entity with a deletion pending SHALL NOT be selectable.

Trace: US-171 AC3, AC4, REQ-145 AC1, AC3, design D4, D6

#### Scenario: Search while typing

- **GIVEN** 9 applications and the server "SAP Host" have "sap" in their name
- **WHEN** Kurt types "sap" in the pop-up of "Application"
- **THEN** 8 applications are offered as existing with the text that there is 1 more, and "SAP Host" is not offered

#### Scenario: Use an existing entity

- **WHEN** Kurt selects "SAP ERP"
- **THEN** its shape stands at the place of the drop, and no entity is created

#### Scenario: Existing entity in a container

- **GIVEN** the viewpoint asks for a new parent, and "SAP ERP" has no parent
- **WHEN** Kurt drops the stencil into "ERP Landscape" and selects "SAP ERP"
- **THEN** the shape is nested, "New parent?" is asked, and without "Yes" "SAP ERP" keeps no parent

### Requirement: Create a new entity in the pop-up

Confirming a name without selecting an entity SHALL create an entity of the type with this name at the place of the drop. When an entity of the type has the same name, ignoring case, the pop-up SHALL name it first and create only after "Create anyway". When the name cannot be checked, it SHALL say so before creating.

Trace: US-171 AC5, REQ-145 AC2, AC6, design D5, D6

#### Scenario: New name

- **WHEN** Kurt types "CRM Cloud", which no application has, and confirms
- **THEN** one new application "CRM Cloud" exists, and its shape stands at the place of the drop

#### Scenario: Same name

- **GIVEN** the application "SAP ERP" exists
- **WHEN** Kurt types "sap erp" and presses Enter at once
- **THEN** nothing is created, and the pop-up names "SAP ERP" with "Use existing" and "Create anyway"

#### Scenario: Create anyway

- **WHEN** Kurt chooses "Create anyway"
- **THEN** a second application with the typed name is created

#### Scenario: Check refused

- **WHEN** the server answers the check with 429
- **THEN** nothing is created, and the pop-up says that the name could not be checked, with "Check again" and "Create anyway"

### Requirement: Entity already on the diagram

When the selected entity already has a shape on the diagram, the pop-up SHALL say so and offer to show that shape or to place a second one. Without this choice nothing SHALL be added.

Trace: US-171 AC7, REQ-145 AC5, design D7

#### Scenario: Show the shape

- **GIVEN** "SAP ERP" is on the diagram
- **WHEN** Kurt selects it in the pop-up and chooses "Show"
- **THEN** its shape is selected and visible, and the diagram has still one shape of it

#### Scenario: Second shape

- **WHEN** Kurt chooses "Place a second time"
- **THEN** a second shape of "SAP ERP" stands at the place of the drop

### Requirement: Pop-up without connection

When the search cannot reach the server, the pop-up SHALL say that existing entities of the repository cannot be searched, offer the matching entities known on the page, and let the person create a new entity, which is kept as a change made offline.

Trace: US-171 AC9, US-164 AC1, design D8

#### Scenario: Create offline

- **GIVEN** the connection is lost
- **WHEN** Kurt drops "Application", types "CRM Cloud" and confirms
- **THEN** the pop-up has said that existing entities cannot be searched, and the shape is kept as a change

#### Scenario: Known entity offline

- **GIVEN** the connection is lost and the diagram shows "SAP ERP"
- **WHEN** Kurt types "SAP ERP" for a new application and confirms
- **THEN** the pop-up names the existing "SAP ERP" before it creates anything
