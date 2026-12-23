# Spec Delta

## ADDED Requirements

### Requirement: Solutions follow changes

The open page of a solution and the entity details in the state of a solution SHALL show a committed change of that solution, and of an entity they show, within 2 seconds (p95) without a reload, by the rules of the other live views. While the dialog "Modify entity" is open, the page behind it SHALL wait and read once when it closes.

Trace: US-168 AC9, REQ-198, REQ-202 AC3, design D5

#### Scenario: Delta appears

- **GIVEN** Franz has the solution "CRM migration" open
- **WHEN** Kurt captures a delta in it
- **THEN** the delta appears highlighted in Franz's list, and his open section and scroll position stay

#### Scenario: Entity in the state of a solution

- **GIVEN** Franz has the details of "SAP ERP" in the state of "CRM migration" open
- **WHEN** Kurt changes the description of "SAP ERP" in that solution
- **THEN** Franz sees the new description

#### Scenario: Go-live of another solution

- **GIVEN** Franz has the solution "CRM migration" open, whose baseline shows "SAP ERP"
- **WHEN** another solution that changes "SAP ERP" goes live
- **THEN** Franz's baseline shows the new state of "SAP ERP" without a reload
