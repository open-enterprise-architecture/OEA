## MODIFIED Requirements

### Requirement: Limits of a session

A diagram SHALL accept at most 50 participants and an instance at most 500 connections; a connection beyond either SHALL be closed right after the upgrade with the reason `diagram-full` or `instance-full`, and nobody SHALL see it join. A frame above 262,144 bytes SHALL close the connection.

Trace: US-161, US-162, REQ-202 (at least 20 per diagram, 200 per instance)

#### Scenario: Full diagram

- **WHEN** the 50th and the 51st participant join one diagram
- **THEN** the 50th joins, and the 51st is closed with `diagram-full`

#### Scenario: Frame size

- **WHEN** a participant sends a frame of 262,144 bytes and then one of 262,145 bytes
- **THEN** the first is processed, and the second closes the connection with 1009
