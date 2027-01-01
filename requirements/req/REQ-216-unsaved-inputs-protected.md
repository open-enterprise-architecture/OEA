---
id: REQ-216
title: Unsaved inputs are never lost silently
type: functional
priority: must
status: realized
version: 0.3.1
created: 2026-12-23
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-25
  business_objects:
    - entity
    - diagram
    - catalog
    - dashboard
    - solution
  business_rules: []
  stakeholders:
    - SH-03
    - SH-04
    - SH-01
  concept:
    - concept/30-dynamics/12-domain-views.md
  adrs:
    - ADR-020
supersedes: []
superseded_by: []
---

# REQ-216: Unsaved inputs are never lost silently

## Statement

The client MUST NOT discard inputs that are not saved without asking the person.

## Rationale

With selection by a single click and several tabs, inputs would be lost by a click elsewhere.

## Context

The inputs are kept in memory only, with the person who typed them: a session end keeps them for the same person and never shows them to another one; the question before leaving lists the properties panel with the name of the object. Applies to the properties panel (another selection), to closing a tab, to leaving a page, to logout and to closing the browser tab. In a diagram the inputs are kept by the diagram.

## Type-Specific Fields

### For type=functional

**Trigger**: an action would replace or close a place with unsaved inputs

**Input**: the choice of the person

**Output / Behavior**: save, discard or stay

**Error cases**: if saving fails, the inputs stay and the action does not happen

## Acceptance Criteria

**AC1** (Other selection):

- Given: the panel holds an unsaved value of "SAP ERP"
- When: Kurt clicks "CRM Cloud"
- Then: he is asked whether to save, discard or stay

**AC2** (Close a tab):

- Given: a tab holds unsaved inputs
- When: Kurt closes it
- Then: he is asked first; a tab without such inputs closes at once

**AC3** (Failed save):

- Given: the save is rejected
- When: Kurt chose "Save"
- Then: the panel keeps "SAP ERP", his input and the message

**AC4** (Logout):

- Given: a tab or the panel holds inputs
- When: the person logs out
- Then: the question names what is not saved; "Stay" keeps session and inputs

**AC5** (Browser):

- When: the browser tab is closed or reloaded with unsaved inputs
- Then: the browser asks

**AC6** (No question):

- Then: switching tabs, collapsing the panel and navigating keep the inputs without a question

**AC7** (End of the session):

- When: the session ends
- Then: the same person finds the inputs of the panel after the login; another person finds nothing

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: component and story tests of the client; integration tests of the server where it is involved
- [ ] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-213, REQ-215
- **Downstream effects**: US-173, US-174

## Risks of Non-Fulfillment

- Loss of work, and with it of trust in the tool (high)

## Trade-offs

- A question interrupts; it appears only with real changes

## Notes

Owner decision of 2026-12-23.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-23 | requirements-engineer | Initial draft |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `platform` added |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
