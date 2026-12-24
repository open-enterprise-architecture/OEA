# Design

## Context

- `DiagramCanvas.vue` holds the palette (a row of buttons, for `bpmn2` in groups), `dragPalette`, `drop`, `addNew`, `addExisting` and `dropInto`. `addNew` adds a shape with `editing: true`; it is sent once `rename` gives it a name.
- `AddExistingDialog.vue` searches with `searchDiagramEntities` after 300 ms, falls back to the entities known on the page when the request fails, and greys out entities with a pending deletion.
- `searchDiagramEntities` filters by a part of the name and by one metatype, ordered by name. An exact name can lie behind many longer ones, so a page of 8 does not answer whether it exists. `DiagramViews.search` builds an escaped `ILIKE` pattern for `EntitySearchStore.page` and `count`; the reference search of the details panel (`DiagramViews` around line 598) uses the same store methods. The client already trims `q` and leaves a blank one out (`diagramView.ts`).
- Entity names are not trimmed by the server: neither `entity.create` of the session (`OperationParser`) nor the batch strips them, so a stored name can have spaces around it (imports, API calls).
- `PanelResizer.vue` moves any value between two limits (`edge`); its test ID is fixed to `resizer-sides` for an `edge`. `panelLayout.ts` keeps explorer and properties on the device.
- The work area is a container: at 1,024 px with both side panels it is 480 px wide, and the diagram page has 448 px inside its padding (`p-4` below `@xl`). At `@3xl` the thread panel and the comparison panel stand beside the canvas column and narrow it; a side of two sides is at least 360 px, so 328 px inside the padding.
- The canvas keeps the drop on `<VueFlow>`; notes, thread markers, presence and comparison marks are overlays above it, so a drop on them reaches no handler today.
- The keydown handler of the canvas surface closes menu and panel on Escape, moves the selected shape with the arrow keys and removes it with Delete when the target is no `input`; `undoKey` and `gestureKey` listen on the document. Keys in a pop-up inside the surface would reach all three.
- `selectShape` of a shape hidden in a collapsed sub-process expands the sub-process (design D3 of us-074-bpmn-pools-and-lanes), which is a change that is sent.
- `settle` keeps `shapes.value` as it was before the call and restores it when `reconcileAssignments` refuses (an assignment that needs `entity:delete`, or the limit of new connections); `dropInto` ignores that answer.
- `canEdit` is false while the page does not allow editing (reconnecting, write access withdrawn, comparison) and during a merge or restore; the row of buttons, "Add existing" and its dialog are shown only while it is true.
- An entity may have several shapes in a diagram (diagram-canvas, "Shapes of a diagram").

## Decisions

### D1: `match=exact` in the entity search

`GET /views/diagrams/{id}/entities` gets the query parameter `match` (`contains`, default, or `exact`). `exact` keeps the entities whose name equals `q` ignoring case and leading and trailing spaces, with `%` and `_` literal; a blank `q` finds nothing with it. Another value, also another case such as `EXACT`, answers 400 (the generated interface passes the value as a string, so the controller checks it and raises `InvalidRequestFieldException` for `match`). Permission, paging, order, the 422 for `metatypeId` and the limit of 255 stay. It reads only and is not audited.

- The store gets the mode as a parameter of `page` and `count`; the reference search keeps `contains` and is unchanged. `exact` compares `lower(btrim(e.name)) = lower(?)` with the stripped `q`, no pattern: stored names are not trimmed (Context), and `%`, `_` and `\` need no escape. The type filter (`metatype_id = ANY`, index `entities_active` or `entities_active_name`) narrows the rows first; `ILIKE` and `lower()` fold case alike.
- The client sends `match=exact` only with a name that is not blank ("Create" is disabled for a blank one); the server answers an empty page to `exact` without `q`.
- Visibility: read access to entities is the permission `entity:read` of the caller; there is no read restriction per entity name, so "an entity he may not read is not offered" (US-171 AC3) holds through the permission of the endpoint.
- Latency (REQ-145 AC3): the search of the pop-up (`contains`, one metatype, `pageSize=8`) answers within 300 ms at the 95th percentile with 10,000 entities of the type, measured by a latency test as `SolutionLandscapeLatencyIT`.

*Alternatives:* exact names first in the normal search changes the order "Add existing" shows. Reading pages until the name is found costs an unknown number of requests.

### D2: The stencil list belongs to the canvas

`StencilList.vue` stands on the left of the canvas surface inside `DiagramCanvas.vue`, not in the explorer: it depends on the diagram, and two diagrams can be open side by side. It shows when the page grants writing: a new prop of the canvas (`stencils`), set by `DiagramPage.vue` to `canWrite && !comparing`, together with `interactive`; a reader, a comparison and an embedded diagram (`OeaDiagramBlock.vue` sets neither) have none. Whenever `canEdit` is false (reconnecting, merge, restore, write access withdrawn) the list is disabled instead of removed, so that the canvas does not jump; it is not tied to `canEdit` as the row of buttons was.

Every type is a row with its symbol and name: in `bpmn2` the outline and marker of its notation element, else a box in the color of the visual hint with the abbreviation. The outline moves out of `EntityShape.vue` into one component both use. The groups of `bpmn2` stay as headings. The search keeps the types whose name contains the text, ignoring case and spaces around it; groups without a match disappear, and without any match a text says so. The search text is not kept.

The rows are buttons in a list with one tab stop; arrow up and down, Home and End move between them, Enter and Space choose. A click chooses as well, which also serves touch devices, where HTML drag and drop does not exist.

Drag and drop: `dragover` and `drop` move from `<VueFlow>` to the canvas surface, so that a drop on a note, a thread marker or a mark of another person opens the pop-up at that place as well; the point is `screenToFlowCoordinate` of the pointer, which holds at every zoom. The canvas takes only a stencil of its own list: the data type of the drag carries the ID of the canvas, so that a stencil dragged onto the diagram of the other side of the work area is refused (no drop effect), whatever its viewpoint allows.

### D3: Width and collapsed state

| Value | px |
|---|---|
| Default width | 200 |
| Limits | 160 to 360 |
| Canvas beside it at least | 280 |
| Collapsed strip | 40 |

The edge is `PanelResizer` with `edge`; its test ID becomes a parameter (the label already is one). Its upper limit is `min(360, space − 280)`, so that the canvas keeps 280 px; the chosen width is stored, the shown one follows from the space. When list and canvas have less than 440 px (160 + 280), the strip of 40 px stands beside the canvas and the list lies over the canvas, closed at first, opened by the button of the strip and closed by button, Escape or after a stencil was chosen or dragged out, the focus then on the button of the strip; the stored state does not change. Width and state are one entry per device (`oea.stencils.v1`), shared by all diagrams; damaged or missing values give the default. The space is that of the canvas column, after the details, thread and comparison panels beside it, measured with a `ResizeObserver`: at 1,024 px with both side panels it is 448 px (beside), on one of two sides of 360 px it is 328 px (over the canvas).

### D4: The pop-up

`StencilPopup.vue` opens at the place of the drop inside the canvas surface, with the type as heading and the cursor in the name field. It is a non-modal dialog, so that the place stays visible; it follows pan and zoom and is moved so far that it lies completely in the surface. It is placed absolutely in the surface, without `Teleport`, and its list of matches is part of it, not a popover of its own, so that the container of the work area and `overflow: hidden` of the surface do not cut it; it is at most 320 px wide and never wider than the surface less 16 px, which fits the canvas of 280 px. No shape, entity or operation exists before the choice, so "Cancel" and Escape leave nothing to undo.

- The field is a combobox: after 200 ms without a key the entities of this type are searched with the trimmed text (`metatypeId`, `pageSize=8`), listed as "existing"; more matches are counted in a text ("12 more – type more of the name"). An empty or blank field searches nothing. An answer that is no longer the latest is ignored. A refused answer (429, 5xx) shows its message, as "Add existing" does; a failed request and 401 are D8.
- Arrow keys choose an offered entity, Enter takes it. Without a chosen one, Enter and "Create" create a new entity. Nothing is preselected, and another text drops the choice, so that Enter never takes an entity by accident.
- Name: trimmed, 1 to 255 characters; "Create" is disabled for a blank name. The field has `maxlength="255"`, which counts UTF-16 units as `OperationParser.MAX_NAME` does.
- An entity whose deletion is pending is listed greyed out and cannot be chosen.
- A second drop or stencil replaces the open pop-up. A click beside it leaves it open, because a typed name would be lost.
- When editing is impossible for a moment (`canEdit` false: reconnecting, merge, restore), the pop-up stays and its buttons are disabled; it is therefore not rendered under `v-if="canEdit"` as "Add existing" is. It closes when the write access is withdrawn (`lostWrite`), a comparison starts, the diagram is deleted or the viewpoint no longer allows the type, with a notice for the last.
- Keys: the pop-up stops the propagation of every `keydown`, so that Escape does not close the panel of the canvas, arrow keys and Delete on its buttons do not move or remove the selected shape, Shift+F10 opens no menu, and Ctrl+Z does not reach `undoKey` on the document; Escape closes only the pop-up.
- Tabs: in a tab in the background (US-173) the pop-up stays with its text and no key reaches it; a running search may answer and is shown on return. The name in the pop-up is no unsaved input of the tab: nothing exists before the choice, so the tab gets no mark and closing it does not ask, as for a search text.

Focus: after placing, the new shape is selected and the canvas surface has the focus, so that the arrow keys move it; after cancelling it returns to the stencil, or to the button of the strip when the list lies over the canvas and was closed. Number of matches, "already exists" and errors are announced (`role="status"` or `alert`).

### D5: The same name

On "Create" the client asks with `match=exact` for the type, whatever the list shows, because Enter can be faster than the search. When an entity has this name, nothing is created; the pop-up names it and offers "Use existing" (focused) and "Create anyway". With several, the first 8 are listed to choose from. A changed name starts over. New shapes of the canvas that the server has not confirmed yet are compared as well (they have no entity ID to place again); for them "Show" selects the shape instead of "Use existing". "Use existing" of an entity that has a shape on the diagram leads to D7. An entity of the same name whose deletion is pending is named, greyed out and cannot be used; only "Create anyway" is offered for it.

The check answers before anything is placed; the place and the container are taken when the shape is placed, not at the drop, so that a container moved meanwhile is found where it is.

A refused check (429, 5xx, 403) says that the name could not be checked and offers "Create anyway" and "Check again". The check is a help and no rule: two people can still create the same name at the same moment, as with every other way to create an entity.

### D6: Placing

- **New entity:** `placeNew` with the name, without `editing`, then `dropInto` as today: in a container it becomes a child of the container's entity, a data object or data store without a parent, in a lane of an organizational unit or role an assignment (`reconcileAssignments`). Shape, entity and parent go out in one candidate, so one batch and one undo entry; Ctrl+Z takes the creation back as `entity.delete` with `undoOf` (collaboration-editing, "Creation undone").
- **Existing entity:** `placeExisting` at the place of the drop. In a container it is nested like a shape that was moved there (`settle`): the depth limit applies (the shape stays unnested at the drop with the notice), "New parent?" follows the setting (not for a data shape, an imported entity or a lane of an organizational unit or role), and its parent stays without a "Yes". `settle` is called with the list that holds the new shape while `shapes.value` does not hold it yet, so that its rollback (an assignment refused, the limit of new connections) takes the whole placement back: no shape, no operation, the notice of the refusal. An existing lane dropped into a vertical pool gets width and height swapped, as a new one in `dropInto`. The placement is one undo entry; a "Yes" to "New parent?" and the connections of the offer are entries of their own, as after a move.
- **Order of the questions:** "New parent?" first; "Show children?" opens only when that question is closed or was not asked, never at the same time; the offer of connections (`offerConnections`) is a notice and stays as today.
- **Selection:** the shape is selected with `selectShape`, which publishes it to the properties panel. A new entity has no ID until the server confirms it, so the panel shows the diagram until then (and while offline, until the merge), as after naming a shape today.
- By click or Enter there is no drop: the shape goes to the center of the visible canvas, on a free place, and is not nested, as today.
- The limits of 2000 shapes and 500 new entities are checked when the pop-up opens (shapes) and before placing (both).
- A refused placement (pending deletion, limits, rejected by the server) behaves as today: notice, and a rejected new entity is taken back (diagram-canvas, "Rejected new entity").
- `editing` stays in the shape for "Insert lane".

### D7: Already on the diagram

When the chosen entity has a shape on this diagram, the pop-up says so and offers "Show" (focused: selects the first of its shapes in drawing order with `selectShape` and centers it with `centreOn`; a shape hidden in a collapsed sub-process is reached as every selection reaches it, by expanding the sub-process, which is sent as a change) and "Place a second time". Nothing is added without this choice.

### D8: Without a connection

When the request fails without an answer, or is answered 401 because the login session has ended (`session-ended`, US-164), the pop-up says that existing entities of the repository cannot be searched, and lists the entities of this type known on the page that match (`knownEntities` and the results of earlier searches), as "Add existing" does; pending deletions are greyed out. "Create" compares with these and the unconfirmed new shapes only and then creates; the change is kept on the device as every other (US-164). When only the live session of the diagram is lost and the server answers the request, the search and the check work normally. The next key tries the server again. When Enter is faster than the search, the first "Create" shows the text about the connection and the next one creates, so that nobody creates unaware that the repository was not searched.

### D9: Other main specs

The "palette" of the main specs is the stencil list from now on; their behavior stays and they are not modified: bpmn-process-diagrams ("Grouped BPMN palette": the groups become headings of the list), diagram-nesting ("New element in a container", "Children of a placed entity", "New parent on moving a shape", which D6 applies to a placed existing entity), bpmn-data-objects ("Data objects do not nest"), diagram-checkpoints ("Read-only": no list in a comparison), diagram-viewpoint-change ("its palette"), collaboration-editing (the undo scenarios of a dropped new entity, "End of write access": the list is disabled), diagram-canvas ("New entity"), work-area-tabs ("State of a tab", "Unsaved inputs ask before they are lost": D4). The manual and SCR-021 use "stencil list".

## Risks

- The canvas component has 3,600 lines; list, pop-up and their state are separate components and modules, the canvas only places.
- Existing tests name a shape in the shape itself; they change to the pop-up. Test helpers hold this in one place.

## Deviations found during implementation

- `match` arrives in the controller as a string (the generated interface has no enum for a query parameter); the controller validates it (D1).
- The canvas takes the stencil list from the optional prop `stencils`; without it (a canvas mounted on its own, as in the specs and stories) it follows `editable`. `DiagramPage.vue` passes `canWrite && !comparing`.
- An existing lane that is dropped into a vertical pool keeps its center at the drop when width and height are swapped (D6). `DiagramEntity` got the optional `imported`, set by the searches of a diagram, because otherwise "New parent?" was asked for an imported entity, whose parent is locked.
- The announcement of the number of stencils is a polite live region (`aria-live`), not `role="status"`: the page has one status region for the collaboration state, which stories and specs address by role.
- The limit boundaries of shapes (2000/2001) and new entities (500/501) are tested at the canvas with lowered `CANVAS_LIMITS`; the unchanged 2000-shape spec of the canvas covers the real value.
