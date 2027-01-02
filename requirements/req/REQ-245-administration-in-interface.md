---
id: REQ-245
title: Administration in the interface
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
    - ADR-033
supersedes: []
superseded_by: []
---

# REQ-245: Administration in the interface

## Statement

The system MUST offer a page in the client for every setting and every administrative action that the API offers to administrators.

## Rationale

Operators of small organizations administer OEA beside other work. A setting that needs a hand-written request is not found, or is set wrongly.

## Context

State on 2027-01-02:

| Area | Page |
|---|---|
| Metamodel, property visibility, override roles, roles, service accounts, approval requests, audit log | exists |
| System settings: diagram rendering, spell checking, four-eyes approval, versions of edited content, web portal | exists (SCR-038) |
| Persons: list and export | exists (SCR-075) |
| Persons: create, identities, passwords, second factors, status, link to an element | missing, [US-191](../user-stories/US-191-administer-persons.md) |
| Role assignments, IdP group mappings | missing, [US-192](../user-stories/US-192-assign-roles-in-interface.md) |
| Identity providers | missing, [US-193](../user-stories/US-193-configure-identity-providers.md) |
| Password rules, second factor, local administrator account, audit retention | missing, [US-194](../user-stories/US-194-configure-login-and-retention.md) |
| Languages | missing, [US-081](../user-stories/US-081-switch-language.md) (S32) |
| Webhooks | not implemented, S37 |

Settings of the configuration files and environment variables (database, keys, request and rate limits, session times) are read at the start and belong to whoever operates the server. Whether a page shows them read-only is an open question to the owner.

## Type-Specific Fields

### For type=functional

**Trigger**: an administrator opens the menu "Administration"

**Output / Behavior**: the menu shows the pages the permissions allow; rules, permissions and audit are those of the API

**Error cases**: missing permission 403; changed meanwhile 412 with the offer to reload

## Acceptance Criteria

**AC1** (Complete):

- Given: the implemented operations of the contract for administrators
- Then: each of them is used by a page, or is named with a reason in a list of exceptions that a test checks

**AC2** (Permission):

- When: a person holds only some administrative permissions
- Then: the menu and the pages show only what these permissions allow

**AC3** (Same rules):

- When: a change is made on a page
- Then: it is checked and audited as the same change through the API

## Verification Method

Automated tests of the pages; a test that compares the contract with the operations used by the client

## Traceability

- User Stories: [US-191](../user-stories/US-191-administer-persons.md), [US-192](../user-stories/US-192-assign-roles-in-interface.md), [US-193](../user-stories/US-193-configure-identity-providers.md), [US-194](../user-stories/US-194-configure-login-and-retention.md)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2027-01-02 | Lukas Mathis | Initial version (owner decision 2027-01-02) |
