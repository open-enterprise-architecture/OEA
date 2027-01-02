# Design: US-190 Edit entities in the table of the catalog

## Context

Owner decisions of 2027-01-02: existing rows are edited in the table too; editing starts with F2 or Enter on the selected cell; one click selects and a double click opens the change history, as before. REQ-244 asks for the operation and the rules of the properties panel.

## Decisions

### D1: One cell is edited at a time, with the operation of the panel

The query returns the values as text, without the version and without what the person may write. Opening a cell therefore reads `getEntityDetails`, and the metatype once for the inputs. Saving sends the one field with `patchEntity` and the version read.

Alternative: version and rights per cell in the query. Rejected: every page of every catalog would pay for what only the edited cell needs, and the values can be outdated when the cell opens.

### D2: Keys

| Key | On a selected cell | While editing |
|---|---|---|
| F2 | edits | – |
| Enter | edits | saves and selects the cell; opens a selection list |
| Shift+Enter | – | new line in a text |
| Tab, Shift+Tab | leaves the cells | saves and edits the next or previous cell that can be changed, also in the next row |
| Esc | – | restores the old value |
| Arrow keys | the next cell in that direction | as usual in the input |
| Space | selects the entity | as usual in the input |

The name stays the tab stop of a row; the other cells are reached with the arrow keys, so that Tab does not stop at every cell of a large table. On the name of a joined or deleted entity, Enter opens the history as before, and F2 says why the cell cannot be edited.

### D3: Leaving the cell saves

A click elsewhere and every move of the focus out of the cell save. An unchanged value writes nothing. A rejected input and a cell with a notice wait for the next key or change: a further click elsewhere sends nothing. When the save is rejected, the cell stays open with the input and the message, and no other cell opens. Sorting, filtering and paging wait for the save and do not happen when it is rejected, because the cell would disappear.

### D4: Changed meanwhile

As in the panel: a stale version is read again. If another field was changed, the value is sent again with the new version, up to three times. If the same field was changed, nothing is saved; the cell shows the other value with "Take over" and "Keep mine", and the next save stores the own value.

### D5: Table and panel

Editing selects the entity first, so that the panel shows it; unsaved inputs of another entity in the panel ask first, and the cell does not open. After the save the row shows the new value at once and the panel reads again. The rows are read again when no cell is edited, so that a sorted or filtered row does not jump away while the person works in it. The focus follows its entity.

### D6: Cells that cannot be edited

Decided by the column: an attribute of another entity (joined, source or target), a system field, a restricted property. Decided by the details: a locked field of an imported entity, a value the person may not write, a deleted entity. The reason shows in the cell until the next action and is announced.

## Assumptions

- Enter saves in a text with several lines too, because most texts in a table are short.
- Going back in the browser while a rejected input is open discards it.

## Risks

- The name, the description and the values of a connection in a connection catalog can be edited by the same rules; the ends cannot.
