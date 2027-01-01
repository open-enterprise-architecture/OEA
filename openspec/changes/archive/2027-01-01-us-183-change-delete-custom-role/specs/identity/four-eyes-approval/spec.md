# identity/four-eyes-approval Specification Delta

## MODIFIED Requirements

### Requirement: Privileged changes wait for approval

While the setting is on, a new assignment of a privileged role, a mapping that would make a group active for a privileged role, and administrative permissions of a new custom role or added to an existing one SHALL be answered with `202` and an `ApprovalRequest`, SHALL have no effect on permissions, and SHALL be audited as `approval.requested`.

Trace: US-150 AC2, REQ-194 AC2, AC10, AC11, REQ-240 AC8

#### Scenario: Assignment pending

- **GIVEN** the setting is on
- **WHEN** Max assigns `system-admin` to Erika
- **THEN** the answer is 202 with a pending request of kind `role-assignment`, the assignment has the status `pending`, Erika gets 403 on an operation that needs `settings:manage`, `approval.requested` exists and Paul has a notification

#### Scenario: Non-privileged role unaffected

- **GIVEN** the setting is on
- **WHEN** Max assigns `viewer` to Erika
- **THEN** the assignment is active at once with 201

#### Scenario: Second request for the same assignment

- **GIVEN** a pending request of `system-admin` for Erika
- **WHEN** Paul assigns `system-admin` to Erika
- **THEN** the answer is 409 and no second request exists

#### Scenario: Revocation not delayed

- **GIVEN** the setting is on
- **WHEN** Max revokes a privileged assignment of Erika
- **THEN** the revocation takes effect without a request

#### Scenario: Permission added to an existing role

- **GIVEN** the setting is on
- **WHEN** Max adds `visibility:configure` to the custom role `data-steward`
- **THEN** the answer is 202 with a pending request of kind `role-permission` for this permission, and no holder of the role has it
