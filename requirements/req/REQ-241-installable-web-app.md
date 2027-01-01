---
id: REQ-241
title: Installable web app
type: functional
priority: should
status: proposed
version: 0.1.0
created: 2027-01-01
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-24
  business_objects: []
  business_rules: []
  stakeholders:
    - SH-03
    - SH-04
  concept:
    - concept/70-platform/21-api-architecture.md
  adrs:
    - ADR-054
    - ADR-047
supersedes:
  - REQ-181
superseded_by: []
---

# REQ-241: Installable Web App

## Statement

The system SHOULD be installable from the browser as an application with its own window and icon, and SHOULD start without a connection. The files of the client MUST be kept on the device for this; responses of the API MUST NOT be kept with them. After an update of the server, the client MUST use the new version without losing unsaved input.

## Rationale

Architects work in trains and on site with customers. OEA already keeps editing when the connection drops, but a reload or a restart without a connection shows an error page of the browser.

## Context

Owner decision of 2027-01-01 ([ADR-054](../../adrs/ADR-054-installable-web-app.md)): an installable web app instead of an Electron client. Editing and keeping changes while offline are implemented (US-164, US-169, US-179). What a person can see and edit after a start without a connection is a business question to be answered before the implementation (S35): session and key of the kept changes come from the server.

## Type-Specific Fields

### For type=functional

**Trigger**: the person installs OEA with the function of the browser, or opens it without a connection

**Output / Behavior**: OEA opens in its own window; without a connection it opens with the notice that there is none

**Error cases**: a browser without support for the installation shows OEA as a page, with all functions except the start from an icon

## Acceptance Criteria

**AC1** (Installation):

- Given: a browser that supports the installation of web apps
- When: a person installs OEA
- Then: it opens in its own window, with name and icon

**AC2** (Start without a connection):

- Given: a person has opened OEA on this device before
- When: they open it without a connection
- Then: OEA starts, says that there is no connection, and continues by itself when the connection returns

**AC3** (No content in the kept files):

- When: the files kept for the start are inspected
- Then: they contain the files of the client only, and no response of the API

**AC4** (Update):

- Given: the server was updated while OEA is open with unsaved input
- When: the client notices the new version
- Then: it offers to load it, the input stays until the person agrees, and the next start uses the new version

**AC5** (Kept changes):

- Given: changes kept on the device
- When: OEA is started without a connection and the connection returns later
- Then: no change is lost, and they are transferred after the login

**AC6** (Logout):

- When: a person logs out
- Then: the changes kept on the device are deleted after a confirmation, as today

## Verification Method

- [ ] Method: test (browser tests with and without a connection)
- [ ] Pass criterion: AC1 to AC6 green; AC1 by inspection in Chromium
- [ ] Integrated in CI: yes (except AC1)

## Dependencies

- **Prerequisites**: REQ-187 (Content Security Policy, `no-store`), REQ-203 (key of the kept changes)
- **Follow-on effects**: none
- **Conflicts**: none known

## Traceability

- Implemented by: none yet (S35)
- Tests: none yet
- Verification status: open

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2027-01-01 | requirements-engineer | Initial draft from ADR-054; takes over the protection of local data from REQ-181 |
