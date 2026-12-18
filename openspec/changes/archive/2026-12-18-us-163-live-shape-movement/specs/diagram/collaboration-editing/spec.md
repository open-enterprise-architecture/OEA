## ADDED Requirements

### Requirement: Display of the drags of others

The canvas SHALL show a shape another participant drags or resizes at the relayed geometry, outlined in that person's colour and animated unless reduced motion is requested, and SHALL show its confirmed geometry again at the end of the drag, when the person leaves, or 2000 ms after the last drag message. The relayed geometry SHALL NOT enter the own operations.

Trace: US-163 AC1, AC2, AC3, AC8, design D1, D3

#### Scenario: Moving live

- **WHEN** Michael drags "SAP ERP" across the canvas and drops it
- **THEN** Kurt sees the shape follow the drag with an outline in Michael's colour, and at the dropped position afterwards without a jump back

#### Scenario: Moving a container

- **WHEN** Michael drags the pool "Customer" with its lanes and nested tasks
- **THEN** Kurt sees the pool move with everything nested in it

#### Scenario: Resizing live

- **WHEN** Michael resizes the pool "Customer"
- **THEN** Kurt sees its size change during the drag

#### Scenario: Cancelled drag

- **WHEN** Michael cancels his drag of "SAP ERP" with Escape
- **THEN** Kurt sees the shape at its saved position again

#### Scenario: Dragging person leaves

- **WHEN** Michael closes the diagram while he drags "SAP ERP"
- **THEN** Kurt sees the shape at its saved position again

#### Scenario: Timeout of a drag

- **WHEN** the last drag message of Michael for "SAP ERP" is 1999 ms old, and then 2000 ms old
- **THEN** Kurt sees the shape at the dragged position at 1999 ms and at its saved position at 2000 ms

#### Scenario: Holding still

- **WHEN** Michael holds "SAP ERP" without moving for 5 s during his drag
- **THEN** Kurt keeps seeing the shape at the dragged position

#### Scenario: Reduced motion

- **GIVEN** Kurt's system requests reduced motion
- **WHEN** Michael drags "SAP ERP"
- **THEN** the shape jumps between the received positions without a transition

### Requirement: Own drag keeps its shape

A shape the participant drags or resizes SHALL ignore remote drag geometry and the geometry of remote operations until the drop; those SHALL still update its confirmed state. The drop SHALL be sent as an operation, and the last in server order SHALL win. A shape removed remotely during the own drag SHALL end the drag and disappear with a notice naming the person.

Trace: US-163 AC4, REQ-199, design D4

#### Scenario: Remote drop during the own drag

- **WHEN** Kurt drags "SAP ERP" and Michael drops it at another position during Kurt's drag
- **THEN** the shape stays under Kurt's pointer, and after Kurt's drop everyone sees it at Kurt's position

#### Scenario: Removed during the own drag

- **WHEN** Kurt drags "SAP ERP" and Michael removes it from the diagram
- **THEN** Kurt's drag ends, the shape disappears and Kurt sees "Michael Meier removed this element."

### Requirement: Structural changes of others without reload

The canvas SHALL merge shapes, edges and hierarchy lines others add or remove, and entities and connections they create, re-parent or delete, without reading the view again over the page. It SHALL read the display data of new elements in the background, coalesced over 250 ms, and SHALL keep the own unconfirmed changes, pending inputs, selection, open panel, viewport and own drag.

Trace: US-163 AC5, REQ-199, design D5

#### Scenario: Added and removed while Kurt works

- **GIVEN** Kurt has selected "Salesforce", typed into its description and zoomed into a part of the diagram
- **WHEN** Michael adds "CRM Cloud", draws a connection to it and removes "Invoice Approval"
- **THEN** Kurt sees "CRM Cloud" and the connection appear and "Invoice Approval" disappear, and his selection, his input, the open panel and the visible part stay

#### Scenario: Background reads are coalesced

- **WHEN** Michael adds shapes at 0 ms and 249 ms, and another at 250 ms
- **THEN** Kurt's canvas reads the view once for the first two and once more for the third, and shows all three

#### Scenario: Changed while the view is read

- **WHEN** Michael adds "CRM Cloud" and moves it before Kurt's background read returns with the state before the move
- **THEN** Kurt sees "CRM Cloud" at the moved position

#### Scenario: Deletion from the repository

- **WHEN** Michael deletes "Invoice Approval" from the repository on the canvas
- **THEN** the deletion is an operation of the session, and its shapes and edges disappear from Kurt's canvas without a read of the view

### Requirement: Latency of drag positions

With 20 participants on one diagram of 150 shapes, each sending 20 drag messages per second besides the load of the latency with persistence, the p95 from sending a drag message to its receipt by the others SHALL be at most 150 ms, and the targets for changes and pointers SHALL still hold.

Trace: REQ-202, design D6

#### Scenario: Measured with drags

- **WHEN** the latency test runs for 10 s with drags
- **THEN** the p95 of drag messages and of pointers is at most 150 ms, of changes at most 500 ms, and no operation or drag message is lost
