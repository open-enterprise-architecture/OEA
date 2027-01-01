---
id: REQ-138
title: Browser Panel Shows Solutions as the Primary Navigation Level
type: functional
priority: must
status: realized
version: 0.3.1
created: 2026-06-28
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-13
  business_objects:
    - solution
    - plateau
  stakeholders:
    - SH-03
    - SH-04
  adrs:
    - ADR-020
supersedes: []
superseded_by: []
---

# REQ-138: Browser Panel Shows Solutions as the Primary Navigation Level

## Statement

The tab "Browser" of the explorer MUST show the virtual node "Current state" first, then one node per plateau with status `transition` or `target` in the order of the plateau overview, then the group "Projects". Every solution that is neither `implemented` nor `archived` MUST appear exactly once: a plateau solution under its target plateau, a project solution under "Projects".

## Rationale

Solution architects work primarily in the context of a solution. The navigation should reflect this working context directly. The "Current State" node is the most important entry point for analyses and reviews.

## Type-Specific Fields

**Inputs**: the solutions and plateaus of the instance

**Processing**:

1. "Current state" is always the first node; it stands for the repository and thereby for everything taken over from implemented solutions
2. The baseline and realized plateaus have no node; a plateau or "Projects" without solutions stays visible with 0, greyed out
3. Solutions are sorted by name, ignoring case
4. "Browser" is the active tab when the explorer opens; the tab chosen last stays active while the person moves between pages

**Outputs**: [Current state] → [plateau] → [solution], and [Projects] → [solution]

**Error cases**: without `entity:read` 403; a holder of only `portal:read` sees the explorer of the portal (REQ-220)

## Acceptance Criteria

**AC1** — Order of the top level:

- Given: the baseline "AS-IS 2026", the transition plateau "2027" and the target plateau "TO-BE 2030"
- When: the browser is opened
- Then: the top level is "Current state", "2027", "TO-BE 2030", "Projects"; without plateaus it is "Current state", "Projects"

**AC2** — Place of a solution:

- Given: the plateau solution "CRM Migration" with target plateau "2027" and the project solution "ERP Upgrade", both `draft`
- When: the browser is opened
- Then: "CRM Migration" is listed under "2027" and "ERP Upgrade" under "Projects"

**AC3** — Finished solutions:

- Given: a solution with the status `implemented` and one with the status `archived`
- When: the browser is opened
- Then: neither is listed

**AC4** — Empty plateau:

- Given: "TO-BE 2030" has no solution
- When: the browser is opened
- Then: it is shown with 0, greyed out

## Verification Method

- [ ] Method: test (automated) + demonstration
- [ ] Test setup: Playwright; solutions with various statuses and plateau mappings
- [ ] Pass criterion: AC1–AC3 all green

## Dependencies

- **Prerequisites**: ADR-020 (explorer navigation model)
- **Consequences**: REQ-139 (base structure), REQ-140 (plateau-free solutions)

## Implementation

- Realized by OpenSpec change `us-132-solution-browser` (owner decisions 2026-11-18): the sidebar SCR-055 of the web portal has the tab "Browser" with "Current state" first, then the plateaus with status `transition` or `target` by `validFrom`, then the group "Projects"; a plateau or "Projects" without solutions stays visible with 0. Plateau solutions sit under their target plateau, sorted by name; solutions with status `implemented` and `archived` are not listed (AC3). The virtual node is named "Current state" and holds the counts of the repository, not an aggregate of solutions.
- Realized further by OpenSpec change `us-170-main-window` (owner decisions 2026-12-23): the browser is the explorer, the left panel of the main window SCR-010 (collapsible, resizable); an entity of the browser selects on a click and opens its change history on a double click.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft; derived from ADR-020 and mockup feedback |
| 0.2.0 | 2026-11-18 | fullstack-engineer | Implementation note and realignment (change `us-132-solution-browser`) |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Realigned with the owner decision of 2026-11-18 and the specification `navigation/solution-browser`: group "Projects", implemented solutions not listed, plateaus without a node |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
