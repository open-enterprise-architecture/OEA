# portal/portal-diagrams Specification

## Purpose

The diagrams of the repository in the web portal: their list and the read-only page of a diagram (SCR-052).

## Requirements

### Requirement: List the diagrams

With `portal:read`, the system SHALL list the diagrams that are not deleted by name regardless of case, in pages of 1 to 200 (default 50), with ID, name, description and the name of the viewpoint, and without a person. While the repository is not released the list SHALL be empty. A page size outside 1 to 200 or a negative page SHALL answer 400.

Trace: US-187 AC1, AC6, REQ-242, D1 of us-187-portal-diagrams

#### Scenario: List

- **GIVEN** the diagrams "order process", "Landscape" and the deleted "Draft"
- **WHEN** Anna lists the diagrams of the portal
- **THEN** she gets "Landscape" and "order process", and no name of a person

#### Scenario: Limits of a page

- **WHEN** Anna reads pages of 1, 200, 0 and 201 diagrams
- **THEN** the first two are answered, and the last two answer 400

#### Scenario: Not released

- **WHEN** the repository is not released and Anna lists the diagrams
- **THEN** the list is empty

#### Scenario: Without permission

- **WHEN** a person without `portal:read` lists the diagrams of the portal
- **THEN** the response is 403

### Requirement: Diagrams on the portal pages

The home page of the portal SHALL have the section "Diagrams" with name, description and viewpoint of each, 50 at a time with "Load more", as links to SCR-052. A failed list SHALL NOT hide the other sections. A link to the diagrams or to a diagram of the work area SHALL lead a reader without `entity:read` to the portal or to the same diagram in the portal.

Trace: US-187 AC1, SCR-050, D6 of us-187-portal-diagrams

#### Scenario: Boundary of a page

- **WHEN** the repository has 50 diagrams, and then 51
- **THEN** the section shows 50 without "Load more", and then 50 with it

#### Scenario: Address of the work area

- **WHEN** Anna, who holds only `portal:read`, opens `/diagrams/{id}`
- **THEN** the page of the same diagram in the portal opens

### Requirement: Page SCR-052

`/portal/diagrams/{id}` SHALL draw the diagram as saved, with pan, zoom and "Fit", the organizational units, roles and responsible persons with their full name as tooltip, and sticky notes only while they are released. It SHALL offer no action that changes data, show no comments and call portal operations only. An unknown, deleted or not released diagram SHALL show "Diagram not found".

Trace: US-187 AC2, AC5, AC6, US-076, REQ-077 AC9, REQ-242, UC-10 AC7

#### Scenario: Process with a responsible person

- **GIVEN** "Check order" in "Order Process" has the responsible person "Anna Keller"
- **WHEN** a reader opens "Order Process" in the portal
- **THEN** the task shows the avatar with the tooltip "Anna Keller", and there is no stencil, no "Add existing" and no "Undo"

#### Scenario: Notes

- **WHEN** the notes are released
- **THEN** the page shows them without an action, and before that it shows none

#### Scenario: Not released

- **WHEN** the repository is not released and Anna opens the address of a diagram
- **THEN** the page says "Diagram not found", as for an unknown one

### Requirement: Select and open in a diagram

On SCR-052 a click or the focus SHALL select a shape or connection and show it in the properties panel; a double click or Enter SHALL open its portal view in a tab of the work area. A click on the empty canvas SHALL select the diagram. There SHALL be no context menu, and no key SHALL move or remove anything.

Trace: US-187 AC3, REQ-219, REQ-081 AC8, D3 of us-187-portal-diagrams

#### Scenario: Select and open

- **WHEN** Anna clicks "Check order", and then double-clicks it
- **THEN** the properties panel shows "Check order" and the diagram stays, and then its portal view opens

#### Scenario: Transformation

- **GIVEN** a data output association with the transformation type "create"
- **WHEN** Anna clicks it
- **THEN** the properties panel shows its two ends and "create"

#### Scenario: Keyboard

- **WHEN** Anna focuses "Check order" and presses Delete, an arrow key and Enter
- **THEN** the shape stays where it is, and Enter opens its portal view

### Requirement: N-connections in the portal

On SCR-052 a connection with n-connections SHALL show the circle with their number. A double click, Enter or Space on it SHALL open the panel with the chips of the types and the connections as the portal returns them, without "Add" and "×". A click on a name in the panel SHALL select it and keep the panel.

Trace: US-187 AC4, US-066 AC4, US-067 AC6, REQ-063 AC5

#### Scenario: Open the panel

- **GIVEN** a connection of the diagram carries "Customer" and "Order Line"
- **WHEN** Anna double-clicks the circle "2"
- **THEN** the panel lists both, without "Add" and "×"

### Requirement: The page of a diagram follows changes

SCR-052 SHALL read the diagram again after a change of an entity or connection it shows, when the page is shown again and when access or release changes. An unchanged answer SHALL leave the canvas as it is, and the panel of the n-connections SHALL stay open while its connection is in the diagram.

Trace: US-187 AC2, REQ-198, REQ-242, D4 of us-187-portal-diagrams

#### Scenario: Renamed by another person

- **WHEN** Kurt renames "Check order" while Anna has the diagram open
- **THEN** the shape shows the new name without a reload

#### Scenario: Release taken back

- **WHEN** the release of the repository ends while Anna has the diagram open
- **THEN** the page says "Diagram not found"
