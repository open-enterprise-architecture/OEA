---
title: Concepts
covers:
  screens: []
  stories: []
---

# Concepts

This page explains the terms the rest of the manual builds on and how they relate. Each section links to the page that describes the details.

## The repository

The **repository** is the current state of your architecture: every entity, every connection and its values as they are in operation today, with the history of each change. Everything else in OEA is a view of the repository, or a planned change of it.

- Catalogs, diagrams, dashboards and the portal show the repository.
- Solutions and plateaus plan changes; the repository changes only when a solution goes live.
- Some screens still say *catalog* where they mean the repository, for example the basis *Current catalog* of a plateau or *Changed in the catalog since capture* in the comparison of a solution.

## The metamodel

The **metamodel** says what the repository may contain. A new instance starts without entity types: you import a [metamodel package](../administration/metamodel-packages), for example the TOGAF starter package, or define your own types on the page [Metamodel](../administration/metamodel-editing).

**Entity type** (also *metatype*)
: A kind of thing in your architecture, for example *Application Component*, *Data Object* or *Business Process*. An entity type has properties and optionally a base type and a layer.

**Connection type**
: An entity type whose entities connect two others, for example *Data Flow* or *Composition*. It names the entity types a connection may start at (*allowed sources*) and end at (*allowed targets*). Whether a type is a connection type is fixed when it is created. See [Connection types](../administration/metamodel-editing#connection-types).

**Property**
: A field of an entity type with a data type: short or long text, whole number, yes/no, date, URL or selection list, with limits such as a maximum length. Properties can be grouped in categories, made mandatory from an effective date, and restricted so that only some roles see or write their values ([Property visibility](../administration/property-visibility)).

**Base type**
: An entity type can inherit all properties of another one, its base type. A connection type inherits only from a connection type.

**Layer**
: Sorts entity types by their kind of content, for example *Business*, *Data*, *Application* and *Technology*. Dashboard charts group by layer.

## Entities: components and connections

An **entity** is one element of your architecture in the repository, for example the application *CRM System*. It belongs to exactly one entity type, has a name, a description and the values of its properties, and every change creates a new version ([Change history](../usage/change-history)). There are two kinds:

| | Component | Connection |
|---|---|---|
| What it is | a thing: an application, a data object, a server, a process | a directed relationship between two entities: a data flow, "runs on", "contains" |
| Entity type | an ordinary entity type | a connection type |
| Ends | none | exactly one source and one target, fixed for its lifetime |
| Values | name, description, properties | the same: a connection is an object of its own, for example a data flow with its protocol |
| In a diagram | a shape | an edge between two shapes |

The browser in the sidebar lists the two kinds separately under *Components* and *Connections* ([Browser](../usage/navigation#browser)). Some pages call a component an *element*.

How they relate:

- A connection always connects two entities, and its connection type decides which entity types may be its ends. There are no cardinalities.
- A connection can start or end at another connection, if its type allows it, for example a *Carries Data* from a data flow to the data object it carries. This goes one level deep ([Data lineage](../usage/data-lineage)).
- When an entity is deleted, its connections are deleted with it, and restored with it ([Deleted entities](../usage/deleted-entities)).
- Components can also be arranged in a **hierarchy**, a parent with children, in the browser. If a connection type is marked as the [composition](../administration/metamodel-editing#composition), placing a component under another one also creates such a connection.

## Views of the repository

**Catalog**
: A table of the entities of one entity type, with the columns, filters and sorting you choose. A catalog is personal or shared ([Catalogs](../usage/catalogs)).

**Viewpoint**
: Says which entity types and connection types belong to a kind of view, which **notation** it is drawn in (*Generic*, *ArchiMate 3*, *UML* or *BPMN 2.0*) and how each type looks ([Viewpoints](../administration/metamodel-editing#viewpoints)).

**Diagram**
: A drawing on a canvas, always with one viewpoint. A shape is a view of an entity and an edge a view of a connection: a new shape creates an entity and a new edge a connection, a changed name or value changes the entity, and *Remove from diagram* leaves the entity in the repository. An entity can appear in many diagrams ([Diagrams](../usage/diagrams)).

**Dashboard**
: A grid of text, table, KPI and chart widgets for readers ([Dashboards](../usage/dashboards)).

**Portal**
: The read-only view of the shared catalogs and dashboards for people who only read the architecture ([Portal](../usage/portal)).

**Navigation tree**
: Folders that arrange catalogs, entities, solutions and diagrams for finding them ([Navigation tree](../usage/navigation)).

### How a type gets its look: the notation mapping

The look of entities in a diagram is not a property of the entity or of its type, but of the viewpoint. The same *Application Component* can be an ArchiMate shape in one viewpoint and a generic box in another.

1. The viewpoint chooses its **notation**.
2. Its **notation mapping** chooses, for each of its types, an **element** of that notation and optionally a **color**: a shape for an entity type, for example *Application Component* of ArchiMate, and a relationship for a connection type. Only elements of the chosen notation that fit the kind of type are offered.
3. A type without an element is drawn as a generic box, a connection type as a generic arrow.
4. **Default sizes** per type are optional and independent of the mapping: width and height of a shape, length of a connection.

Viewpoints of a metamodel package bring their mapping with them and are read-only; your organization's viewpoints are changed with `viewpoint:manage`.

## Planning change: solutions and plateaus

**Solution**
: The container of one change initiative, for example a platform migration. It has an architecture vision and holds its planned changes, the **deltas**: entities it creates (*new*), changes (*modified*) and retires (*retiring*), and the documentation it revises. Nothing reaches the repository before the solution **goes live** ([Solutions](../usage/solutions)).

**Plateau**
: A named, stable state of the whole architecture. The **baseline** is the state in operation today; **target** and **transition** plateaus are planned states, each following a **predecessor**. When a plateau goes live, it becomes the new baseline and the old one is **realized** ([Plateaus](../usage/plateaus)).

How they relate:

```text
 Repository ── Baseline ──► Transition 2027 ──► Target 2028
 (today)        (plateau)     │                   │
                              ├ Solution A        └ Solution C
                              └ Solution B
```

- A solution works either without a plateau, in **project mode**, or toward one target plateau, in **plateau mode**. This is chosen when the solution is created and cannot change.
- In project mode, the solution starts from the repository and goes live on its own.
- In plateau mode, the solution starts from what its plateau's **basis** says: the repository as it is (*Current catalog*), or the predecessor plateau with the changes of its active solutions applied (*Content of the predecessor*), along the chain of predecessors.
- A plateau-mode solution has no go-live of its own: all active solutions of a plateau go live together when the plateau goes live, in a fixed order. Only the plateau that directly follows the baseline can go live.
- When a field or a documentation chapter was changed meanwhile, in the repository or by an earlier solution, the go-live stops with a **conflict** that is resolved before anything changes.

## Documentation and diagram languages

Entities can be documented in **documents**: one per entity and **document collection**, for example *Arc42 Architecture*, made of nested **chapters** with versions. An administrator defines the collections with their chapter templates and assigns them to entity types ([Documenting entities](../usage/entity-documentation)). Solutions revise documentation in their own copy until they go live.

OEA has two kinds of diagrams:

| | OEA diagram | Diagram in a chapter (Mermaid, PlantUML, Draw.io) |
|---|---|---|
| Where | its own object, opened from the browser, the navigation tree or *Diagrams* | a code block inside a chapter of a document |
| Content | shapes and edges that are entities and connections of the repository | free drawing, not connected to the repository |
| Changes | create and change entities and connections of the repository | change only the chapter |
| Notation | the viewpoint with its notation mapping | the language of the block |

Where each one can be used:

| Kind | In a chapter | Elsewhere | Needs |
|---|---|---|---|
| **OEA diagram** | yes, embedded read-only by *Insert diagram* (block `oea-diagram`) | the diagram editor | a viewpoint |
| **Mermaid** | yes, block `mermaid` | – | nothing; drawn in the browser |
| **PlantUML** | yes, block `plantuml` | – | the PlantUML server, switched on by an administrator |
| **Draw.io** | yes, block `drawio`, edited in the Draw.io editor | – | the Draw.io editor, switched on by an administrator |

Text widgets of dashboards and the architecture vision of a solution do not draw diagrams. See [Diagram rendering](../administration/diagram-rendering) for the services.

## What can be configured

| Area | What | Who | Where |
|---|---|---|---|
| Metamodel | entity types, connection types, the composition, base types, properties and categories, layers, translations | `metamodel:write` | [Editing the metamodel](../administration/metamodel-editing) |
| Metamodel | import of packages, lock mode (changes only by import) | administrators | [Metamodel packages](../administration/metamodel-packages), [Locking](../administration/metamodel-editing#lock-mode) |
| Metamodel | organization model and lineage model: which types play the parts of assignments and data lineage | `metamodel:write` | [Organization model](../administration/metamodel-editing#organization-model), [Lineage model](../administration/metamodel-editing#lineage-model) |
| Documentation | document collections with chapter templates and the entity types they are offered for | `metamodel:write` | [Document collections](../administration/metamodel-editing#document-collections) |
| Views | viewpoints with notation, notation mapping, default sizes; the diagram setting *Ask 'New parent?'* | `viewpoint:manage` | [Viewpoints](../administration/metamodel-editing#viewpoints) |
| Views | shared catalogs, shared dashboards, the navigation tree | `catalog:manage`, `dashboard:manage`, `viewpoint:manage` | [Catalogs](../usage/catalogs), [Dashboards](../usage/dashboards), [Navigation tree](../usage/navigation) |
| Access | identity providers, roles of your own, roles granted through IdP groups | administrators | [Identity providers](../administration/identity-providers), [Roles and permissions](../administration/roles-and-permissions) |
| Access | who sees and writes the values of each property | security administration | [Property visibility](../administration/property-visibility) |
| Access | service accounts for external systems | administrators | [Service accounts](../administration/service-accounts) |
| System | PlantUML and Draw.io services | administrators | [Diagram rendering](../administration/diagram-rendering) |
| System | database roles, request limits, key rotation | operators | [Operations](../administration/operations) |
