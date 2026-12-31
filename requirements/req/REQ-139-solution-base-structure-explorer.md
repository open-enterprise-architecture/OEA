---
id: REQ-139
title: Every Solution Has an Auto-Generated Base Structure in the Explorer
type: functional
priority: must
status: proposed
version: 0.3.0
created: 2026-06-28
last_updated: 2026-12-31
author: requirements-engineer
references:
  use_cases:
    - UC-13
  business_objects:
    - solution
    - entity
    - catalog
    - architecture-building-block
    - solution-building-block
  stakeholders:
    - SH-03
    - SH-04
  adrs:
    - ADR-020
supersedes: []
superseded_by: []
---

# REQ-139: Every Solution Has an Auto-Generated Base Structure in the Explorer

## Statement

"Current state" and every solution MUST show, without manual configuration, categories of their contents with the number of objects. "Current state" MUST have the categories **Components**, **Connections**, **Catalogs**, **Diagrams** and **Dashboards**, a solution the category **Components** (its deltas); the categories **Functional Building Blocks** and **Solution Building Blocks** follow (US-133 AC3). An empty category MUST be greyed out and MUST NOT be hidden.

## Rationale

Every solution needs the same base structure. Manual creation via TreeNode CRUD would be repetitive and error-prone (a forgotten folder would then be missing entirely). The consistent structure enables users to find the same navigation path immediately in every solution.

**Categories and their contents**:

| Category | Contains | Entity type (BO) |
|---|---|---|
| Components | All ArchitectureEntities with `isConnection=false` in this solution | `entity` |
| Connections | All ArchitectureEntities with `isConnection=true` in this solution | `entity` |
| Catalogs | All catalog objects assigned to this solution | `catalog` |
| Functional Building Blocks | All ABBs (Architecture Building Blocks) assigned to the solution | `architecture-building-block` |
| Solution Building Blocks | All SBBs (Solution Building Blocks) assigned to the solution | `solution-building-block` |
| Diagrams | All diagram instances (viewpoint instances) assigned to the solution | (Diagram BO) |

*Note*: "Functional Building Block" (FBB) is the term used in OEA for `ArchitectureBuildingBlock` (ABB) in the solution context. It is the same business object — the term FBB is used in the UI to emphasize the functional role in the solution design.

## Type-Specific Fields

**Inputs**: "Current state" or a solution; for the objects of a category the page

**Processing**:

1. Deleted objects are neither counted nor listed; of catalogs and dashboards only the shared ones and the reader's own are counted and listed, also for holders of `settings:manage`
2. The objects of a category are listed by name (ignoring case), then ID, in pages of 1 to 200 (50 by default) with "Load more"
3. Components of "Current state" are shown hierarchically (REQ-141); the components of a solution show their delta type, diagrams the notation of their viewpoint

**Error cases**: page size 0 or 201, or a page below 0: 400; a category the node does not have: 422 naming `category`; an unknown solution: 404

## Acceptance Criteria

**AC1** — Categories of "Current state":

- Given: 4 elements, 2 connections, no catalog and one more element that is deleted
- When: "Current state" is expanded
- Then: "Components (4)", "Connections (2)" and "Catalogs (0)" are shown, the last one greyed out

**AC2** — Components of a solution:

- Given: a solution with a new, a changed and a retiring component
- When: it is expanded
- Then: "Components (3)" is shown, and the list marks each component with its delta type

**AC3** — Personal objects of others:

- Given: two shared dashboards, a personal one of Kurt and a personal one of Michael
- When: Kurt opens the browser
- Then: "Dashboards (3)" is shown; neither the count nor the list reveals the one of Michael

**AC4** — Further pages:

- Given: a category with 51 objects
- When: it is expanded and "Load more" is chosen
- Then: the first page lists 50 objects, the second the last one

**AC5** — Select and open:

- When: an entity is clicked once, and then double-clicked
- Then: the click shows it in the properties panel and leaves the work area, the double click opens its change history; a catalog, a diagram or a dashboard opens with one click

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: Playwright; solutions with empty and filled content
- [ ] Pass criterion: AC1–AC3 all green

## Dependencies

- **Prerequisites**: REQ-138 (solution as primary navigation level); ADR-020
- **Consequences**: REQ-141 (component hierarchy under "Components")

## Implementation

- Realized in part by OpenSpec change `us-132-solution-browser` (owner decisions 2026-11-18): only categories whose content exists are shown. "Current state" has Components, Connections and Catalogs (the catalogs the reader sees); a solution has Components, its deltas `new`, `modified` and `retiring`. Each category shows its count and is greyed out with (0) when empty (AC2, AC3); its objects load page by page when it is expanded. Functional Building Blocks and Solution Building Blocks follow with the continuum (S20), Diagrams with the diagrams, so AC1 (six categories) is not met yet.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft; equating FBB with ABB documented |
| 0.2.0 | 2026-11-18 | fullstack-engineer | Implementation note and realignment (change `us-132-solution-browser`) |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Realigned with the owner decisions of 2026-11-18 to 2026-12-23 and the specification `navigation/solution-browser`: categories of "Current state" and of a solution, paging, visibility |
