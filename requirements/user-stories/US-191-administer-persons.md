# US-191: Administer Persons and Their Access

**ID**: US-191
**Story Points**: 8 (estimate)
**Status**: done
**Sprint**: S30b

## Story

As Max – operator, I want to create persons and manage their access on the page "Persons", so that I need no command line when somebody joins, loses a device or leaves.

## Reference

**Use Case**: [UC-23: Manage Roles and Role Assignments](../use-cases/UC-23-manage-roles-and-role-assignments.md) (A2)
**Persona**: [SH-06: Max – Operator](../../business-analysis/stakeholders/SH-06-max-operator-sme.md)
**Requirements**: [REQ-245: Administration in the interface](../req/REQ-245-administration-in-interface.md), [REQ-031](../req/REQ-031-password-reset-by-admin.md), [REQ-024](../req/REQ-024-initial-password-admin.md), [REQ-004](../req/REQ-004-reject-unknown-offboarded-person.md)

## Acceptance Criteria

**AC1** (Create):

- When: Max creates a person with name and e-mail address with `person:manage`
- Then: the person is in the list with the status "invited"

**AC2** (Identities):

- When: he binds an identity of a provider to the person, or removes one
- Then: the person can, or can no longer, log in with it

**AC3** (Password and second factors):

- When: he sets an initial password (generated or entered), resets the password or resets the second factors
- Then: the page says beforehand which sessions end, and shows a generated password once

**AC4** (Status):

- When: he changes the status to inactive or offboarded and confirms
- Then: the page says beforehand what ends, and the access ends at once

**AC5** (Link to an element):

- When: he links the account to a person element, or removes the link
- Then: the page shows the element

**AC6** (Permission and conflict):

- When: a person lacks the permission, or somebody else changed the object meanwhile
- Then: the page shows no action, the API answers 403 or 412, and nothing changes

## Technical Notes

- API (implemented): `createPerson`, `getPerson`, `changePersonStatus`, `setPersonEntityLink`, `listPersonIdentities`, `createPersonIdentity`, `deletePersonIdentity`, `setInitialPassword`, `resetPersonPassword`, `resetPersonSecondFactors`
- New: `getPersonAccess` (password, second factors, sessions, role assignments and element of a person) and `listPersonLinkCandidates` (elements an account can be linked to)
- Screens: SCR-075 (list, [US-185](US-185-export-personal-data.md)) with "New person", SCR-076 (page of a person)
- Change: `us-191-administer-persons`

## Owner Decisions

- 2027-01-02: every setting of the administration gets a page; planned after the owner noticed that much of it is possible only through the API
