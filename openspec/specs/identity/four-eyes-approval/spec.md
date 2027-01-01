# identity/four-eyes-approval Specification

## Purpose

Four-eyes approval of privileged access changes (US-150, REQ-194): the instance setting, approval requests for role assignments, IdP group mappings and the administrative permissions of new and changed roles, their approval, rejection, withdrawal, expiry and cancellation, and the page SCR-071.

## Requirements

### Requirement: Setting "Four-eyes approval"

A principal with `settings:manage` SHALL read and change the setting with `enabled` (off by default) and `timeoutDays` (1–30, default 7), versioned with `ETag` and `If-Match`. Every change of a value SHALL be audited as `settings.privileged-change-approval-changed` with the old and the new values.

Trace: US-150 AC1, REQ-194 AC8, owner decision 2026-12-17, design D1

#### Scenario: Default off

- **WHEN** an administrator reads the setting of a fresh instance
- **THEN** `enabled` is false and `timeoutDays` is 7

#### Scenario: Timeout boundaries

- **WHEN** the administrator saves `timeoutDays` 1 or 30
- **THEN** the value is saved and audited
- **WHEN** the administrator saves `timeoutDays` 0 or 31
- **THEN** the answer is 400 and nothing changes

#### Scenario: Stale version

- **WHEN** the administrator saves with a version that someone else has changed meanwhile
- **THEN** the answer is 412 and nothing changes

#### Scenario: Missing permission

- **WHEN** a principal without `settings:manage` reads or changes the setting
- **THEN** the answer is 403 and an audit event `authz.denied` exists

### Requirement: Enabling needs two administrators

Enabling the setting SHALL be rejected with 422 when fewer than two active persons hold `role:assign`; the local system admin account and service accounts SHALL not count.

Trace: US-150 AC6, REQ-194 AC8, design D1

#### Scenario: One administrator

- **GIVEN** only Max holds `role:assign`, besides the local system admin account
- **WHEN** a principal with `settings:manage` enables the setting
- **THEN** the answer is 422 `approval-needs-two-administrators` and the setting stays off

#### Scenario: Two administrators

- **GIVEN** Max and Paul hold `role:assign`
- **WHEN** a principal with `settings:manage` enables the setting
- **THEN** the setting is on and the event `settings.privileged-change-approval-changed` exists

### Requirement: Switching off cancels pending requests

Switching the setting off SHALL cancel every pending request in the same transaction, without effect, audited as `approval.cancelled` and notified to its requester.

Trace: REQ-194, owner decision 2026-12-17, design D1

#### Scenario: Pending requests cancelled

- **GIVEN** two pending requests
- **WHEN** an administrator switches the setting off
- **THEN** both requests are `cancelled`, they grant nothing, approving one answers 409, and the event `settings.privileged-change-approval-changed` has `cancelledCount` 2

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

### Requirement: Approval by a second administrator

A person holding `role:assign`, who is neither the requester nor the assignee, is not in the mapped group and does not hold the role of the request, SHALL approve a pending request; the system SHALL check its rules again, apply an assignment or permission within 60 s and a mapping at the next re-evaluation, and audit `approval.approved`.

Trace: US-150 AC3, AC4, REQ-194 AC3, AC4, design D4

#### Scenario: Approved

- **GIVEN** a pending request of `system-admin` for Erika, requested by Max
- **WHEN** Paul approves it
- **THEN** the assignment is granted with `approvedBy` Paul, Erika's next request is authorized with `settings:manage`, and `approval.approved` and `role.assigned` with `approvalRequestId` exist

#### Scenario: Self-approval rejected

- **WHEN** Max or Erika approves the request
- **THEN** the answer is 403 with the reason `self-approval`, the request stays pending, and `authz.denied` with the reason `self-approval` exists

#### Scenario: System admin account cannot approve

- **WHEN** the local system admin account approves the request
- **THEN** the answer is 403 with the reason `approver-not-person` and the request stays pending

#### Scenario: No longer valid

- **GIVEN** Erika was offboarded after the request
- **WHEN** Paul approves the request
- **THEN** the answer is 409, nothing is granted and the request stays pending

#### Scenario: Concurrent approvals

- **WHEN** Paul and Sabine approve the same request at the same time
- **THEN** one approval succeeds, the other answers 409, and one assignment exists

### Requirement: Rejection and withdrawal

An eligible approver SHALL reject a pending request, and its requester SHALL withdraw it, with a reason of 1 to 500 characters. The request SHALL become `rejected`, never grant permissions, and be audited as `approval.rejected`.

Trace: US-150 AC5, REQ-194 AC5, design D5

#### Scenario: Rejected with a reason

- **WHEN** Paul rejects the pending request with the reason "Not needed"
- **THEN** the request is `rejected`, the assignment grants nothing, approving it answers 409, and `approval.rejected` with the reason exists

#### Scenario: Reason boundaries

- **WHEN** Paul rejects with a reason of 500 characters
- **THEN** the request is rejected
- **WHEN** Paul rejects with an empty reason or one of 501 characters
- **THEN** the answer is 400 and the request stays pending

#### Scenario: Withdrawn by the requester

- **WHEN** Max rejects his own request
- **THEN** the request is `rejected` with `withdrawn` true in the event

### Requirement: Expiry

A pending request SHALL expire at `requestedAt` plus the timeout valid at its creation, never grant permissions, answer later decisions with 409, be audited as `approval.expired` and be notified to its requester.

Trace: US-150 AC5, REQ-194 AC6, design D5

#### Scenario: Expired at the timeout

- **GIVEN** a request created with the timeout of 7 days
- **WHEN** 7 days have passed
- **THEN** the request is `expired`, approving it answers 409, `approval.expired` exists and the requester has a notification

#### Scenario: Just before the timeout

- **GIVEN** the same request
- **WHEN** Paul approves it 1 ms before 7 days have passed
- **THEN** the request is approved

### Requirement: Listing requests

A principal with `role:assign` SHALL list the requests by status (pending by default) and kind, newest first and paged.

Trace: REQ-194 implementation notes, design D8

#### Scenario: Pending listed

- **GIVEN** a pending and a rejected request
- **WHEN** Paul lists the requests
- **THEN** only the pending one is listed, with its requester, `expiresAt` and subject

#### Scenario: Missing permission

- **WHEN** a principal without `role:assign` lists, approves or rejects requests
- **THEN** the answer is 403 and an audit event `authz.denied` exists

### Requirement: Screen SCR-071 "Approval requests"

SCR-071 SHALL show, for holders of `role:assign`, the requests with status and kind filters kept in the URL, their subject, requester, expiry and SoD warning, and "Approve" and "Reject" with a required reason, "Withdraw" for own requests and "Approve" disabled with a hint for own requests or requests that concern the reader.

Trace: US-150, design D8

#### Scenario: Own request

- **WHEN** Max opens SCR-071 with his own pending request
- **THEN** "Approve" is disabled with "You requested this change" and "Withdraw" is offered

#### Scenario: Approve from the list

- **WHEN** Paul approves a request on SCR-071
- **THEN** the request leaves the pending list and the notice "Approved" is shown

### Requirement: Section "Four-eyes approval" on SCR-038

SCR-038 SHALL show to holders of `settings:manage` the switch, the timeout in days (1–30) and "Save", the message for fewer than two administrators, and a confirmation naming the number of pending requests before switching off.

Trace: US-150 AC6, design D8

#### Scenario: Switching off with pending requests

- **GIVEN** 3 pending requests
- **WHEN** the administrator switches the setting off and saves
- **THEN** the confirmation "3 pending requests will be cancelled." is shown before the save
