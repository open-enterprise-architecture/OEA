# Delta: diagram/diagram-canvas

## ADDED Requirements

### Requirement: Grid of the canvas

The canvas SHALL show holders of `entity:write` a grid of thin lines every 5 pt and a clearly stronger line every 25 pt, following pan and zoom; lines closer than 4 px SHALL be left out. The button "Grid" and the key `G` SHALL hide and show it, and the choice SHALL be kept on the device. Readers, comparisons, embedded diagrams and the web portal SHALL show no grid.

Trace: US-121 AC1, AC3, REQ-121 AC1, AC3, SCR-021, owner decision 2026-12-26

#### Scenario: Grid visible

- **WHEN** Anna, holding `entity:write`, opens "Order to Cash" for the first time
- **THEN** the grid is shown with 4 thin lines between two stronger ones

#### Scenario: Hide and show

- **WHEN** Anna presses `G` with the focus on the canvas and opens another diagram afterwards
- **THEN** no lines are shown in either diagram, the button "Grid" is not pressed, and pressing `G` again shows them

#### Scenario: Typing the letter

- **WHEN** Anna types "Gateway" as the name of a shape, or presses Ctrl+G on the canvas
- **THEN** the grid stays as it is

#### Scenario: Zoomed out

- **WHEN** Anna zooms to 0.6, then to 0.59
- **THEN** the thin lines are shown at 0.6 and left out at 0.59, while the stronger ones stay

#### Scenario: Reader

- **WHEN** Franz, holding only `entity:read`, opens the diagram and presses `G`
- **THEN** he sees no grid and no button "Grid"

### Requirement: Shapes snap to the grid

Placing or moving a shape SHALL put its top left corner on the grid of 5 pt, and resizing all its edges (of a pool or lane the edge moved), shown or hidden. An arrow key SHALL move the selected shape to the next line, with Shift to the next stronger one. What is nested in a moved shape SHALL keep its place in it. Reading a diagram, a press without movement, undo and changes of others SHALL NOT snap anything.

Trace: US-121 AC2, REQ-121 AC2, owner decision 2026-12-26

#### Scenario: Move by mouse

- **GIVEN** the grid is hidden
- **WHEN** Anna drops "SAP ERP" at (302.4, 82.5), and then at (302.5, 82.4)
- **THEN** it lies at (300, 85), then at (305, 80), and the others see the same place

#### Scenario: Resize

- **GIVEN** "CRM" lies at (12, 13) with 90 × 30 pt
- **WHEN** Anna drags its lower right corner to (118, 61)
- **THEN** it lies at (10, 15) and is 110 × 45 pt

#### Scenario: Resize a lane

- **GIVEN** the pool "Customer" at (0, 0) with the lanes "Sales" of 100 pt height and the empty "Shipping" below it
- **WHEN** Anna drags the lower edge of "Sales" 52 pt down, and then makes "Shipping" 29 pt high
- **THEN** "Sales" is 150 pt high, "Shipping" lies 50 pt lower, and "Shipping" is 30 pt high

#### Scenario: Arrow keys

- **GIVEN** "CRM" lies at (7, 20)
- **WHEN** Anna presses the right arrow key twice, then Shift with the right arrow key
- **THEN** it lies at (10, 20), (15, 20) and (25, 20)

#### Scenario: Place a shape

- **WHEN** Anna drops a stencil with the default size 90 × 30 pt so that its centre is at (100, 51)
- **THEN** the shape lies at (55, 35) and is 90 × 30 pt

#### Scenario: Existing diagram

- **GIVEN** a diagram whose shapes lie off the grid
- **WHEN** Anna opens it, presses a shape and a handle of its size without moving the pointer and leaves the page
- **THEN** no operation is sent and every shape is drawn and kept at its former place

#### Scenario: Container

- **GIVEN** "ERP" at (12, 12) holds "Finance" at (25, 40)
- **WHEN** Anna moves "ERP" to (101, 101)
- **THEN** "ERP" lies at (100, 100) and "Finance" at (113, 128)

#### Scenario: Undo

- **WHEN** Anna moves a shape from (12.34, 7) and chooses "Undo"
- **THEN** it lies at (12.34, 7) again
