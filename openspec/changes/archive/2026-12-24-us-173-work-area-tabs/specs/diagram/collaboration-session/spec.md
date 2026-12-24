# Spec Delta

## ADDED Requirements

### Requirement: Diagram in a background tab

A diagram in a tab of the work area that is not in view SHALL leave the session after 60 s and join again when it is shown, with the changes made meanwhile. It SHALL stay in the session while the properties panel shows its canvas or a change is not sent yet. Leaving this way SHALL NOT count as a lost connection.

Trace: US-173 AC3, REQ-197 AC3, REQ-202, ADR-053, design D7

#### Scenario: Return to the diagram

- **GIVEN** Kurt has "Order to Cash" open and changed to another tab
- **WHEN** 60 s pass, Franz moves a shape, and Kurt returns
- **THEN** Franz saw Kurt leave, Kurt sees no notice of a lost connection, the shape is at its new place, and he can edit

#### Scenario: Canvas in the properties panel

- **GIVEN** Kurt selected a shape and changed to another tab, and the properties panel still shows the shape
- **WHEN** he changes its description after 5 minutes
- **THEN** the change is saved
