# Spec Delta

## MODIFIED Requirements

### Requirement: Inputs of an incomplete entity

For an entity with missing mandatory values, the details panel SHALL keep the inputs as pending, marked "Not saved yet – fill the required fields", and send nothing until every mandatory value is filled; then it SHALL send all pending inputs of the entity as one batch. Pending inputs that cannot be sent SHALL be named as not saved.

Trace: US-162 AC12, owner decision 2026-12-17, design D3, D11, US-173 AC5, design D6 of us-173-work-area-tabs

#### Scenario: One mandatory value still missing

- **GIVEN** "Invoice Approval" misses the mandatory values "Process Owner" and "Budget Owner"
- **WHEN** Anna enters "Process Owner" and a description and leaves the fields
- **THEN** nothing is sent, Kurt does not see the inputs, and Anna's fields show "Not saved yet – fill the required fields"

#### Scenario: Last mandatory value filled

- **GIVEN** Anna has pending inputs for "Process Owner" and the description of "Invoice Approval"
- **WHEN** she enters "Budget Owner" and leaves the field
- **THEN** one batch with the three values is applied as one new entity version, Kurt sees them, and "Invoice Approval" is no longer incomplete

#### Scenario: Completed by someone else

- **GIVEN** Anna has a pending description and a pending "Process Owner" for "Invoice Approval"
- **WHEN** Kurt fills every mandatory value of "Invoice Approval", "Process Owner" included
- **THEN** Anna's panel sends the description as one batch, and names "Process Owner" as not saved because Kurt changed it

#### Scenario: Entity removed from the diagram

- **GIVEN** Anna has pending inputs for "Invoice Approval"
- **WHEN** Kurt removes the last shape of "Invoice Approval" from the diagram
- **THEN** the pending inputs are discarded, and Anna sees "1 change was not saved." naming "Invoice Approval" and the field

#### Scenario: Connection lost

- **GIVEN** Anna has pending inputs for "Invoice Approval"
- **WHEN** her connection drops and returns while "Invoice Approval" is still shown and incomplete
- **THEN** the pending inputs are still there

#### Scenario: Page left

- **GIVEN** Anna has pending inputs for "Invoice Approval"
- **WHEN** she closes the tab of the diagram
- **THEN** she is asked "1 input is not saved yet" naming "Invoice Approval" and the field, with "Discard" and "Stay"

#### Scenario: Another tab

- **GIVEN** Anna has pending inputs for "Invoice Approval"
- **WHEN** she opens another page of the application and returns to the tab of the diagram
- **THEN** nothing is asked, and the pending inputs are still there
