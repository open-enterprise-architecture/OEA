---
id: REQ-240
title: Change and delete custom authorization roles
type: functional
priority: must
status: realized
version: 0.2.0
created: 2027-01-01
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-23
  business_objects:
    - authorization-role
    - person
  business_rules: []
  stakeholders:
    - SH-06
    - SH-03
  concept:
    - concept/70-platform/21-api-architecture.md
  adrs:
    - ADR-032
    - ADR-033
supersedes: []
superseded_by: []
---

# REQ-240: Change and delete custom authorization roles

## Statement

The system MUST let holders of `role:assign` change the name, description and permissions of a custom authorization role and delete a custom role that is no longer used. Built-in roles MUST NOT be changed or deleted, and nobody MUST change or delete a role they hold.

## Rationale

A custom role that was defined wrongly could be neither corrected nor removed; a permission granted too widely stays until every assignment is revoked.

## Context

Implemented by the OpenSpec change `us-183-change-delete-custom-role`. The rules follow from ADR-032 (SoD-1, SoD-2, SoD-4, SoD-5) and from this description. Creating a role was implemented before (REQ-157, [US-151](../user-stories/US-151-define-custom-authorization-role.md)).

## Type-Specific Fields

### For type=functional

**Trigger**: the page "Authorization roles" or the API

**Input**: the role with name, description, permissions and the mark for service accounts

**Output / Behavior**: the changed role; it applies to all holders within 60 s

**Error cases**: missing permission or a role the caller holds 403; unknown role 404; changed meanwhile 412; built-in role, role in use or permissions waiting for approval 409; unknown permission, SoD-2 violation or an administrative permission for service accounts 422

## Acceptance Criteria

**AC1** (Change):

- Given: Max holds `role:assign` but not the role `migration-support`
- When: he removes `entity:write` from it
- Then: its holders lose the permission within 60 s, and `role.changed` is audited

**AC2** (Own role):

- Given: Max holds the role himself
- When: he changes or deletes it
- Then: it is rejected with 403 and nothing changes

**AC3** (Separation of duties):

- When: Max adds `visibility:configure` to a role with `metamodel:write`
- Then: it is rejected with 422 and nothing changes

**AC4** (Service accounts):

- Given: a role is assigned to a service account or marked for it
- When: Max adds an administrative permission
- Then: it is rejected with 422 and nothing changes

**AC5** (Delete):

- Given: no assignment that has not ended, group mapping, property visibility, override list or exemption from the second factor names the role
- When: Max deletes it
- Then: it is no longer offered, its ID stays taken, and `role.deleted` is audited

**AC6** (Role in use):

- Given: one of these still names the role
- When: Max deletes it
- Then: it is rejected with 409, the answer says what uses the role, and nothing changes

**AC7** (Built-in role):

- When: Max changes or deletes the role `viewer`
- Then: it is rejected with 409 and nothing changes (SoD-5)

**AC8** (Four-eyes approval):

- Given: the approval of privileged changes is switched on (REQ-194)
- When: Max adds an administrative permission to a role
- Then: the addition has no effect until a second person approves it; the holders keep what they had, and the role is neither changed nor deleted until the decision

**AC9** (Limits):

- Then: a name of 1 to 100 characters, a description of at most 1000 and at most 50 permissions are accepted, anything beyond is rejected with 400

## Verification Method

- [x] Method: test (automated)
- [ ] Test setup: integration tests of both operations with every place that names a role; component tests of the page
- [ ] Pass criterion: all acceptance criteria green
- [ ] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-157 (permission model), REQ-194 (four-eyes approval)
- **Downstream effects**: REQ-161 (visibility configuration)

## Risks of Non-Fulfillment

- Excessive permissions cannot be withdrawn in one place (high)

## Trade-offs

- A role in use must be released everywhere before it can be deleted

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2027-01-01 | requirements-engineer | Initial draft (owner decision 2027-01-01, sprint S34) |
| 0.2.0 | 2027-01-01 | Change us-183-change-delete-custom-role | Implemented; uses of a role, waiting permissions, 409 for built-in roles and limits stated; business object corrected |
