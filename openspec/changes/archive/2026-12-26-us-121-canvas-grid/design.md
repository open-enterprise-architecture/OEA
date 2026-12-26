# Design

## Context

The canvas (`DiagramCanvas.vue`, SCR-021) keeps positions and sizes in pt with two decimals; the canvas library works in px (1 pt = 4/3 px). A gesture ends in `dragStop`, `resized`, `keydown` or a placement, and the difference to the confirmed state is sent as operations. `growContainers` and `layoutLanes` run after every gesture **and** when a view is read.

Owner decisions 2026-12-26: a grid of 5 pt with a thicker line every 25 pt, so that the centre of a shape of 90 × 30 pt lies on it; existing shapes snap only when they are moved or resized; only persons who may edit see the grid, and their choice is kept in the browser.

## Decisions

### D1 – The grid is a pure module in pt

`state/grid.ts` holds `GRID = 5`, `GRID_MAJOR = 25` and pure functions: `snap(value)` (nearest multiple, never `-0`), `snapBox(box)` (all four edges, width and height at least 5) and `nextLine(value, direction, step)`. The limits ±100 000 and 10 000 are multiples of 5, so a snapped value stays within them.

A value exactly between two lines goes to the larger one (`Math.round`): 2.5 → 5, −2.5 → 0.

### D2 – Lines behind the shapes, for editors only

A component `CanvasGrid.vue` draws the lines as an SVG pattern that follows pan and zoom, behind edges and shapes, `aria-hidden`, without pointer events. It is shown under the condition of the stencil list (`stencilsShown`), not `canEdit`, so that it does not flicker while offline changes are merged. Readers, comparisons, embedded diagrams and the web portal have neither lines nor button nor key.

- Lines closer than 4 px are left out: the thin ones below a zoom of 0.6 (5 pt = 6.67 px), the thick ones below 0.12. The comparison allows for rounding (20/3 × 0.6 is not exactly 4 in floating point), so that 0.6 and 0.12 still show them.
- Colours are tokens of the theme for light and dark; the thick line has a clearly higher contrast than the thin one, and neither is stronger than the border of a shape. The lines are decoration (WCAG 1.4.11 does not apply); snapping does not need them.
- Button "Grid" in the toolbar with `aria-pressed`. `G` toggles while the focus is in the canvas, without Ctrl, Alt or Meta, and not in an input, a text area or an editable element (names, notes, pop-up).
- State in `state/gridPrefs.ts`, one entry per device (`oea.canvas-grid.v1`), shown by default, shared by all canvases of the page; damaged or blocked storage gives the default and never an error, as for the stencil list.

### D3 – Dragging

The library snaps the dragged shape in absolute coordinates while it moves (`snapGrid` of 20/3 px; `useDrag` snaps the absolute next position before it subtracts the parent's, so nested shapes snap absolutely as well). `snapToGrid` is switched on only for the own drag of a shape: set in `dragStart` (the event comes synchronously before the first `updateNodes`) and reset in `dragStop` and `cancelGesture`. It is **not** a permanent prop of `VueFlow`, because the library then also:

- snaps every node once when it is mounted (`clampPosition` in the node wrapper): shapes of an existing diagram would be drawn up to 3.3 px beside their stored place and beside their edges, against D5;
- snaps `screenToFlowCoordinate`: stencil drops, the visible centre, comment places, the own pointer for the others and bend points (`toFlow`) would land on a grid of 5 pt, the last one being US-123;
- snaps the pointer of the resize handles, whose delta is then floored (`Math.floor`) from an off-grid start and gives no grid edges anyway (D4).

`dragging` sends the live geometry snapped in pt, so that the others (US-163) see the place where the shape will lie. At the drop the canvas snaps the absolute position in pt itself (`snap(pxToPt(...))`), because px cannot hold the grid exactly. What is nested in the shape moves by the same difference and keeps its place in it. Arrow keys of the library are off (`disable-keyboard-a11y`), so its own key steps do not apply.

A press without a movement of the pointer changes nothing: with the drag threshold of 1 px the library emits no `node-drag-start` and no `node-drag-stop`, so a shape off the grid stays there. Escape returns the shape to its place, off the grid as well.

### D4 – Resizing, keyboard and placing

- **Resize of a shape that is no pool or lane:** at the end all four edges of the resulting box are snapped (`snapBox`), so that position and size lie on the grid; the box sent live in `resizing` is snapped the same way. The resizer emits `resize-end` also after a press on a handle without movement (d3 `end`), with the unchanged box: the canvas snaps and changes only when a `resize` event came during the gesture, else nothing is sent.
- **Resize of a pool or lane:** only the edge that the handle moves is snapped; the edges that the stacking sets stay. `resizeSides` finds the moved edge by comparing `box.x` with the pool, so an unmoved edge off the grid must not be snapped. Where a minimum holds the moved edge back (31 pt beside one label band, 30 pt per lane, the room of the content), the edge goes to the next grid line outside it; this is computed in the gesture path (`resizeTo`, `resizeSides`), `stackLanes` stays unchanged (D5). In a vertical pool the same holds transposed; the reflection in `inFrame` keeps grid values on the grid.
- **Arrow keys:** the shape goes to the next grid line in the direction (from 7: right to 10, left to 5; from 10: right to 15), with Shift to the next thick line, within ±100 000 pt. The other axis is not touched. `keyStep` and its tests are replaced; a lane in a pool stays unmoved as today.
- **Placing** (stencil, "Add existing", "Add connected element", children of an entity): the top left corner is snapped (`placeNew`, `placeExisting`); the size stays the one of the viewpoint, which a person configured on purpose. `freePlace` checks the snapped place: otherwise a second "Add existing" at the same visible centre would no longer count as taken (the centres differ by up to 2.5 pt) and lie exactly on the first; the offset stays 10 pt. The children laid out in a container (`layoutChildren`) start at the next grid line inside the padding and header (24 pt becomes 25 pt), and their cells are rounded up to it.
- **Not snapped beyond what follows from the above:** "Insert lane" and a lane dropped into a pool (place set by the stacking, size of the viewpoint), the orientation of a pool (a reflection at its corner), collapsing and expanding a sub-process (drawn size only), nesting by drop (the container grows by `growContainers`), assignments and the change of the viewpoint (no geometry).

### D5 – Nothing snaps outside a gesture

`growContainers`, `stackLanes`, `layoutLanes`, `fromView`, the mount of a node (D3), the merge of changes of others, undo, checkpoints and the replay of offline changes stay as they are: they run without a gesture, and snapping there would change existing diagrams by opening them. A container that grows takes the edges of its content, which lie on the grid once the content was moved; around older content it may stay off the grid.

Undo returns a shape to its former place, off the grid as well.

### D6 – No check by the server

The server keeps accepting positions with two decimals. A check would reject every existing diagram and every offline change made with an earlier version, and the grid concerns the look, not the meaning. The "MUST" of REQ-121 is about the canvas; REQ-121 is made precise accordingly, its implementation notes (10 px, `:snap-to-grid` as a prop, CSS background) are replaced by D1 to D3.

### D7 – Security

No security aspect: no new operation, endpoint or permission, no change of input limits (the server checks positions as before, D6). Hiding the grid for readers is presentation only and grants nothing. The stored preference is one boolean per device without personal data; damaged storage gives the default (D2).

### Assumptions

- Sticky notes and comment markers are no shapes of entities (US-121 names entities) and keep free positions; owner to confirm in the pull request.

## Risks

- **Diagrams with old and new shapes:** an old shape can lie up to 2.5 pt beside a new one until it is moved. Accepted by the owner.
- **Rounding in px:** the drop snaps in pt (D3); tests check values without decimals.
- **Performance:** one SVG pattern, no element per line; pan and zoom change attributes only.
