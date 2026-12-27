# Tasks

## 1. Contract and backend

- [x] 1.1 `api/openapi.yaml`: enumeration `DiagramEdgeRouting`; `routing` required in `DiagramEdge`, `DiagramEdgeWrite` and the description of `CollaborationOperation` (`edge.add` requires it, `edge.set` `points`, `routing` or both) and of `DiagramAttributeDifference`; `defaultRouting` in the viewpoint schemas (required in `ViewpointConfig`, default `orthogonal` in a write and in the package); Redocly lint, authorization check and its test
- [x] 1.2 Migration (D1, D6) with a test: the edge column keeps no default, the viewpoint column `orthogonal`, an unknown value and null are refused by the database
- [x] 1.3 Save and view (D1, `DiagramEdgeStore`, `DiagramViews`, `DiagramController`): each value stored and returned; a missing, null or unknown value 400; a save that changes only the course raises the version, is audited and logs an `edge.set` with `routing` only; a saved new edge logs `edge.add` with its course; without `entity:write` 403
- [x] 1.4 Operations (D1, `OperationParser`, `DiagramOperations`): `edge.add` with each value and without or with an unknown one (`invalid`); `edge.set` with points, routing, both, neither, unknown value; `applied`, the log and the old values in `ack` name only the changed attributes; old values of `edge.remove`; undo of a course change and of a removal; two persons change course and points
- [x] 1.5 Checkpoints, comparison and restore (`DiagramStates`, `DiagramComparisons`, `DiagramRestores`): course changed since a checkpoint; a removed edge is restored with the course of the state, whatever the default of the viewpoint
- [x] 1.6 Replay (`DiagramReplay`): a kept `edge.set` of one attribute keeps the other; a group whose edge another person changed in course only is reported with the current course
- [x] 1.7 Viewpoints (D6): write of each value, omitted (`orthogonal`), unknown value 400, audit with `fields` naming `defaultRouting`, system-defined read-only, package import with each value, without the field and with an unknown value (refused), re-import that changes it, change of the viewpoint of a diagram keeps the courses

## 2. Lines

- [x] 2.1 `state/routing.ts`, right-angled (D2): overlap on each axis and none, the four directions, equal gaps, gap of 0 and of 5 pt, a side of 4 pt (no grid line) and of 5 pt; 1, 2 and 50 bend points; aligned and not aligned neighbours, a neighbour that would make the line turn back; bend point inside a shape; shapes off the grid; container and content, overlapping shapes; self connection. Property test with shapes whose sides and gaps are at least 5 pt and bend points on the grid: every segment is horizontal or vertical, the line contains every bend point, the first and last segments are perpendicular to their sides, computed corners lie on the grid
- [x] 2.2 Curved (D3): 0, 1, 2 and 50 bend points, two equal neighbours, overlapping shapes, self connection; the curve passes every point; the tangent at both ends without bend points is perpendicular to the side; direction of the arrowhead
- [x] 2.3 Crossings (D4): which line makes the arc (UUID order), the same before and after a reload and for an edge just added at the end of the list; curved above and below, two curved; at exactly 6 pt from a corner (arc) and at 5.99 pt (none); common ends, touching, collinear; arcs at a distance of 7.99 pt (one arc) and 8 pt (two); hierarchy line; tab order of the lines unchanged
- [x] 2.4 Time (D4, REQ-072): lines and crossings of 400 shapes and 300 edges with two bend points each in at most 8 ms, of 4000 edges with two bend points each in at most 100 ms, each the median of 20 runs
- [x] 2.5 Place of a click among the bend points (drawn segment and curve piece), "Add bend point" by keyboard, the place of the name and the bounds of the edge in all three courses

## 3. Canvas and viewpoint dialog

- [x] 3.1 Menu and toolbar (D5): each course (Right-angled, Straight, Curved) by mouse and keyboard, current one marked, one undo step; to right-angled with points on and off the grid and points that fall together; not for readers, hierarchy lines and comparisons; texts in English and German
- [x] 3.2 New edges take the `defaultRouting` of the viewpoint of the view (D6): drawn, offered, connected element; each value
- [x] 3.3 `CanvasEdge.routing` through `fromViewEdge`, `edgeFingerprint`, the save, `diffOperations` (only changed attributes), the merge of operations of others, `localChanges.ts`, `undo.ts` (`SET_ATTRIBUTES`; undo of a removal brings the course back): an `edge.set` with only `routing` keeps the points and one with only `points` keeps the course (an absent attribute is not applied); offline changes with a replay and a conflict on the course; comparison of a checkpoint names "Course"
- [x] 3.4 Drag of a bend point (US-123) in each course: the draft is drawn in the course, Escape and changes of others discard it as before
- [x] 3.5 `ViewpointDialog.vue` and `ViewpointSummary.vue`: one field with the three options Right-angled, Straight, Curved in this order, Right-angled preselected, read-only for system-defined viewpoints
- [x] 3.6 Browser test with the real mouse (Chromium and Firefox): change the course, set and move a bend point in each course

## 4. Stories and documentation

- [x] 4.1 Stories of SCR-021 (three courses, a crossing) and SCR-031; axe without violations
- [x] 4.2 REQ-122 (owner decisions: no handles, simple way; AC6 arcs; notes), US-122 (`done`), `business-objects/diagram.md` and `viewpoint.md`, `docs/data-model.puml`, `docs/audit-event-catalog.md` (`defaultRouting` in `viewpoint.updated`), SCREENS.md, sprint plan, manual in English and German (`usage/diagrams.md`, `administration/metamodel-editing.md`, `administration/metamodel-packages.md`, API reference)
- [x] 4.3 All gates of "Before Pushing", complete backend `verify` included
