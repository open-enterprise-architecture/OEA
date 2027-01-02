---
id: REQ-246
title: Server settings in the interface
type: functional
priority: must
status: accepted
version: 0.1.0
created: 2027-01-02
last_updated: 2027-01-02
author: requirements-engineer
references:
  use_cases:
    - UC-03
    - UC-23
  business_objects:
    - person
  business_rules: []
  stakeholders:
    - SH-06
  concept:
    - concept/70-platform/21-api-architecture.md
  adrs:
    - ADR-032
    - ADR-036
supersedes: []
superseded_by: []
---

# REQ-246: Server settings in the interface

## Statement

The system MUST let a holder of `settings:manage` change every setting of the server on a page, except the settings that stay on the server for a stated reason.

## Rationale

Whoever runs OEA in a small organization should not have to edit configuration files and restart the server to change a limit or a session duration (owner decision 2027-01-02).

## Context

| Area | Settings |
|---|---|
| Session and login | idle and absolute session duration, password login of persons, passkeys, maximum validity of the secrets of service accounts, enforced second factor |
| Limits | requests and exports per minute, request size, import size, entities per batch, time limits of queries |
| Collaboration | live updates, joint editing and presence: on or off, maximum participants and connections |
| Network | public address, allowed origins (CORS), trusted proxies |
| Audit | interval of the checkpoints, suppression of repeated events |
| Renderers | PlantUML server, Draw.io editor and LanguageTool (exist, SCR-038); Mermaid: on or off, color scheme, maximum size |

These settings stay on the server:

| Setting | Reason |
|---|---|
| Access to the database | needed before the settings can be read |
| Master key (KEK) | must not be stored beside the data it protects (ADR-036) |
| File paths and values of the start (migration, bootstrap, auditor access, directory of the portal) | read once at the start and bound to the machine |

The Mermaid library stays the bundled one. A library loaded from another address would run with the rights of the person who looks at the diagram.

The limits an operator sets in the configuration today as a lower or upper bound (for example `oea.auth.password-policy.*`) are dropped. Only the limits fixed in the program apply.

## Type-Specific Fields

### For type=functional

**Trigger**: an administrator opens "System settings"

**Output / Behavior**: the page shows every setting with its range and its default; a saved value applies without a restart

**Error cases**: value outside its range 422; missing permission 403; changed meanwhile 412; a value that would lock out the administrator is rejected

## Acceptance Criteria

**AC1** (Without a restart):

- When: an administrator saves a setting within its range
- Then: it applies without a restart on every backend instance, and the change is audited with the old and the new value

**AC2** (Range):

- When: a value is the last valid one, or the first invalid one
- Then: the first is saved; the second is rejected with 422, and nothing changes

**AC3** (No lock-out):

- When: a change of the public address, the allowed origins, the trusted proxies or the login would end the access of the administrator who makes it
- Then: it is rejected before it is saved, with the reason

**AC4** (Way back):

- When: a setting locks everybody out nevertheless
- Then: it can be reset to its default on the server without the interface

**AC5** (What stays on the server):

- Then: the page names these settings with the reason and shows no value of them

## Verification Method

Automated tests per setting with both sides of its range; a test that every property of the configuration is either a setting of the page or in the list of exceptions

## Traceability

- User Stories: [US-195](../user-stories/US-195-configure-server.md)
- Related: [REQ-245: Administration in the interface](REQ-245-administration-in-interface.md)
- Test Cases: pending

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2027-01-02 | requirements-engineer | Initial version (owner decision 2027-01-02) |
