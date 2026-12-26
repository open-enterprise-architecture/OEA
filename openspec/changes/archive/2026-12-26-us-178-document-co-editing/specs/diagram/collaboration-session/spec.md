# Delta: diagram/collaboration-session

## MODIFIED Requirements

### Requirement: Limits of a session

A diagram SHALL accept at most 50 participants and an instance at most 500 connections to diagrams and documents together; a connection beyond either SHALL be closed right after the upgrade with the reason `diagram-full` or `instance-full`, and nobody SHALL see it join. A frame above 262,144 bytes SHALL close the connection.

Trace: US-161, US-162, US-178, REQ-202 (at least 20 per diagram, 200 per instance), design D1 of us-178-document-co-editing

#### Scenario: Full diagram

- **WHEN** the 50th and the 51st participant join one diagram
- **THEN** the 50th joins, and the 51st is closed with `diagram-full`

#### Scenario: Frame size

- **WHEN** a participant sends a frame of 262,144 bytes and then one of 262,145 bytes
- **THEN** the first is processed, and the second closes the connection with 1009

#### Scenario: Instance full with documents

- **GIVEN** 499 connections to diagrams and documents are open on the instance
- **WHEN** one more person opens a document and then another one a diagram
- **THEN** the document joins, and the diagram is closed with `instance-full`
