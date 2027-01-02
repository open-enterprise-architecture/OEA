# US-190: Edit entities in the table of the catalog

## Why

To maintain one value for many entities, a person moves between the table and the properties panel for every row.

## What Changes

- In a catalog, holders of `entity:write` edit the name, the description and the property values in the cell: F2 or Enter on the selected cell, Tab and Shift+Tab to the next and previous cell, Esc for the old value. Leaving the cell saves.
- The arrow keys move between the cells. A click on any cell selects its entity, a double click opens the change history.
- A cell that cannot be edited says why.
- **Changed behavior:** Enter on a name in such a catalog edits the name; it opened the change history before. The double click and the link "History" still open it.

Not included: editing several cells at once, pasting from a spreadsheet, editing in the web portal or in the state of a solution.

## Capabilities

### New Capabilities

- `catalog/catalog-cell-editing`: editing in the cells of a catalog

### Modified Capabilities

- `platform/main-window`: Enter on a name in an editable catalog

## Impact

- Contract and backend: none; `patchEntity` and `getEntityDetails` are used as they are
- Frontend: `features/catalog`
- Documentation: US-190, REQ-244, REQ-210, UC-06, SCREENS.md, sprint plan, manual
