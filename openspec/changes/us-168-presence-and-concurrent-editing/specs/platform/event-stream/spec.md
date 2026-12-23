# Spec Delta

## ADDED Requirements

### Requirement: Hints for solutions

The event stream SHALL name, to holders of `entity:read` and with identifiers only, every solution whose deltas, documents, open issues or status a committed write changed, the solutions of a plateau that went live, and the other active solutions whose conflicts change because a delta of the same entity changed. More than 200 solutions SHALL be replaced by the mark that anything may have changed.

Trace: US-168 AC9, REQ-198, REQ-203, design D5

#### Scenario: Delta captured

- **WHEN** Kurt captures a delta in a solution
- **THEN** the streams of readers name the solution, without the entity, a name or a value of the delta

#### Scenario: Conflicting solution

- **GIVEN** "CRM migration" and "Sales portal" are active and "CRM migration" holds a delta of "SAP ERP"
- **WHEN** Kurt captures a delta of "SAP ERP" in "Sales portal"
- **THEN** the streams name both solutions

#### Scenario: Rolled back

- **WHEN** the capture of a delta is rejected or rolled back
- **THEN** no stream names the solution

#### Scenario: Many solutions

- **WHEN** one write names 200 solutions, and another one 201
- **THEN** the first event lists 200 solutions, and the second one says that anything may have changed

#### Scenario: Portal reader

- **WHEN** a delta changes and a person holds only `portal:read`
- **THEN** the person's stream does not name the solution
