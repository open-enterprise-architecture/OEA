## MODIFIED Requirements

### Requirement: Notation of a viewpoint

A viewpoint SHALL have the notation `generic`, `archimate3`, `uml` or `bpmn2`; a viewpoint created without one SHALL get `generic`. An unknown notation SHALL be rejected with 400.

Trace: US-090, REQ-090, UC-12 step 4, owner decision 2026-11-17

#### Scenario: ArchiMate viewpoint

- **WHEN** Kurt creates the viewpoint "Cloud Security View" with the notation `archimate3`
- **THEN** the response is 201 with the notation `archimate3`

#### Scenario: Existing viewpoint

- **GIVEN** the viewpoint "Integration View" was created without a notation
- **WHEN** Kurt reads it
- **THEN** its notation is `generic`
