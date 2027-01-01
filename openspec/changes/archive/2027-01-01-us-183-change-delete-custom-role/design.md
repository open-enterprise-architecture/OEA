# Design: US-183 Change and delete a custom authorization role

## Context

`AuthorizationRoles.create` checks SoD-2 and SoD-4 and, while four-eyes approval is on, stores administrative permissions as pending with one request. `authorization_roles` has the columns of a soft delete, but no version. `PermissionResolver` caches permissions for at most 60 s. OEA is in operation nowhere: the schema is changed in `V1__schema.sql`.

## Decisions

### D1: Operations and order of the checks

`PUT /admin/roles/{roleId}` replaces name, description, permissions and `assignableToServiceAccounts`; `DELETE` removes the role. Both need `role:assign` and `If-Match` (ADR-052 has no exception), so the role gets a `version`, which every change of its stored definition raises, the decision on pending permissions included. `GET` and `PUT` answer with `ETag`.

Order: 400, 404 (unknown or deleted), 403 (role held by the caller), 412, 409, 422.

| Rule | Answer |
|---|---|
| Role held by the caller (SoD-1), for a change and a deletion | 403, `authz.denied` with the reason `self-administration` |
| Built-in role (SoD-5) | 409 `conflict` |
| Administrative permissions of the role wait for approval | 409 `role-approval-pending` |
| Deletion of a role in use (D3) | 409 `role-in-use` with `usage` |
| Unknown permission, SoD-2, administrative permission for a role exempt from the second factor | 422 `permissions` |
| Administrative permission in a role assignable to service accounts (SoD-4); mark removed while a service account holds the role | 422 `assignableToServiceAccounts` |

A caller holds a role through any current grant, effective or not, and through a granted assignment that has not begun yet.

US-143 AC3 named 422 for a built-in role; 409 is used, as in the contract: the request is well-formed and conflicts with the state of the role.

### D2: Effect of a change

- A request that changes nothing answers 200 and writes nothing: no version, no event.
- Removed permissions and added non-administrative permissions apply at once; `PermissionResolver.evictAll` empties the cache of the instance, other instances follow within 60 s. Sessions are not revoked.
- A role that becomes privileged is effective only in sessions with a second factor (SoD-8), as at an assignment.
- While four-eyes approval is on, added administrative permissions are stored as pending with one request of kind `role-permission` (202); everything else of the request applies at once. The holders keep what they had: a pending permission must not make the role privileged for the evaluation, otherwise holders without a second factor would lose the whole role before anybody decided. `PermissionResolver` therefore counts approved permissions only; the display and the rules of assignments keep counting pending ones.
- While permissions wait, the role is neither changed nor deleted: the requester withdraws the request first. This avoids a further cancel cause and a request whose role changes under the approver.
- With the approval off, added administrative permissions notify the administrators (`privileged-change`), as at the creation.

### D3: What keeps a role from being deleted

| Use | Counted |
|---|---|
| Persons, service accounts | assignments granted and not ended (also future ones) or pending |
| Group mappings | not deleted, active or not, and pending changes that propose the role |
| Properties | not retired, with the role as read or write role |
| Override list | member or not |
| Exemption from the second factor | member or not |

`usage` names each of them (`persons`, `serviceAccounts`, `idpGroupMappings`, `properties`, `overrideList`, `secondFactorExemption`). It is sent with the 409 only; `AuthorizationRole.usage` was never filled and is removed. Entries of the history visibility do not keep a role: without holders they have no effect, and they are deleted with the role. Retired properties cannot be edited and would block a role for good.

The deletion is soft (`deleted_at`): ended assignments and audit events keep the name. The ID stays taken.

### D4: Concurrent writes

A role could be assigned while it is deleted. Change and deletion lock the role row exclusively with the version check; whoever refers to a role (assignment, group mapping, approval, property visibility, override list) reads it as live with a row lock first. The exemption list is an array of the settings row: a change and a deletion read it after the shared lock of the setting, which the policy takes exclusively.

### D5: Audit

`role.changed`: `old` and `new` with the changed ones of `name`, `permissions` (the approved ones) and `assignableToServiceAccounts`, `descriptionChanged`, `pendingPermissions` if any, `privileged`. `role.deleted`: `name`, `permissions`. Both `high` if the role is or was privileged, otherwise `info`.

### D6: Page

Rows of custom roles get "Edit" and "Delete"; built-in ones neither. The dialog of "New role" serves both, without the ID when editing. The deletion asks first. A rejection is shown in the open dialog: what uses the role, own role, waiting approval, changed meanwhile (`StaleVersionNotice`).

## Assumptions

- SoD-3 (a person combines metamodel and visibility administration through several roles) is flagged at the assignment (`sodConflict`). A change of a role does not recompute the flag of existing assignments; `role.changed` shows the added permission.
- Removing `role:assign` from a custom role may leave fewer than two administrators while four-eyes approval is on, as revoking an assignment may today. The way to `system-admin` (SoD-7) is not affected, because that role is built-in.

## Risks

- A removed permission acts on other instances only after up to 60 s: accepted, REQ-240 AC1.
