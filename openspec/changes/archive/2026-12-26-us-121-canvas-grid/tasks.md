# Tasks

## 1. Grid

- [x] 1.1 `state/grid.ts` (D1). Tests (`it.each`): 2.49 → 0, 2.5 → 5, −2.5 → 0 (not `-0`), −2.51 → −5, ±99 997.5 and ±100 000 within the limits; box with a size of 0, 2.4, 5; next line from 7, 10, −7, with 5 and 25 in both directions
- [x] 1.2 `CanvasGrid.vue` and `state/gridPrefs.ts` (D2): pattern follows pan and zoom; thin lines at zoom 0.6 shown, 0.59 not; thick lines at 0.12 shown, 0.11 not; light and dark; storage damaged, blocked and empty
- [x] 1.3 Button "Grid" and `G` (D2), texts in English and German: with the focus in the canvas, in the name of a shape, in a note, in the pop-up, with Ctrl, Alt and Meta; two canvases side by side; reader, comparison, embedded diagram and merge of offline changes

## 2. Snapping

- [x] 2.1 Drag (D3): drop at 302.4 and 302.5; shape off the grid pressed without movement (no operation), moved, cancelled with Escape; nested shape and container; live geometry sent to the others on the grid; `snapToGrid` on only between `node-drag-start` and stop or Escape, so that an off-grid shape is drawn at its stored place after opening and a stencil drop, a bend point and a comment place are not snapped
- [x] 2.2 Resize (D4): free shape, container with content, live box snapped, press on a handle without movement (no operation); pool and lane horizontal and vertical: only the moved edge snaps (pool off the grid keeps its other edge), lane made 29 and 30 pt high gives 30, pool with one lane level made 31, 30 and 35 pt wide gives 35 at the moved edge, content off the grid holds the edge back to the next line outside it
- [x] 2.3 Arrow keys and placing (D4): arrow keys at 99 995 and 100 000 to the right (100 000 both times) and at −100 000 to the left; stencil dropped and chosen with Enter, "Add existing", "Add connected element", children (first child at header 25 pt, cell of 123 pt rounded to 125 pt), "Add existing" twice at the same visible centre (second one 10 pt offset, not on the first); hint of the canvas with the new steps in English and German; existing tests with the steps 1 and 10 pt (`keyStep`) or off-grid drop and resize values are adapted, not deleted
- [x] 2.4 Nothing snaps without a gesture (D5): a view off the grid read, merged with a change of another person, undone, restored from a checkpoint and replayed offline sends no additional operation
- [x] 2.5 Browser test with real pointer events (Chromium and Firefox): drag and resize at zoom 1 and 0.5 end on multiples of 5 pt

## 3. Stories and documentation

- [x] 3.1 Stories of SCR-021 with grid, hidden grid and reader; axe without violations; images of the other stories change only by the grid
- [x] 3.2 REQ-121 (5 pt and 25 pt, who sees it, D5, D6, implementation notes replaced by D1 to D3, change history), US-121 (`done`, implementation, AC2 precise), SCREENS.md, sprint plan (bend points on the grid belong to US-123), manual in English and German (`manual/usage/diagrams.md`, `manual/de/usage/diagrams.md`: grid, `G`, arrow keys, existing diagrams)
- [x] 3.3 All gates of "Before Pushing"
