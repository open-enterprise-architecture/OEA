## ADDED Requirements

### Requirement: Notes in the diagram view

Reading the view of a diagram SHALL return its notes in drawing order with ID, text, colour, position, size, drawing order, `hiddenInExport`, the linked shapes that are shown, creator and last editor. Saving the layout with `saveDiagramView` SHALL keep the notes and remove the links to the shapes it removes; notes SHALL NOT count toward its 2000 shapes.

Trace: US-165 AC1 to AC3, REQ-200, design D1, D2

#### Scenario: Notes read

- **GIVEN** "CRM migration – target state" has a blue note linked to "ERP"
- **WHEN** Anna, holding `entity:read`, reads its view
- **THEN** the view has the note in blue with the link to the shape of "ERP"

#### Scenario: Layout saved through the API

- **GIVEN** a note is linked to "Legacy CRM"
- **WHEN** an agent saves the layout without the shape of "Legacy CRM"
- **THEN** the note remains without the link
