## ADDED Requirements

### Requirement: Pending administrative permissions of a new role

While four-eyes approval is on, a new custom role with administrative permissions SHALL be created at once with its other permissions, and its administrative permissions SHALL wait in one request, answered with `202`; the role SHALL not be assignable or mappable until the request is decided.

Trace: REQ-194 AC11, owner decision 2026-12-17, design D2

#### Scenario: Role with a pending permission

- **GIVEN** the setting is on
- **WHEN** an administrator creates `data-steward` with `entity:read` and `visibility:configure`
- **THEN** the answer is 202 with a request of kind `role-permission` for `visibility:configure`, the role lists `entity:read` and the pending permission, and assigning the role to a person or mapping a group to it answers 409 `role-approval-pending` while the request is pending

#### Scenario: Approved permission

- **WHEN** a second administrator who does not hold `data-steward` approves the request
- **THEN** holders of `data-steward` gain `visibility:configure` and `role.permissions-approved` exists

#### Scenario: Badge on SCR-039

- **WHEN** an administrator opens SCR-039
- **THEN** `visibility:configure` of `data-steward` shows the badge "Waiting for approval"
