# Design

## Context

- The plugin `deploy/drawio/oea-entity-search.js` replaces `[[query` with the plain name; the answers of OEA hold names and metatypes only (D4 of `us-077-drawio-entity-search`).
- Mentions in the text are `[[Name#entity:<id>]]` and `[[Name#delta:<uuid>]]`. `collectMentionKeys` finds them in the Markdown of a chapter, `useMentionNames` resolves them in the repository, in a solution or in the portal, and `SolutionDocumentMerge.rewriteMentions` turns `#delta:<uuid>]]` into `#entity:<id>]]` at the go-live, also in code blocks.
- Checked on 2026-12-26 in `jgraph/drawio:33.0.3@sha256:f9ef89…` (`app.min.js`):
  - `Graph.setAttributeForCell(cell, name, value)` stores an attribute with the shape, as "Edit Data" does; a plain value becomes a `UserObject` with `label`.
  - `labelChanged` fires `mxEvent.LABEL_CHANGED` (`labelChanged`) within its model transaction: an attribute set in a listener is part of the same undo step.
  - `editingStopped` follows after the label was applied, with `cancel`. The cell editor applies the label only when its HTML differs from the initial value. Escape applies the text (`escapeCancelsEditing` is off); only Shift, Ctrl or Meta with Escape cancels. A blur does not end the editing. "Save & Exit" first calls `graph.stopEditing()`, so `cancel` is `undefined` there.
  - `Graph.cellLabelChanged` clones an XML value and sets its `label`: the other attributes stay. Copy, paste and duplicate clone the value node with its attributes; "Edit Style" changes the style only. "Edit Data" creates an `object`, `setAttributeForCell` a `UserObject`; both are saved with their node name.
  - The tooltip of a shape lists every attribute of its value that is not in `graph.builtInProperties` (default `label`, `tooltip`, `placeholders`, `placeholder`, `note`); so does the description of the selection for screen readers. "Edit Data" shows all attributes.
- `@maxgraph/core` shows the node name (`object`) as the label of a shape whose value is an XML node. The viewer sets `setHtmlLabels(true)`: it draws every label as HTML, also one without `html=1`.

## Owner decisions (2026-12-26)

1. The diagram shows the current name as soon as it is viewed, as a mention in the text does. A rename creates no version of the document.
2. A deleted entity: the last stored name, red and struck through; normal again after a restore.
3. A name edited by hand in the label loses the reference; text before or after the name does not.
4. A click on a shape of the preview does nothing.

## Decisions

### D1 The reference is an attribute of the shape, in the form of a mention

The value of the shape (an `object` or `UserObject` element, whose `label` is the label and whose inner `mxCell` holds the style) gets the attribute `oeaMentions` with the mentions of its label one after another, for example `oeaMentions="[[CRM-System#entity:12]][[ERP#delta:<uuid>]]"`.

- The names are collected and resolved by the code of the text mentions, and the go-live rewrites them without a change on the server.
- The label stays plain text in the XML: readable without OEA.
- Rejected: markup in the label (`<span data-…>`), because the label editor of Draw.io drops or splits it and labels without `html=1` have none; one ID per shape, because a label can name several entities.

Rules of the attribute: it is read on an `object` or `UserObject` element only; anything between or around valid mentions is ignored; an entity mentioned twice in a label is listed twice. A name in the XML is escaped (`&amp;`), so `collectMentionKeys` also reads the values of the `oeaMentions` attributes of a text with the XML entities resolved; otherwise a name of 255 characters with `&` would exceed the length of the pattern.

### D2 The plugin stores what was chosen

- An item of `oea-entity-results` gets the optional field `mention`: the text of `entityMentionText(mentionName(name), target)`. The plugin accepts only a string of the exact form of a mention (the pattern of the text, a name of 1 to 255 characters, an entity ID from 1 to 2147483647 or a UUID); an item with another `mention` is taken without one. Old plugin with new OEA and new plugin with old OEA work as before, with plain names.
- On a choice the plugin remembers the mention for the label being edited. In `labelChanged` of that shape it appends the remembered mentions to `oeaMentions`: one undo step with the label. When the editing stops without a cancel (`cancel` false or `undefined`) and without `labelChanged` (the same name chosen again), it sets them then: a step of its own. A cancelled editing (Shift, Ctrl or Meta with Escape) drops them.
- The plugin adds `oeaMentions` to the `builtInProperties` of its graph (a copy, not the prototype), so that the attribute is neither in the tooltip nor in the description of the selection; "Edit Data" still shows it.
- The plugin decides nothing else: whether a name is still in the label is checked by OEA on saving (D5).
- The bridge now carries the ID of an entity or proposed entity to the editor. It is not secret for the user, who has `entity:read`, and is in the XML of the block that the editor loads. Origin and window are checked as before. The former statement "names only" of the spec is changed.

### D3 Which name in the label belongs to a mention

One pure module (`state/drawio/labelNames.ts`) with the functions of D4 and D5. For a shape with `oeaMentions`:

- The label is parsed as HTML with `html=1` in the style, inert with `DOMParser`; otherwise it is text.
- A mention belongs to an occurrence of its stored name within one text node. For the comparison, `[`, `]`, `|` and line breaks count as a space, as `mentionName` writes them, and so does a no-break space. Upper and lower case count.
- The occurrence must not touch a letter or a digit: "CRM-System (Test)" and "CRM-System 2" hold the name, "CRM-Systeme" and "CRM-System2" do not.
- Longer names first, then from left to right, without overlap; each occurrence for one mention. Where a name is listed more often than it occurs, the mentions chosen last count: another entity of the same name chosen in place of the first one, for example because the first one was deleted and created again, replaces it. Two entities of the same name in one label are told apart by the order in which they were chosen only. A second occurrence without a mention stays as it is.
- A name that is split by formatting ("**CRM**-System") is not found.

### D4 Preview

- `DrawioBlock` gets the resolver of the mentions from `MarkdownView` and posts the XML with the current names to the viewer, again when a name is resolved. The stored XML is unchanged.
- A label without `html=1` that holds a mention is escaped as a whole, the names included, because the viewer draws every label as HTML; such a label then shows its text as Draw.io does. A label with `html=1` gets the names escaped.
- `resolved`: the current name replaces the occurrence. `pending` (not answered or failed): the stored name. `deleted`: the stored name in an element with red text and a line through it, so that the state does not depend on the color: a `span` with a `style`, which the sanitizer of the viewer keeps. The colors have a contrast of at least 4.5:1 on the white ground of the preview.
- Below the preview a text for screen readers names the deleted entities, because the frame gives no access to the state of a label.
- The viewer shows the attribute `label` of a shape with an XML value (`object`, `UserObject`), through the same sanitizer.
- XML without `oeaMentions` is passed on unchanged, not parsed again.
- The same in the read view, the preview of the chapter editor, former versions and the web portal: all use `MarkdownView` with their resolver. The pages of kept and merged texts (SCR-070, SCR-073) show no preview.
- The names are those the page asks for: the chapter as loaded and the draft. In the shared text a diagram saved in the session shows the names as chosen until the chapter is loaded again, as the text mentions do (assumption).

Observed in the implementation: a label without `html=1` that holds a mention is escaped as a whole and its line breaks become `<br>`, because the viewer draws every label as HTML and collapses a line feed; `collectMentionKeys` reads `oeaMentions="..."` anywhere in the text of the chapter, not only inside a `drawio` block (a stray attribute in other text only causes a name to be resolved that nothing shows); `labelNames.ts` also lists the deleted names that appear in a label (`PreviewModel.deleted`) for the text below the preview.

### D5 Editor

- On opening, the editor gets the XML with the current names; `oeaMentions` gets the new names too. In a label without `html=1` the name is written as text, without HTML escaping, because Draw.io shows that label as text. A deleted entity keeps its name without a mark, because a mark would be saved with the label. Cancelling changes nothing.
- On saving, every mention whose name is not in the label (D3) is removed; without a mention left the attribute is removed. The check of the length of the chapter applies to this XML.
- Without the plugin (setting off, external URL) the editor keeps the attribute as custom data, so both rules apply there too.
- A changed name alone never writes the chapter: only "Save & Exit" does.

### D6 Solutions

A chapter of a solution resolves its names in the state of the solution, so the diagram shows planned names. A proposed entity is stored with `#delta:<uuid>`; the go-live rewrites it as in the text, which a test proves for the attribute.

### D7 Checks

- The smoke test against the pinned image also chooses an entity, saves and reads `oeaMentions`; undoes once and finds label and attribute unchanged; opens the result again and keeps the attribute.
- `drawio-plugin.yml` runs it on this change, because plugin and bridge change.

## Security

- Names reach an HTML label only escaped, and every label passes the sanitizer of the viewer; the frame stays sandboxed without `allow-same-origin`.
- `oeaMentions` comes from the content of a user: only the exact form of a mention with a valid ID is used; it is never put into the page.
- Resolving uses the operations of the text mentions with their permissions (`entity:read`, `portal:read`); no new operation.

## Data Model

No table or attribute changes. `business-objects/document-collection.md` (Draw.io label, BR-09) describes the reference.

## Risks

- The plugin relies on two more internals of Draw.io (`labelChanged`, `setAttributeForCell`); the smoke test covers both.
- Draw.io shows custom data of a shape as a tooltip in its editor; the plugin hides `oeaMentions` there (D2), without the plugin it is shown.
- A copied shape keeps its mentions, also in another diagram or document; a `#delta:` mention pasted outside its solution shows as deleted, as a copied text mention does.
- A label made of placeholders (`placeholders=1`, such as the C4 shapes) can store `%name%` instead of the name: a mention chosen there is then removed on saving, because its name is not in the stored label.
