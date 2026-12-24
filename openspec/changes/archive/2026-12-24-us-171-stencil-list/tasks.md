# Tasks

## 1. Contract and backend

- [x] 1.1 `searchDiagramEntities` with `match` (`contains`, `exact`) (D1); Redocly lint, conventions, authorization check and its test, generated types
- [x] 1.2 `DiagramViews.search` and `EntitySearchStore` with the mode (D1); the reference search keeps `contains`. The result says which entities a package locks (`imported`). Tests: exact name in another case and with spaces around it, a stored name with spaces around it found, `%`, `_` and `\` literal, longer names not found, blank `q` finds nothing, other metatype and deleted entity not found, default and reference search unchanged, unknown value and `EXACT` 400, 403 without `entity:read`. Boundary: `q` of 255 accepted, 256 rejected with 400 in both modes
- [x] 1.3 Latency test of the search (D1, REQ-145 AC3): 10,000 applications, 20 searches for "auth" with `metatypeId` and `pageSize=8`, 95th percentile below 300 ms, as `SolutionLandscapeLatencyIT`

## 2. Stencil list

- [x] 2.1 One component for the symbol, used by the shape and the list (D2); the specs of the shape pass unchanged
- [x] 2.2 `StencilList.vue` with groups, search, one tab stop and arrow keys, drag, click and Enter; replaces the row of buttons; prop `stencils` from `DiagramPage.vue`; `dragover` and `drop` on the canvas surface (D2). Tests: allowed types only, groups, search with and without match, reader, comparison and embedded without list, disabled and not removed while reconnecting, during a merge and after the write access was withdrawn, drop on a note and on a thread marker opens the pop-up, a stencil of the other side of the work area is refused
- [x] 2.3 Layout module and edge (D3). Tests: width 159/160 and 360/361, canvas 280 (space 448 shows 168 px, the edge stops at space − 280), space 439/440, strip beside the canvas below 440, default by double click, damaged stored value, kept on the device, over the canvas with Escape and the focus on the button of the strip

## 3. Pop-up

- [x] 3.1 `StencilPopup.vue` (D4): place, follows pan and zoom, stays in the surface also beside a canvas of 280 px, combobox with the trimmed text, focus, announcements, cancel, replaced by another drop, 429 of the search with its message. Keys: Escape closes only the pop-up and not the panel, arrow keys and Delete on its buttons leave the selected shape, Ctrl+Z in it undoes nothing; in a tab in the background it keeps its text, the tab gets no mark and closes without a question. Boundaries: name 0/1 and 255/256, matches 8/9, search 199/200 ms; late answer ignored; Enter takes only a chosen entity
- [x] 3.2 Check of the name (D5): same name in another case, several, "Use existing", "Use existing" of an entity on the diagram leads to D7, "Create anyway", name changed after the notice, unconfirmed shape of the canvas with "Show", same name with a pending deletion, 429, 5xx and 403, Enter before the search, container moved during the check
- [x] 3.3 Already on the diagram (D7): show (first shape, centred), also in a collapsed sub-process (expanded and sent), second shape
- [x] 3.4 Without connection (D8): text, known entities, create, 401 of an ended login session as without connection, only the live session lost with the server answering, connection back, pending deletion
- [x] 3.5 While the pop-up is open (D4): reconnecting and merge disable its buttons, withdrawn write access, a comparison, deletion of the diagram and a viewpoint without the type close it

## 4. Placing

- [x] 4.1 New entity at the drop, in a container, a lane and a lane of an organizational unit, a data object without parent; existing entity at the drop, in a container (depth 10/11, "New parent?" yes and no, setting off, none for a data shape and an imported entity), an existing lane in a vertical pool turned, refused assignment in a lane takes the whole placement back, children question only after the parent question, offer of connections; the properties panel shows the diagram until a new entity is confirmed (D6). Limits: 2000/2001 shapes, 500/501 new entities
- [x] 4.2 No operation before the choice; one batch and one undo entry after it; Ctrl+Z of a placed new entity sends `entity.delete` with `undoOf`, of an existing one removes the shape; a "Yes" to "New parent?" is an entry of its own
- [x] 4.3 Existing specs changed to the pop-up through one helper; "Add existing", "Add connected" and "Insert lane" unchanged
- [x] 4.4 Texts in English and German; no unused keys

## 5. Browser, stories and documentation

- [x] 5.1 Browser test: drag a stencil with a real pointer onto the canvas at zoom 1 and another zoom; the shape stands at the drop
- [x] 5.2 Stories of SCR-021: list, pop-up with matches, same name, already on the diagram, offline, collapsed; not as the first story of the file
- [x] 5.3 `docs/screens/SCREENS.md` for SCR-021; manual in English and German with walkthrough
- [x] 5.4 Status of US-171, REQ-144 and REQ-145 with the calls of today; sprint plan; `python3 scripts/generate_traceability.py`

## 6. Checks

- [x] 6.1 Backend `verify`, frontend unit, stories, browser tests, type check, build
- [x] 6.2 Contract, OpenSpec strict, links, screens, traceability, Markdown lint, licenses
