# Tasks

## 1. Contract

- [x] 1.1 `api/openapi.yaml` (design D1, D2, D4, D5, D7, "API Changes"):
  - **new operations:**
    - `getPrivilegedChangeApproval` and `updatePrivilegedChangeApproval` (`/admin/settings/privileged-change-approval`): `settings:manage`, `ETag`, `If-Match` with 428 and 412, and 422 `approval-needs-two-administrators`;
    - `listOwnNotifications` (`GET /me/notifications`) and `markOwnNotificationsRead` (`POST /me/notifications/read`), with `x-oea-authorization: {"access": "authenticated"}` like the other `/me` operations.
  - **implemented:** `listApprovalRequests`, `approveApprovalRequest` and `rejectApprovalRequest` lose `x-oea-status: planned` and `501`; their status enums gain `cancelled`. The reject body is the new schema `ApprovalRejection` with a required `reason` (`minLength: 1`, `maxLength: 500`); `ApprovalDecision` stays optional for the approval. The descriptions name the 403 reasons `self-approval` and `approver-not-person` (`urn:oea:problem:forbidden`) and the 409 `approval-no-longer-valid` and `last-admin-path`.
  - **`listRoleAssignments`:** the status filter gains `pending`, and the default becomes `pending,scheduled,active`.
  - **`updateAuthorizationRole`** (planned): its `202` description names the new setting instead of `privilegedAssignmentApproval`.
  - **`202` with `ApprovalRequest`** on `createRoleAssignment`, `createAuthorizationRole`, `createIdpGroupMapping` and `updateIdpGroupMapping`. Their descriptions replace the US-150 notes.
  - **schemas:**
    - `ApprovalRequest`: `permissions`, `expiresAt`, `proposedMapping`, status `cancelled`; `permission` dropped;
    - `RoleAssignment`: status `pending`, `approvalRequestId`;
    - `AuthorizationRole`: `pendingPermissions`;
    - `IdpGroupMapping`: `approvalStatus`, `approvalRequestId`;
    - new `PrivilegedChangeApproval` (`enabled`, `timeoutDays` 1–30, `pendingCount` read-only), `Notification`, `NotificationPage` (`maxItems: 50`, `unreadCount`, `nextCursor`), `NotificationsRead` (`ids` `minItems: 1`, `maxItems: 100`, or `all`);
    - `SystemSettings.privilegedAssignmentApproval` removed.
  - New problem types `approval-needs-two-administrators`, `approval-no-longer-valid` and `role-approval-pending` (409 on `createRoleAssignment`, `createIdpGroupMapping`, `updateIdpGroupMapping` and the service account role operations).

  Verification:
  - Redocly lint passes.
  - `python3 scripts/check_openapi_conventions.py` with its test passes.
  - `python3 scripts/check_openapi_authorization.py` and `python3 scripts/test_check_openapi_authorization.py` pass, with the updated summary counts.
  - The backend models and `frontend/src/shared/api/generated/schema.d.ts` are regenerated and compile.

## 2. Backend

- [x] 2.1 V72 (design "Migration Plan"): `approval_requests` (D2, with partial unique indexes for one pending request per target), `notifications` (D7), `system_settings.approval_timeout_days` (default 7, check 1–30) and `system_settings.privileged_change_approval_version` with `RowVersions.Row.PRIVILEGED_CHANGE_APPROVAL`. Grants as in the design, including DELETE on `role_permissions`.

  Verification:
  - Flyway migrates an empty database and the database of the previous version.
  - The checks accept `approval_timeout_days` 1 and 30 and reject 0 and 31.
  - `oea_app` cannot delete from `approval_requests` (database-roles test).

- [x] 2.2 Setting (D1): `PrivilegedChangeApproval` in `app/access`, with the controller methods. It covers the version, the rule of two administrators (persons with `role:assign` locally or through an IdP-derived role of a live session), the cancellation when switching off, and the audit.

  Verification, in `PrivilegedChangeApprovalTests`:
  - default off and 7;
  - `timeoutDays` 1 and 30 accepted, 0 and 31 rejected with 400, missing field 400;
  - enabling with 1 administrator (plus the system admin account and a service account holding no privileged role) is 422 and unchanged; with 2 it succeeds;
  - one administrator through an IdP-derived role in a live session counts;
  - switching off cancels 2 pending requests of different kinds, treats their target rows as a rejection, writes `approval.cancelled` and notifications, and sets `cancelledCount` 2;
  - a change of D2 waits for a concurrent switch-off (settings row locked) and then takes effect without a request;
  - a PUT without a change keeps the version and writes no event;
  - 428 without `If-Match` and 412 for a stale version;
  - 403 without `settings:manage`;
  - the event has the target `settings`, `privileged-change-approval` and carries `old` and `new`.

- [x] 2.3 Requests (D2): `ApprovalRequests` in `app/access`, with the stores in `core/access` and the hooks in `RoleAssignments.create`, `AuthorizationRoles.create` and `IdpGroupMappings.create`/`update`/`delete`. `PermissionResolver`, `IdpRoles` and `AdministrationPaths` ignore pending and rejected rows (`SessionStore.effectiveDerivedRoles` gains the approval filter), and `AccessCatalog` counts pending administrative permissions as privileged (D2). The changes of D2 read the setting with `FOR SHARE`.

  Verification, in `ApprovalRequestTests`, parameterized over the kinds where one rule applies to all:
  - with the setting on:
    - a privileged assignment, a mapping to a privileged role and a role with an administrative permission answer 202 with the request and have no effect: 403 on the permission, and no derived role at login;
    - `viewer` and a non-privileged mapping answer 201;
    - an assignment or a mapping of a role whose administrative permissions are pending answers 409 `role-approval-pending` and changes nothing (D2);
  - existing checks keep their answers with the setting on: SoD-1 (403), SoD-4 (422), SoD-3 without acknowledgement (409), SoD-2 (422), a duplicate (409), and the second factor of the setup phase;
  - a second request for the same target answers 409, also for two concurrent requests (unique index, never 500);
  - a mapping update:
    - widening (inactive to active, a group change, a role change to privileged) answers 202 and keeps the old effect;
    - a deactivation or a change to a non-privileged role answers 200;
    - a further update while pending answers 409;
    - a deactivation and a deletion of a mapping with a pending request (new or update) take effect at once and cancel the request with the cause `mapping-changed` or `mapping-deleted`;
    - `lastMatchedAt` is kept until the approval;
    - the version is raised, so the old version answers 412;
  - a revocation of a privileged assignment takes effect at once; a revocation of a pending assignment answers 409;
  - with the setting off, the same changes take effect (201/200) and notify (2.6);
  - `approval.requested` carries its details, and no `role.assigned` is written for a pending assignment;
  - while a `role-permission` request is pending, assigning the role (to a person and to a service account) and creating or updating a mapping to it answer 409 `role-approval-pending` and store nothing; after the approval, the rejection, the expiry and the cancellation the role is assignable again;
  - `listRoleAssignments` shows `pending` with `approvalRequestId` by default and never a `rejected` row, and the role shows `pendingPermissions`;
  - `SessionStore.effectiveDerivedRoles` ignores a mapping that is not approved.

- [x] 2.4 Decisions (D4, D5): approve and reject in `ApprovalRequests`, the eligibility checks, the rule checks again, and the conditional update.

  Verification, in `ApprovalDecisionTests`:
  - the approval of each kind applies the effect, records `approvedBy` and writes `approval.approved` plus the effect event with `approvalRequestId`;
  - the assignment is effective at the next request after the cache eviction, and a future `validFrom` is kept;
  - 403 `forbidden` with the reason `self-approval` and `authz.denied` reason `self-approval` for the requester, the assignee, a member of the mapped group (current and proposed) and a holder of the role (local and IdP-derived); the request stays pending;
  - 403 `approver-not-person` with `authz.denied` for the local system admin account, which can still withdraw its own request; a service account gets the 403 of the missing permission;
  - 409 for an approved, rejected, expired or cancelled request, and for a request past `expiresAt`, which becomes `expired`;
  - 409 `approval-no-longer-valid` when the assignee is offboarded, the role is deleted, the role is no longer privileged, the assignment exists meanwhile or `validTo` has passed; the request stays pending;
  - 409 `last-admin-path` when the approved update would take the last usable mapping off `system-admin`; the request stays pending;
  - a SoD-3 conflict that arose after the request is recorded as `sodConflict` in `approval.approved` and `role.assigned`, and the approval succeeds;
  - the approved assignment has `grantedAt` the approval time and `grantedBy` the requester;
  - two concurrent approvals: one 200, one 409, one assignment;
  - an approval reason of 500 characters is accepted, 501 is 400;
  - the rejection reason: 1 and 500 characters accepted, empty, blank and 501 characters answer 400;
  - the requester withdraws, with `withdrawn` true; the assignee (not requester) gets 403;
  - a rejection deletes the pending permissions, rejects the assignment, rejects and soft-deletes a pending new mapping (the same mapping can be requested again), and a pending mapping update keeps the mapping unchanged;
  - an approval and a rejection at the same time: one 200, one 409;
  - 404 for an unknown request;
  - 403 without `role:assign`;
  - listing by status (pending by default) and kind, newest first, paged; `pageSize` 1 and 200 accepted, 0 and 201 answer 400; an unknown status or kind answers 400.

- [x] 2.5 Expiry (D5): `ApprovalExpiry` (scheduled every minute, injected `Clock`).

  Verification, with a controlled clock:
  - a request at `expiresAt` minus 1 ms can still be approved, and at `expiresAt` it is expired by the job and by a decision;
  - `approval.expired` with the source `Job` and the actor `system`, and the notification to the requester;
  - an approval and the job at the same time: the request is either approved or expired, never both;
  - a changed timeout leaves existing requests unchanged;
  - the job leaves decided requests unchanged.

- [x] 2.6 Notifications (D7): `app/notification` with the store, the operations, the recipients and the daily retention job.

  Verification, in `NotificationTests`:
  - recipients for each kind (approvers without requester and assignee; requester for a decision by someone else, expiry and cancellation; none for a withdrawal; administrators without the actor when the setting is off);
  - the system admin account never receives one;
  - only own notifications are listed, newest first;
  - 50 per page with a cursor (50 notifications on one page, 51 on two);
  - `unreadOnly` and `unreadCount`;
  - marking 1 and 100 IDs succeeds, 0 and 101 answer 400, and `ids` together with `all` or neither answers 400; foreign IDs stay unread and the answer is 204 as for own ones;
  - `all` marks every own one;
  - retention: 90 days deleted, 89 days kept;
  - a system admin account gets an empty list.

- [x] 2.7 Cucumber (`features/identity/four-eyes-approval.feature`, `notifications.feature`): the scenarios of `identity/four-eyes-approval`, `identity/notifications` and the added requirements of `role-assignments`, `authorization-roles` and `access-administration`, with a controlled clock for the expiry.

## 3. Frontend

- [x] 3.1 API modules (`features/access/api/approvals.ts`, `features/notification/api/notifications.ts`, `features/system/api/` for the setting): typed calls; `202` handled in `roles.ts`.

  Verification: unit tests for each call, the 202 branch and the error mapping (403, 409, 412, 422).

- [x] 3.2 SCR-071 (`features/access/pages/ApprovalRequestsPage.vue`, route `/admin/approval-requests`, admin menu for `role:assign`), D8.

  Verification, in the page spec:
  - filters in the URL;
  - the table per kind;
  - approve with confirmation (the comment: 500 characters accepted, 501 not possible) and the notice "Approved", and reject with a required reason (500 characters accepted, 501 not possible, and empty or blank disables "Reject");
  - "Withdraw" for one's own request;
  - "Approve" disabled with both hints;
  - the 403 and 409 messages;
  - the empty state and "Load more";
  - hidden without `role:assign`.

- [x] 3.3 Notification bell (`features/notification/components/NotificationBell.vue` in `AppHeader.vue`), D8.

  Verification:
  - the count, and polling every 60 s only while visible (fake timers);
  - the localized texts per kind;
  - the link to SCR-071;
  - "Mark all as read";
  - opening marks one read;
  - the empty state;
  - not shown for the system admin account.

- [x] 3.4 SCR-038 section "Four-eyes approval" (`features/system`), D8.

  Verification:
  - load and save;
  - timeout 1 and 30 accepted, 0 and 31 not saved;
  - the 422 message;
  - the confirmation with the pending count when switching off, and none without pending requests;
  - the stale-version dialog.

- [x] 3.5 SCR-039: the badge "Waiting for approval" and the notice after a `202` in `RoleCreateDialog.vue`.

  Verification: page and dialog specs for the 201 and 202 branches.

- [x] 3.6 i18n de and en for all new texts. Stories:
  - new `SCR-071-approval-requests.stories.ts` (Pending, Own request, Empty, Rejected filter);
  - SCR-038 with the new section;
  - SCR-039 with a pending permission;
  - the header with the bell.

  Verification: type check, unit tests and the Storybook build pass. Story tests run in CI (a11y: heading order, contrast with `text-toned`, accessible names containing the visible text).

## 4. Documentation

- [x] 4.1 `docs/screens/SCREENS.md`: SCR-071 (implemented), SCR-038 and SCR-039 extended, the header bell; `python3 scripts/check_screens.py` passes.
- [x] 4.2 `docs/audit-event-catalog.md`: the events of D6, `role.permissions-approved`, `role.assigned` and `idp-mapping.*` with `approvalRequestId` and `approvedBy`, `role.created` with `pendingPermissions`, and the `authz.denied` reasons `self-approval` and `approver-not-person`.
- [x] 4.3 `docs/data-model.puml` and `business-objects/role.md`, `role-assignment.md` and `person.md`: the approval request, the notification and the timeout.
- [x] 4.4 User manual en and de:
  - *Roles and permissions*: four-eyes approval, requests, approve, reject, withdraw and expiry;
  - the operator guide: when to enable and what switching off does;
  - the notifications.

  `python3 scripts/check_manual.py` passes.
- [x] 4.5 REQ-194 and US-150: realignment notes of the proposal, a version bump, and US-150 `done`. `python3 scripts/generate_traceability.py` is run.

## 5. Checks

- [x] 5.1 The checks of AGENTS.md "Before Pushing":
  - `./mvnw verify`, frontend type check and unit tests, Storybook build;
  - openspec `--strict`, markdownlint, link check, traceability, licences, agent config.
