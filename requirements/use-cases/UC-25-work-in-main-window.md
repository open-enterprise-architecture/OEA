---
id: UC-25
title: Inspect, compare and correct the architecture in one main window
status: implemented
priority: should
target_release: v1.x
complexity: xl
version: 0.1.1
created: 2026-12-23
last_updated: 2027-01-01
primary_actor: SH-03
secondary_actors:
  - SH-04
  - SH-01
  - SH-08
references:
  business_objects:
    - entity
    - entity-version
    - solution
    - diagram
    - catalog
    - dashboard
  concept:
    - concept/30-dynamics/12-domain-views.md
  related_use_cases:
    - UC-06
    - UC-07
    - UC-10
    - UC-13
    - UC-14
    - UC-26
---

# UC-25: Inspect, compare and correct the architecture in one main window

## Goal in Context

Architects follow a question through several views: a catalog leads to an entity, its history to a solution, the solution to a diagram. Today each step replaces the page, so the starting point, the filter and the current values are lost. This use case lets a person keep the views they need open at the same time, see the current state of whatever they point at, and correct it there (owner request and decisions of 2026-12-23).

## Persona and Story

**Primary Actor**: [Kurt – Lead Enterprise Architect](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md)
**Other Stakeholders**: [Michael – Solution Architect](../../business-analysis/stakeholders/SH-04-michael-solution-architect.md), [Franz – Domain Architect](../../business-analysis/stakeholders/SH-01-franz-junior-domain-architect.md), [Anna – Business Analyst](../../business-analysis/stakeholders/SH-08-anna-business-analyst.md)

**Story**: As a lead enterprise architect, I want to look at, compare and correct entities without leaving the view I work in, so that I answer a question about the landscape in one go instead of searching my way back after every step.

## Trigger

- External occasion: question about an application, review of a solution, check of a diagram against the catalog
- Timing: ad hoc, many times a day
- Predecessor use case: UC-01 (login)

## Preconditions

- [ ] The person is logged in and holds `entity:read`; for the portal (A4) `portal:read` is enough
- [ ] For corrections: `entity:write`, or `solution:write` in a solution

## Postconditions

### On Success

- The person has the answer, and the views they opened are still open as they left them
- A correction is stored as a new version of the entity or as a change of the solution, and audited

### On Failure

- Nothing is stored, the input is kept, and the message stands at the field concerned

## Basic Flow

1. **Kurt**: opens the catalog "Application landscape" from the explorer and filters it
2. **System**: shows the catalog in the work area and its details in the properties panel
3. **Kurt**: clicks "SAP ERP"
4. **System**: shows the current state of "SAP ERP" in the properties panel; the catalog stays as it is
5. **Kurt**: double-clicks "SAP ERP"
6. **System**: opens the change history in a new tab, with the versions on the right and the state of the newest version on the left
7. **Kurt**: selects an earlier version and sees that the owner was removed by mistake
8. **Kurt**: enters the owner in the properties panel, which still shows the current state, and saves
9. **System**: checks and stores the change as a new version; history and catalog show it without a reload
10. **Kurt**: returns to the tab of the catalog, which has the same filter and position

## Alternative Flows

**A1 – Side by side**: At step 5, Kurt has a diagram open as well and places its tab next to the catalog. Both stay visible; the properties panel follows the last click in either of them. Rejoins at step 3.

**A2 – Proposed entity**: At step 5, the entity is only proposed in a solution. Its history shows exactly one entry: who proposed it, when, and the proposed state. At step 8 the change is made in the solution.

**A3 – More space**: At any step, Kurt collapses a side panel or changes its width; the device keeps the setting.

**A4 – Web portal**: Anna, holding only `portal:read`, works in the same frame in the web portal. Everything is read-only, and the explorer contains only what she may see.

## Exception Flows

**E1 – Unsaved input**:

- Condition: the panel or a tab holds an input that is not saved, and the person selects something else or closes the tab
- Expected reaction: the system asks whether to save, discard or stay
- Resumption: with the choice; a failed save keeps the input

**E2 – Changed by another person**:

- Condition: another person saved the same entity meanwhile
- Expected reaction: other fields are merged; for the same field a notice names the other value, and the last save wins
- Resumption: at step 9

**E3 – Restricted or deleted**:

- Condition: the person may not read a value, or the entity was deleted
- Expected reaction: the value shows as "Restricted", a deleted entity as not available
- Resumption: with another selection

## Data Flow

| Step | Data | Direction | Remark |
|---|---|---|---|
| 4 | current state of the entity | System → Persona | filtered by visibility |
| 6, 7 | versions and their states | System → Persona | filtered by visibility |
| 8 | changed fields with the version read | Persona → System | |
| 9 | new version, audit entry | System → DB | |
| – | widths, collapsed panels, open tabs | Persona → device | not stored in the database |

## Involved Business Objects

| Business Object | Operation | Note |
|---|---|---|
| [entity](../../business-objects/entity.md) | read, update | selected, opened, corrected |
| [entity-version](../../business-objects/entity-version.md) | read, create | history and new version |
| [solution](../../business-objects/solution.md) | read, update | proposed or changed entities |
| [diagram](../../business-objects/diagram.md) | read | opened in the work area |
| [catalog](../../business-objects/catalog.md) | read | opened in the work area |
| [dashboard](../../business-objects/dashboard.md) | read | opened in the work area |

## Acceptance Criteria

- [ ] The basic flow runs without the catalog losing filter or position (REQ-210, REQ-213)
- [ ] The properties panel shows the current state while the work area shows an earlier version, and both are labelled (REQ-211, REQ-212)
- [ ] Two objects can be placed side by side by hand (A1, REQ-214)
- [ ] A proposed entity shows exactly one historical entry (A2, REQ-212)
- [ ] Side panels collapse, change their width by mouse and keyboard and are kept on the device (A3, REQ-208)
- [ ] A reader with only `portal:read` finds the same frame and nothing hidden from them (A4, REQ-219, REQ-220)
- [ ] No unsaved input is lost without a question (E1, REQ-216)
- [ ] Selecting an entity shows its properties within the time of REQ-225

## Out of Scope

- Several windows of the client that know each other
- Layouts that are shared between persons or follow a person to another device
- Changing several selected entities at once

## Concept References

- [§12.3 View definition](../../concept/30-dynamics/12-domain-views.md)
- [§12.4 Progressive disclosure](../../concept/30-dynamics/12-domain-views.md)
- [§21.8 Security and authorization](../../concept/70-platform/21-api-architecture.md)

## Implementation Notes

- The tabs of the work area follow [ADR-053](../../adrs/ADR-053-work-area-tabs.md): pages kept alive, one address, no limit, quiet background
- The mockup SCR-010 is the origin of the layout; the explorer follows [ADR-020](../../adrs/ADR-020-explorer-navigation-model.md)

## Realizing Components

- Requirements: REQ-207, REQ-208, REQ-209, REQ-210, REQ-211, REQ-212, REQ-213, REQ-214, REQ-215, REQ-216, REQ-217, REQ-218, REQ-219, REQ-220, REQ-225
- User Stories: [US-170](../user-stories/US-170-main-window.md), [US-173](../user-stories/US-173-work-area-tabs.md), [US-174](../user-stories/US-174-edit-in-properties-panel.md), [US-175](../user-stories/US-175-portal-main-window.md), [US-176](../user-stories/US-176-dashboards-in-explorer.md), [US-177](../user-stories/US-177-change-proposed-entity.md)
- ADRs: ADR-020 (proposed); ADR-053 (proposed)
- Test Cases: –
- Implementation: OpenSpec change `us-170-main-window`

## Open Questions

- [x] One click or double click – one click selects, a double click opens the history (owner decision of 2026-12-23)
- [x] Editing – in the properties panel in every view (owner decision of 2026-12-23)
- [x] Web portal – gets the same frame (owner decision of 2026-12-23)
- [x] How many tabs may be open at once – no limit, and none closes by itself (owner decision of 2026-12-24, [ADR-053](../../adrs/ADR-053-work-area-tabs.md))
- [x] What gets a tab – every page, lists and administration pages included (owner decision of 2026-12-24)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-23 | requirements-engineer | Initial draft (owner request and decisions of 2026-12-23) |
| 0.1.1 | 2027-01-01 | requirements-engineer | Status raised to `implemented` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
