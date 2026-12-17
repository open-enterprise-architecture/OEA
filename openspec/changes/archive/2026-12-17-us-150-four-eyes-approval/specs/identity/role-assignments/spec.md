## ADDED Requirements

### Requirement: Pending assignment of a privileged role

While four-eyes approval is on, an assignment of a privileged role SHALL be stored as `pending` after all checks of an assignment, SHALL grant nothing until approved and SHALL be listed with the status `pending` and its request.

Trace: US-150 AC2, REQ-194 AC2, design D2

#### Scenario: Pending listed

- **GIVEN** a pending assignment of `security-admin` to Erika
- **WHEN** an administrator lists Erika's assignments
- **THEN** it is listed with the status `pending` and its `approvalRequestId`, and Erika's effective permissions lack its permissions

#### Scenario: Checks unchanged

- **WHEN** Max requests a privileged role for himself or for a service account while approval is on
- **THEN** the answer is 403 for himself and 422 for the service account, as without approval, and no request exists
