# Design

## Context

- **What exists:**
  - local role assignments (US-144, `RoleAssignments`), custom roles (`AuthorizationRoles`) and IdP group mappings (`IdpGroupMappings`, `IdpRoles`);
  - SoD-1 (no self-administration, `SelfAdministrationException`, `authz.denied` reason `self-administration`), SoD-4 (no privileged role for service accounts), SoD-7 (last path to system administration) and SoD-8 (privileged roles are effective only with a second factor, `PermissionResolver`).
- **Privileged:** a role is privileged when it holds an administrative permission (`AccessCatalog.PermissionEntry.adminClass`). The code computes it in two ways today: `AccessCatalog.RoleEntry.privileged` from the approved permissions only, `RoleStore.summary`, the `privileged` column of the assignment query, `countRolesWithoutAdminPermission` and `holdsAdminClassPermission` from all rows of `role_permissions`. As long as no pending row exists, both agree; D2 fixes one rule.
- **SoD-1 answer:** `SelfAdministrationException` answers 403 `urn:oea:problem:forbidden` with the problem property `reason` `self-administration` (`ApiExceptionHandler`); there is no problem type `self-administration`.
- **Settings versions:** `system_settings` holds one version column per settings resource (`password_policy_version`, `second_factor_policy_version`, V60), registered in `RowVersions.Row`.
- **Grants:** `oea_app` has no DELETE on `role_permissions` (V3), and IdP group mappings are soft-deleted; the live mapping index `idp_group_mappings_live` covers every row with `deleted_at IS NULL`, whatever its `approval_status`.
- **Prepared by the schema:**
  - `system_settings.privileged_assignment_approval` (V2);
  - `role_permissions.approval_status` and `idp_group_mappings.approval_status` (`pending`, `approved`, `rejected`, with `decided_*`; V3);
  - `role_assignments.status` `pending` and `rejected` with `approval_required`, `decided_*` and `decision_comment` (V9).

  No code uses them.
- **The contract:** `ApprovalRequest` and `ApprovalDecision`, and the planned `listApprovalRequests`, `approveApprovalRequest` and `rejectApprovalRequest`.
- **Settings resources:** each has its own operation pair with `ETag` and `If-Match` (ADR-052), for example `/admin/spell-checking` or `/admin/settings/second-factor-policy`. The generic `getSystemSettings` and `updateSystemSettings` are planned.
- **Gaps:**
  - there is no notification;
  - there is no screen for role assignments or IdP group mappings; they are administered through the API;
  - SCR-039 creates roles, and SCR-038 holds system settings.

## Goals / Non-Goals

Goals:

- the setting with its timeout and the rule of two administrators (US-150 AC6, REQ-194 AC8);
- pending requests of the three kinds without effect (REQ-194 AC2, AC10, AC11);
- approval, rejection, withdrawal, expiry and cancellation, audited (US-150 AC3–AC5, REQ-194 AC3–AC6);
- the notifications (REQ-194 AC1, AC2, AC6);
- the screens: SCR-071, the bell, SCR-038 and SCR-039.

Non-goals:

- e-mail notifications (owner decision 2026-12-17: later);
- screens for role assignments and IdP group mappings (not in the sprint plan);
- `updateAuthorizationRole` (still planned);
- the generic system settings.

## Decisions

### D1 – Setting

- **Resource:**
  - Operations: `getPrivilegedChangeApproval` and `updatePrivilegedChangeApproval` at `/admin/settings/privileged-change-approval`, both requiring `settings:manage`. The `ETag` is the version; PUT requires `If-Match` (428 without it, 412 for a stale version).
  - Body: `enabled` (boolean) and `timeoutDays` (integer 1–30). GET also gives `pendingCount`, the number of pending requests.
  - Storage: `system_settings.privileged_assignment_approval`, the new column `approval_timeout_days` (default 7, check 1–30) and the new column `privileged_change_approval_version` (default 1), registered as `RowVersions.Row.PRIVILEGED_CHANGE_APPROVAL` like the password and second-factor policies.
  - Reason: this follows the settings resources of the same kind; the generic settings stay planned. `SystemSettings.privilegedAssignmentApproval` is removed from the planned schema, with a reference to this resource.
- **Limits:**
  - `timeoutDays` 1 and 30 are accepted; 0 and 31 are 400.
  - A missing field is 400.
- **Two administrators:**
  - Turning the setting from off to on requires at least two **administrators**, that is, active persons (not the local system admin account, not service accounts) who hold `role:assign`. A person holds it through a granted, currently valid local assignment, or through a role derived from an IdP group mapping in a live session.
  - With fewer, the answer is 422 `urn:oea:problem:approval-needs-two-administrators` and nothing changes.
  - The rule is checked only when enabling. If fewer administrators remain later, pending requests can expire.
- **Timeout:** a request keeps the `expiresAt` it got when it was created (`requestedAt + timeoutDays`). A changed timeout applies to new requests only.
- **Switching off:**
  - Every pending request becomes `cancelled`, with `decisionReason` "Four-eyes approval was switched off." and without effect.
  - Each request writes `approval.cancelled`, and its requester gets a notification (D7).
  - The target rows are treated as for a rejection (D5).
  - All of this happens in the same transaction as the setting (owner decision 2026-12-17).
- **Concurrency:** the PUT locks the settings row (`SELECT … FOR UPDATE`), and every change of D2 reads the setting with `FOR SHARE` in its own transaction. So no request is created with the setting on while a switch-off commits, and no pending request survives the switch-off.
- **Audit:**
  - Every change that changes a value writes `settings.privileged-change-approval-changed` (security, high, target `settings`, `privileged-change-approval`, like `settings.second-factor-policy-changed`) with `old` and `new`, each with `enabled` and `timeoutDays`, and `cancelledCount`.
  - A PUT that changes nothing keeps the version and writes nothing.

### D2 – Requests

A request is a row of the new table `approval_requests`:

- `id`, `kind`, `status` (`pending`, `approved`, `rejected`, `expired`, `cancelled`);
- `role_id`, and depending on the kind `person_id` and `assignment_id`, `idp_group_mapping_id` with the proposed mapping (`proposed_auth_provider_id`, `proposed_group_identifier`, `proposed_role_id`, `proposed_active`), or `permissions` (text array);
- `valid_from`, `valid_to`, `reason`, `sod_conflict`;
- the requester (`requested_by_person_id` or `requested_by_admin_id`), `requested_at` and `expires_at`;
- the decider (`decided_by_person_id` or `decided_by_admin_id`), `decided_at` and `decision_reason`.

Indexes: on `(status, expires_at)`, and one pending request per target, enforced by partial unique indexes on `(person_id, role_id)` for the kind `role-assignment`, on `idp_group_mapping_id` and on `role_id` for the kind `role-permission` where the status is `pending`. A violation of one of them (two concurrent requests) answers 409 `urn:oea:problem:conflict`, never 500.

**Privileged, one rule:** a role is privileged when it holds an administrative permission that is `approved` or `pending`, so SoD-4 keeps it from service accounts and it cannot be exempt from the second factor. `AccessCatalog` computes `privileged` from both; `RoleStore.summary` and the other queries already count all rows, and rejected rows do not exist (D5). Pending permissions never grant anything (below).

**A role with pending permissions is not assignable** (owner decision 2026-12-17): while a `role-permission` request of a role is pending, `createRoleAssignment` of the role (to a person or a service account), `createIdpGroupMapping` to it and `updateIdpGroupMapping` to it answer 409 `urn:oea:problem:role-approval-pending` and store nothing. After the approval, rejection, expiry or cancellation of the request the role is assignable again (privileged or not, as its permissions then are).

A change needs approval only while the setting is on, and only in these cases:

- **`role-assignment`:** `createRoleAssignment` of a privileged role to a person.
  - Every existing check runs first: SoD-1, SoD-3 and SoD-4, an existing assignment, and the second factor of the setup phase. Their answers are unchanged.
  - The assignment row is inserted with `status = 'pending'` and `approval_required = true`, and the request references it.
  - A second request for the same person and role while one is pending is 409.
  - The answer is `202` with the request.
  - `listRoleAssignments` shows the row with the status `pending` and its `approvalRequestId`; `pending` joins the default filter (`pending,scheduled,active`). A row of a rejected, expired or cancelled request has the status `rejected` and is never listed; SCR-071 keeps its history.
  - A pending assignment cannot be revoked (409, as for a revoked one); it ends by rejection or withdrawal.
- **`idp-group-mapping`:**
  - `createIdpGroupMapping` with a privileged role (active or not): the mapping is stored with `approval_status = 'pending'`.
  - `updateIdpGroupMapping` whose result is an active mapping to a privileged role, where the mapping was inactive or its issuer, group or role changes: the mapping keeps its stored values (and its effect, including `lastMatchedAt`, which is cleared only at the approval), and the request holds the proposed values. The version of the mapping is raised, so a stale client gets 412.
  - Other updates of a mapping without a pending request take effect at once, for example a change to a non-privileged role.
  - A mapping with a pending request (a new one or a proposed update):
    - a deactivation and a deletion take effect at once and cancel the request (status `cancelled`, cause `mapping-changed` or `mapping-deleted`), so that narrowing access never waits (REQ-194 AC9);
    - every other update is 409.
  - The answer is `202` with the request, after the existing checks (SoD-1, SoD-7, duplicates, version).
- **`role-permission`:** `createAuthorizationRole` with administrative permissions.
  - The role and its other permissions are created at once.
  - The administrative permissions are inserted with `approval_status = 'pending'`, and one request holds them as `permissions` (owner decision 2026-12-17).
  - The answer is `202` with the request, after the existing checks (SoD-2, SoD-4, a taken ID).
- **Never effective:** pending and rejected rows give no permission. The code already filters them; the change keeps it so and adds the missing filter:
  - `PermissionResolver` counts only granted assignments (`effectiveLocalRoleIds`) and approved permissions (`approvedPermissionIds`).
  - `IdpRoles` derives roles only from approved mappings (`IdpMappingStore`); `SessionStore.effectiveDerivedRoles` gains `m.approval_status = 'approved'` as a second guard.
  - `AdministrationPaths` counts only approved mappings and granted assignments (`AdministrationPathStore`).
  - SoD-3 (`heldPermissionIds`) counts only granted assignments and approved permissions.
- **Contract:**
  - `ApprovalRequest` gains `permissions` (array, `maxItems` the number of administrative permissions, replacing `permission`), `expiresAt`, the proposed mapping (`proposedMapping` with `authProviderId`, `groupIdentifier`, `roleId`, `active`) and the status `cancelled`.
  - `RoleAssignment.status` gains `pending`, and `approvalRequestId` is set while it is pending.
  - `AuthorizationRole` gains `pendingPermissions` (array).
  - `IdpGroupMapping` gains `approvalStatus` (`approved`, `pending`) and `approvalRequestId`.
- **Not affected:** revocations, deletions and deactivations never wait (REQ-194 AC9). Non-privileged roles never wait (REQ-194 AC7).
- **With the setting off:**
  - The change takes effect as before (`201` or `200`).
  - A privileged change notifies the administrators (D7): an assignment, a mapping to a privileged role, or a role with administrative permissions.
  - A privileged assignment writes `role.assigned` at severity high, as before.

### D3 – Later updates of a role

`updateAuthorizationRole` stays planned. When it is implemented, adding an administrative permission SHALL create a `role-permission` request in the same way. This is not part of this change.

### D4 – Approval

`approveApprovalRequest` (`POST /admin/approval-requests/{id}/approve`, `role:assign`, optional body `ApprovalDecision` with `reason` up to 500 characters):

- **Eligible approver:** a person (`principal.type() == PERSON`), so not the local system admin account. Reason: dual control needs two persons; the recovery account carries no personal accountability.
  - Holding `role:assign` effectively already implies a second factor (SoD-8). The local system admin account gets 403 `urn:oea:problem:forbidden` with the problem property `reason` `approver-not-person`, and `authz.denied` with the same reason. Service accounts never hold `role:assign` (SoD-4), so they get the 403 of the missing permission.
  - The approver must not be the requester, nor the assignee of a `role-assignment`. The approver must not be a member of the requested group in the own live session for an `idp-group-mapping` (current and proposed group), as in `IdpGroupMappings.rejectSelfAdministration`. The approver must not hold the role of a `role-permission` request (locally or derived in the session).
  - Otherwise the answer is 403 `urn:oea:problem:forbidden` with the problem property `reason` `self-approval` (like the `self-administration` answer of SoD-1), the request stays pending, and `authz.denied` is written with the reason `self-approval`.
- **Order:**
  1. 404 for an unknown request;
  2. 409 when the request is not `pending`;
  3. a request past its `expiresAt` becomes `expired` in its own transaction (as D5) and answers 409;
  4. 403 for the eligibility rules above;
  5. the checks again.
- **Checks again at the approval**, each answering 409 `urn:oea:problem:approval-no-longer-valid` with the reason in `detail`. The request then stays pending, so it can still be rejected:
  - the role exists and is still privileged;
  - the assignee is active or invited, and not offboarded;
  - SoD-4;
  - no granted assignment of the same role exists;
  - `validTo` is after the approval time;
  - the mapping still exists and its provider still exists;
  - the duplicate rule of mappings;
  - SoD-2 for the role with the permissions.
- **SoD-7 again:** an approved update that would take a usable mapping off `system-admin` is checked with `AdministrationPaths.requireRemainingPath` and answers 409 `urn:oea:problem:last-admin-path`; the request stays pending.
- **SoD-3 at the approval:** `sodConflict` is computed again from the assignee's granted roles; a conflict that arose meanwhile does not block, it is recorded in `approval.approved` and `role.assigned` and shown on SCR-071 before the approval.
- **Effect,** in one transaction with a conditional update (`WHERE status = 'pending'`), so that of two concurrent approvals one wins and the other gets 409. The target row is locked first (`FOR UPDATE`; for a mapping through its version), so a concurrent deletion or deactivation either cancels the request first or waits:
  - `role-assignment`: the row becomes `granted` with `decided_*`. `validFrom` stays when it is in the future, and becomes the approval time otherwise; `grantedAt` becomes the approval time, `grantedBy` stays the requester. `approvedBy` is the approver.
  - `idp-group-mapping`: the mapping becomes `approved` with the proposed values applied. The version is raised and `lastMatchedAt` is cleared if the group or role changed.
  - `role-permission`: the permissions become `approved`.
- **Afterwards:**
  - `permissions.evictAll()`, so the assignment is effective at the next request, within 60 s (REQ-164).
  - Mappings take effect at the next login or re-evaluation, within 15 minutes (REQ-167).
  - The answer is `200` with the request (`status: approved`, `assignmentId`).

### D5 – Rejection, withdrawal, expiry

- **Rejection:** `rejectApprovalRequest` with `reason` required (1–500 characters after trimming; empty or 501 characters answer 400).
  - Allowed for an eligible approver (D4), or for the requester as a withdrawal (the same operation; `decidedBy` is then the requester). The local system admin account can withdraw its own requests only.
  - Every other principal gets 403 as in D4 (`self-approval` or `approver-not-person`), for example the assignee of a `role-assignment` who is not the requester.
  - Order and 404/409 as in D4. The rule checks of D4 are not repeated.
  - Effect: the request becomes `rejected`, with a conditional update as in D4. The target rows:
    - a pending assignment becomes `rejected` with `decided_*` and `decision_comment`;
    - a pending new mapping becomes `rejected` and is soft-deleted (`deleted_at`), so that `idp_group_mappings_live` lets the same mapping be requested again;
    - for a pending update of a mapping, the mapping keeps its values;
    - pending permissions are deleted from `role_permissions` (V72 grants DELETE), so that the role can request them again later; the audit event keeps them.
- **Expiry:**
  - A scheduled job (`ApprovalExpiry`, every minute, like `RoleAssignmentExpiry`, `FOR UPDATE SKIP LOCKED`) moves every pending request with `expires_at <= now` to `expired`, with the target rows as for a rejection. It writes `approval.expired` (source `Job`, actor `system`) and notifies the requester (D7).
  - The clock is the injected `Clock`, so tests control it. A request at exactly `expiresAt` is expired; one millisecond before, it can still be approved.
- **Afterwards:** a decided request is never pending again; every later decision is 409.

### D6 – Audit

| Event | Written when | Details |
|---|---|---|
| `approval.requested` | A request is created (D2) | `kind`, `roleId`, `personId` or `idpGroupMappingId` with the proposed values or `permissions`, `validFrom`, `validTo`, `reason`, `sodConflict`, `expiresAt` |
| `approval.approved` | D4 | `kind`, `roleId`, the target, `requestedBy`, `reason` if given |
| `approval.rejected` | D5 | the same, `withdrawn` (true for the requester), `reason` |
| `approval.expired` | D5 | `kind`, `roleId`, the target, `requestedAt`, `expiresAt` |
| `approval.cancelled` | D1 (switch off), D2 (mapping deactivated or deleted) | `kind`, `roleId`, the target, `cause` (`setting-off`, `mapping-changed`, `mapping-deleted`) |
| `settings.privileged-change-approval-changed` | D1 | `old` and `new`, each with `enabled` and `timeoutDays`; `cancelledCount` |

- **Common to all events:** the category is `security`, the severity is high and the target is `approval-request` with its ID (the setting event targets `settings`, `privileged-change-approval`). The actor of an expiry is `system` with the source `Job`. A null value is omitted (`Map.copyOf`).
- **Why not `role.assignment-*`:** the names of REQ-194 cover only assignments, and `role.assignment-expired` already names the end of an assignment at `validTo`.
- **Effect events:** the effect of an approval also writes its usual event, with `approvalRequestId` and `approvedBy`:
  - `role.assigned` for an assignment;
  - `idp-mapping.created` or `idp-mapping.changed` for a mapping;
  - `role.permissions-approved` (new, with `roleId` and `permissions`) for a role.
- **Requests:** a request writes no `role.assigned`, `idp-mapping.*` or `role.created` for its pending part. A role created with pending permissions writes `role.created` with the approved permissions and `pendingPermissions`.
- **Rejected calls:** 400, 403, 404, 409, 412 and 422 write no approval event. The 403 of D4 writes `authz.denied`.

### D7 – Notifications

- **Storage:** a new table `notifications` with:
  - `id`, the recipient `person_id`, `kind`, `approval_request_id` (nullable, `ON DELETE SET NULL` not needed, since requests are never deleted);
  - `payload` (JSONB with the snapshot names: actor, assignee, role name, group identifier, permissions);
  - `created_at` and `read_at`.
- **Kinds and recipients:**
  - `approval-requested`: to every administrator (D1) except the requester and the assignee, when a request is created.
  - `approval-approved` and `approval-rejected`: to the requester (a person) when someone else decides. A withdrawal sends none.
  - `approval-expired` and `approval-cancelled`: to the requester (a person).
  - `privileged-change`: with the setting off, to every administrator except the actor, when a privileged change takes effect (D2).
- **Recipients:** the local system admin account is never a recipient. The payload is localized in the client from `kind` and the payload; the server stores no text.
- **Operations:**
  - `listOwnNotifications`: `GET /me/notifications`, for any logged-in person, with `unreadOnly` (default false) and a cursor. It returns the newest first, at most 50 per page, plus `unreadCount`. A system admin account or service account gets an empty list.
  - `markOwnNotificationsRead`: `POST /me/notifications/read` with `ids` (1–100; an empty array or 101 answers 400) or `all: true` (exactly one of them; both or neither answer 400). It marks only own notifications; foreign or unknown IDs are ignored, so the answer reveals nothing about other persons. The answer is 204.
  - Both carry `x-oea-authorization: {"access": "authenticated"}`, like the other `/me` operations; the scope "own" is enforced by the query on the `personId` of the principal, never by a parameter.
- **Retention:** a daily job deletes notifications older than 90 days. A notification of exactly 90 days is deleted; one of 89 days is kept.
- **Not audited:** reading notifications writes no audit event.

### D8 – Screens

- **SCR-071 "Approval requests"**, new, at `/admin/approval-requests`, in the admin menu for holders of `role:assign`:
  - the status filter (Pending by default, Approved, Rejected, Expired, Cancelled) and the kind filter, kept in the URL;
  - a table with the kind, the subject (person, group identifier with provider, or role with permissions), the role, the requester and the time, `expiresAt`, the SoD-3 warning and the reason;
  - "Approve" opens a confirmation with an optional comment;
  - "Reject" opens a dialog with the required reason (500 characters); for one's own request the button reads "Withdraw";
  - "Approve" is disabled with the hint "You requested this change" or "This change concerns you";
  - the messages for 403, 409 and the empty state "No pending requests.";
  - "Load more".
- **Notification bell** in the header for persons:
  - the unread count, polled every 60 s while the window is visible, and loaded at login;
  - a popover with the latest notifications localized, each linking to SCR-071, with "Mark all as read"; opening a notification marks it read;
  - "No notifications."
- **SCR-038 section "Four-eyes approval"** for `settings:manage`:
  - the switch, the field "Approval timeout (days)" (1–30) and "Save";
  - the 422 message "Four-eyes approval needs at least two administrators.";
  - when switching off with pending requests, a confirmation "N pending requests will be cancelled.";
  - the stale-version dialog with "Reload" (ADR-052);
  - the link to the manual.
- **SCR-039:**
  - the role list shows the pending permissions with the badge "Waiting for approval";
  - after a `202` of "New role", the notice "The role was created. Its administrative permissions wait for the approval of a second administrator."
- **Not part of this change:** assignments and mappings have no screen, so their `202` has no UI.

## Assumptions

- **Notification recipients:** "administrators" are persons holding `role:assign` (REQ-194 note), not all holders of a privileged role.
- **Approvals by the local system admin account:** the account cannot approve or reject the requests of others; it can request and withdraw its own (D4, D5; owner decision 2026-12-17).
- **IdP-derived holders:** the persons who hold `role:assign` through an IdP mapping in a live session count as administrators for D1 and D7. A holder without a live session is not known to the server until the next login.
- **Linked system admin account:** SoD-1 treats the local system admin account as the person it is linked to (`optionallyLinkedTo`). The link is not implemented yet; when it is, the linked person counts as the requester for D4 and D5.
- **SoD-3 at the approval:** a conflict that arose after the request is recorded, not blocking (D4), since SoD-3 flags and does not forbid.

## API Changes

| Operation | Change |
|---|---|
| `getPrivilegedChangeApproval`, `updatePrivilegedChangeApproval` | New, `settings:manage` (D1) |
| `listOwnNotifications`, `markOwnNotificationsRead` | New, authenticated person (D7) |
| `listApprovalRequests`, `approveApprovalRequest`, `rejectApprovalRequest` | Planned → implemented; statuses with `cancelled`; reject with a required reason in its own schema `ApprovalRejection`, `ApprovalDecision` stays optional for the approval (D4, D5) |
| `listRoleAssignments` | Status `pending` in the filter and in the default (D2) |
| `updateAuthorizationRole` (planned) | Its `202` description names the new setting instead of `privilegedAssignmentApproval` (D3) |
| `createRoleAssignment`, `createIdpGroupMapping`, `updateIdpGroupMapping`, `createAuthorizationRole` | `202` with `ApprovalRequest` (D2) |
| `ApprovalRequest`, `RoleAssignment`, `AuthorizationRole`, `IdpGroupMapping` | Fields of D2 |
| `SystemSettings` (planned) | `privilegedAssignmentApproval` removed (D1) |

## Risks / Trade-offs

- **A single remaining administrator:** pending requests cannot be approved and expire. Switching the setting off cancels them, which needs `settings:manage`. The same holds with exactly two administrators when one requests a privileged role for the other: nobody is eligible.
- **Stale confirmation count:** `pendingCount` of SCR-038 is read before the save; requests created meanwhile are cancelled too and counted in `cancelledCount`.
- **Polling the bell:** one cheap request per minute and person. It is acceptable at the planned scale and can move to server-sent events later.
- **Pending mapping updates:** the mapping keeps its old effect until approval. This is safe, since the old effect was already approved.

## Migration Plan

V72 adds the following:

- `approval_requests` with its indexes;
- `notifications` with an index on `(person_id, created_at DESC)` and a partial index for the unread ones;
- `system_settings.approval_timeout_days` (default 7, check 1–30) and `system_settings.privileged_change_approval_version` (default 1, check ≥ 1).

Grants go to `oea_app`: SELECT, INSERT and UPDATE on `approval_requests` (no DELETE, requests are never deleted); SELECT, INSERT, UPDATE and DELETE on `notifications` for the retention; and DELETE on `role_permissions` for rejected pending permissions (D5). Existing rows are approved or granted already and stay unchanged. The setting stays off.

## Implementation Notes

Recorded after the implementation:

- **Pending role:** assigning or mapping a role whose administrative permissions are pending answers 409 `role-approval-pending` (owner decision 2026-12-17), not 202 as task 2.3 first said.
- **`NotificationsRead.ids`:** no `minItems` in the contract; an empty list counts as absent and answers 400.
- **Blank rejection reason:** checked in the service, answers 400.
- **Mapping deactivation:** deactivating a mapping with a pending new-mapping request cancels the request; the mapping stays approved and inactive.
- **Runtime role and `role_permissions`:** `IdentitySchemaTests` now asserts that `oea_app` may delete pending rows only, since V72 grants the DELETE (Migration Plan).
- **Bell:** polls only for persons and while the page is visible; it is not shown for the local system admin account.
- **Timestamps:** request and retention instants are truncated to microseconds, matching the Postgres precision.
- **Business object:** task 4.3 names `role.md`, which is the EA business role; `authorization-role.md` was updated instead.
- **German terms:** "Genehmigung" in the UI and the German manual.

## Open Questions

None.
