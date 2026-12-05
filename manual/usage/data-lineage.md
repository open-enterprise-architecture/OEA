---
title: Data lineage
covers:
  screens: [SCR-023]
  stories: [US-063, US-064, US-065, US-068]
---

# Data lineage

Data lineage shows how data flows between systems: where a data object comes from and where it goes. You model it with ordinary entities and connections and query it through the API. The page *Data lineage* draws the lineage as a graph; this page covers modelling, the page and the query.

You need `entity:read` (for example the role `viewer`) to query the lineage and to filter catalogs, and `entity:write` (role `enterprise-architect`) to model it. The types come with the TOGAF starter package 1.5.0 (see [Lineage types](../administration/metamodel-packages#lineage-types)); which types play which part is set in the [lineage model](../administration/metamodel-editing#lineage-model).

## Model data flows and the data they carry

1. Create the *Data Object*, for example *Customer Master*, and give it optional properties: *Data classification*, *Personal data categories* and *Data owner*.
2. Connect two systems by a *Data Flow*, for example from *SAP ERP* to *DWH*. A data flow runs between application components, application services, technology components and system software; its optional properties are *Protocol*, *Frequency*, *Personal data categories* and *Transformation description*.
3. Connect the data flow to the data object by *Carries Data*. The source of this connection is the **data flow**, not a system: a connection that starts at a connection. A flow can carry several data objects, and a data object can be carried by several flows.

A *Carries Data* from an application component is refused with `422 SOURCE_NOT_ALLOWED`, one to a data flow with `422 TARGET_NOT_ALLOWED`. Connections of connections go **one level deep**: a new connection whose source or target is itself a connection at a connection (for example a *Realized By* at a *Carries Data*) is refused with `422 CONNECTION_DEPTH_EXCEEDED`, which names the source or the target. Connections that exist stay.

Tasks join the lineage through the BPMN data associations: a task with a *Data Output Association* to a data object is a **writer**, shown upstream with its *Transformation type*; a task with a *Data Input Association* from the data object is a **reader**, shown downstream.

## The page *Data lineage* {#page}

Choose *Data lineage* in the menu. You need `entity:read`.

1. **Start:** search a data object or a system by name (at most 255 characters) and choose it. The details of an entity and the context menu of a shape in a diagram open the page with the entity as start (*Show lineage*).
2. **Direction:** *Downstream*, *Upstream*, *Both* or *Impact*, as in the query below.
3. **Depth:** a whole number from 1 to 100 (50 by default). Another value is refused with a message and is not queried.
4. **Filter:** at most 50 types; the 51st is refused with a message. For a system as start you can also choose a **data object**, so that only the flows that carry it are followed; *Remove the data object* clears the choice.

The choice is kept in the address of the page, so you can copy it or return to it with the back button.

The graph lies in layers from left to right along the flows, for every direction: a flow always runs from its source on the left to its target on the right. **Systems** are boxes and **tasks** (readers and writers of a data object) rounded boxes. An arrow is a **data flow** named by the data objects it carries: the first two names and *+N* for more, *+N or more* when the list is cut. A dashed arrow is a data association; the arrow of an output shows its *Transformation type*, or *Restricted* if you may not read it. The marks are written in text: *Start*, *Origin*, *Sink* and *Impact*. A cycle is announced by *Cycle detected*, and its arrows are marked *(Cycle)* and drawn dashed in red.

Zoom and pan the graph with the mouse or the buttons, and *Fit view* shows everything. Click a box or an arrow, or reach it with Tab and press Enter, to select it. A right click, Shift+F10 or the context menu key offers *Show details* and, on a box, *Show lineage from here*, which makes it the start.

A graph shows at most **500 nodes**; the others are listed in a table below it with the same menu, and a notice says so. *The lineage is incomplete* tells that the query reached its limit of 5000 nodes or 10000 edges. *No lineage for this entity* means that no flow carries the start. *The lineage model is incomplete* means that the data object, data flow or *Carries Data* type is not set; a metamodel administrator sets it in the [lineage model](../administration/metamodel-editing#lineage-model). With `metamodel:write`, the notice has the button *Open the lineage model*, which opens that section. If the start no longer exists, the page says so.

## Query the lineage

```bash
curl "${auth[@]}" -X POST "$OEA/views/lineage/query" -H 'Content-Type: application/json' \
  -d '{"startEntityId": 42, "direction": "downstream", "maxDepth": 50}'
```

| Field | Meaning |
|---|---|
| `startEntityId` | required: a data object or a system (not a connection) |
| `direction` | `downstream` (consumers), `upstream` (sources), `both` (the default, the union of both walks) or `impact` (`downstream` with `impact: true` on each node) |
| `maxDepth` | 1 to 100, default 50 (`400` outside) |
| `metatypeIds` | at most 50 entity types (`400` above); keeps only the nodes of these types and their subtypes, the edges stay |
| `dataObjectId` | only for a start that is a system: follows only the flows that carry this data object |

From a **data object** the query follows the flows that carry it: `downstream` from their origins, `upstream` from their sinks. From a **system** it follows the flows from or to it, hop by hop. The answer lists the `nodes` (systems and tasks, with `depth` and `roles`: origin, intermediate, sink, reader, writer; the start is never a node), the `edges` (data flows, each with the data objects it carries in `carriedBy`, at most 50 with `carriedByTruncated`; and the data associations of tasks), the `paths` (at most 100) and the flags `cycleDetected` and `truncated`. At most 5000 nodes and 10000 edges are returned. Deleted entities are left out.

Errors: `404` for an unknown or deleted start, `422` for a connection as start, an unknown entity type in the filter or a `dataObjectId` that is no data object, and `422 LINEAGE_MODEL_INCOMPLETE` when the data object, the data flow or *Carries Data* is not set in the lineage model. The only property value returned is the *Transformation type* of a data output, and only if you may read it; otherwise the edge has `transformationRestricted: true`.

## Find data flows with personal data

Create a [catalog](./catalogs) of *Data Flow* entities, show the columns *Personal data categories* and *Protocol*, and filter by *Personal data categories is not empty* and, for example, *Protocol is JDBC*. A filter that matches nothing shows an empty table, not an error. An export of a catalog as CSV is not part of this release.
