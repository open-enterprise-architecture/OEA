---
id: REQ-198
title: Live display of changes in every view
type: functional
priority: should
status: realized
version: 0.2.1
created: 2026-10-28
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-24
  business_objects:
    - diagram
    - entity
    - catalog
    - dashboard
  business_rules: []
  stakeholders:
    - SH-03
    - SH-04
    - SH-01
    - SH-08
  concept:
    - concept/70-platform/21-api-architecture.md
  adrs:
    - ADR-047
supersedes: []
superseded_by: []
---

# REQ-198: Live display of changes in every view

## Statement

The system SHOULD show a change made by one participant to every other participant who has an affected diagram, document, entity form, catalog or dashboard open, without the participant reloading the view.

## Rationale

Architects who work in parallel on the same landscape need to see the current state; stale views lead to decisions on outdated information and to conflicting edits (UC-24 step 4, A2).

## Context

Diagrams and documents receive changes through the collaboration session (REQ-199); forms, catalogs and dashboards receive committed changes through the event stream (§21.5) and update the affected rows, fields or figures.

## Type-Specific Fields

### For type=functional

**Trigger**: A change of an entity, connection, diagram, note, comment, catalog or dashboard is made

**Input**: the change (created, changed, deleted object)

**Output / Behavior**: every open view that shows the object updates; changed elements are highlighted briefly in the colour of the author; a catalog adds, updates or removes rows that match its query; a dashboard recalculates affected figures

**Business rules**: a field a participant is currently editing is not overwritten by an incoming change; the participant sees a notice and can take over the new value or keep editing

## Acceptance Criteria

**AC1** (Diagram):

- Given: Kurt and Michael have the same diagram open
- When: Michael adds an interface
- Then: Kurt sees the interface appear without reloading, highlighted in Michael's colour

**AC2** (Catalog):

- Given: Franz has the catalog "Application landscape" open
- When: Kurt creates an application component that matches the catalog query
- Then: the new row appears in Franz's catalog without reloading

**AC3** (Form field being edited):

- Given: Kurt edits the description of an entity in a form without having saved
- When: Michael saves another description of the same entity
- Then: Kurt's input is kept, and Kurt sees a notice with Michael's new value

**AC4** (Dashboard):

- Given: Anna has a dashboard open that counts applications by status
- When: an application changes its status
- Then: the figures of the dashboard update without reloading

**AC5** (Place is kept):

- Then: filter, sorting, page, scroll position, focus and tab stay; new and changed parts are highlighted for 3 seconds and announced to assistive technology

**AC6** (Work in progress):

- Given: a dialog is open, a save runs, a dashboard is arranged or the page is out of view
- When: the object changes
- Then: the view reads once when that ends

**AC7** (Interrupted):

- When: the connection is lost for more than 10 seconds
- Then: the view says so and stays usable; after the return it reads once

**AC8** (Hints without content):

- Then: the event stream names only identifiers, of objects the reader may read; a personal catalog or dashboard is named only to those who may see it; more than 200 objects of a kind become "anything may have changed"

## Verification Method

- [x] Method: test (automated)
- [x] Test setup: two or more browser sessions of different persons against the same instance (Playwright with several browser contexts)
- [x] Measuring tool: Playwright, backend integration tests
- [x] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes
- Implementation: AC2 and AC4 by OpenSpec change `us-167-live-views` (backend tests `EventStreamTests`, `LiveCoverageTests`, `ChangeCollectorTests`, `ChangeHubTests`, Cucumber `live-views.feature`; frontend specs `CatalogPage.live.spec.ts`, `DashboardPage.live.spec.ts`, `EntityDetailsModal.live.spec.ts`, `PortalPages.live.spec.ts`); AC3 by OpenSpec change `us-168-presence-and-concurrent-editing` (backend tests `ChangeHubTests`, `ChangeCollectorTests`, `SolutionDeltasTests`; frontend specs `SolutionModifyDialog.spec.ts`, `SolutionPage.live.spec.ts`, `EntityDetailsModal.live.spec.ts`)

## Dependencies

- **Prerequisites**: event stream (§21.5, issue #26); ADR-047
- **Downstream effects**: REQ-202 (propagation latency); catalog query evaluation for incoming changes (REQ-071)

## Risks of Non-Fulfillment

- Participants work on outdated views and repeat or contradict each other's changes (high)

## Trade-offs

- Recalculating catalogs and dashboards for every change costs server load; changes can be grouped into short batches (≤ 1 s)

## Implementation

- ADR(s): ADR-047
- Implemented by: –
- Tests: –
- Verification status: not-verified

## Notes

Owner request and decisions of 2026-10-28 (UC-24): priority *should* after the MVP; presence and live changes in every view; real co-editing with automatic merge; sticky notes and comment threads in diagrams.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-10-28 | requirements-engineer | Initial draft (UC-24) |
| 0.2.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `platform` added |
| 0.2.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
