---
title: Entity details
covers:
  screens: [SCR-012]
  stories: [, US-167, US-168]
---

# Entity details

The details of an entity open in a large window over the page you are on: its values, its connections, the diagrams that show it, its lineage, its documentation and its history. You open them with *Show details* on the name of an entity or in the [properties panel](./interface#select-and-open) of the main window, which shows the current state of the selected entity beside the page. The window only reads (except *Start* on the tab *Documentation*); you change values in the properties panel, see [Change in the properties panel](./interface#edit-in-panel), or in the details panel of a diagram.

You need `entity:read` (for example the role `viewer`). The portal has no *Show details*.

## Open the details

Right-click the name of an entity, or focus it with Tab and press Shift+F10 or the context menu key, and choose *Show details*. For an element the menu also offers *Show lineage*, which opens the [lineage page](./data-lineage) with the entity as start. You find the names in these places:

- the [catalogs](./catalogs), also the names of joined entities, and the dashboard tables;
- the [navigation tree](./navigation) and the browser of the explorer (also in the menu *…* of a component);
- the canvas of a [diagram](./diagrams), on shapes and on edges, and in its details panel;
- *Deleted entities*, the [change history](./change-history), the changes, the baseline and the comparison of a [solution](./solutions);
- the lineage page, the dialogs *Add existing* and the assignment search, and the connection panel of an edge.

## The tabs

Above the tabs an imported entity shows the badge *Imported – package name* (the version of the package is its tooltip). In the tab *Overview*, an entity that is an instance of a prohibited product shows *Product in use is prohibited – migration required* with the names of these products (the first 20, then *+N*), an SBB without an implemented ABB shows *SBB without ABB reference is only a product catalog entry*, and a reference architecture without an ABB and pattern shows *Reference architecture without ABBs and patterns is an empty blueprint*. None of them blocks a change; see [governance notices](./continuum#governance) and [imported building blocks](./continuum#imported).

- **Overview:** the type, the version, the description and the values. A value you may not read shows as *Restricted*. *Incomplete:* names the mandatory properties without a value. A deleted entity, which only holders of `entity:restore` can open, is marked *Deleted* with the time. A connection shows its source and target.
- **Connections:** one group per connection type and direction, for example *Data Flow – outgoing (3)*. A group loads when you open it, 50 entries at a time; choose *Load more* for the next ones. An entry names the connection and the entity at its other end.
- **Diagrams:** the diagrams that show the entity, with their viewpoint and the number of shapes. A click closes the window and opens the diagram; if you have unsaved changes on a diagram, you are asked first.
- **Lineage:** the lineage of the entity in both directions with the default depth, and *Open on lineage page*. A connection has no lineage.
- **Documentation:** the documents of the entity with their progress and *Open*, and the collections offered for it with *Start* if you hold `entity:write`; see [Documenting entities](./entity-documentation). The tab appears only if there is a document or an offered collection, and not for a connection, a deleted or proposed entity or in the state of a solution. *Start* is the only change this window makes.
- **History:** a link to the change history.

A name in the window, for example the other end of a connection, opens its details in the same window. *Back* returns to the entity before. Escape closes the window and puts the focus back on the name you started from.

## Live updates {#live}

The open details follow the changes of other people. If someone changes the entity, the open tab reads again within about 2 seconds and the changed fields, the version included, are tinted for 3 seconds; you stay on your tab. The tab *Connections* reads the open groups again when a connection of the entity changes. The tab *Diagrams* shows a diagram that starts or stops using the entity, or that is renamed, deleted or restored, but not one in which someone only moves or resizes a shape. The tab *Documentation* shows a document that someone starts, discards, reassigns or takes live, and the changed progress; the text of a document is not live. Only the open tab reads; the others read when you open them. If the entity is deleted, the tab *Overview* says *Deleted*, and if you may no longer read it, the window says so. The details in the state of a solution do not update live.

The avatars of the other people who have the same entity open show in the header of the window, as in [Catalogs](./catalogs#live); in the state of a solution they show who has the entity open in that solution. The details of an entity that exists only as a proposal of a solution show no avatars. In the state of a solution, the details now follow the changes to the solution's deltas: when someone captures, changes or removes a delta for the entity, the open tab reads again within about 2 seconds.

## Details in the state of a solution {#solution-state}

If you open *Show details* in the baseline, the changes or the comparison of a [solution](./solutions), the window shows the entity **as the solution sees it**: *Solution: name* and *State of the solution* mark it. A modified entity shows the name, description and values that the solution gives it, a retiring one is marked *Retiring*, and an entity that the solution proposes (a new entity) shows its proposed values and has only the tab *Overview*. Names inside the window open in the same solution. *Show repository state* leaves the solution.

The tabs *Diagrams*, *Lineage* and *History* show the repository, with a notice that says so: diagrams and lineage do not contain the changes of a solution.

## Through the API

- `GET /entities/{id}/details` returns the values, the counts of the connections per type and direction and the number of diagrams; `GET /entities/{id}/connections` and `GET /entities/{id}/diagram-usages` return the lists in pages of 1 to 200 entries (50 by default). A deleted entity answers `404` unless you hold `entity:restore`.
- `GET /solutions/{id}/entity-details` returns an entity, or a proposed one by `deltaId`, in the state of the solution; `GET /entities/{id}/connections` takes `solutionId` for the names and lifecycles of the other ends in the solution.
- `GET /views/entities` searches the active entities by name (at most 255 characters), without connections.

See the [API reference](../api/) for the fields.
