# Tasks

## 1. Model

- [x] 1.1 `edgeModel.ts` (D1): `addBendPoint` and `moveBendPoint` snap; segment from the place of the click; neighbour at the same place; loop of a connection to itself. Tests (`it.each`): 2.49 → 0, 2.5 → 5, ±99 998 → ±100 000 and beyond the limit; other points off the grid unchanged; 50th point set and 51st refused; loop with 1 new point has 4, all removed gives the computed loop
- [x] 1.2 `edgeModel.ts`: move by keyboard to the next line of 5 and 25 pt, from on and off the grid, at ±100 000

## 2. Canvas

- [x] 2.1 Click (D2): unselected, selected, moved by 3 px (sets) and 4 px (does not), right button, Ctrl/Alt/Meta held, press on one line and release on another, double click on a selected and an unselected line, triple click (one point), double click on a handle (removes one point, not two, and adds none), comment mode on line and handle, linking a note, press while the context menu is open, click without a press, hierarchy line, n-connection indicator (click and double click), reader; the `dblclick` listeners of line and handle are gone; the existing tests of `DiagramConnections.spec.ts` and `DiagramNConnections.spec.ts` that use the double click are rewritten
- [x] 2.2 Drag (D3): a move of 3 px is a click (removes), of 4 px a drag; one `edge.set` and one undo step for a drag with many moves, offline one kept gesture; released where the snapped draft equals the stored point (nothing sent), a point off the grid dragged and released near its place (snapped and sent); Escape, `pointercancel`, window blur and `canEdit` false (read only, merge of kept changes) through `cancelGesture`; change of the points by another person, by an own undo and by a read of the view, edge removed by another person; a drag does not remove the point by the click that follows; unmount during the drag leaves no listener, and the reason for `ConnectionEdges.vue` in `ALLOWED_LISTENERS` of `src/app/tabs/sources.spec.ts` still holds
- [x] 2.3 Keyboard and menu (D4): names, tab order line, indicator, handles; arrow keys with and without Shift (one undo step per press, no scrolling), Delete, Enter and Space remove the point and keep the edge, Ctrl+Delete on a handle starts the deletion of the connection from the repository, focus on the line afterwards and when the focused handle is removed by another person; menu entries of line and handle with mouse and keyboard (Shift+F10 and the context menu key on line and handle, the menu at the focused element), not for readers, hierarchy lines and comparisons; 51st point from the menu; texts in English and German, hint of the canvas
- [x] 2.4 Offline: set, moved and removed bend points are kept and replayed as before; no additional operation by opening, reading or replaying a diagram with points off the grid
- [x] 2.5 Colours (D5) of the name, the indicator and the handles
- [x] 2.6 Browser test with the real mouse (Chromium and Firefox) at zoom 1 and 0.5: select, set, double click, drag, remove, press on the line and release on the pane (no point, no pan); Tab to a handle and arrow key

## 3. Stories and documentation

- [x] 3.1 Stories of SCR-021: selected edge with bend points, contrast of the name of a connection of at least 4.5:1 in light and dark; axe without violations
- [x] 3.2 REQ-123 (owner decision, keyboard, AC4 to US-122, implementation notes, change history), US-123 (`done`; AC3 with the click, AC4 moved to US-122), US-122 and REQ-122 (take over US-123 AC4 and the second part of REQ-123 AC4 as a new AC5; the viewpoint default stays AC4), SCREENS.md, sprint plan, manual in English and German (`manual/usage/diagrams.md`, `manual/de/usage/diagrams.md`: bend points, the sentence of the grid section on bend points, keyboard)
- [x] 3.3 All gates of "Before Pushing"
