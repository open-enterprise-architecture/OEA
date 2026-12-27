# Design

## Context

An edge keeps its bend points in pt (`points`, at most 50); `ConnectionEdges.vue` draws the line and the handles of the selected edge, `edgeModel.ts` holds the pure functions, and `DiagramCanvas.vue` sends the difference to the confirmed state after every change of its model. The grid is `state/grid.ts` (US-121).

Owner decision 2026-12-27: a click on the line sets a bend point, a click on an existing bend point removes it. This replaces the double click for both and the double click of US-123 AC3.

## Decisions

### D1 – A gesture snaps, reading does not

`addBendPoint` and `moveBendPoint` snap the point with `snap` before `limit`. Points that a view brings, changes of others, undo, checkpoints and the replay of offline changes are not touched. An edge with other points off the grid keeps those when one is set or moved.

- The segment for a new point is found with the place of the click, before snapping, so that the point goes into the segment that was clicked.
- A new point that would lie on the bend point before or after it in the line is not added: it would be invisible and could not be told apart.
- A connection of a shape to itself without bend points is drawn as a loop of three computed points. A click on it stores those three, snapped, together with the new one; otherwise the loop would collapse. Removing the last bend point gives the computed loop again.
- Routing modes (US-122): the segment of a click and the middle of the longest segment are computed from the points of the line in `edgeModel.ts`, not from the drawn SVG path, and the hit area follows the drawn path. A curved or right-angled line of US-122 then brings its own drawn path and its own insertion rule without changing the gestures of this change.

### D2 – Click

- A click sets a point only if the edge was selected **when the pointer went down** on its line: pressing the line focuses it, and the focus selects it, so that the state at the click would always be "selected". Press and release are on the same line or handle; a press released elsewhere is no click.
- The pointer must not have moved by more than 3 px on the screen between press and release, on a line as on a handle; only the main button without Ctrl, Alt or Meta counts (Ctrl+click opens the context menu on macOS).
- Of a double click only the first click counts (`event.detail > 1` is ignored when the click before it has set or removed a point). Otherwise the second click would hit the handle just set and remove it. A double click on a line that is not selected selects it and sets one point, as the double click did before. The `dblclick` listeners of line and handle are removed; the indicator keeps its own (spec `diagram/n-connections`).
- While a comment is being placed (`commentMode`), a click on a line or a handle places the comment and changes no point, on a selected line as well. While a note is being linked (`linkingNote`), a click on a line or a handle only selects, as now.
- A press while the context menu is open only closes the menu: the press is counted as on an unselected line.
- The focus before the press does not matter: a field of the properties panel that loses it keeps its value as on any blur.
- A synthetic click of an assistive technology without a press only selects.
- A hierarchy line has no bend points. A reader selects only and sees no handles.
- The click on the n-connection indicator selects the edge and sets no point.
- The click on a line or handle stops there, as the click on the line does now, so that the pane click of Vue Flow does not clear the selection. Line and handles carry `nopan`/`nodrag`, so that a press on them never pans the canvas.
- Whether a comment is placed or a note linked is read when the pointer goes down, like the selection: the focus of the line places the comment and ends that mode before the click arrives.

### D3 – Drag

- A drag starts when the pointer has moved by more than 3 px after the press on a handle; up to there the gesture is a click (D2), which removes the point.
- The place during the drag is a draft of the canvas (edge, index, point on the grid, the points of the edge at the start) that only `edgeDraws` applies; the model changes once on release. So far every move changed the model: each was sent as an `edge.set` with its own undo step (moves during a send in flight were merged into the next one), and offline each was an own kept gesture with its own undo entry.
- Escape, `pointercancel`, a lost window focus and the loss of write access (`canEdit` false: read only, a lost connection without offline editing, a merge or restore of kept changes) discard the draft. Escape and the lost focus go through the existing `cancelGesture` of the canvas, so that no new listener on `document` or `window` is needed beyond the pointer listeners between press and release.
- Released where the snapped draft equals the stored point, nothing is sent. A point off the grid is always snapped by a drag; only Escape leaves it where it was.
- When the points of the edge differ from those at the start of the drag (another person, an own undo, a read of the view, the replay of kept changes), or the edge disappears, the draft is discarded: the index would name another point. The change of the other person wins, as with shapes.
- The click that the browser fires after the release of a drag removes nothing.
- Assumption: the others see the new place on release. Before, they saw intermediate places as a side effect; live places as for shapes (US-163) would need a new message and are not part of this story.

### D4 – Keyboard and context menu

- Each handle is a `role="button"` with `tabindex="0"` and the name "Bend point 2 of 3, SAP ERP → CRM Cloud", in the tab order after its line and its n-connection indicator. Handles exist only while the edge is selected, so they are reached from the line with Tab; Shift+Tab from the next line passes over them.
- Arrow keys move it to the next grid line, with Shift to the next stronger one (`nextLine`), each press one `edge.set` and one undo step, as for shapes. Delete, Enter and Space remove it.
- The handle handles its keys itself and stops them: Delete without modifier must never reach `keydown` of the canvas, which removes the selected edge from the diagram; arrow keys prevent scrolling. Ctrl+Delete goes on to the canvas and deletes the connection from the repository, as on the line. Escape, Ctrl+Z and G go on as everywhere.
- After a removal by key, click or menu the focus goes to the line, which keeps the edge selected; the same when the focused handle disappears through a change of another person.
- The handles keep their size on the screen (scaled with the zoom like the n-connection indicator), with a target area of 24 px (WCAG 2.5.8).
- Context menu of the line for persons who may edit: "Add bend point" at the pointer, or from the keyboard in the middle of the longest segment. Context menu of a handle: "Remove bend point"; the menu state names the handle. In a comparison, for readers and on hierarchy lines neither is offered.
- Shift+F10 and the context menu key on a handle open the menu of the handle; the handle handles them itself, because the canvas does not know which handle has the focus. The menu opened from the keyboard lies at the focused line or handle: the canvas positions it at `event.target` when it is an `Element`, not only an `HTMLElement` (so far a line put it at the corner of the canvas).
- With 50 bend points the 51st is refused with the existing notice, from the click and from the menu.

### D5 – Text colour

`fill-default` resolves to the colour of a border in the theme. The name of the connection and the number in the indicator use `var(--ui-text)`, the handles `var(--ui-bg)` with the primary colour as outline. A story checks the contrast of at least 4.5:1 of the name in light and dark, because axe does not judge SVG text.

### Security

No new input: `edge.set` and the save keep their authorization (`entity:write`), limits (50 points, ±100 000 pt, two decimals) and audit. The server does not check the grid.

## Risks

- **Points set by mistake:** a click on a selected line changes the diagram. Undo takes it back in one step, and a click on the point as well.
- **Focus and click order:** pointer, focus and click events differ between browsers; a test with the real mouse runs in Chromium and Firefox.
- **Removal by a short drag:** a press on a handle that moves 3 px or less removes the point (owner decision). Undo takes it back.
