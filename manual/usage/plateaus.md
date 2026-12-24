---
title: Plateaus
covers:
  screens: [SCR-065, SCR-066]
  stories: [US-084, US-085, US-086, US-087, US-088, US-089, US-110, US-118, US-155, US-157]
---

# Plateaus

A plateau is a named, stable state of your architecture. The **baseline** is the architecture in production today. **Target** and **transition** plateaus describe planned states: a target state, and intermediate states on the way to it. [Solutions](./solutions) can work toward a plateau.

There is no switch for plateau mode: it starts when you create the first baseline. Solutions without a plateau keep working as before.

You need the permission `plateau:write` (for example the role `enterprise-architect`) to create and edit plateaus. To see them, `plateau:write`, `plateau:go-live` or `solution:write` is enough (see [Roles and permissions](../administration/roles-and-permissions)).

## The page Plateaus

Choose *Plateaus* in the menu *Solutions*. The page shows:

- the **baseline**, highlighted, with the date since when it is valid;
- the **target and transition plateaus**, by planned date, each with its predecessor, its basis and the number of solutions that work toward it. Without one, the page says "No target plateau planned yet";
- the **realized plateaus**, collapsed, newest first. A plateau becomes realized when its successor goes live.

## Create the initial baseline

Without a baseline, the page says "No baseline plateau exists yet". Choose *Create initial baseline*, enter a name such as "Baseline 2026-Q2" and, optionally, a description and the date of the state, and choose *Create plateau*. There is only ever one baseline.

## Create a target or transition plateau

1. Choose *New plateau*.
2. Fill in the dialog:

   | Field | Meaning |
   |---|---|
   | Name | required, up to 255 characters, unique regardless of upper and lower case |
   | Type | *Target* or *Transition* |
   | Description | optional, up to 2000 characters |
   | Valid from | optional: the planned go-live date |
   | Predecessor | the plateau this one follows; the baseline is preselected. A realized plateau cannot be a predecessor |
   | Basis | what the solutions of this plateau start from (see below) |
   | Blueprint | optional: an approved reference architecture (see [below](#blueprint)) |

3. Choose *Create plateau*.

### The basis {#basis}

The basis decides what a solution that works toward the plateau sees as its baseline:

- **Current repository:** the repository as it is now.
- **Content of the predecessor:** the predecessor plateau with the changes of its active solutions applied. An entity that a solution of the predecessor retires is marked *Retiring by …*, a new entity it proposes is marked *Proposed by …*, and changed names and values show their planned value. A proposed entity cannot be changed or retired yet, because it does not exist before its go-live. If the predecessor itself has the basis "content of the predecessor", its own predecessor counts as well.

When two solutions of the same plateau change the same field, the change made last counts.

## The blueprint {#blueprint}

A plateau can link to an approved [reference architecture](./continuum#reference-architectures) as its **blueprint**, for a target, a transition and a baseline plateau, also in *Create initial baseline*. In the dialog, search the field *Blueprint* by name; only reference architectures with the status *approved* are offered, and *Clear* removes the choice. Only the link is stored: no entity, connection or change is created. You can set, change and clear the blueprint until the plateau is realized; a plateau keeps it through its go-live.

The page shows *Blueprint: name* on each plateau. When the reference architecture changes later, the link stays and the plateau shows a badge: *No longer approved* when its status is not *approved* any more, *Blueprint deleted* (without a name) when it is deleted; a restore brings the name back. The disclosure *Target building blocks* loads the ABBs and patterns of the blueprint (each list the first 200 by name, then *+N more* with *Show details* of the reference architecture) and shows them as the target of the plateau. Whoever may read plateaus sees these names, also without `entity:read`; property values stay protected. If the dialog cannot search – the person has no `entity:read`, or the [continuum model](../administration/metamodel-editing#continuum-model) lacks the reference architecture, the architecture governance status or its approved value – it shows the current blueprint read-only and keeps it. A blueprint that is not an approved reference architecture when you save is refused with `422` at *Blueprint*; an unchanged blueprint is not checked again, so you can still rename a plateau whose blueprint was deprecated. Next to each ABB the disclosure shows the badge *Covered* or *Gap*, and its heading *ABBs (3) – 2 covered* counts the covered ones of all ABBs of the blueprint (also beyond the 200 listed): an ABB is covered when an active entity of the plateau conforms to it or is an instance of an SBB that implements it, whatever the status of the ABB. The entities of the plateau are its content: a [solution](./solutions) of the plateau that retires an entity removes it, so an ABB can be a gap in the plateau and covered in the repository. A realized plateau shows no badges, because its content is no longer stored. The badges need no `entity:read`; with it, *Open in conformance analysis* opens the [conformance analysis](./continuum#conformance-analysis) with the plateau as scope.

## Edit a plateau

Choose *Edit* next to a plateau to change its name, description, date, predecessor, basis or blueprint. The type changes only through the go-live. The predecessor is fixed as soon as a solution works toward the plateau.

A realized plateau is read-only: it has no *Edit*, and the API answers "Realized plateau is read-only".

If someone else saved the plateau after you opened the dialog, or took another plateau live meanwhile, the dialog says "Changed by someone else meanwhile" and offers *Reload*. What you entered stays until you reload; then the dialog shows the current values and you save again. The dialog *Take plateau live* does the same: *Reload* reads the plateau and the summary again, and the name you typed stays.

## Take a plateau live {#go-live}

When the planned state is reached, the plateau goes live: it becomes the new baseline, the old baseline is realized, and the changes of its solutions reach the repository. You need the permission `plateau:go-live` (for example the role `enterprise-architect`).

Only the plateau that follows the baseline directly can go live; it shows *Go live*. The dialog *Take plateau live* shows:

- which plateau becomes the baseline and which is realized;
- how many entities are created, changed and retired;
- the solutions that go live with the plateau;
- warnings, which do not stop the go-live: solutions not yet approved, and the open issues the go-live will leave.

Type the exact name of the plateau, then choose *Confirm go-live*. The go-live cannot be undone.

All active solutions of the plateau go live in one step, in the order in which their changes were last edited, each as a single [solution goes live](./solutions#go-live). If a field a solution changes was changed meanwhile, in the repository or by a solution that goes live before it, the dialog lists the conflict at that solution; *Resolve* opens *Resolve conflicts*. Until every conflict is resolved, nothing goes live. A change of an entity that was deleted from the repository stops the go-live as well: the dialog lists it at its solution, and the solution has to remove the change or the entity has to be restored first. The documentation of the solutions is applied in the same order, each document against the state the earlier solutions left. A chapter that two solutions of the plateau changed, or that a solution changed and the repository changed meanwhile, is a documentation conflict: the dialog lists it at its solution with its origin and *Resolve*, which opens the merge window against the other side (see [In a plateau solution](./entity-documentation#in-a-plateau-solution)). If anything fails during the go-live, nothing changes.

After the go-live:

- the plateau is the baseline from today, and the old baseline is realized until today and read-only;
- the solutions of the plateau are *Implemented*, and retired entities are deleted from the repository;
- plateaus that followed the old baseline now follow the new one, and their solutions start from it.

## Through the API

`GET /api/v1/plateaus` lists the plateaus, `POST /api/v1/plateaus` creates one, and `GET` and `PUT /api/v1/plateaus/{id}` read and edit one; `blueprintId` sets the blueprint (`null` clears it), every plateau carries `blueprint` with the entity ID, the name and the state (`approved`, `not-approved`, `unknown` or `deleted`), and `GET /api/v1/plateaus/{id}/blueprint` lists its ABBs and patterns. Every plateau has a `version` (also the `ETag`); `PUT` and the go-live need it as `If-Match` (see [the version round trip](../api/#versions)). A plateau changes its version when it is edited, realized, becomes the baseline, or follows another plateau after a go-live. `GET /api/v1/plateaus/{id}/go-live` shows what the go-live would do, and `POST` with the name of the plateau takes it live. Creating, editing and the go-live are audited as `plateau.created` (with `blueprintId` when one is set), `plateau.updated` (naming `blueprint` when it changes) and `plateau.went-live`.
