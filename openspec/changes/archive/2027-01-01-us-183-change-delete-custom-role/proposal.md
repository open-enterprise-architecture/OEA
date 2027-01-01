# Proposal: US-183 Change and delete a custom authorization role

## Why

A custom role that was defined wrongly can be neither corrected nor removed: a permission granted too widely stays until every assignment is revoked, and outdated roles remain in every choice. The contract describes both operations as planned. First story of sprint S34.

## Business context

- Use cases: UC-23 A9
- User stories: US-183, completes US-143 AC3
- Requirements: REQ-240, REQ-157, REQ-194
- Business objects: Authorization Role
- ADRs: ADR-032 (SoD-1, SoD-2, SoD-4, SoD-5), ADR-033, ADR-052

Owner decision of 2027-01-01: the holders of a changed role are not informed; the audit log is sufficient.

## What Changes

- The page "Authorization roles" (SCR-039) offers "Edit" and "Delete" for custom roles
- A change applies to all holders within 60 s and is audited as `role.changed`, a deletion as `role.deleted`
- Built-in roles, roles the caller holds and roles that are still in use are protected; the page says what uses a role
- While four-eyes approval is on, added administrative permissions wait for a second administrator; until then the holders keep exactly what they had
- Roles are versioned: a write needs `If-Match`

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `identity/authorization-roles`: change and deletion of custom roles
- `identity/four-eyes-approval`: administrative permissions added to an existing role wait as well

## Out of scope

- Informing the holders of a role
- Restoring a deleted role; its ID stays taken
- The access review (UC-23 A8)

## Impact

- Contract: `updateAuthorizationRole`, `deleteAuthorizationRole` implemented; `AuthorizationRole.version`; `usage` moves from the role to the 409 of the deletion
- Backend: `app/access`, `core/access`, `app/security`; column `authorization_roles.version` in the initial schema
- Frontend: SCR-039
- Documentation: US-183, US-143, REQ-240, UC-23, Authorization Role, data model, audit event catalog, SCREENS.md, manual en/de
