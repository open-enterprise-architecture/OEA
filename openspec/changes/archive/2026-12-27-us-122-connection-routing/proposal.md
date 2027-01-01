# Proposal

## Why

Third change of S25. Every connection is drawn as a straight line. In dense diagrams straight lines cross shapes and each other, and right-angled lines, the usual form in ArchiMate and BPMN, can only be imitated by hand with bend points. People should choose the course per connection, and an administrator the default per viewpoint.

## Traceability

| Artifact | Reference |
|---|---|
| Use Case | [UC-05: Describe the architecture vision](../../../../requirements/use-cases/UC-05-describe-architecture-vision.md), [UC-12: Manage viewpoints](../../../../requirements/use-cases/UC-12-manage-viewpoints.md) |
| User Story | [US-122: Choose connection routing mode](../../../../requirements/user-stories/US-122-connection-routing-modes.md) |
| Requirements | [REQ-122](../../../../requirements/req/REQ-122-connection-routing-modes.md), [REQ-121](../../../../requirements/req/REQ-121-canvas-grid.md), [REQ-130](../../../../requirements/req/REQ-130-wcag-accessibility.md) |
| ADRs | [ADR-007](../../../../adrs/ADR-007-canvas-library.md) (Vue Flow), [ADR-013](../../../../adrs/ADR-013-api-style.md) (spec-first), [ADR-047](../../../../adrs/ADR-047-real-time-collaboration.md) (operations) |
| Sprint / Milestone | S25 / v1.x ([Sprint-Plan](../../../../docs/sprint-plan.md)) |

## What Changes

- **Course per connection:** an edge stores `routing`: `straight`, `curved` or `orthogonal`; changed in the context menu of the line and in the toolbar while an edge is selected (D1, D5).
- **Right-angled:** only horizontal and vertical segments, the shortest simple way between the shapes, through the bend points; other shapes are not avoided (D2).
- **Curved:** a smooth curve through all bend points, without handles (D3).
- **Crossings:** where two lines cross, the upper one makes a small arc over the lower one (D4).
- **Default:** a viewpoint stores `defaultRouting` (`orthogonal`, `straight` or `curved`, preselected right-angled) for new connections; the editor sets it on every new edge. Each edge can still be changed on its own.

API: `routing` is required in the edges of the view, of the save and of the operation `edge.add`; `edge.set` carries `points`, `routing` or both and `applied` and the log carry only what was changed. `defaultRouting` in viewpoints (a plain value, `orthogonal` when a write leaves it out) and in the package section `viewpoints`. One migration. One pull request (D7). The software is not in operation yet, so nothing in the code, the contract or the data serves older versions (owner decision 2026-12-27).

## Capabilities

### Modified Capabilities

- `diagram/diagram-connections` (new requirements "Course of a connection", "Lines that cross")
- `metamodel/viewpoints` (new requirement "Default course of connections per viewpoint")

## Out of Scope

- Handles that shape a curve by hand, and lines that avoid other shapes by themselves (owner decisions 2026-12-27).
- Hierarchy lines: they stay straight and take no part in crossings.
- A default per connection type, and changing the course of all edges of a diagram at once.
