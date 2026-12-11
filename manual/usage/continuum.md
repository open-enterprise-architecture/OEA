---
title: Enterprise Continuum
covers:
  screens: [SCR-034]
  stories: [US-107, US-108]
---

# Enterprise Continuum

The Enterprise Continuum is the library of reusable building blocks: **Architecture Building Blocks** (ABB) describe what a capability needs, **Solution Building Blocks** (SBB) are the products and components that implement it. Building blocks are ordinary entities with their own types, so catalogs, history, permissions, diagrams and solutions work for them as for every other entity. The page *Enterprise Continuum* is the library view; this page covers the library, the form *New building block*, refinement and its rules.

You need `entity:read` (for example the role `viewer`) to open the library and `entity:write` (role `enterprise-architect`) to create building blocks. The types come with the [continuum package](../administration/metamodel-packages#continuum-package); which types play which part is set in the [continuum model](../administration/metamodel-editing#continuum-model).

## The library {#library}

Choose *Enterprise Continuum* in the menu. The page shows one column per value of the continuum level in their order (with the package: *foundation*, *common-systems*, *industry*, *organization*) and the column *No level* for building blocks without a readable level. Each column shows its first 50 building blocks as cards; *Load more* adds the next 50.

A card shows:

- the **name**, with *Show details*, which opens the [details](./entity-details) of the entity, and the **kind** *ABB* or *SBB*;
- for an ABB, *Refines* and the name of the refined ABB;
- for an SBB, *Implements* and the names of the implemented ABBs (the first 20, then *+N* for more), and the **governance status** (*approved*, *acceptable*, *deprecated* or *prohibited*);
- *Restricted* where you may not read the value: a level or a status that [property visibility](../administration/property-visibility) hides from you. A building block with a restricted level is listed under *No level*.

**Filters:** *Kind* (*All*, *ABB*, *SBB*) and *Name*, a part of the name of at most 100 characters, ignoring case. Both are kept in the address of the page, so you can copy it or return to it with the back button. Names are not unique: two building blocks with the same name on different levels are listed side by side.

Three notices replace the columns: *The continuum model is incomplete* while the entity types of the building blocks or the continuum level are not set (with `metamodel:write` the button *Open the continuum model* leads to the setting), *No building blocks yet.* for an empty library, and *No building block matches the filters.*

The page offers **no edit or delete action**. A building block is an entity: edit and delete it where you edit every entity, in a diagram of the viewpoint *Enterprise Continuum* with its details panel, through the [batch](./entities-batch) or in a [solution](./solutions). Its refinements and implementations are in the tab *Connections* of its details, under *Refines* and *Implements*, in both directions.

## Create a building block {#create}

With `entity:write`, *New building block* opens a form:

1. Choose the **kind**: *ABB* or *SBB*.
2. Enter the **name** (1 to 255 characters, not blank) and an optional **description** (up to 2000 characters).
3. Fill the properties of the type. An ABB has *Continuum Level*, *Maturity Level* and *ABB Governance Status* (all mandatory) and optionally *Industry* and *Specifications*; an SBB has *SBB Governance Status* (mandatory) and optionally *Continuum Level*, *Maturity Level*, *Vendor*, *Product Version* and *Evaluation Notes*. *Industry* is marked required while the level is *industry*.
4. For an ABB, search the **refined ABB** by name (at most one). For an SBB, search the **implemented ABBs** by name (up to 50; a 51st is refused with a message).
5. Choose *Create*.

The building block and its connections are written in one step: either all of it is stored or nothing. A rejected form stays open with your input, and each error stands at its field. Afterwards the card appears in its column.

| Field | Limit | Error |
|---|---|---|
| Name | 1 to 255 characters | `422` at *Name* |
| Description | up to 2000 characters | `422` at *Description* |
| Implemented ABBs | 0 to 50, each once | `400` above 50 or for a duplicate |
| Property values | up to 50 in the request | `400` above |
| Industry | needed on the level *industry* | `422 INDUSTRY_REQUIRED` at *Industry* |
| Refined or implemented ABB | an active ABB | `422` at the field; a deleted or unknown ABB, or one that is no ABB, is refused |

## Refinement and its rules {#refinement}

*Refines* connects an ABB to the more general ABB it refines; *Implements* connects an SBB to an ABB it implements. Two rules apply wherever a connection is written: in a diagram, through the form, the batch, `POST /connections`, the restore of a deleted entity and a solution.

- **No cycle:** a connection of *Refines* that would lead back to its source, also through several ABBs or to the ABB itself, is refused with `422 REFINEMENT_CYCLE`. The message names the cycle by the names of the entities, at most 20 of them: *Cycle detected: A → B → A*.
- **One refined ABB:** an ABB refines at most one ABB; a second *Refines* from it is refused with `422 REFINEMENT_NOT_UNIQUE`, which names the ABB it already refines. Several ABBs may refine the same one.
- **Industry:** an ABB on the level *industry* needs a value of *Industry* after every write. Removing it is refused with `422 INDUSTRY_REQUIRED`, also for a new ABB in a diagram, a version restore and a [solution](./solutions) delta. An SBB on that level needs none.

A connection that would break a rule when a **deleted entity is restored** stays deleted; the answer names it with the reason `refinement-cycle` or `refinement-not-unique`. Restoring such a connection alone is refused with `422`. In a diagram, a rejected save stores nothing and names the new connection (`newConnections[i]`) with its code.

The rules apply to the parts that the [continuum model](../administration/metamodel-editing#continuum-model) names; a part that is not set switches its rule off.

## Through the API

`GET /continuum/building-blocks` lists the building blocks (`entity:read`): `kind` (`abb` or `sbb`), `level` (the ID of a value of the continuum level, or `none`), `q` (0 to 100 characters), `pageSize` (1 to 200, default 50) and `cursor`. `POST /continuum/building-blocks` creates one (`entity:write`) with `kind`, `name`, `description`, `properties`, `refinesId` or `implementsIds`; it answers `201` with `entityId`, `version` and `connectionIds`, and the audit shows `entity.created` for the entity and each connection with one batch ID. A value of a restricted property needs one of its write roles (`403` otherwise). A read through an [override role](../administration/property-visibility#override-roles) is audited as `property-override-access` with the channel `continuum-library`.
