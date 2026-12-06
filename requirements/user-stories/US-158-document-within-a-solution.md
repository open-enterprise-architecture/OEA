# US-158: Document Within a Solution

**ID**: US-158
**Story Points**: 8
**Status**: in-progress
**Sprint**: S19
**Implementation**: OpenSpec change `us-071-solution-documentation` – the solution document (copied from the repository document or seeded from the templates), its editing under the rules of the repository documentation, the revision notice and the warnings between solutions, the area "Documentation" of SCR-061, SCR-069 in the state of a solution, the go-live taking the documents over, and the merge window SCR-070 for documentation conflicts (AC1–AC6); the documentation in solutions in plateau mode is [US-159](./US-159-document-within-a-plateau-solution.md)

## Story

As Michael – Solution Architect, I want to document an entity inside a solution and have the documentation taken over into the repository at the go-live, so that the planned state of the architecture is documented where the change is planned, without touching the repository documentation before the solution goes live.

## Reference

**Use Case**: [UC-09: Document an Entity in a Structured Way](../use-cases/UC-09-document-solution-architecture-arc42.md); [UC-05](../use-cases/UC-05-describe-architecture-vision.md) (solution)
**Persona**: [SH-04: Michael – Solution Architect](../../business-analysis/stakeholders/SH-04-michael-solution-architect.md)
**Requirements**: [REQ-206: Documentation in solutions](../req/REQ-206-documentation-in-solutions.md), [REQ-069](../req/REQ-069-edit-arc42-documentation.md)

## Acceptance Criteria

**AC1** (Edit in this solution):

- Given: the repository document of "CRM" in "Arc42 Architecture" has 12 chapters, and Michael holds `solution:write`
- When: Michael opens the documentation of "CRM" from the solution "CRM Renewal" and chooses "Edit in this solution"
- Then: after a confirmation the 12 chapters are copied into the solution, the page is marked "Solution: CRM Renewal", the changed chapters are marked, and the repository document is unchanged

**AC2** (Read-only cases):

- Given: the solution retires "CRM-Legacy", or is implemented or archived
- When: Michael opens its documentation in the solution
- Then: it is read-only and names the reason (retiring, solution completed)

**AC3** (Notice and warning):

- Given: "CRM Renewal" and "Cloud Move" both have a solution document of "CRM" in "Arc42 Architecture"
- When: Anna opens the documentation of "CRM" in the repository
- Then: the page shows "Being revised in solution CRM Renewal" and "… Cloud Move" with links, and each solution shows a warning naming the other one; no write or go-live is blocked

**AC4** (Go-live takes the documentation over):

- Given: "CRM Renewal" changed "Quality Goals", and the repository chapter is unchanged since the copy
- When: Kurt takes "CRM Renewal" live
- Then: the repository chapter has the content of the solution and a new version that names "CRM Renewal"; chapters the repository changed meanwhile stay

**AC5** (Documentation conflict blocks the go-live):

- Given: "CRM Renewal" changed "Quality Goals" and Anna saved it in the repository afterwards
- When: Kurt takes "CRM Renewal" live
- Then: the go-live stops with the conflict named and "Resolve", and nothing changes

**AC6** (Merge window):

- When: Michael resolves the conflict in the merge window: separate changes are merged without a marker, an overlapping change sits between markers, "Accept solution", "Accept repository" and "Accept both" resolve it, and "Mark as resolved" is enabled once no marker is left
- Then: the resolution records the repository version merged against, the go-live goes ahead, and the repository chapter holds the merged text

## Technical Notes

- Owner decisions 2026-12-05: every entity in the state of a solution (baseline, `modified`, `new`) is documentable, the first edit copies the repository document, a retiring entity is read-only; the solution wins where the repository chapter did not change since the copy, otherwise a merge window like the conflict editor of GitHub; the repository names the revising solutions and warns between solutions without blocking; `solution:write` writes; the go-live takes over the documentation of an entity deleted in the repository or retired by the same solution; the plateau mode is US-159 (change `us-071-plateau-documentation`)

## Definition of Done

- [ ] Acceptance criteria met
- [ ] Code review by a second person
- [ ] Tests written (unit, integration where applicable)
