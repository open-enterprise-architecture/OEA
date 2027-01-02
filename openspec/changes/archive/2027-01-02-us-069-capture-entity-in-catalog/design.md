# Design: US-069 Capture an entity in the catalog

## Context

Owner decisions of 2027-01-02: a plus icon at the top of the catalog, Tab through the columns, mandatory fields without a column in the properties panel, mandatory fields marked, a mandatory connection created before the entity is saved; the diagram works the same way. The batch write can create an entity with its connections only when the entity has an external ID, because the connections name it by that ID. An entity captured by hand has none.

## Decisions

### D1: `createEntity` with connections

The planned `POST /entities` is implemented. The request names the type, name, description, values and up to 20 connections, each with its type, direction and the entity at the other end. Everything is written in one transaction by the code path of the batch, with its checks and audit events. Mandatory values and connections are required. External IDs stay with the batch, which is idempotent. A connection of a scoping type needs `visibility-scope:assign`, as everywhere.

Alternative: the batch with a generated external ID. Rejected: an invented ID of a source system would stay in the data.

### D2: Candidates of a rule

`searchEntities` gets `mandatoryConnectionId`: the entities that the connection type allows at the other end and that the rule accepts, subtypes included. The server resolves types and subtypes, so that the client offers nothing the write would reject. `match=exact` finds entities of the same name.

### D3: The new row

The draft lives in the page of the catalog, not in the query result: paging, sorting and live updates do not touch it. The row is the first of the table, also of an empty catalog. Fillable are the name, the description and the properties of the type that the person may write; the other cells show a dash. Defaults of the metamodel are filled in. A connection catalog has no plus icon.

"Save" or Enter in a one-line field saves. Enter then opens the next empty row, so that several entities are captured with the keyboard alone; "Save" closes the row and shows the entity in the panel. Esc discards. An incomplete row names what is missing; each entry leads to its field, in the row or in the panel.

After saving, the rows are read again. When the entity is not among them because of a filter or the page, a notice says so.

### D4: The panel

The page teleports the form of the new entity into the properties panel, as the diagram does with its panel. A click on another entity shows that one; the row stays and takes the panel back when it gets the focus. Closing the tab or leaving asks about the unsaved row.

### D5: Same name

Checked when the name field is left and again before saving. The row names the entities of the type with that name. Saving then needs "Create anyway", as in the pop-up of the diagram.

### D6: Missing connection of an existing entity

`missingConnections` of the details holds the IDs of the rules without a connection. The panel offers a search per rule and the button "Add connection", which writes the connection at once with `createConnection`; no other change is needed for it, because writing a connection requires nothing of its ends (US-189 D3). In the state of a solution nothing is offered: a solution holds no connections.

On the canvas, an input for an entity with a missing connection is held back as for a missing mandatory value (owner decision 2026-12-17). A new shape is created at once and marked, so the connection is never a reason to hold back a creation.

## Assumptions

- The row creates an entity of the type of the catalog, not of a subtype.
- A mandatory switch (boolean) without a default starts as "no", as it is shown.
- Saving is an action of the person and not automatic with the last mandatory field: optional columns could not be filled otherwise.

## Risks

- A mandatory property that the person may not write is not required of them; the entity is then created without it and marked. That is the rule of every write (REQ-126).
