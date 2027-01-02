# US-194: Configure Login Rules and Retention

**ID**: US-194
**Story Points**: 5 (estimate)
**Status**: accepted
**Sprint**: S30b

## Story

As Max – operator, I want to set the password rules, the second factor, the local administrator account and the retention of the audit log on a page, so that all rules of the instance are visible in one place.

## Reference

**Use Case**: [UC-03: Set Up Authentication Method](../use-cases/UC-03-set-up-authentication-method.md), [UC-23: Manage Roles and Role Assignments](../use-cases/UC-23-manage-roles-and-role-assignments.md)
**Persona**: [SH-06: Max – Operator](../../business-analysis/stakeholders/SH-06-max-operator-sme.md)
**Requirements**: [REQ-245: Administration in the interface](../req/REQ-245-administration-in-interface.md), [REQ-028](../req/REQ-028-password-policies.md), [REQ-020](../req/REQ-020-enforce-second-factor.md), [REQ-029](../req/REQ-029-role-based-2fa-exemption.md), [REQ-019](../req/REQ-019-disable-local-admin.md), [REQ-083](../req/REQ-083-audit-log-retention.md)

## Acceptance Criteria

**AC1** (Password rules):

- Given: Max holds `settings:manage`
- When: he changes length, character classes, expiry or history, or switches the password login of persons
- Then: the rules apply to the next password; the page shows the limits fixed in the program, and a value outside is rejected

**AC2** (Second factor):

- When: he makes the second factor mandatory or exempts roles
- Then: the page offers no role with administrative permissions as exemption

**AC3** (Local administrator account):

- Given: Max holds `auth-config:manage`
- When: he deactivates the local administrator account and confirms
- Then: it is deactivated only if another person administers the instance, and the page says so otherwise

**AC4** (Audit retention):

- When: he changes the retention of the audit log
- Then: an increase applies at once, a reduction after 30 days, which the page shows; less than 365 days is rejected, 365 days is accepted

**AC5** (Permission and conflict):

- When: a person lacks the permission, or somebody else changed the object meanwhile
- Then: the page shows no action, the API answers 403 or 412, and nothing changes

## Technical Notes

- API: `getPasswordPolicy`, `updatePasswordPolicy`, `getSecondFactorPolicy`, `updateSecondFactorPolicy`, `getSystemAdminAccount` and `deactivateSystemAdminAccount` are implemented; `getAuditRetention` and `setAuditRetention` are planned in the contract and belong to this story
- Screens: SCR-037 (login rules, local administrator account), SCR-038 (audit retention)

## Owner Decisions

- 2027-01-02: every setting of the administration gets a page; planned after the owner noticed that much of it is possible only through the API
- 2027-01-02: bounds set by the operator in the configuration (`oea.auth.password-policy.*`) are dropped; only the limits fixed in the program apply
