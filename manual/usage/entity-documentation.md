---
title: Documenting entities
covers:
  screens: [SCR-069]
  stories: [US-071, US-129, US-130]
---

# Documenting entities

You document an entity, for example a system, in a structured way, directly where it lives in OEA: a **document** per entity and per **document collection** such as *Arc42 Architecture*, made of **chapters**. The chapters can be nested, they hold text with tables, Mermaid diagrams and embedded OEA diagrams, and every change is kept as a version. The documentation is stored apart from the architecture entities: it is not part of catalogs or the lineage.

You need `entity:read` to read the documentation and `entity:write` to start a document and to write it. An administrator defines the collections and assigns them to entity types; see [Editing the metamodel](../administration/metamodel-editing).

## Start a document

Open the details of the entity (see [Entity details](./entity-details)) and choose the tab **Documentation**. The tab shows

- the **documents** of the entity, each with its progress, for example *3 / 12 written*, and *Open*;
- the **collections offered** for the entity, that is the active collections assigned to its type or to a base type, with *Start* if you hold `entity:write`.

The tab is missing for a connection, for a deleted or proposed entity, in the state of a solution, and when the entity has no document and no collection is offered.

*Start* copies the chapter templates of the collection as chapters, titled in your language, and opens the page of the document. The templates only seed the documentation: afterwards every chapter is yours to rename, move and delete.

## The page of a document

The page has the chapter **tree** on the left and the selected chapter on the right. The header shows the entity (*Show details* opens its details), the progress and, if the document is read-only, the reason.

### Chapters and nesting

- **New chapter** adds an empty chapter at the end, or a chapter from a template of the collection that has no chapter in the document yet, with the template's title and guiding question.
- **New subchapter** adds a chapter under the selected one. A document nests up to five levels; at level 5 the button is disabled (*Maximum depth (5) reached*). A document has at most 500 chapters.
- **Rename** puts the cursor in the title of the selected chapter. A title has 1 to 200 characters. An optional **alias** (lower case with hyphens, up to 60 characters) must be unique in the document.
- **Delete** asks for confirmation and names how many subchapters are deleted with the chapter. The versions of all of them are deleted too. A chapter that came from a template is offered again in *New chapter*.
- **Reorder** by dragging a chapter onto another one (into it, or above or below it), or with the keys Alt+Up and Alt+Down (among its siblings), Alt+Left (one level up, behind its parent) and Alt+Right (into the sibling above). A move that would create a cycle or exceed five levels is refused.

A chapter without content is marked as open, a chapter with content as written; the header counts them.

### Guiding question

A chapter that came from a template shows the template's question above the editor, in your language, as a hint for what to write. If an administrator later removes the template, the chapter stays with its title and content and shows no question.

### Write a chapter

The editor edits the chapter as rich text and stores Markdown. Its toolbar offers headings 1 to 4, bold, italic, inline code, code blocks (with a language), lists, tables and links. Links are active only for `https`, `http` and `mailto`; other addresses are not accepted. HTML you type or paste stays text. A chapter has at most 100,000 characters.

*Save* writes the chapter; *Unsaved changes* shows while the editor differs from the saved text. If you open another chapter or leave the page with unsaved changes, you are asked first. If someone else saved the chapter or changed the structure in the meantime, you are told that it changed and choose *Reload*; your unsaved text is then discarded.

**Mermaid.** A code block with the language `mermaid` is drawn as a diagram, for example:

````text
graph LR
  CRM --> ERP
````

The *Mermaid* button inserts such a block. *Preview* shows the chapter as readers see it, with the diagrams drawn; *Edit* goes back. A block that Mermaid cannot read shows its code with an error message. Mermaid runs in your browser: nothing leaves OEA. Init directives (`%%{init: …}%%`) are ignored.

**OEA diagrams.** *Insert diagram* searches the diagrams by name and inserts a block with the language `oea-diagram` that holds the ID of the diagram. The chapter then shows that diagram read-only, with its name and the link *Open diagram*. If the diagram was deleted, the chapter shows *Diagram not available* in its place.

Blocks with the language `plantuml` or `drawio` are shown as code for now.

### Versions

Every save that changes a chapter's title, alias or content writes a **version** with the time and the person. *Versions* opens a panel with the versions, newest first. A click shows a version as it was; *Restore this version* writes a new version with its title, alias and content (if the alias is taken in the meantime, the restore is refused). A move does not write a version.

### Read-only documents

The documentation of an **archived** collection, and of a collection that is **no longer assigned** to the entity's type, stays readable but cannot be changed; the header says why. If the administrator unarchives or assigns the collection again, you can write again. Without `entity:write` you see the content and the versions without any action.

## Through the API

The operations are under `/entities/{id}/documentation`; every write needs `If-Match` with the version you read (the chapter's version for a save and a restore, the document's version for a new chapter, a move and a delete), and every change is audited as `documentation.*` without the text. See the [API reference](../api/).
