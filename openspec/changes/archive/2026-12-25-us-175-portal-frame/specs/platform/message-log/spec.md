## MODIFIED Requirements

### Requirement: Log panel

With `entity:read`, pages with the frame SHALL have a log under the work area, collapsed at first. Its upper edge SHALL set its height by mouse and arrow keys from 120 to 480 px, a double click 200 px; the work area SHALL keep 240 px. Height and state SHALL be kept on the device. Below 1,024 px it SHALL lie over the work area, one of the three panels at a time. A collapsed log SHALL read nothing.

Trace: US-172 AC7, US-175, REQ-208, REQ-130, design D5

#### Scenario: Expand

- **WHEN** Kurt expands the log
- **THEN** it reads the problems once and lies under the work area, between explorer and properties

#### Scenario: Limits

- **WHEN** Kurt drags the upper edge to 119 px and then to 481 px
- **THEN** the log is 120 px and then 480 px high

#### Scenario: Low window

- **WHEN** the window gets so low that the work area would have less than 240 px
- **THEN** the log shrinks, and it has its height again when the window grows

#### Scenario: Web portal

- **WHEN** Petra, holding only `portal:read`, and Kurt, holding `entity:read` and `portal:read`, open a portal page
- **THEN** Petra has no log, and Kurt has it
