## ADDED Requirements

### Requirement: Pending IdP group mapping to a privileged role

While four-eyes approval is on, a new mapping to a privileged role, and an update that makes a mapping to a privileged role active or changes its group or role, SHALL wait for approval with `202`; until approved, the pending mapping or proposed values SHALL not be evaluated at login. Deactivating or deleting a mapping with a pending request SHALL take effect at once and cancel the request.

Trace: REQ-194 AC10, design D2

#### Scenario: New mapping pending

- **GIVEN** the setting is on
- **WHEN** an administrator maps a group to `security-admin`
- **THEN** the answer is 202, the mapping has `approvalStatus` `pending`, and a member of the group logging in gains no `security-admin`

#### Scenario: Update keeps the old effect

- **GIVEN** an approved mapping of a group to `viewer`
- **WHEN** an administrator changes its role to `system-admin`
- **THEN** the answer is 202, the mapping still grants `viewer`, and after the approval it grants `system-admin` at the next re-evaluation

#### Scenario: Deletion cancels the request

- **WHEN** an administrator deletes a mapping with a pending request
- **THEN** the mapping is deleted and the request is `cancelled`

#### Scenario: Deactivation not delayed

- **GIVEN** an approved mapping of a group to `viewer` with a pending update to `system-admin`
- **WHEN** an administrator deactivates the mapping
- **THEN** the mapping is inactive at once, the request is `cancelled`, and any other update while the request is pending answers 409
