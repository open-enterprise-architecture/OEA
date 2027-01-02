# US-193: Configure Identity Providers

**ID**: US-193
**Story Points**: 8 (estimate)
**Status**: accepted
**Sprint**: S30b

## Story

As Max – operator, I want to connect an identity provider on a page and test the connection, so that persons can log in with their company account without me editing requests by hand.

## Reference

**Use Case**: [UC-03: Set Up Authentication Method](../use-cases/UC-03-set-up-authentication-method.md), [UC-23: Manage Roles and Role Assignments](../use-cases/UC-23-manage-roles-and-role-assignments.md) (A1)
**Persona**: [SH-06: Max – Operator](../../business-analysis/stakeholders/SH-06-max-operator-sme.md)
**Requirements**: [REQ-245: Administration in the interface](../req/REQ-245-administration-in-interface.md), [REQ-001](../req/REQ-001-oidc-login-session.md)

## Acceptance Criteria

**AC1** (List and create):

- Given: Max holds `auth-config:manage`
- When: he enters name, issuer, client ID and secret
- Then: the provider is saved and offered at the login when it is active; the page shows the redirect address to register at the provider

**AC2** (Secret):

- When: he opens a provider again
- Then: the secret is not shown; an empty field keeps it

**AC3** (Test):

- When: he tests the connection
- Then: the page says whether the provider answers and what is wrong, and nothing changes

**AC4** (Delete):

- When: he deletes a provider
- Then: the page names beforehand how many persons and group mappings use it; the last way to log in as administrator cannot be removed

**AC5** (Permission and conflict):

- When: a person lacks the permission, or somebody else changed the object meanwhile
- Then: the page shows no action, the API answers 403 or 412, and nothing changes

## Technical Notes

- API: `listAuthProviders`, `createAuthProvider`, `getAuthProvider` and `updateAuthProvider` are implemented; `testAuthProvider` and `deleteAuthProvider` are planned in the contract and belong to this story
- Screen: SCR-037

## Owner Decisions

- 2027-01-02: every setting of the administration gets a page; planned after the owner noticed that much of it is possible only through the API
