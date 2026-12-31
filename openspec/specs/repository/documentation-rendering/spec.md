# repository/documentation-rendering Specification

## Purpose

Defines how the content of a documentation chapter is edited and rendered: the WYSIWYG editor over Markdown, Mermaid diagrams, embedded OEA diagrams and the sanitizing of everything rendered.

## Requirements

### Requirement: WYSIWYG editor

The editor SHALL edit chapter content as rich text and store it as Markdown (CommonMark and GFM). It SHALL offer headings H1–H4, lists, tables, links, bold, italic, inline code and code blocks with a language. Raw HTML SHALL be kept as text. Links SHALL be active only for `https`, `http` and `mailto`.

Trace: REQ-068, US-129 AC4

#### Scenario: Formatting round trip

- **WHEN** Michael writes a heading, a list and a table, saves and reopens the chapter
- **THEN** the content is stored as Markdown and shows the same heading, list and table

#### Scenario: Unsafe link

- **WHEN** content holds `[x](javascript:alert(1))` and `<img src=x onerror=alert(1)>`
- **THEN** the link is inert, the HTML is shown as text, and no script runs

### Requirement: Mermaid diagrams

A code block with the language `mermaid` SHALL be rendered in the client as SVG with the security level `strict`, without init directives and with inert `click` callbacks. The editor SHALL switch a block between code and preview. A block that fails to render SHALL show its code with an error mark. No content SHALL leave the instance for rendering.

Trace: REQ-068 AC1, REQ-180 AC1 AC5

#### Scenario: Mermaid rendered

- **WHEN** a chapter holds a `mermaid` block `graph LR; A-->B; B-->C;`
- **THEN** it renders as an SVG with three nodes

#### Scenario: Init directive and click callback

- **WHEN** a `mermaid` block holds `%%{init: …}%%` and a `click` callback
- **THEN** the directive is ignored, the callback is inert, and no script runs

#### Scenario: Invalid Mermaid

- **WHEN** a `mermaid` block holds invalid syntax
- **THEN** its code is shown with an error mark, and the rest of the chapter renders

### Requirement: Embedded OEA diagrams

A code block with the language `oea-diagram` SHALL hold the ID of a diagram and render that diagram read-only with its name and a link that opens it. The editor SHALL insert such a block through a diagram search. A deleted or unknown diagram SHALL show "Diagram not available".

Trace: REQ-068, owner decision 2026-11-29 (OEA diagrams embedded)

#### Scenario: Embed a diagram

- **WHEN** Michael inserts the diagram "CRM Context" through the search and saves
- **THEN** the chapter shows "CRM Context" read-only, and its link opens the diagram

#### Scenario: Deleted diagram

- **WHEN** the embedded diagram "CRM Context" is deleted
- **THEN** the chapter shows "Diagram not available" in its place

### Requirement: Sanitized output

All rendered content, including the Mermaid SVG, SHALL pass an allowlist sanitizer before it reaches the page. No script, event handler or unknown element SHALL reach the page.

Trace: REQ-180 AC1

#### Scenario: Payload corpus

- **WHEN** a chapter holds the payloads of the XSS corpus in Markdown and in a `mermaid` block
- **THEN** the page and the editor render them, and no script runs

### Requirement: Plain code blocks

A code block with a language other than `mermaid`, `oea-diagram`, `plantuml` and `drawio` SHALL be shown as code.

Trace: REQ-068

#### Scenario: Other language

- **WHEN** a chapter holds a `java` block
- **THEN** it is shown as code

### Requirement: PlantUML diagrams

With a PlantUML server configured, a `plantuml` block SHALL be rendered as SVG through the backend for `entity:read`, sanitized in the client. A source over 100 000 characters SHALL be rejected with 400, one with an `!include…` or `!import` directive with 422. Without a server, or on an error, the code SHALL be shown with a warning icon and the reason.

Trace: REQ-068, US-072 AC2 AC3, REQ-180 AC5, owner decision 2026-12-05

#### Scenario: Rendered

- **WHEN** a server is configured and a chapter holds a `plantuml` sequence diagram
- **THEN** the block shows the diagram as SVG

#### Scenario: No server

- **WHEN** no PlantUML server is configured
- **THEN** the block shows its code with a warning icon and "PlantUML rendering is not configured", and no request leaves the instance

#### Scenario: Include

- **WHEN** a `plantuml` block holds `!include https://example.org/x.puml`
- **THEN** the rendering is rejected with 422, nothing is sent to the server, and the block shows its code with the reason

#### Scenario: Source limit

- **WHEN** a source of 100 000 characters and one of 100 001 characters are rendered
- **THEN** the first is forwarded, and the second is rejected with 400

### Requirement: Draw.io preview

A `drawio` block SHALL hold `<mxGraphModel>` XML and show its diagram as a preview rendered within the instance, without the Draw.io service. A label SHALL NOT run a script, whether HTML (`html=1`) or not. A shape with custom data SHALL show its label. Invalid XML SHALL show the code with an error mark, and an empty block SHALL show "Add Draw.io diagram".

Trace: REQ-078 AC1 AC6 AC8 AC9, REQ-180 AC2

#### Scenario: Preview

- **WHEN** a chapter holds a `drawio` block with two shapes and a connection
- **THEN** the preview shows the two shapes and the connection, without XML text

#### Scenario: HTML label

- **WHEN** a cell has `style="html=1"` and `value="<img src=x onerror=alert(1)>"` or `value="<svg onload=alert(1)>"`, or a cell has `value="<script>alert(1)</script>"`
- **THEN** the preview renders, and no script runs

#### Scenario: Shape with custom data

- **WHEN** a shape is stored as `<object label="Order desk" owner="Kurt">`
- **THEN** the preview shows "Order desk"

### Requirement: Draw.io editor

With a Draw.io editor URL configured, "Open in Draw.io" SHALL open the editor in a modal frame on that origin, for `entity:write` on a writable document, with the XML loaded. Saving SHALL put the new XML into the block. Messages from another origin or window SHALL be ignored. The editor SHALL run without external services.

Trace: REQ-078 AC2 AC3 AC4 AC8 AC10, REQ-180 AC3, US-077, owner decision 2026-12-05

#### Scenario: Edit a diagram

- **WHEN** Michael opens a `drawio` block in Draw.io, adds a shape and saves
- **THEN** the modal closes, the block holds the new XML, and the preview shows the shape

#### Scenario: Content limit

- **WHEN** a save would make the chapter content 100 001 characters long, or exactly 100 000
- **THEN** the first is refused with the limit message and the modal stays open, and the second is written into the block

#### Scenario: New diagram

- **WHEN** Michael chooses "Insert Draw.io diagram"
- **THEN** an empty block is inserted, and the editor opens with an empty canvas

#### Scenario: Foreign message

- **WHEN** the editor modal is open and a window of another origin, or another window of the editor's origin, posts a save message
- **THEN** it is ignored, and the block is unchanged

#### Scenario: Editor not configured

- **WHEN** no Draw.io editor URL is configured
- **THEN** the block shows its preview without "Open in Draw.io", and "Insert Draw.io diagram" is not offered

### Requirement: Chapter cross-references

Typing `{{` in a chapter SHALL offer up to 20 chapters of the same document, searchable by name and alias; a selection SHALL insert `{{name#chapter:<id>}}`, in code only the plain name. A reference SHALL show the current name of its chapter as a link that selects it; one to a deleted chapter or another document SHALL show "[deleted chapter]" in red, no link. The name SHALL have 1 to 200 characters.

Trace: US-131 AC1–AC4, REQ-134

#### Scenario: Insert a reference

- **GIVEN** a document with the chapters "Context" and "Building block view"
- **WHEN** Michael types `{{Buil` in the chapter "Context" and selects "Building block view"
- **THEN** the chapter stores `{{Building block view#chapter:<id>}}` and shows a link "Building block view"

#### Scenario: Search by alias

- **WHEN** Michael types `{{bbv` and the chapter "Building block view" has the alias `bbv`
- **THEN** "Building block view" is offered first

#### Scenario: Renamed target

- **WHEN** the chapter "Building block view" is renamed to "Components"
- **THEN** the reference in "Context" shows "Components" without the text of "Context" being changed

#### Scenario: Deleted target

- **WHEN** the referenced chapter is deleted
- **THEN** the reference shows "[deleted chapter]" in red and is no link

#### Scenario: Reference in a code block

- **WHEN** Michael types `{{` inside a Mermaid block and selects "Building block view"
- **THEN** the block contains the plain text "Building block view"

#### Scenario: Navigate to the target

- **WHEN** a reader clicks the reference
- **THEN** the page selects the referenced chapter, after asking when the open chapter has unsaved changes

#### Scenario: Reference to another document

- **WHEN** a chapter contains a reference whose ID belongs to a chapter of another document
- **THEN** it shows "[deleted chapter]" without a link

#### Scenario: Name boundaries

- **WHEN** a chapter contains `{{` with a name of 200 characters, `#chapter:` and a UUID, and another with a name of 201 characters
- **THEN** the first renders as a reference and the second stays text

#### Scenario: Markup in the name

- **WHEN** a reference in the source carries the name `<script>x</script>` and its chapter is "Context"
- **THEN** it shows "Context", and no element from the name reaches the page

### Requirement: Entity mentions

Typing `[[` SHALL search active element entities by name, at most 10; a selection SHALL insert `[[name#entity:<id>]]`, in code only the plain name. A mention SHALL show the current name and open its details; a deleted or unknown one SHALL show "[deleted]" in red, no link. Escape SHALL keep the typed text. The search SHALL close on `]` and be off in `drawio` and `oea-diagram` blocks.

Trace: US-073 AC1–AC6, REQ-070 AC1–AC8, owner decisions 2026-12-07

#### Scenario: Insert a mention

- **WHEN** Michael types `[[CRM` in a chapter and selects "CRM-System"
- **THEN** the chapter stores `[[CRM-System#entity:<id>]]` and shows a badge "CRM-System"

#### Scenario: Search limit

- **WHEN** Michael types `[[` and 11 entities exist
- **THEN** the first 10 by name are offered

#### Scenario: Renamed entity

- **WHEN** the entity is renamed to "Salesforce CRM"
- **THEN** the badge shows "Salesforce CRM" and the stored text is unchanged

#### Scenario: Deleted entity

- **WHEN** the mentioned entity is deleted
- **THEN** the mention shows "[deleted]" in red and is no link, and after a restore of the entity it shows its name again

#### Scenario: Open the entity

- **WHEN** a reader clicks a mention
- **THEN** the details of the entity open over the page

#### Scenario: Mention in a diagram block

- **WHEN** Michael types `[[CRM` inside a Mermaid or PlantUML block and selects "CRM-System"
- **THEN** the block contains the plain text "CRM-System" in place of `[[CRM`

#### Scenario: Mermaid subroutine node

- **WHEN** Michael types `A[[Check order]]` in a Mermaid block and presses Enter
- **THEN** the block contains `A[[Check order]]` and a line break, and no entity is inserted

#### Scenario: Draw.io block

- **WHEN** Michael types `[[` inside a `drawio` block
- **THEN** no search opens

#### Scenario: Escape

- **WHEN** Michael types `[[CR` and presses Escape
- **THEN** the search closes and `[[CR` stays as text

#### Scenario: Name boundaries

- **WHEN** a chapter contains a mention with a name of 255 characters and one with 256 characters
- **THEN** the first renders as a mention and the second stays text

#### Scenario: Markup in the name

- **WHEN** a mention in the source carries the name `<script>x</script>` and its entity is "CRM-System"
- **THEN** it shows "CRM-System", and no element from the name reaches the page

#### Scenario: Mention in a solution document

- **GIVEN** the repository chapter of "CRM" mentions "ERP-Core"
- **WHEN** Michael opens the documentation of "CRM" in the solution "CRM Renewal" and clicks the mention
- **THEN** it shows the name "ERP-Core" has in "CRM Renewal" and opens its details in the state of "CRM Renewal"

### Requirement: Entity search in Draw.io labels

With the entity search on, typing `[[` in a Draw.io label SHALL list up to 10 entities from the mention search, in a solution document in the solution's state; a selection SHALL replace `[[query` with the name and store its mention with the shape in one undo step, Escape SHALL keep the text. The editor SHALL only send queries and get names, types and mentions; both sides SHALL check origin and window.

Trace: US-077, US-180, REQ-070, REQ-078

#### Scenario: Insert a name into a label

- **WHEN** Michael edits a shape label in the Draw.io editor, types `[[CR` and selects "CRM-System"
- **THEN** the label reads "CRM-System", and after "Save & Exit" the block holds it with the mention of the entity

#### Scenario: Undo

- **WHEN** Michael selects "CRM-System" in a label, ends the editing and undoes once
- **THEN** the shape has its former label and no mention

#### Scenario: Solution state

- **GIVEN** the solution "CRM Renewal" renames "CRM-System" to "CRM Cloud"
- **WHEN** Michael types `[[CRM` in a label of a diagram in a chapter of "CRM Renewal"
- **THEN** "CRM Cloud" is offered

#### Scenario: Escape and closing brackets

- **WHEN** Michael types `[[CR` and presses Escape, and in another label types `A[[x]]`
- **THEN** both labels keep the typed text

#### Scenario: Foreign message

- **WHEN** a window of another origin, or another window of the editor origin, posts an entity search to OEA
- **THEN** it gets no answer

#### Scenario: External Draw.io URL

- **WHEN** the setting is off and Michael types `[[` in a label
- **THEN** no search is sent and the editor URL holds `offline=1`

#### Scenario: Plugin missing

- **WHEN** the editor sends `init` but the plugin does not announce itself within 10 s
- **THEN** the modal shows that the entity search in labels is not available, and editing works on

### Requirement: Current names in Draw.io labels

A name chosen with `[[` in a Draw.io label SHALL be stored with the shape as a mention of the entity. The preview SHALL show its current name wherever a chapter is shown, in a solution document in the solution's state, without changing the chapter. The name of a deleted entity SHALL stay, red and struck through. An unresolved name SHALL be shown as stored.

Trace: US-180 AC1 AC2 AC3 AC6, REQ-070 AC11 AC12 AC14, owner decisions 2026-12-26

#### Scenario: Renamed entity

- **GIVEN** the label "CRM-System (Test)" was made by choosing "CRM-System"
- **WHEN** the entity is renamed to "Salesforce CRM" and Michael opens the chapter
- **THEN** the preview shows "Salesforce CRM (Test)", and the chapter has no new version

#### Scenario: Deleted entity

- **WHEN** the entity is deleted and Michael opens the chapter, and opens it again after the entity was restored
- **THEN** the preview first shows the stored name red and struck through, and then the current name

#### Scenario: Name with markup

- **WHEN** the entity is renamed to `<b>A & B</b>`
- **THEN** the preview shows exactly these characters, in a label with and without `html=1`

#### Scenario: Names not available

- **WHEN** the request for the names fails
- **THEN** the preview shows the stored names without a mark

#### Scenario: Planned name in a solution

- **GIVEN** the solution "CRM Renewal" renames "CRM-System" to "CRM Cloud"
- **WHEN** Michael views a diagram whose label names "CRM-System" in a chapter of "CRM Renewal", and then the repository document
- **THEN** the preview in the solution shows "CRM Cloud", and the one of the repository "CRM-System"

#### Scenario: Go-live

- **GIVEN** a label in a chapter of the solution "CRM Renewal" names a proposed entity
- **WHEN** the solution goes live
- **THEN** the label of the chapter in the repository belongs to the new entity and follows its renames

#### Scenario: Web portal

- **WHEN** a reader opens the chapter in the web portal after the rename
- **THEN** the preview shows the current name

### Requirement: Names of Draw.io labels in the editor

The Draw.io editor SHALL open with the current names, and saving SHALL store them. On saving, a mention SHALL be removed when its name is no longer in the label as a whole word; text before or after the name SHALL keep it. A deleted entity SHALL keep its stored name, unmarked, and its mention. Opening or cancelling SHALL NOT change the chapter.

Trace: US-180 AC4 AC5, REQ-070 AC13, owner decision 2026-12-26

#### Scenario: Current name in the editor

- **WHEN** Michael opens the diagram in Draw.io after the rename to "Salesforce CRM", moves a shape and saves
- **THEN** the label and its mention in the block hold "Salesforce CRM"

#### Scenario: Cancelled

- **WHEN** Michael opens the diagram after the rename and chooses "Exit"
- **THEN** the chapter is unchanged

#### Scenario: Name edited by hand

- **WHEN** Michael changes "CRM-System" to "CRM", "CRM-System2" or "CRM-Systeme" and saves
- **THEN** the label keeps his text and does not follow renames any more

#### Scenario: Text around the name

- **WHEN** Michael changes "CRM-System" to "old CRM-System (Test)" and saves
- **THEN** the name in the label still follows renames

#### Scenario: Deleted entity in the editor

- **WHEN** the entity of a label is deleted and Michael opens the diagram in Draw.io and saves
- **THEN** the label shows the stored name without a mark, and after a restore of the entity the preview shows its current name

#### Scenario: Another entity of the same name

- **GIVEN** the entity of the label "CRM-System" was deleted and created again
- **WHEN** Michael chooses the new "CRM-System" in the label and saves
- **THEN** the label belongs to the new entity only and follows its renames

#### Scenario: Editor without the search

- **WHEN** the setting "Entity search in Draw.io labels" is off and Michael opens and saves the diagram
- **THEN** the mentions of the labels are kept
