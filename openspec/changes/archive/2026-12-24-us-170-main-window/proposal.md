# Proposal

## Why

Change 1 of S24 (owner request 2026-12-23): the client has a header with up to 16 links, a sidebar of fixed width and pages of different widths. The properties of an entity show in a panel inside the canvas, in a modal or not at all, and a click on an entity in the explorer leaves the page the person works on. The mockup of the main window (SCR-010) was never built.

## Traceability

| Artifact | Reference |
|---|---|
| Use Case | [UC-25: Inspect, compare and correct the architecture in one main window](../../../../requirements/use-cases/UC-25-work-in-main-window.md), [UC-13: Manage the navigation tree](../../../../requirements/use-cases/UC-13-manage-navigation-tree.md), [UC-06: Catalog](../../../../requirements/use-cases/UC-06-create-and-use-catalog.md) |
| User Stories | [US-170: Work in one main window with side panels](../../../../requirements/user-stories/US-170-main-window.md) |
| Requirements | [REQ-207: Frame](../../../../requirements/req/REQ-207-main-window-frame.md), [REQ-208: Side panels](../../../../requirements/req/REQ-208-side-panels-collapse-resize.md), [REQ-209: Menus](../../../../requirements/req/REQ-209-grouped-menu-bar.md), [REQ-210: Select and open](../../../../requirements/req/REQ-210-select-and-open-entity.md), [REQ-211: Properties](../../../../requirements/req/REQ-211-properties-of-last-selection.md), [REQ-212: History](../../../../requirements/req/REQ-212-history-versions-and-state.md), [REQ-130: Accessibility WCAG 2.1 Level AA](../../../../requirements/req/REQ-130-wcag-accessibility.md), [REQ-138: Explorer](../../../../requirements/req/REQ-138-explorer-solution-navigation.md) |
| ADRs | [ADR-020: Explorer navigation model](../../../../adrs/ADR-020-explorer-navigation-model.md), [ADR-014: Component library](../../../../adrs/ADR-014-frontend-component-library.md) |
| Sprint / Milestone | S24 / v1.x ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Frame (D1, D2):** menu bar, explorer, work area and properties panel at the same place on every page of the client; both side panels collapse, change their width and are kept per device; in a narrow window they lie over the work area.
- **Grouped menus (D3):** the links of the header move into the menus "Repository", "Solutions", "Analysis", "Metamodel" and "Administration", each entry with the permission check of today.
- **Selection (D4, D5):** one click selects an entity; names in dialogs, the details modal and the properties panel keep their meaning; the properties panel shows what was clicked last: an entity, a diagram, a catalog or a dashboard.
- **History in the work area (D6):** a double click or Enter on an entity selects it and opens its change history in the work area (owner decisions 2026-12-23): the versions on the right, the complete state of the selected version on the left; a proposed entity of a solution shows its one entry. The details modal stays as it is.
- **Diagram (D7):** on the page of a diagram the details panel and the connection panel of the canvas stand in the properties panel, with their behavior unchanged; diagrams embedded in documentation keep them beside the canvas.

## Out of Scope

- Tabs in the work area and tabs side by side (US-173); until then an opened entity replaces the page shown.
- Editing in the panel outside a diagram (US-174).
- The frame in the web portal (US-175): its pages keep the header and the sidebar of today and get no properties panel.
- The log (US-172), the stencil list (US-171), the toolbar and the plateau choice of the mockup.

## Capabilities

### New Capabilities

- `platform/main-window`: the frame of the client, its side panels, the menus, the selection and the properties panel

### Modified Capabilities

- `navigation/navigation-tree`: explorer instead of sidebar, select and open entries
- `navigation/solution-browser`: select and open an entity or a delta
- `diagram/diagram-entity-details`: the details panel stands in the properties panel
- `repository/entity-history`: the two columns of SCR-026, the back link, the history of a proposed entity
- `repository/entity-versions`: diff, state and comparison on SCR-026

## Impact

- `frontend/`: `app/`, `shared/layout/`, `shared/state/`, `shared/components/EntityName.vue`, `features/entity`, `features/navigation`, `features/diagram`, `features/lineage` (graph nodes), `features/documentation` (overlays of the chapter editor), the page widths and breakpoints of the features, one new route for the history of a proposed entity
- `manual/` (en, de) with the walkthrough, `docs/screens/SCREENS.md` (SCR-010, SCR-011, SCR-012, SCR-021, SCR-026, SCR-055)
- No change of the contract, the backend or the database
