# Proposal

## Why

Change 2 of S24: since US-170 an opened entity replaces the page shown, so the catalog, its filter and position are gone, and two objects can only be compared by going back and forth or in several browser tabs, each with its own explorer.

## Traceability

| Artifact | Reference |
|---|---|
| Use Case | [UC-25: Inspect, compare and correct the architecture in one main window](../../../../requirements/use-cases/UC-25-work-in-main-window.md) |
| User Stories | [US-173: Keep several objects open in tabs, also side by side](../../../../requirements/user-stories/US-173-work-area-tabs.md) |
| Requirements | [REQ-213: Tabs](../../../../requirements/req/REQ-213-work-area-tabs.md), [REQ-214: Side by side](../../../../requirements/req/REQ-214-work-area-side-by-side.md), [REQ-216: Unsaved inputs](../../../../requirements/req/REQ-216-unsaved-inputs-protected.md), [REQ-225: Response time](../../../../requirements/req/REQ-225-main-window-response-time.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../../../../requirements/req/REQ-130-wcag-accessibility.md) |
| ADRs | [ADR-053: Tabs of the work area](../../../../adrs/ADR-053-work-area-tabs.md), [ADR-044: View state in the URL](../../../../adrs/ADR-044-view-state-in-url.md), [ADR-047: Real-time collaboration](../../../../adrs/ADR-047-real-time-collaboration.md) |
| Sprint / Milestone | S24 / v1.x ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Tabs (D1 to D4):** every page opens in its own tab of the work area and stays as it was left; a page already open is activated; no limit, and none closes by itself (owner decisions 2026-12-24); address, "Back" and reload work with the tabs.
- **Side by side (D5):** a tab is dragged to the side or moved by its menu; the border between the two sides moves by mouse and keyboard; a narrow work area shows them as tabs of one.
- **Unsaved inputs (D6):** closing a tab, logging out, a link to a page without the frame and leaving the client ask before inputs are lost; changing tabs does not.
- **Tabs in the background (D7, D8):** they read nothing, hold no presence or diagram session after 60 s, react to no keys, and read again when shown.
- **Response time (D9):** the target times of REQ-225 are measured.

## Out of Scope

- Tabs of the web portal for persons without `entity:read` (US-175)
- Editing in the properties panel outside a diagram, and its question about unsaved inputs (US-174; REQ-216 AC1 and AC3)
- More than two sides, tabs in a window of their own, tabs that follow a person to another device
- The width of the page of a solution, whose table "Changes" is cut off (cosmetic, taken along in task 2.4)

## Capabilities

### New Capabilities

- `platform/work-area-tabs`: tabs of the work area, their state, address and restoration, two sides, the protection of unsaved inputs, and the response times of the main window

### Modified Capabilities

- `platform/main-window`: opening leads to a tab; the pages stay when the session ends; the properties panel hides only while nothing but portal pages is in view
- `platform/live-views`: a tab in the background reads when it is shown
- `platform/presence`: a person is present in what is in view
- `diagram/collaboration-session`: a diagram in the background leaves the session
- `diagram/collaboration-editing`: pending inputs ask when the tab is closed, not when another page opens
- `repository/entity-history`: the back link activates the tab the history was opened from

## Impact

- `frontend/`: `app/` (tabs, frame), `shared/workspace/` (new), `shared/live`, `shared/presence`, `features/diagram` (session, document listeners), every page (landmark, refresh when shown, element IDs, unsaved inputs)
- `frontend/scripts/` (measurement), `manual/` (en, de) with the walkthrough, `docs/screens/SCREENS.md` (SCR-010, SCR-026)
- No change of the contract, the backend or the database, no new dependency
