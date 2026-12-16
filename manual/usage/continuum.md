---
title: Enterprise Continuum
covers:
  screens: [SCR-033, SCR-034, SCR-036]
  stories: [US-107, US-108, US-109, US-110, US-111, US-115, US-116, US-117, US-118, US-119]
---

# Enterprise Continuum

The Enterprise Continuum is the library of reusable building blocks: **Architecture Building Blocks** (ABB) describe what a capability needs, **Solution Building Blocks** (SBB) are the products and components that implement it. **Architecture patterns** record a proven solution to a recurring problem, and **reference architectures** compose ABBs and patterns into a blueprint that a [plateau](./plateaus#blueprint) can use. Building blocks are ordinary entities with their own types, so catalogs, history, permissions, diagrams and solutions work for them as for every other entity. The page *Enterprise Continuum* is the library view; this page covers the library, the form *New building block*, patterns and reference architectures, refinement and its rules, the notices of governance, imported building blocks and the [conformance analysis](#conformance-analysis).

You need `entity:read` (for example the role `viewer`) to open the library and `entity:write` (role `enterprise-architect`) to create building blocks. The types come with the [continuum package](../administration/metamodel-packages#continuum-package); which types play which part is set in the [continuum model](../administration/metamodel-editing#continuum-model).

## The library {#library}

Choose *Enterprise Continuum* in the menu. The page shows one column per value of the continuum level in their order (with the package: *foundation*, *common-systems*, *industry*, *organization*) and the column *No level* for building blocks without a readable level. Each column shows its first 50 building blocks as cards; *Load more* adds the next 50.

A card shows:

- the **name**, with *Show details*, which opens the [details](./entity-details) of the entity, and the **kind** *ABB*, *SBB*, *Pattern* or *Reference architecture*;
- for an ABB, *Refines* and the names of the refined ABBs (the first 20, then *+N* for more);
- for an SBB, *Implements* and the names of the implemented ABBs (the first 20, then *+N* for more), and the **governance status** (*approved*, *acceptable*, *deprecated* or *prohibited*);
- for a pattern, *Related* and the names of its related patterns in both directions (the first 20, then *+N*); a pattern has no governance status;
- for a reference architecture, its **governance status** (*proposed*, *approved* or *deprecated*, as for an ABB), *Composed of ABBs* and *Composed of patterns* with the names of the ABBs and patterns it is composed of (each list the first 20, then *+N*), and a warning icon while it has none, see [Reference architectures](#reference-architectures);
- the badge *Imported – package name* for an [imported building block](#imported), with the package version as its tooltip, and a warning icon for an SBB without ABB reference, see [Governance notices](#governance);
- *Restricted* where you may not read the value: a level or a status that [property visibility](../administration/property-visibility) hides from you. A building block with a restricted level is listed under *No level*.

**Filters:** *Kind* (*All*, *ABB*, *SBB*, *Pattern*, *Reference architecture*; only the kinds whose type is set in the [continuum model](../administration/metamodel-editing#continuum-model)) and *Name*, a part of the name of at most 100 characters, ignoring case. Both are kept in the address of the page, so you can copy it or return to it with the back button. Names are not unique: two building blocks with the same name on different levels are listed side by side.

Three notices replace the columns: *The continuum model is incomplete* while the entity types of the building blocks or the continuum level are not set (with `metamodel:write` the button *Open the continuum model* leads to the setting), *No building blocks yet.* for an empty library, and *No building block matches the filters.*

The page offers **no edit or delete action**. A building block is an entity: edit and delete it where you edit every entity, in a diagram of the viewpoint *Enterprise Continuum* with its details panel, through the [batch](./entities-batch) or in a [solution](./solutions). Its refinements and implementations are in the tab *Connections* of its details, under *Refines* and *Implements*, in both directions.

## Create a building block {#create}

With `entity:write`, *New building block* opens a form:

1. Choose the **kind**: *ABB*, *SBB*, *Pattern* or *Reference architecture*.
2. Enter the **name** (1 to 255 characters, not blank) and an optional **description** (up to 2000 characters).
3. Fill the properties of the type. An ABB has *Continuum Level*, *Maturity Level* and *ABB Governance Status* (all mandatory) and optionally *Industry* and *Specifications*; an SBB has *SBB Governance Status* (mandatory) and optionally *Continuum Level*, *Maturity Level*, *Vendor*, *Product Version* and *Evaluation Notes*; a pattern has *Problem* (mandatory) and optionally *Solution*, *Context*, *Consequences*, *Continuum Level* and *Maturity Level*; a reference architecture has *Continuum Level*, *Maturity Level* and *Architecture Governance Status* (all mandatory) and optionally *Industry*. *Industry* is marked required while the level is *industry*, for an ABB and for a reference architecture.
4. For an ABB, search the **refined ABBs** by name (any number, up to 50; a 51st is refused with a message). For an SBB, search the **implemented ABBs** by name (up to 50; a 51st is refused with a message). While the kind is *SBB* and no ABB is chosen, the form shows the warning *SBB without ABB reference is only a product catalog entry*; you can still create the SBB. For a pattern, search the **related patterns** by name (up to 50). For a reference architecture, search the **composed ABBs and patterns** by name (up to 100, ABBs and patterns merged by name); while none is chosen, the form shows *Reference architecture without ABBs and patterns is an empty blueprint*, and you can still create it. A 51st related pattern or a 101st composed entry is refused with a message.
5. Choose *Create*.

The building block and its connections are written in one step: either all of it is stored or nothing. A rejected form stays open with your input, and each error stands at its field. Afterwards the card appears in its column.

| Field | Limit | Error |
|---|---|---|
| Name | 1 to 255 characters | `422` at *Name* |
| Description | up to 2000 characters | `422` at *Description* |
| Refined ABBs | 0 to 50, each once | `400` above 50 or for a duplicate |
| Implemented ABBs | 0 to 50, each once | `400` above 50 or for a duplicate |
| Property values | up to 50 in the request | `400` above |
| Industry | needed on the level *industry* | `422 INDUSTRY_REQUIRED` at *Industry* |
| Related patterns | 0 to 50, each once | `400` above 50 or for a duplicate |
| Composed ABBs and patterns | 0 to 100, each once | `400` above 100 or for a duplicate |
| Problem of a pattern | needed | `422 PROBLEM_REQUIRED` at *Problem*: "Pattern Problem is a mandatory field." |
| Problem, solution, context, consequences | 3000, 5000, 2000 and 2000 characters | `422` at the field |
| Related pattern, composed building block | an active pattern, respectively an active ABB or pattern | `422` at the field (`relatedIds[i]`, `composedOfIds[i]`) |
| Refined or implemented ABB | an active ABB | `422` at the field (`refinesIds[i]`, `implementsIds[i]`); a deleted or unknown ABB, or one that is no ABB, is refused; an imported ABB is accepted |

## Patterns {#patterns}

A pattern records a proven solution: its **problem** (up to 3000 characters) is mandatory; its **solution** (5000), **context** (2000) and **consequences** (2000) are optional. A pattern without a problem is refused on every way to write it – the form, the batch, a diagram, a restore and a [solution](./solutions) – with `422 PROBLEM_REQUIRED` at the problem; removing the problem of a pattern is refused too. *Related To* connects a pattern to other patterns; the library and the [details](./entity-details) show the relation in both directions, each related pattern once, and only active ones. The rule needs the *pattern* and *problem* parts of the [continuum model](../administration/metamodel-editing#continuum-model).

## Reference architectures {#reference-architectures}

A reference architecture is composed of ABBs and patterns by *Composed Of* connections. Its continuum level, maturity level and governance status work like those of an ABB; on the level *industry* it needs a value of *Industry* (its target industry), otherwise `422 INDUSTRY_REQUIRED`. A reference architecture without an active ABB or pattern is an empty blueprint: it shows **Reference architecture without ABBs and patterns is an empty blueprint** in the form, permanently in its details and as a warning icon on its card. The warning never blocks a save and is not shown in the portal. A reference architecture with the status *approved* can be the [blueprint of a plateau](./plateaus#blueprint).

## Refinement and its rules {#refinement}

*Refines* connects an ABB to the more general ABB it refines; *Implements* connects an SBB to an ABB it implements. Two rules apply wherever a connection is written: in a diagram, through the form, the batch, `POST /connections`, the restore of a deleted entity and a solution.

- **Any number of refinements:** an ABB refines any number of ABBs, and several ABBs may refine the same one. The refinements form a graph without a cycle.
- **No cycle:** a connection of *Refines* that would lead back to its source, through any of the ABBs it reaches or to the ABB itself, is refused with `422 REFINEMENT_CYCLE`. The message names the shortest such cycle by the names of the entities, at most 20 of them: *Cycle detected: D → C → B → D*.
- **Industry:** an ABB on the level *industry* needs a value of *Industry* after every write. Removing it is refused with `422 INDUSTRY_REQUIRED`, also for a new ABB in a diagram, a version restore and a [solution](./solutions) delta. An SBB on that level needs none.

A connection that would break a rule when a **deleted entity is restored** stays deleted; the answer names it with the reason `refinement-cycle`. Restoring such a connection alone is refused with `422`. In a diagram, a rejected save stores nothing and names the new connection (`newConnections[i]`) with its code.

The rules apply to the parts that the [continuum model](../administration/metamodel-editing#continuum-model) names; a part that is not set switches its rule off.

## Governance notices {#governance}

Two notices follow from the connections of an entity. They are read when the entity is read, so they follow a change at once, and they never block a write.

- **Product in use is prohibited – migration required.** An entity that is connected by *Instance Of* to an SBB with the governance status *prohibited* shows this notice with the names of these products (the first 20, then *+N*) in the tab *Overview* of its [details](./entity-details) and of its view in the [portal](./portal#entity-view), and as a marker in the rows of the [catalogs](./catalogs). Diagram shapes carry no notice. A deleted product or connection does not count. A product counts only if you may read its governance status without an [override role](../administration/property-visibility#override-roles); a notice never reveals a value you may not read, and it is not audited.
- **SBB without ABB reference is only a product catalog entry.** An SBB that implements no active ABB shows this warning permanently in its details, on its card in the library and in the form *New building block*. Connect it to an ABB by *Implements* to remove it.

Both notices need the parts *Instance Of*, *SBB governance status* and *prohibited value*, respectively *SBB* and *Implements*, in the [continuum model](../administration/metamodel-editing#continuum-model); a part that is not set switches its notice off.

## Imported building blocks {#imported}

A building block or connection that a content package brought carries the badge **Imported – package name** in the details, in the portal view, in the details panel of a diagram and on its card; the version of the package is the tooltip. The package content is read-only (`422 IMPORTED_READ_ONLY`, for every user including administrators):

- the **name**, the **description** and the values of the **properties of the package**;
- the **parent**, the **deletion** and the **restore** of a deleted one, also as part of a cascade (deleting an own parent with an imported child is refused), and the **retirement** in a [solution](./solutions);
- a **version restore** skips these fields (reason *Imported – read-only*); a partial restore that selects one is refused.

Stay writable with `entity:write`: the values of **your own properties**, which your organization added to the type (a necessity override on a package property does not make it your own), the [documentation](./entity-documentation) of the building block, and **your own connections** from or to it. You can refine or implement an imported ABB, place it below your own entity as parent, and delete your own SBB that implements it. In a diagram its shape can be moved and removed from the diagram; the context menu offers no *Delete from repository*, and the details panel shows its name, description and package values read-only. The client hides what the server refuses; the server refuses it in any case. [Content packages](../administration/continuum-packages) bring imported building blocks: with `metamodel:write`, the action *Import package* on the library opens the import.

## Conformance analysis {#conformance-analysis}

The tab *Conformance analysis* next to *Library* shows how far the approved building blocks have arrived in the landscape. You need `entity:read`; the page changes nothing and is not part of the web portal. Its figures are computed when the page is read, so they follow every change at once.

**Scope.** The select *Scope* offers *Whole repository* (the default), the group *Plateaus* (the baseline and the target and transition plateaus; no realized plateau, whose content is no longer stored) and the group *Solutions* (the active solutions). The choice is kept in the address of the page. For a plateau or a solution, the analysis reads its content as the [plateau](./plateaus) will contain it: an entity or a connection that a [solution](./solutions) of the scope retires does not count, an entity a solution only proposes does not count (it has no connections yet), and the governance statuses are the planned ones: a change of a status in a solution of the scope applies, so within a scope a solution can approve its own ABBs. For a solution, the baseline of the solution and its own changes apply, and other solutions of the same plateau do not. Everyone with `entity:read` may choose any plateau; the analysis shows its names and the covered and drifting entities of the plateau, nothing else of a plateau. A plateau or solution that is no longer available is answered with the message *The selected plateau or solution is no longer available* and the whole repository is shown.

**ABB coverage.** An approved ABB (its architecture governance status is the approved value of the continuum model) is **covered** when an active entity conforms to it directly (connection *Conforms To*) or is an instance (*Instance Of*) of an SBB that implements it (*Implements*). The table lists the approved ABBs with the **conforming entities**, the **entities via SBB** and the **implementing SBBs** (the first 5 names, then *+N*), the level and the badge *Covered* or *Gap*. An entity counts once per count; the governance status of the SBB does not matter for the coverage; refinement does not pass coverage on (an entity that conforms to a refining ABB does not cover the refined one). Connection types and ABB types specialized by your organization count like their base types. Deleted entities and connections never count.

The three figures *Approved ABBs*, *Without coverage* and *Gap rate* cover all approved ABBs of the scope whatever the filters: the gap rate is the ABBs without coverage divided by the approved ABBs in percent, rounded half up to one decimal (*40%*, *26.9%*), and *–* without approved ABBs. The filters *ABB name* (up to 100 characters), *Coverage* (*All*, *Covered*, *Gaps*) and *Sort* (*Name*, *Gaps first*) are kept in the address; *Load more* adds the next 50 rows. *Show coverage* opens a panel with the implementing SBBs (with their status and number of instances), the conforming entities and the entities via SBB (with the SBBs they are instances of), each a link to the [details](./entity-details) of the entity, at most 200 per list and *+N more* beyond.

Without ABBs the page says *No architecture building blocks yet. Create them in the Enterprise Continuum library first.* with *Open library*; with ABBs but none approved *No approved ABBs. The coverage counts approved architecture building blocks only.*; and *No ABB matches the filters.* for filters without a match.

**Standards drift.** The section lists the entities that use **prohibited** or **deprecated** products: an entity that is connected by *Instance Of* to an SBB whose governance status is the prohibited or the deprecated value of the continuum model. The two figures *Entities with prohibited products* and *Entities with deprecated products* are filters; choose one again to show both. The table shows the entity (a link), its entity type and its products with the badges *Prohibited* (red) and *Deprecated* (amber), prohibited first and at most 20 per entity, then *+N*; a name filter and *Load more* work as above. *No entity uses a prohibited or deprecated product.* means no drift.

**What you see depends on what you may read.** A status or a level counts only when you may read it without an [override role](../administration/property-visibility#override-roles): an ABB whose status you may not read is not listed and not counted as approved (it counts in the number of ABBs), a product whose status you may not read does not count as drift, and a level you may not read shows *Restricted*. Nothing is audited. Two people with different property roles can therefore see different figures; the page says so with *Counts include only values you may read.*

The analysis needs these parts of the [continuum model](../administration/metamodel-editing#continuum-model): *ABB*, *Implements*, *Instance of*, *Conforms to*, *architecture governance status* and its *approved value* for the coverage, and *Instance of*, *SBB governance status*, the *prohibited value* and the *deprecated value* for the drift. While a part is not set, the page shows *The continuum model is incomplete* with the names of the missing parts (and, with `metamodel:write`, a link to the setting), and the rule that needs the part counts nothing. The *deprecated value* is new in version 1.2.0 of the [continuum package](../administration/metamodel-packages#continuum-package). Technology diversity and the export follow in a later release.

## Technical Reference Model {#trm}

The third tab, *Technical Reference Model*, shows the standards of the technology landscape as a tree of **TRM categories**, for example *Platform* > *Database* > *Relational database*. Everyone with `entity:read` reads it; the page is not part of the web portal. A category is an entity of its own type, so it appears in [catalogs](./catalogs), [diagrams](./diagrams), the [change history](./change-history) and the [details](./entity-details) like any entity; the tree is its hierarchy (up to 5 levels).

**The tree.** Each row shows the name, the level, the *preferred standard*, the numbers of accepted alternatives, deprecated options and classified entities, and *Review due* for a category not reviewed within the chosen interval. Use the arrow keys to walk the rows and to collapse or expand a category; the tree shows up to 5000 categories and says so when it is cut. The select *Review filter* offers *Show all categories* and *Not reviewed for 6, 12 or 24 months* (kept in the address). A filter keeps the categories that are due **and their ancestors**, so that you find them in context; it says so when nothing is due. A category counts as due when its *Last Reviewed* date is older than the interval or empty; a date you may not read counts as due and shows *Restricted*.

**Standards.** A category has up to one **preferred standard** and any number (up to 100 each) of **accepted alternatives** and **deprecated options**, each a [solution building block](#library) (SBB). These are connections of the category. An SBB can be assigned to a category **once**: it cannot be preferred and accepted, or accepted and deprecated, in the same category (`TRM_SBB_NOT_EXCLUSIVE`), and a category has at most one preferred standard (`TRM_PREFERRED_NOT_UNIQUE`). The detail shows each SBB with its governance status. *Evaluation criteria* (up to 2000 characters) is free text; *Last Reviewed* is a date.

**Create, edit, review.** With `entity:write`, *New category* creates a top-level category and *New subcategory* one below the selected one (not below level 5); a created category starts with *Last Reviewed* today. *Edit* saves the whole form (name up to 255, description up to 2000, evaluation criteria, the three lists) and sets *Last Reviewed* to today; *Mark as reviewed* saves it unchanged. In the lists, an SBB chosen in one list is disabled in the others. Everything is saved with the version you read: if someone saved meanwhile, the page reloads the category and says so (`412`); each error of a field (`422`) shows at its field, and your input stays. Removing an assignment needs `entity:delete`, otherwise the save is refused (`403`). A category with an open issue of a [solution](./solutions) is refused with `409`.

**Move.** With `entity:write`, drag a category onto another one to move it below, or onto *Drop here to move the category to the top level*. A drop the rules forbid is marked and sends nothing: onto itself, below one of its own subcategories, so deep that the subcategories pass level 5, or onto its current parent; the server decides again.

**Delete.** With `entity:delete`, *Delete* shows what goes with the category: its subcategories on all levels, and the connections of all of them (standards and classifications). The classified entities and the SBBs stay; their classification in the deleted categories is removed. Restoring a category from the [deleted entities](./deleted-entities) restores its subcategories and connections too, except an assignment that would now break a rule (an SBB assigned elsewhere in the meantime, a second preferred standard); those stay deleted, and the restore names the reason.

**Classify an entity.** An entity is classified in a category by the connection *Classified In* (any element to a category), created like any [connection](./diagrams) or in a [batch](./entities-batch). Which category an entity is in is shown in the category (*classified*), not on the entity.

**Deviation from the standard.** An entity that is classified in a category, is an *Instance Of* an SBB, and whose SBB is **not** the preferred standard or an accepted alternative of that category deviates: its [details](./entity-details) and its view in the [portal](./portal#entity-view) show the notice *Deviates from the Technical Reference Model* with the categories (the first 20, then *+N*), and the rows of the [catalogs](./catalogs) a marker. A deprecated option deviates, as does any other SBB. A category with neither a preferred standard nor accepted alternatives defines no standard and produces no deviation. The notice follows every change at once, never blocks a write and is not audited.

**Imported categories.** A category that a content package brought is read-only: its name, description and position, and the removal of an imported assignment answer `422 IMPORTED_READ_ONLY`, and it cannot be deleted. You can still change the *evaluation criteria* and the *Last Reviewed* date, assign your own standards and classify entities.

The page needs the parts *TRM category*, *classified in*, *preferred standard*, *accepted alternative*, *deprecated option*, *evaluation criteria* and *last reviewed* of the [continuum model](../administration/metamodel-editing#continuum-model) (new in version 1.3.0 of the [continuum package](../administration/metamodel-packages#continuum-package)). While a part is not set, the page shows *The continuum model of the instance is incomplete* with their names and offers no action, and a write answers `422 CONTINUUM_MODEL_INCOMPLETE`.

## Through the API

`GET /continuum/building-blocks` lists the building blocks (`entity:read`): `kind` (`abb`, `sbb`, `pattern` or `referenceArchitecture`), `approved` (`true` keeps the building blocks whose architecture governance status is the approved value of the continuum model and readable without an override role; `422` naming `approved` while a part is unset), `level` (the ID of a value of the continuum level, or `none`), `q` (0 to 100 characters), `pageSize` (1 to 200, default 50) and `cursor`. `POST /continuum/building-blocks` creates one (`entity:write`) with `kind`, `name`, `description`, `properties`, and `refinesIds` (up to 50), `implementsIds` (up to 50), `relatedIds` (up to 50) or `composedOfIds` (up to 100) for the kind; it answers `201` with `entityId`, `version` and `connectionIds`, and the audit shows `entity.created` for the entity and each connection with one batch ID. A value of a restricted property needs one of its write roles (`403` otherwise). A read through an [override role](../administration/property-visibility#override-roles) is audited as `property-override-access` with the channel `continuum-library`.

The analysis has four operations, all with `entity:read`, none audited: `GET /continuum/coverage` (the summary and one page of approved ABBs; `plateauId` or `solutionId`, never both (`400`), `422` naming the parameter for a realized or unknown plateau and a closed or unknown solution; `coverage` `all`, `covered` or `uncovered`; `q` up to 100 characters; `sort` `name` or `gaps`; `pageSize` 1 to 200, default 50; `cursor`), `GET /continuum/coverage/{id}` (the detail of an ABB; `404` for an entity that is no active ABB of the scope), `GET /continuum/drift` (`status` `prohibited` or `deprecated`, `q`, `pageSize`, `cursor`) and `GET /continuum/analysis/plateaus` (the plateaus that are not realized). A cursor belongs to its query: another query, a forged or an over-long cursor (more than 2000 characters) answers `400`.

`GET /continuum/trm` lists the categories in tree order (`entity:read`; `staleMonths` 1 to 120, default 12; up to 5000 nodes with `truncated`; `missingParts` while a part is unset), `GET /continuum/trm/{id}` reads one (`404` for an unknown or deleted category, another type or an unset part). `POST /continuum/trm` creates a category (`entity:write`, `201` with `ETag`; `name` 1 to 255, `description` up to 2000, `evaluationCriteria` up to 2000, `parentEntityId` of a category; `422` naming `parentEntityId`, `TRM_PARENT_INVALID` or `TRM_DEPTH_EXCEEDED`). `PUT /continuum/trm/{id}` saves the whole form with `If-Match` (`428` without, `412` for a stale version) and sets *Last Reviewed* to today; the lists hold up to 100 IDs, an ID twice answers `400`, and `422` names the field or the code (`TRM_SBB_NOT_EXCLUSIVE`, `TRM_PREFERRED_NOT_UNIQUE`, `IMPORTED_READ_ONLY`, `CONTINUUM_MODEL_INCOMPLETE`). The hierarchy changes with `PUT /entities/{id}/parent`, the deletion with `DELETE /entities/{id}`. Every change is audited as an entity change, with one batch ID for the connections of one save.
