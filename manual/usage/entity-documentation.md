---
title: Documenting entities
covers:
  screens: [SCR-069, SCR-070, SCR-073]
  stories: [US-071, US-072, US-073, US-077, US-082, US-129, US-130, US-131, US-158, US-159, US-178, US-179, US-180]
---

# Documenting entities

You document an entity, for example a system, in a structured way, directly where it lives in OEA: a **document** per entity and per **document collection** such as *Arc42 Architecture*, made of **chapters**. The chapters can be nested, they hold text with tables, Mermaid, PlantUML and Draw.io diagrams and embedded OEA diagrams, and every change is kept as a version. The documentation is stored apart from the architecture entities: it is not part of catalogs or the lineage.

You need `entity:read` to read the documentation and `entity:write` to start a document and to write it. An administrator defines the collections and assigns them to entity types; see [Editing the metamodel](../administration/metamodel-editing).

## Start a document

Open the details of the entity (see [Entity details](./entity-details)) and choose the tab **Documentation**. The tab shows

- the **documents** of the entity, each with its progress, for example *3 / 12 written*, and *Open*;
- the **collections offered** for the entity, that is the active collections assigned to its type or to a base type, with *Start* if you hold `entity:write`.

The tab is missing for a connection, for a deleted entity, and when the entity has no document and no collection is offered. Opened from a solution, it lists the documents in the state of the solution (see [In a solution](#in-a-solution)), also for a proposed entity.

*Start* copies the chapter templates of the collection as chapters, titled in your language, and opens the page of the document. The templates only seed the documentation: afterwards every chapter is yours to rename, move and delete.

## The page of a document

The page has the chapter **tree** on the left and the selected chapter on the right. The header shows the entity (*Show details* opens its details), the progress and, if the document is read-only, the reason.

### Chapters and nesting

- **New chapter** adds an empty chapter at the end, or a chapter from a template of the collection that has no chapter in the document yet, with the template's title and guiding question.
- **New subchapter** adds a chapter under the selected one. A document nests up to five levels; at level 5 the button is disabled (*Maximum depth (5) reached*). A document has at most 500 chapters.
- **Rename** puts the cursor in the title of the selected chapter. A title has 1 to 200 characters. An optional **alias** (lower case with hyphens, up to 60 characters) must be unique in the document.
- **Delete** asks for confirmation and names how many subchapters are deleted with the chapter. The versions of all of them are deleted too. A chapter that came from a template is offered again in *New chapter*.
- **Move between chapters:** Tab into the tree, then the Up and Down keys select the chapter above or below; Enter selects the focused chapter.
- **Reorder** by dragging a chapter onto another one (into it, or above or below it), or with the keys Alt+Up and Alt+Down (among its siblings), Alt+Left (one level up, behind its parent) and Alt+Right (into the sibling above). A move that would create a cycle or exceed five levels is refused.

A chapter without content is marked as open, a chapter with content as written; the header counts them.

### Guiding question

A chapter that came from a template shows the template's question above the editor, in your language, as a hint for what to write. If an administrator later removes the template, the chapter stays with its title and content and shows no question.

### Write a chapter

The editor edits the chapter as rich text and stores Markdown. Its toolbar offers headings 1 to 4, bold, italic, inline code, code blocks (with a language), lists, tables and links. *Link* opens a field *Link address (https, http or mailto)*: enter the address and choose *Apply* (or press Enter), or *Cancel*. Links are active only for `https`, `http` and `mailto`; other addresses are not accepted. A button that shows its state, such as *Bold*, is pressed while the cursor is in such text. HTML you type or paste stays text. A chapter has at most 100,000 characters.

Your text is saved **while you write**: about a second after you pause, and at the latest every two seconds. There is no *Save* button; the badge under the editor says *Saving…*, *Saved* or *Live* (connected, nothing changed by you). Title and alias are saved the same way. If you open another chapter or close the tab, OEA saves first and asks only when that takes longer than five seconds or the connection is lost. Above 100,000 characters the badge says *Chapter too long – not saved*, and the editor takes only changes that do not make the text longer.

### Write together {#write-together}

Several people can write in the same document, also in the same paragraph, at the same time. Everybody sees the text of the others as they type, and nobody has to wait or to reload.

- **Who is where.** The header shows the people who have the document open, and the chapter tree marks the chapter each of them is in. In your chapter you see the text cursor and the selection of the other writers and the mouse pointer of everybody, each with name and colour. Readers follow the text about two seconds later and see the pointers, not the text cursors.
- **Undo** (`Ctrl+Z`, `Cmd+Z` on a Mac) takes back only your own changes.
- **Structure.** If somebody adds, moves, renames or deletes a chapter, your chapter tree follows. If the chapter you are writing in is deleted, a notice names the person, and *Copy text* copies your text.
- **Restored version.** If somebody restores a version of the chapter, or changes it through the API while you write, the changes of both sides are merged into the text. If both changed the same words, both variants stay in the text; read the paragraph and delete what is not needed.
- **Lost connection.** Keep writing. The badge says *Offline – kept on this device* when OEA keeps your text encrypted on your device. It stays there when you reload the page, close the tab or have to log in again, and you can close the tab without a question. When the connection returns, your text is merged with that of the others, also when you do not open the document. See [Written without a connection](#written-without-a-connection).
- **End of your access.** If you lose the permission to write, or the solution of the document goes live, the text becomes read-only within five seconds. Words that were not saved yet stay on the page, and *Copy text* copies them.

Up to 50 people can have one document open. If *Live collaboration is not available.* appears, the connection could not be opened; the page keeps trying.

**With *Save*.** An operator can switch the live collaboration off. Then you save a chapter with *Save*; *Unsaved changes* shows while the editor differs from the saved text, and you are asked before you open another chapter or leave the page. If somebody else saved the chapter meanwhile, you are told so and choose *Reload*; your unsaved text is then discarded.

**Mermaid.** A code block with the language `mermaid` is drawn as a diagram, for example:

````text
graph LR
  CRM --> ERP
````

The *Mermaid* button inserts such a block. *Preview* shows the chapter as readers see it, with the diagrams drawn; *Edit* goes back. A block that Mermaid cannot read shows its code with an error message. Mermaid runs in your browser: nothing leaves OEA. Init directives (`%%{init: …}%%`) are ignored.

**OEA diagrams.** *Insert diagram* searches the diagrams by name and inserts a block with the language `oea-diagram` that holds the ID of the diagram. The chapter then shows that diagram read-only, with its name and the link *Open diagram*. If the diagram was deleted, the chapter shows *Diagram not available* in its place.

**PlantUML.** A code block with the language `plantuml` is drawn as a diagram by the PlantUML server that an administrator has set up (see [Diagram rendering](../administration/diagram-rendering)). The source is sent to that server; a source with an `!include` or `!import` directive is refused. In the preview, the diagram follows your typing after a short pause. Without a server, or if it cannot render, the block shows its code with a warning icon and the reason, for example *PlantUML rendering is not configured*; nothing is sent anywhere then.

**Draw.io.** A code block with the language `drawio` holds the XML of a Draw.io diagram (`<mxGraphModel>`) and is shown as a preview, which OEA draws itself, also without any service. Shapes from the Draw.io libraries are drawn as plain rectangles in the preview. A block with invalid XML shows its code with an error mark; an empty block shows *Add Draw.io diagram*. When an administrator has set up the Draw.io editor, you can edit a diagram:

- In the preview, choose **Open in Draw.io** under the diagram. The editor opens in a window of its own with the diagram; **Save & Exit** (in the menu of the editor) writes the diagram into the block, **Exit** closes the window without a change.
- Choose **Insert Draw.io diagram** in the toolbar to insert an empty block at the cursor and open the editor with an empty canvas.

You need `entity:write` and a writable document for both; without an editor URL, a Draw.io block shows only its preview. Draw.io may save a file with a compressed diagram; OEA cannot use that and asks you to turn the compression off in the file properties of Draw.io. If the diagram would make the chapter longer than 100,000 characters, the editor stays open with a message.

**Entities in shape labels.** When an administrator has switched on the *entity search in Draw.io labels* and the editor is the Draw.io container shipped with OEA, you can name entities in the label of a shape: edit the label (double-click the shape) and type `[[`. A list opens under the label with up to 10 active entities, with their type; typing narrows it down, in the documentation of a solution it offers the entities of the solution's state. The first entity is selected; the Arrow keys move, Enter, Tab or a click replaces `[[` and what you typed after it with the **name**, and Escape closes the list and leaves your text. A `]` after the `[[` closes the list, so a label such as `A[[x]]` can be typed as usual. OEA remembers which entity you chose: the name follows renames, see *Names in labels follow renames* below. With another Draw.io server, or with the switch off, there is no search in labels and you type the names by hand. If the editor opens and says *Entity search in labels is not available*, the Draw.io container may have changed and the administrator should run the connection test (see [Diagram rendering](../administration/diagram-rendering)); editing works as before.

**Names in labels follow renames.** A name you chose with `[[` in a label is stored with the shape as a reference to the entity, in the same undo step as the label (one *Undo* takes both back). The preview of the diagram then shows the **current name** of the entity, as a mention in the text does: if "CRM-System" is renamed to "Salesforce CRM", a label "CRM-System (Test)" shows "Salesforce CRM (Test)" the next time the chapter is viewed, and the document has no new version. This holds wherever a chapter is shown: in the read view, in the preview of the editor, in former versions, in the web portal and in the document of a solution, where the diagram shows the names as planned in the solution. A name with special characters is shown as typed.

- **Deleted entity:** its last name stays in the label, shown **red and struck through**, and is named below the preview for screen readers. After a restore it is shown normally. In the Draw.io editor it shows without a mark, and the reference is kept.
- **Opening in Draw.io:** the editor opens with the current names. **Save & Exit** stores them in the label; **Exit** changes nothing.
- **Editing the name yourself:** if you change the name in the label, for example "CRM-System" to "CRM", the label keeps your text and does not follow renames any more when you save. Text before or after the name does not matter: "old CRM-System (Test)" still follows. A name counts only as a whole word, so "CRM-Systeme" or "CRM-System2" are your own text. Choose the entity with `[[` again to link it.
- **Not followed:** names you typed or chose before this behavior was introduced stay text until you choose the entity again. A name that Draw.io formats partly, for example "**CRM**-System", is not found. Clicking a shape in the preview does nothing.
- **Go-live:** when a solution goes live, a label that names an entity the solution proposed is linked to the new entity and follows its renames.

### Written without a connection {#written-without-a-connection}

OEA keeps what you type in a chapter without a connection on your device, encrypted with a key that only your login can fetch. You need `entity:write` or `solution:write` for it.

- **Not kept.** If the device cannot keep the text, for example because no key could be fetched or 200 chapters are kept already, the badge says *Offline – not saved*, and closing the tab asks first.
- **Opening the chapter.** The page shows the kept text with the changes of the others merged in, and you write on. A chapter that is open in another tab of the same browser is not taken: the page waits two seconds and then shows the text of the server.
- **Merging.** With a connection, OEA merges the kept chapters in the background, also those you do not open. The status line under the menu bar says *Offline – N chapters kept on this device*, *Merging kept chapters…* and *N chapters merged*. If your session ended meanwhile, it says *Session ended* with *Log in again*; after you log in as the same person, the text is merged. Another person who logs in on the device neither sees nor transfers it.
- **Title and alias.** A renamed chapter is renamed again when the connection returns. If somebody renamed it meanwhile, that name stays and yours goes to the list of [texts not applied](#texts-not-applied).
- **No longer allowed.** If you may no longer change this kind of document, nothing is written, the text is deleted from the device, and the status line says how many chapters are concerned.
- **Logging out.** With kept chapters, logging out asks first; *Log out* deletes the text from the device.

### Texts not applied {#texts-not-applied}

A kept text that cannot be applied is not lost. The status line then says *N texts not applied* with a link, and the page **Texts not applied** (a tab of its own) lists them, with the chapter, the document and the reason on the left and the selected text on the right.

| Reason | What you can do |
|---|---|
| The chapter or its document was deleted | *Copy text*, *Discard* |
| The document is read-only | *Copy text*, *Discard* |
| Somebody changed the title or the alias meanwhile | *Resolve*, *Discard* |
| The text has more than 100,000 characters after the merge | *Resolve*, *Copy text*, *Discard* |
| The text cannot be merged | *Resolve*, *Copy text*, *Discard* |

*Discard* asks first; afterwards the focus moves to the next text. The page works without a connection, only *Resolve* needs one and says so.

**Resolve** merges the current text of the chapter with yours line by line, as GitHub does in its conflict editor. Parts that only one side changed are merged. Where both changed the same lines, the text shows both between markers, and each conflict offers *Accept my text*, *Accept the current text* and *Accept both*; you can also edit the text by hand. Title and alias show both values, with *Use my value* and *Use the current value*. Only here is the length checked: the page shows the number of characters and by how many a text exceeds 100,000. *Save* is enabled when no marker is left and title, alias and length are valid. If the chapter changed meanwhile, it is read again and your previous merge stays visible below the new one. If the chapter was deleted or the document became read-only meanwhile, the text stays in the list with its new reason. Until you save, the tab counts the merge as an unsaved input and asks before it closes.

### Refer to another chapter

::: v-pre

Type `{{` in a chapter to refer to another chapter of the same document. A list opens under the cursor with up to 20 chapters, searchable by title and alias (the first one is selected); the Arrow keys move, Enter or a click inserts the reference, Escape closes the list and leaves what you typed. In the editor the reference is shown with the current title of the chapter, and the text stores `{{Chapter name#chapter:<id>}}`; the name in the text is only a fallback for the raw Markdown.

:::

Readers see the reference as a link with the **current** title of the chapter. If you rename the chapter, every reference shows the new title without a change of the text. Choosing the link selects the chapter. A reference to a chapter that was deleted, or whose ID belongs to another document, shows *[deleted chapter]* in red without a link. A reference works in text, lists and table cells, also in the versions panel and in the preview. Inside a code block (for example a Mermaid diagram) or in inline code, choosing a chapter inserts only its title as plain text, without a link.

References keep working in solutions: the copy of a document in a solution refers to its own chapters, a chapter you add in a solution can be referred to, and at the go-live the reference points to the chapter in the repository. A reference never causes a documentation conflict by itself.

### Mention another entity {#mention-another-entity}

Type `[[` in a chapter to name another entity of the repository, for example a system. A list opens under the cursor with up to 10 active entities, ordered by name, with their type and ID; typing narrows it down (the search waits for a short pause and compares the name ignoring case). The first entity is selected; the Arrow keys move, Enter, Tab or a click inserts the mention, and Escape closes the list and leaves what you typed. The text stores `[[Entity name#entity:<id>]]`; the name in the text is only a fallback for the raw Markdown. Connections are not offered.

Readers see the mention as a button with the **current** name of the entity. If the entity is renamed, every mention shows the new name without a change of the text. Choosing the button opens the details of the entity over the page (see [Entity details](./entity-details)). A mention of a deleted or unknown entity shows *[deleted]* in red without a button; if the entity is restored, it shows its name again. A mention works in text, lists and table cells, also in the versions panel and in the preview. The names are read for the whole chapter at once; if that fails, the mentions show the name stored in the text, without an action, and the chapter stays readable.

In a code block (for example a Mermaid or PlantUML diagram) or in inline code, choosing an entity inserts its plain name, without a mention. In the XML of a `drawio` or `oea-diagram` block there is no search (the labels in the Draw.io editor have their own, see *Draw.io* above). The list closes as soon as a `]` follows the `[[`, so that syntax such as the Mermaid subroutine `A[[Check order]]` or the PlantUML link `[[https://example.org]]` can be typed as usual. If an entity name holds characters that the diagram language reserves, quote it yourself.

### Spell checking {#spell-checking}

The browser marks misspelled words in the editor, as in any text field: right-click a word for its suggestions. The language of the check is shown in the toolbar menu; without a choice it follows the language of the user interface (English is checked as US English, German as German in Germany; French and Italian are checked in their own language).

If an administrator has set up a LanguageTool server (see [Spell checking](../administration/spell-checking)), the editor also finds grammar and style problems. About half a second after you stop typing, the text blocks that changed are checked, and the findings are underlined: **spelling** in red, **grammar** in blue and **style** in gray, all wavy. Click an underline, or press `Ctrl+.` (`Cmd+.` on a Mac) with the cursor in it, to see the category, the message and up to 5 suggestions. Choose a suggestion to replace the text (one step, which *Undo* reverts), *Ignore* to hide the finding until the block changes, or press Escape to close the popover. Mentions, chapter references, inline code, link addresses and code blocks (Mermaid, PlantUML, Draw.io, plain code) are not checked. A read-only document and the preview are not checked either.

The toolbar has a button **Spell checking** that switches the check off and on, and a menu next to it with the **check language** (*Automatic* or English (US or UK), German (Germany, Austria or Switzerland), French, Italian) and **Show style hints**. Both are saved for you, so they apply on every page and device; switching the check off also switches off the check of the browser in the editor. The same check, with the same underlines, suggestions and settings, applies to the description and the free-text properties of an entity in the [details panel of a diagram](./diagrams#details-of-an-entity) and in the dialogs *New entity* and *Modify entity* of a [solution](./solutions); there, the suggestions open inside the field, the warning icon appears in the corner of the field, and the settings are also on your [profile](./login#your-profile). If the LanguageTool server does not answer, you see no message, the browser keeps checking, and a small warning icon in the toolbar says *Extended spell checking is unavailable*; the editor tries again after a pause of 30 seconds.

Entity descriptions and free-text properties are checked by the browser only in this version.

### Versions

The changes of one person to a chapter's title, alias and content form a **version** with the time and the person: it stays open while the pauses are below 2 minutes, for 15 minutes at most, and closes when the person leaves the chapter. While several people write, each has their own version. An administrator sets both times (see [Diagram history](./diagrams#history)). Version numbers can have gaps. With *Save*, every save writes a version. *Versions* opens a panel with the versions, newest first. A click shows a version as it was; *Restore this version* writes a new version with its title, alias and content (if the alias is taken in the meantime, the restore is refused). A move does not write a version.

### Read-only documents

The documentation of an **archived** collection, and of a collection that is **no longer assigned** to the entity's type, stays readable but cannot be changed; the header says why. If the administrator unarchives or assigns the collection again, you can write again. Without `entity:write` you see the content and the versions without any action.

## In a solution {#in-a-solution}

A solution can revise the documentation of its entities before the change goes live, so that the planned state is documented where the change is planned. The repository documentation stays as it is until the go-live. You need `entity:read` to read it and `solution:write` to write it.

**Open it.** Open the details of an entity from a solution (see [Details in the state of a solution](./solutions#entity-details)) and choose the tab **Documentation**: it lists the documents in the state of the solution, also for an entity the solution proposes, and *Open* leads to the page, which is marked **Solution: &lt;name&gt;**. The area *Documentation* on the page of the solution lists all documents of the solution (see [Solutions](./solutions#documentation)).

**Edit in this solution.** Without a document of the solution, the page shows the repository document read-only. *Edit in this solution* asks for a confirmation and then copies the document with all chapters, their text, order and nesting into the solution; for an entity without a repository document, it starts the chapters from the templates of the collection. From then on you write, nest, move, delete and restore chapters exactly as in the repository, with the same limits, and the changes stay in the solution. The tree marks every chapter that differs from the copied text with *Changed in the solution*, and the header counts them. *Show repository state* shows the repository document read-only, and *Show solution state* leads back.

**Mentions in a solution.** `[[` offers the entities of the solution's state with the names the solution plans for them, and the entities the solution proposes whose entity type is *Mentionable before go-live* (an administrator sets this per element type, see [Editing the metamodel](../administration/metamodel-editing); it is off by default). A proposed entity is stored as `[[Name#delta:<id>]]`. The mentions of the document show the names in the state of the solution, and a click opens the details in that state, also for a proposed entity. *Show repository state* shows the names of the repository. A proposal that is removed from the solution shows *[deleted]*. At the go-live, a mention of a proposed entity becomes a mention of the entity that was created, in the text that is written to the repository; a copy of the document in a later solution of a plateau keeps the mention of the proposal and shows the name in both states. The rewrite never causes a documentation conflict by itself.

**Discard changes.** *Discard changes* deletes the document of the solution after a confirmation. The repository document stays as it is, and the page shows it again.

**Read-only.** The documentation of an entity that the solution retires is read-only, and so is the documentation of a solution that is implemented or archived. So is the documentation of an entry that is no longer in the baseline of the solution (see [In a plateau solution](#in-a-plateau-solution)). The header always names the reason.

**Who else is revising.** The page of the document in the repository shows *Being revised in solution* with a link to each active solution that has a document of that entity in that collection. When two active solutions revise the same documentation, each shows a warning naming the other one, on the page and in the area *Documentation*. A warning never blocks a save or a go-live.

**At the go-live.** The changes of each document are applied to the repository document: a chapter the solution changed replaces the repository chapter if that has not changed since the copy; a chapter the repository changed meanwhile and the solution did not stays; chapters added in the repository after the copy stay; chapters the solution added, moved or deleted are taken over. A document for an entity without a repository document creates it, also for a new entity. Every taken-over chapter gets a new version that names the solution, with the last author of the solution chapter as its author. Text is taken over as it was last saved: before you take a solution live, ask the people who are writing in its documents to pause. Words typed in the last seconds are not lost, but only offered to their author for copying.

**Documentation conflicts.** The go-live stops, and nothing changes, when

- a chapter was changed in the solution and also changed or deleted in the repository after the copy,
- the solution deleted a chapter that the repository changed since,
- the alias of a chapter is taken by another chapter of the merged document, or
- the merged document would exceed 500 chapters or five levels (edit the document of the solution).

The confirmation of the go-live names the conflicts, each with *Resolve*, which opens the **merge window** (*Resolve documentation conflicts*). For a chapter changed in both, it shows the text with the changes of both sides merged: separate changes need no decision, and an overlapping change appears between the markers `<<<<<<< Solution`, `=======` and `>>>>>>> Repository`. *Accept solution*, *Accept repository* and *Accept both* resolve one conflict each, and you can edit the text freely. *Mark as resolved* is enabled once no marker is left; it records the repository version you merged against. If the repository changed the chapter again meanwhile, you are told and the conflict is shown with its current state; your previous merge stays in a panel. For a chapter the repository deleted, choose *Keep* or *Drop*; for a chapter the solution deleted and the repository changed, choose *Keep deletion* or *Take repository changes*; for an alias that is taken, enter another alias. The go-live continues once no conflict is left. Every resolution is audited.

## In a plateau solution {#in-a-plateau-solution}

A solution that works toward a plateau documents like a project solution, with the same operations, limits and permissions. It builds on the state the plateau before it leaves behind, so the copy and the go-live differ in the points below.

**Where the copy comes from.** *Edit in this solution* copies, in this order:

1. the document of an active solution of the nearest predecessor plateau that has one, also further back along a chain of plateaus with the basis *Predecessor*; solutions that are implemented or archived do not count;
2. otherwise the repository document;
3. otherwise, for an entity that a predecessor solution proposes and nobody has documented, the templates of the collection.

With several candidates, a dialog lists them with the solution, the time of the last change and the number of changed chapters, and you choose one; the start is refused without a choice. With one candidate, the confirmation names it (*Copy from &lt;solution&gt;*). The chosen document is not changed.

**Entities a predecessor proposes.** An entity that a solution of the predecessor plateau proposes can be documented in your solution by its proposal. When that plateau goes live and the entity is created, your document belongs to the new entity. An entity that a predecessor solution retires is read-only (*the solution retires this entity*), as for your own solution.

**No longer in the baseline.** When the entry leaves the baseline, because the predecessor solution is archived or removes its proposal, your document is kept. It shows *No longer in the baseline* with the name it had, and it is read-only and not applied at the go-live. You can *Discard changes*, or *Assign to another entity*: a dialog searches the entries of your solution and offers only those the collection can be used for; the document keeps its chapters and, at the go-live, adds them to the repository document of that entity. Removing a proposal that other solutions have documented is not blocked; the confirmation says how many documents stay as *No longer in the baseline*.

**Notice.** When the solution you copied from changes the document afterwards, your page and the area *Documentation* show *Changed in &lt;solution&gt; since the copy* and name the chapters it changed, added or deleted. The notice never blocks anything; the differences are merged at the go-live.

**At the go-live of the plateau.** The documents of all solutions of the plateau are applied in the order of the go-live, each against the state the earlier ones left. A chapter you changed conflicts when its state differs from the text you copied: because of a change in the repository, an earlier solution of the plateau, or the solution you copied from; a deletion on one side and a change on the other conflict as well. Chapters you did not change keep the state; chapters that only the solution you copied from changed are taken over. If that solution never goes live, for example because it is archived, everything it changed in the copy is taken over, and only a change of the repository since its copy conflicts.

**Resolving a conflict against another solution.** The dialog *Take plateau live* lists the documentation conflicts per solution with *Resolve*, which opens the merge window for that solution. It works as described above, but the other side is the state at the turn of your solution, and the marker and the buttons name it: `>>>>>>> CRM Replacement` and *Accept CRM Replacement* instead of *Repository*. If that solution or the repository saves the chapter again while you merge, the resolution is refused, the conflict is shown with its new state and your previous merge stays in a panel. Resolve the solutions in the order of the go-live to avoid it.

## Through the API

The operations are under `/entities/{id}/documentation`; every write needs `If-Match` with the version you read (the chapter's version for a save and a restore, the document's version for a new chapter, a move and a delete), and every change is audited as `documentation.*` without the text. The documentation in a solution is under `/solutions/{id}/documents`, `/solutions/{id}/entity-documentation` and `/solutions/{id}/documentation-conflicts`, with the same rules; the audit events carry the solution. In a plateau solution the start takes the optional `sourceDocumentId`, a resolution names the `stateToken` of the conflict instead of the repository version, and `POST /solutions/{id}/documents/{documentId}/subject` assigns a document that is no longer in the baseline. The names behind the mentions are read with `POST /views/entities/names` (up to 200 entity and delta IDs, optionally with a `solutionId`), and the search in a solution is `GET /solutions/{id}/mention-targets`; both need `entity:read`. See the [API reference](../api/).
