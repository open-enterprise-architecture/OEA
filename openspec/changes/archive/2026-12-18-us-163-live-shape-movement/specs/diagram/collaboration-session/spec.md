## ADDED Requirements

### Requirement: Drag positions

A participant who may edit SHALL send the geometry of the shapes a gesture moves or resizes (`drag`, 1 to 100 shapes within the limits of a shape, or none to end); the server SHALL relay it to the others, at most 30 per second per connection plus the end of a relayed drag. A `drag` of a participant who may not edit SHALL be ignored. Drag positions SHALL be neither stored, logged nor audited.

Trace: US-163 AC1, AC2, AC6, AC7, REQ-202, REQ-203, design D1, D2

#### Scenario: Relayed to the others

- **WHEN** Michael sends a `drag` for "SAP ERP" at x = 400, y = 120
- **THEN** Kurt and Anna receive it with Michael's participant ID, and Michael does not

#### Scenario: Limits of a drag message

- **WHEN** Michael sends drags of 100 and of 101 shapes, at x = 100000, x = 100000.01 and x = 12.345, and with width 1, 10000, 0 and 10001
- **THEN** the drags of 100 shapes, at x = 100000 and with width 1 and 10000 are relayed, and the others are ignored and counted as invalid

#### Scenario: Rate limit

- **WHEN** Michael sends 31 drag messages and then an end message within one second, and another end message after it
- **THEN** the first 30 and the first end message are relayed, the 31st and the second end message are dropped, and nothing counts as invalid

#### Scenario: Reader

- **WHEN** Franz, who may only read the diagram, sends 10 valid drag messages
- **THEN** nobody receives them and his connection stays open

#### Scenario: Nothing stored

- **WHEN** Michael drags "SAP ERP" for 10 s and drops it
- **THEN** the operation log, the diagram history and the audit trail hold the change of its position and no drag positions
