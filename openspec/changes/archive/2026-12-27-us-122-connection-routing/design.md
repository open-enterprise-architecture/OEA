# Design

## Context

`edgeModel.ts` computes the line of an edge (`edgeLine`, `labelPoint`, `insertionIndex`) in pt, `ConnectionEdges.vue` draws it as a polyline. An edge is saved as part of the layout and changed by the operations `edge.add` and `edge.set`. `orientation` of a pool (`us-074-bpmn-pools-and-lanes`) is the precedent for an enumeration that belongs to the layout, `askNewParent` of a viewpoint (`us-074-diagram-nesting`) for a setting of a viewpoint that a package may carry.

Owner decisions 2026-12-27: a curve runs smoothly through the bend points without handles (this replaces the handles of REQ-122 AC1 and AC5); a right-angled line takes the simple way and does not avoid other shapes; where lines cross, the upper line makes a small arc.

## Decisions

### D1 – `routing` belongs to the edge

The software is not in operation anywhere (owner decision 2026-12-27): no code, contract or data carries ballast for older versions.

- `diagram_edges.routing`: `TEXT NOT NULL` with a check of the three values. The migration adds the column with `DEFAULT 'straight'` for rows of development databases and drops the default in the same migration, so that the schema keeps none. The view always returns `routing`.
- `routing` is required in `DiagramEdge`, in `DiagramEdgeWrite` and in `edge.add`; a missing or unknown value is 400 (save) or `invalid` (operation). The server takes no default for an edge: the editor sets the `defaultRouting` of the viewpoint on every new edge.
- `edge.set` carries `points`, `routing` or both; with neither, or an unknown value, it is `invalid`. The receiver leaves an absent attribute unchanged. `applied`, the log rows and the old values of `ack` name only the attributes the operation changed, as for `shape.set`. The old values of an `edge.remove` (operation and save) carry `routing`, so that undo and restore bring the course back.
- **Save:** a save that changes only the course raises the version, is audited and logs an `edge.set` with `routing`; a saved new edge logs `edge.add` with `routing`.
- **Replay:** the server keeps deciding per element (spec `diagram/collaboration-editing`, "Online wins per element"): a group with an `edge.set` is not applied when another person changed the edge since, whether its points or its course. The conflict answer names the current points and course.
- **Undo of a removal** (found in the review): `ack` returned the old values of a removed edge or hierarchy line, but the client sent an `edge.add` or `line.add` with nothing but the ID, which the server rejects as `invalid`. The inverse now carries the old values, the course included.
- **Checkpoints, comparison and restore** treat `routing` like `points`: a restore sends an `edge.add` with the course of the state and an `edge.set` with the attributes that differ. The comparison names the attribute "Course".
- **Client:** every place that builds an `edge.add` or a save from a `CanvasEdge` carries `routing` (diff of the states, undo of a removal, offline edges). `edgeFingerprint` includes it, so that a changed course counts as unsaved. `diffOperations` sends only the changed attributes. The merge of operations of others in `DiagramCanvas.vue`, `localChanges.ts` and `undo.ts` (`SET_ATTRIBUTES`) treat `routing` like `points` and apply an attribute only when it is present.
- The change of the viewpoint of a diagram changes no course.

### D2 – Right-angled line

A pure function in a new module `state/routing.ts` gives the drawn line; the bend points stay the stored ones, and corners in between are computed, never stored. "Facing sides": if the shapes overlap neither horizontally nor vertically, those facing each other along the axis with the larger gap (equal gaps: horizontal); if they overlap on one axis, those facing each other along the other axis.

- **Leave point:** the grid line nearest to the centre of the overlap, or of the side, that lies within it; if none lies within it (shorter than the grid or between two lines), its centre.
- **Without bend points:** if the ranges of the shapes overlap on an axis, one straight segment within the overlap. Otherwise three segments, leaving and entering at the facing sides, the middle one on the grid line nearest to halfway that lies within the gap (else halfway, also for a gap of 0).
- **With bend points:** the line runs through each of them in their order, with the fewest corners. The first segment leaves the source at a right angle to a side: straight to the first bend point if it lies within the range of a side, else with one corner, from the side that faces the point along the axis with the larger distance. Between two neighbours that do not lie on one axis there is one corner; the line continues along the axis it arrives on, unless that would turn back onto itself. The last segment enters the target in the same way. A bend point inside its end shape: the line leaves or enters that shape at the side nearest to the point.
- **Grid:** computed corners lie on the grid when the bend points do and every side and gap they depend on is at least one grid step (5 pt); shapes off the grid (older shapes, lanes, the content of a grown container) keep this rule through the leave point.
- **Overlapping shapes** (also a container and its content), where no sides face each other: like the loop of a self connection, the line leaves the source at its right side, runs 15 pt to the right of the box around both shapes, 15 pt above it and enters the target at its top side.
- A connection of a shape to itself keeps its loop of three computed points, which is right-angled already and exempt from the grid rule.

### D3 – Curved line

The curve is computed in `state/routing.ts` as well. US-122 AC1 "no grid binding" means that the curve itself follows no grid; bend points set or moved by a gesture snap as in all courses (US-123).

- Without bend points: one cubic Bézier curve between the leave points of the facing sides of D2, leaving both at a right angle, its control points on the normals at half the distance of the two ends along that axis. Overlapping shapes: through the corners of the right-angled line of D2.
- With bend points: cubic segments through the ends and every point (centripetal Catmull-Rom, which makes no loops between close points); the ends lie where the straight line would leave the shapes, neighbours that are equal count once. No handles and nothing more to store.
- The arrowhead follows the tangent at the end of the curve.

### D4 – Lines that cross

- The upper line makes an arc with a radius of 4 pt over the lower one. The upper line is the one with the greater edge ID (UUIDs compared as in PostgreSQL, which equals the order of their lower-case text). The order of the list of the canvas must not decide: an edge just drawn stands at its end, so the arc would jump to the other line after a reload, and two persons would see different pictures. Because the arc leaves the lower line, the drawing and tab order of the lines stays as it is.
- The arc needs a straight segment. If the upper line is curved and the lower one is not, the lower one makes the arc; two curved lines cross without one. For finding crossings a curve is flattened to a polyline within 0.5 pt.
- No arc within 6 pt of a corner, a bend point or an end of the line that would make it, nor where lines only touch or run on top of each other. Arcs closer than 8 pt (their spans overlap) become one wider arc.
- Arcs are a drawing: they are neither stored nor sent and appear wherever diagrams are drawn (all through `ConnectionEdges.vue`): for readers, in comparisons, in embedded diagrams and in the web portal.
- Hierarchy lines take no part: they make no arc, and no line makes one over them.
- The crossings are found with a spatial index (a grid of buckets over the segments), not by comparing all pairs: 4000 edges are the limit of a diagram.
- **Time:** the lines and crossings of all edges are computed anew after every change of the drawn shapes and points, also during a drag. Limits, measured in a unit test as the median of 20 runs, with lines that run at random to shapes several columns and rows away (up to 10 for 300 edges, up to 5 for 4000): at most 8 ms for the large diagram of REQ-072 (400 shapes, 300 edges with two bend points each), so that moving shapes keeps 30 frames per second; at most 100 ms for 4000 edges with two bend points each (REQ-072 AC3, no freeze over 100 ms).

### D5 – Choosing the course

- Context menu of the line and, while an edge is selected, a group of three buttons in the toolbar of the canvas: "Right-angled", "Straight", "Curved", each with icon and name, the current one marked (`menuitemradio` with `aria-checked`, `aria-pressed`). For persons who may edit, not on hierarchy lines and not in a comparison.
- Bend points are kept. A change to right-angled moves bend points off the grid to the nearest grid point, in the same `edge.set` and the same undo step (REQ-122 AC3); neighbours that fall together become one.
- Setting, moving and removing bend points (US-123) works in all three courses with the gestures, thresholds and drafts of `us-123-bend-points`, unchanged. The draft of a drag is drawn in the course of the edge, and the hit area follows the drawn path, arcs included. A click finds its place among the bend points by the drawn piece it hits, so `state/routing.ts` tells for each drawn segment or curve piece between which bend points it lies; `insertionIndex` uses that instead of the straight segments.
- "Add bend point" from the keyboard and the name of the connection use the middle of the longest straight segment of the drawn line; a curve uses the middle of its longest piece between two neighbouring points. The bounds of an edge (centring on a connection) are those of the drawn line.

### D6 – Default per viewpoint

- `viewpoints.default_routing`: `TEXT NOT NULL DEFAULT 'orthogonal'` with the check of the three values. The viewpoint always returns `defaultRouting`, and so does the view in its `viewpoint`: there is no null and no separate effective value. In a viewpoint write and in the package section `viewpoints` the field may be left out and is then `orthogonal` (contract `default: orthogonal`).
- Written, read, audited (`viewpoint.updated` names `defaultRouting` among its `fields`) and imported from a package like `askNewParent`: `ViewpointStore`, `Viewpoints`, `ViewpointController`, `PackageDefinition`, `PackageValidator` (an unknown value refuses the package), `PackageImporter`. System-defined viewpoints stay read-only. The export and import of S26 (US-078, US-079) use the package format and carry the field through `PackageDefinition` without further work.
- It is the default of every new edge: drawn, added from "connection available" and by "Add connected element". The editor reads it from the viewpoint of the view and sets it on the `edge.add` or the save. An open canvas uses the value it read until its next read of the view. It changes no existing edge, and neither does the undo of a removal or a restore, which bring back the course of the edge. Each edge can still be changed on its own.
- SCR-031 (`ViewpointDialog.vue`, `ViewpointSummary.vue`) shows one field "Course of new connections" with exactly three options in this order: "Right-angled", "Straight", "Curved"; "Right-angled" is preselected. The menu and the toolbar of the canvas use the same three names.

### D7 – One pull request

The change stays one pull request, as the sprint plan cuts S25: course, default and arcs are the three parts of US-122 and REQ-122 (AC6 by owner decision), and each alone would leave stored data without a drawing or a drawing without a choice. The arcs depend on no stored data and could be split off as a second change if the pull request grows beyond review.

### Security

No new permission: the course needs `entity:write` like the bend points, the default `metamodel:write` like the viewpoint. Both are closed enumerations, checked by the contract, the service and the database.

## Risks

- **Time to draw:** the lines are computed anew during a drag; limits in D4. The time grows with the number of crossings: 4000 edges take about 20 ms when they reach up to 5 columns and rows, about 45 ms up to 10, and about 1 s when every edge runs anywhere across a diagram of 4000 shapes (more than a million crossings, which nobody can read).
- **Arcs at crossings** appear in every diagram that has crossing straight lines, although nothing is stored. Intended by the owner's decision; named in the pull request.
