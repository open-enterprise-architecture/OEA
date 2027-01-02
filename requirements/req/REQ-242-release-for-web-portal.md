---
id: REQ-242
title: Release of content for the web portal
type: functional
priority: must
status: accepted
version: 0.2.0
created: 2027-01-01
last_updated: 2027-01-02
author: requirements-engineer
references:
  use_cases:
    - UC-06
    - UC-05
    - UC-11
  business_objects:
    - catalog
    - dashboard
    - diagram
    - diagram-note
    - solution
    - plateau
  business_rules: []
  stakeholders:
    - SH-04
    - SH-06
    - SH-08
  concept:
    - concept/70-platform/21-api-architecture.md
  adrs:
    - ADR-032
    - ADR-033
supersedes: []
superseded_by: []
---

# REQ-242: Release of content for the web portal

## Statement

The system MUST let authorized persons decide for the repository, for each solution and for each plateau whether the web portal shows it. A release MUST cover the catalogs, entities and diagrams of its level together; sticky notes MUST be released separately on the same level. Content that is not released MUST be answered in the portal as not existing.

## Rationale

The portal addresses readers who do not work on the architecture. Whoever is responsible for the content decides when it is ready for them. A switch per diagram would be forgotten and would leave gaps between a catalog and its diagrams.

## Context

Owner decisions of 2027-01-01: the release is given per repository, solution or plateau, not per diagram; notes have their own release on the same levels; a new instance releases the repository, and nothing else; the repository is released with `settings:manage`, a solution with `solution:write`, a plateau with `entity:write`. The repository comes first ([US-186](../user-stories/US-186-release-repository-for-portal.md)), solutions and plateaus follow after S31, because diagrams do not belong to a solution before ([US-188](../user-stories/US-188-release-solution-plateau-for-portal.md)).

## Type-Specific Fields

### For type=functional

**Trigger**: a person changes the release

**Input**: level (repository, a solution, a plateau), release of the content, release of the notes

**Output / Behavior**:

- Released content is shown to every holder of `portal:read`; the visibility of properties and metatypes applies as before
- Notes are shown only while their level is released too; comments are never shown in the portal
- A change takes effect with the next request and on open pages without a reload
- The release does not touch the work area: whoever holds `entity:read` reads everything there as before

**Error cases**: missing permission 403; changed meanwhile 412; missing version 428; object of a level that is not released 404 in the portal

## Acceptance Criteria

**AC1** (Repository):

- Given: the repository is released
- When: Max ends the release with `settings:manage`
- Then: the lists of the portal are empty and its objects answer 404, for every reader; the work area is unchanged

**AC2** (Notes):

- Given: a diagram with a sticky note
- When: a reader opens it in the portal
- Then: the note is missing, unless the notes of its level are released

**AC3** (Start values):

- Given: a new instance
- Then: the repository is released, its notes are not, and no solution and no plateau is released

**AC4** (Solution and plateau):

- Given: Michael holds `solution:write`, and a plateau is changed with `entity:write`
- When: he releases the solution or the plateau
- Then: the portal shows its content, and nothing of other solutions and plateaus

**AC5** (Audit):

- When: a release changes
- Then: it is audited with actor, old and new values

## Verification Method

Automated tests of the API, which cover every operation of the portal; component tests of the setting

## Traceability

- User Stories: [US-186](../user-stories/US-186-release-repository-for-portal.md) (AC1, AC2, AC3 for the repository, AC5), [US-187](../user-stories/US-187-view-diagram-in-portal.md) (diagrams of the repository), [US-188](../user-stories/US-188-release-solution-plateau-for-portal.md) (AC3, AC4)
- Related: [REQ-229](REQ-229-portal-catalogs-and-entities.md), [REQ-056](REQ-056-dashboard-access-visibility.md), [REQ-200](REQ-200-sticky-notes-in-diagrams.md)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2027-01-01 | Change us-186-portal-release | Initial version (owner decisions 2027-01-01); the level "repository" implemented |
| 0.2.0 | 2027-01-02 | Change us-187-portal-diagrams | Lists and page of the diagrams follow the release |
