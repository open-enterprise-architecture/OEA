# US-183: Change and Delete a Custom Authorization Role

**ID**: US-183
**Story Points**: 5
**Status**: done
**Sprint**: S34

## Story

As Max – Operator, I want to correct a custom authorization role or delete one that is no longer used, so that excessive permissions are withdrawn in one place and outdated roles are not assigned by mistake.

## Reference

**Use Case**: [UC-23: Manage Roles and Role Assignments](../use-cases/UC-23-manage-roles-and-role-assignments.md) (A9)
**Persona**: [SH-06: Max – Operator](../../business-analysis/stakeholders/SH-06-max-operator-sme.md)
**Requirements**: [REQ-240: Change and delete custom authorization roles](../req/REQ-240-change-delete-custom-role.md), [REQ-157: Permission model](../req/REQ-157-permission-model.md), [REQ-194: Four-eyes approval](../req/REQ-194-privileged-assignment-four-eyes-approval.md)

## Acceptance Criteria

**AC1** (Change):

- Given: Max holds `role:assign` but not the role `migration-support`
- When: he changes its name or permissions on the page "Authorization roles"
- Then: the role is changed for all its holders within 60 s, and `role.changed` is audited

**AC2** (Delete):

- Given: nothing names the role any more
- When: Max deletes it and confirms
- Then: it is missing in the list and in every choice of roles, and `role.deleted` is audited

**AC3** (Role in use):

- Given: a person, a service account, a group mapping, a property visibility, the override list or the exemption from the second factor names the role
- When: Max deletes it
- Then: it is rejected with 409, the page says what still uses the role, and nothing changes

**AC4** (Own role):

- Given: Max holds the role himself
- When: he changes or deletes it
- Then: it is rejected with 403 and nothing changes

**AC5** (Built-in role):

- When: a built-in role is changed or deleted
- Then: it is rejected with 409 and nothing changes; the page offers neither action

**AC6** (Invalid):

- When: an unknown permission, `metamodel:write` together with `visibility:configure`, or an administrative permission for a role of service accounts is saved
- Then: it is rejected with 422 and nothing changes

**AC7** (Four-eyes approval):

- Given: the approval is switched on
- When: Max adds an administrative permission
- Then: it has no effect until a second person approves it, and the holders keep what the role granted before

**AC8** (Without permission):

- When: Kurt without `role:assign` changes or deletes a role
- Then: it is rejected with 403

**AC9** (Limits):

- Then: a name of 100 characters and 50 permissions are accepted, 101 and 51 are rejected

## Technical Notes

- API endpoints: `updateAuthorizationRole`, `deleteAuthorizationRole`, both with `If-Match`; screen SCR-039
- A built-in role answers 409; US-143 AC3 named 422 and is aligned
- The ID of a deleted role stays taken
- While administrative permissions wait for approval, the role is neither changed nor deleted
- The change completes [US-143](US-143-seed-permission-catalog-built-in-roles.md) AC3 (built-in roles immutable)

## Owner Decisions

- 2027-01-01: the holders of a changed role are not informed; the audit log is sufficient

## Implementation

- Implemented by: OpenSpec change `us-183-change-delete-custom-role`
- Verification status: verified

## Definition of Done

- [x] AC1–AC9 fulfilled
- [x] Tests written (unit, integration, component)
- [x] Manual updated in English and German
- [x] Entered in the traceability matrix

## Dependencies

- Waiting for: US-151, US-150 (both done)

## Notes

- 2027-01-01: created for S34 (owner decision); changing and deleting custom roles was left out of US-151
