# US-195: Configure the Server in the Interface

**ID**: US-195
**Story Points**: 13 (estimate)
**Status**: accepted
**Sprint**: S30b

## Story

As Max – operator, I want to change the settings of the server on the page "System settings", so that I need neither a configuration file nor a restart.

## Reference

**Use Case**: [UC-23: Manage Roles and Role Assignments](../use-cases/UC-23-manage-roles-and-role-assignments.md), [UC-03: Set Up Authentication Method](../use-cases/UC-03-set-up-authentication-method.md)
**Persona**: [SH-06: Max – Operator](../../business-analysis/stakeholders/SH-06-max-operator-sme.md)
**Requirements**: [REQ-246: Server settings in the interface](../req/REQ-246-server-settings-in-interface.md), [REQ-245](../req/REQ-245-administration-in-interface.md), [REQ-165](../req/REQ-165-session-timeouts-token-storage.md), [REQ-186](../req/REQ-186-rate-limits-resource-quotas.md)

## Acceptance Criteria

**AC1** (Change a setting):

- Given: Max holds `settings:manage`
- When: he changes a session duration, a limit, or a setting of the collaboration, the network, the audit log or Mermaid, and saves
- Then: it applies without a restart, and the change is in the audit log with the old and the new value

**AC2** (Range):

- When: he enters a value outside the range of the setting
- Then: the page names the range and nothing is saved; the last valid value is accepted

**AC3** (No lock-out):

- When: a change of the network or of the login would end his own access
- Then: it is rejected before it is saved, with the reason

**AC4** (Way back):

- When: nobody can log in any more because of a setting
- Then: whoever operates the server resets it to the default there

**AC5** (What stays on the server):

- Then: the page explains that the access to the database, the master key and the values of the start are set on the server, and why; it shows none of these values

**AC6** (Permission and conflict):

- When: a person lacks the permission, or somebody else changed the settings meanwhile
- Then: the page shows no action, the API answers 403 or 412, and nothing changes

## Technical Notes

- The settings and the exceptions are listed in REQ-246
- The operations `getSystemSettings` and `updateSystemSettings` are planned in the contract
- PlantUML server, Draw.io editor and LanguageTool are already on the page
- Settings read from the database instead of the configuration need an ADR
- Screen: SCR-038

## Owner Decisions

- 2027-01-02: every setting of the server can be changed in the interface, including the external renderers; access to the database, master key and values of the start stay on the server
- 2027-01-02: the bundled Mermaid library stays; settings are on or off, color scheme and maximum size
- 2027-01-02: bounds set by the operator in the configuration are dropped; the limits fixed in the program apply
