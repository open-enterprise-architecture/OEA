# Design: US-187 View diagrams in the web portal

## Context

`getPortalDiagramView` answers a diagram with the visibility of the reader, and only while the repository is released (US-186). The canvas has a mode without interaction for embedded diagrams. A reader with `portal:read` alone may call no operation of the work area.

Owner decisions 2027-01-01: no release per diagram; diagrams embedded in documentation are always shown there.

## Decisions

### D1: List

`GET /portal/diagrams` in pages (1 to 200, default 50), by name, with description and the name of the viewpoint. It reuses the list of the work area and leaves out the creator: the portal does not name who works on a diagram. It asks the release first, as every operation of the portal.

### D2: Navigation tree

The tree of the portal shows entries of diagrams that are not deleted. Until now it left them out, because they had no page. Diagrams of the repository have no owner and no scope, so there is nothing else to check.

### D3: Canvas of a reader

The canvas gets the property `reader` in addition to `interactive` false: shapes and edges are selected by click and focus, a double click or Enter emits `open`, and the circle of the n-connections opens their panel. Everything else stays off. The selection is published as a plain entity, so the properties panel of the portal shows it as everywhere else. `reader` carries the operation that reads the connections, so the canvas cannot call the one of the work area.

Alternatives: a canvas of its own for the portal (rejected: two drawings of the same notation diverge); `interactive` true with `editable` false (rejected: it reads the organization model and the details of the work area, which answer 403).

The type of a transformation is shown in the properties panel when its connection is selected, as in the application, which does not write it on the line either.

### D4: Changes of others

The page reads the diagram again on a hint for an entity or connection it shows, when it is shown again, and when the release or the access changes. Hints name no diagram: a change of the layout alone is announced with the entities of the diagram. An unchanged answer leaves the canvas as it is, and the open panel of the n-connections stays. The lists of diagrams are read again with the other lists of the portal.

### D5: Notes and comments

Notes are drawn read-only whenever the answer holds them, on the page and in embedded diagrams. Comments are not part of the answer and are not shown.

### D6: Addresses of the work area

`/diagrams` and `/diagrams/{id}` lead a reader without `entity:read` to the portal, as for dashboards.

## Assumptions

- The avatars of others who have the same diagram open are not shown: presence in a diagram belongs to its editing session, which a reader does not join.
- The panel of the n-connections stands beside the diagram, because the properties panel shows the selected entity.

## Risks

- A tree that held only diagrams now shows its folder names to portal readers. Intended by AC1; the manual already warns about folder names.
