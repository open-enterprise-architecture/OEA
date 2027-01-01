# Proposal

## Why

S21 change 4 ([sprint plan](../../../../docs/sprint-plan.md)), US-150 and REQ-194, priority *should*, issue [#392](https://github.com/open-enterprise-architecture/OEA/issues/392).

ADR-032 prevents self-administration (SoD-1), but it does not prevent two administrators from colluding. Regulated operators (SH-06, FINMA and DORA audits) must show that privileged access is granted under dual control. The data model has prepared this since V2, V3 and V9: the setting `privileged_assignment_approval`, `pending` assignments and the approval columns of role permissions and IdP group mappings. The contract plans `listApprovalRequests`, `approveApprovalRequest` and `rejectApprovalRequest`. Change `fe-feature-folders` removed the `202` answers of `createAuthorizationRole`, `createRoleAssignment`, `createIdpGroupMapping` and `updateIdpGroupMapping` until this change implements them (owner decision 2026-12-07).

OEA has no notification yet, but REQ-194 needs three: one to all administrators when the setting is off, one to the approvers of a new request, and one to the requester when a request expires.

On 2026-12-17 the owner decided:

- Notifications are in-app: a bell with the unread count in the header, and a list. E-mail may follow later.
- The approval timeout is configurable from 1 to 30 days, 7 days by default.
- Switching the setting off cancels the pending requests; they must be requested again.
- A new custom role with administrative permissions is created at once with its other permissions. Its administrative permissions wait together in one request.

Answering the check of the change on 2026-12-17, the owner decided:

- The local system admin account can request changes and withdraw its own requests, but it can neither approve nor reject the requests of others.
- A role whose administrative permissions wait for approval cannot be assigned or mapped until the request is decided.

## Traceability

| Artifact | Reference |
|---|---|
| User story | [US-150](../../../../requirements/user-stories/US-150-four-eyes-approval-privileged-assignment.md) AC1–AC6 |
| Requirement | [REQ-194](../../../../requirements/req/REQ-194-privileged-assignment-four-eyes-approval.md) AC1–AC11, [REQ-175](../../../../requirements/req/REQ-175-security-event-logging.md) |
| Use case | [UC-23](../../../../requirements/use-cases/UC-23-manage-roles-and-role-assignments.md) A7 |
| Business objects | [role](../../../../business-objects/role.md), [role-assignment](../../../../business-objects/role-assignment.md), [person](../../../../business-objects/person.md) |
| Sprint | S21, change 4 (after 3 `us-120-technology-diversity`) |
| Owner decisions | Q15, Q18 (2026-10-13); 2026-12-07 (`202` with US-150); 2026-12-17 (in-app notifications, timeout 1–30 days with default 7, cancellation when switched off, new role with pending administrative permissions) |
| Screens | SCR-071 (new: approval requests), SCR-038 (section "Four-eyes approval"), SCR-039 (pending permissions), the header (notification bell) |
| ADRs | [ADR-032](../../../../adrs/ADR-032-authorization-model.md) §3, §6, §7 (SoD-1, SoD-4, SoD-8), ADR-013 (spec-first), ADR-028, ADR-031, ADR-033 (audit), ADR-052 (optimistic locking) |
| Issue | [#392](https://github.com/open-enterprise-architecture/OEA/issues/392) |

### Realigned REQ and US details

- **REQ-194 and US-150 event names (`role.assignment-requested`, `-approved`, `-rejected`, `-expired`):** they apply to all three kinds of request, so they are named `approval.requested`, `approval.approved`, `approval.rejected`, `approval.expired` and `approval.cancelled`. The effect of an approval also writes its usual event, for example `role.assigned` with `approvalRequestId` (design D6).
- **REQ-194 AC4, US-150 AC4 "403 with reason `self-approval`":** 403 `urn:oea:problem:forbidden` with the problem property `reason` `self-approval`, like the existing SoD-1 answer, and the `authz.denied` reason `self-approval` (design D4).
- **REQ-194 AC11 "adds `visibility:configure` to `data-steward`":** `updateAuthorizationRole` is still planned. This change covers a new custom role with administrative permissions (owner decision 2026-12-17). When `updateAuthorizationRole` is implemented, it SHALL use the same request (design D3).
- **REQ-194 notes "notification channel not defined":** in-app (owner decision 2026-12-17, design D7).
- **REQ-194 notes "behavior when the setting is disabled again":** the pending requests are cancelled (owner decision 2026-12-17). The note proposed that they remain pending.
- **REQ-194 AC1, US-150 AC1 "all other administrators are notified":** the active persons who hold `role:assign`, except the actor (REQ-194 note, design D7).
- **US-150 AC3 "logged in with a second factor":** `role:assign` is administrative, so it is effective only in a session with a second factor (SoD-8). Without one the approver lacks the permission and gets 403 (design D4).

## What Changes

- **Setting (D1):** new operations `getPrivilegedChangeApproval` and `updatePrivilegedChangeApproval` at `/admin/settings/privileged-change-approval`, with `enabled` (default off), `timeoutDays` (1–30, default 7) and a version (ADR-052), behind `settings:manage`:
  - enabling with fewer than two active persons holding `role:assign` answers 422;
  - switching off cancels every pending request;
  - every change is audited with the old and the new value.

  `SystemSettings.privilegedAssignmentApproval` of the planned `getSystemSettings` is dropped in favor of this resource.
- **Requests (D2, D3):** with the setting on, these changes answer `202` with an `ApprovalRequest` and take no effect:
  - `createRoleAssignment` of a privileged role (kind `role-assignment`);
  - `createIdpGroupMapping` to a privileged role, and `updateIdpGroupMapping` that makes a mapping to a privileged role active or changes its group or its role (kind `idp-group-mapping`); deactivating or deleting a mapping with a pending request takes effect at once and cancels the request;
  - `createAuthorizationRole` with administrative permissions (kind `role-permission`). The role is created with its other permissions, and the request holds the administrative ones (`permissions`, replacing `permission`).

  Non-privileged changes and revocations take effect without approval.
- **Decisions (D4, D5):** `listApprovalRequests`, `approveApprovalRequest` and `rejectApprovalRequest` become implemented. `role:assign` is needed, and the approver must be neither the requester nor the assignee, nor in the mapped group, nor a holder of the role (403). The approval checks the rules again (409). Rejection needs a reason, and the requester can withdraw. A request expires at its timeout.
- **Audit (D6):** `approval.requested`, `approval.approved`, `approval.rejected`, `approval.expired`, `approval.cancelled` and `settings.privileged-change-approval-changed`, each at severity high.
- **Notifications (D7):** new operations `listOwnNotifications` and `markOwnNotificationsRead` at `/me/notifications`. They cover a request to its approvers, a decision or expiry to the requester, and, with the setting off, a privileged change to all administrators. Notifications are deleted after 90 days.
- **Screens (D8):**
  - new SCR-071 "Approval requests" at `/admin/approval-requests`;
  - the notification bell in the header;
  - the section "Four-eyes approval" on SCR-038;
  - pending permissions with the badge "Waiting for approval" on SCR-039, and the notice after a `202`.
- **Database:** V72 with the tables `approval_requests` and `notifications`, the setting `approval_timeout_days` with its version column, and DELETE on `role_permissions` for rejected pending permissions.
- **Docs:**
  - user manual en and de: roles and permissions, and the operator guide on when to enable;
  - audit event catalog, SCREENS.md, data model, and the role, role-assignment and person business objects;
  - REQ-194 and US-150 realigned; US-150 done.

## Capabilities

### New Capabilities

- `identity/four-eyes-approval`: the setting, the requests and their kinds, the decisions, the expiry and the screen SCR-071.
- `identity/notifications`: the in-app notifications and the bell.

### Modified Capabilities

- `identity/role-assignments`: a privileged assignment becomes a pending request while the setting is on (added requirement).
- `identity/authorization-roles`: the administrative permissions of a new role wait for approval (added requirement).
- `identity/access-administration`: a mapping to a privileged role waits for approval (added requirement).

## Impact

- **Contract:**
  - new: `getPrivilegedChangeApproval`, `updatePrivilegedChangeApproval`, `listOwnNotifications`, `markOwnNotificationsRead`;
  - planned to implemented: `listApprovalRequests`, `approveApprovalRequest`, `rejectApprovalRequest`;
  - `202` again on the four operations of #392;
  - `ApprovalRequest` gains `permissions`, `expiresAt` and the status `cancelled`;
  - `RoleAssignment.status` gains `pending` (also in the filter of `listRoleAssignments`), and the role gains `pendingPermissions`;
  - the reject body gets its own schema with a required reason.
- **Backend:** `app/access` (new `ApprovalRequests`, `PrivilegedChangeApproval`, `ApprovalExpiry`), a new `app/notification`, the stores in `core/access`, `PermissionResolver` and `IdpRoles` (pending rows never effective), V72.
- **Frontend:** `features/access` (SCR-071, the role dialog), `features/system` (SCR-038), a new `features/notification` (bell), and the i18n strings in de and en.
- **No change** to the SoD rules of ADR-032 or to revocation.
