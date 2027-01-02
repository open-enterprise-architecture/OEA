# US-192: Assign Roles to Persons and IdP Groups

**ID**: US-192
**Story Points**: 5 (estimate)
**Status**: accepted
**Sprint**: S30b

## Story

As Max – operator, I want to assign roles to persons and to groups of the identity provider on a page, so that I see who may do what and can change it.

## Reference

**Use Case**: [UC-23: Manage Roles and Role Assignments](../use-cases/UC-23-manage-roles-and-role-assignments.md) (basic flow, A1, A3, A7)
**Persona**: [SH-06: Max – Operator](../../business-analysis/stakeholders/SH-06-max-operator-sme.md)
**Requirements**: [REQ-245: Administration in the interface](../req/REQ-245-administration-in-interface.md), [REQ-194](../req/REQ-194-privileged-assignment-four-eyes-approval.md)

## Acceptance Criteria

**AC1** (Roles of a person):

- Given: Max holds `role:assign`
- When: he opens a person
- Then: he sees the assignments with their source (direct or IdP group), period and who granted them

**AC2** (Assign and revoke):

- When: he assigns a role, optionally with an end, or revokes one
- Then: it takes effect, and the page shows it

**AC3** (IdP groups):

- When: he creates, changes or deletes the mapping of a group to a role
- Then: the mappings of every provider are listed with their state

**AC4** (Four-eyes approval):

- Given: four-eyes approval is on
- When: he assigns a privileged role
- Then: the page shows the request as "Waiting for approval"

**AC5** (Permission and conflict):

- When: a person lacks the permission, or somebody else changed the object meanwhile
- Then: the page shows no action, the API answers 403 or 412, and nothing changes

## Technical Notes

- API (implemented): `listRoleAssignments`, `createRoleAssignment`, `revokeRoleAssignment`, `listIdpGroupMappings`, `createIdpGroupMapping`, `updateIdpGroupMapping`, `deleteIdpGroupMapping`
- Screens: SCR-075 (roles of a person), SCR-039 (section "IdP groups")

## Owner Decisions

- 2027-01-02: every setting of the administration gets a page; planned after the owner noticed that much of it is possible only through the API
