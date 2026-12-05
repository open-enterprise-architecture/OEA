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

Trace: owner decision 2026-11-29 (OEA diagrams embedded)

#### Scenario: Embed a diagram

- **WHEN** Michael inserts the diagram "CRM Context" through the search and saves
- **THEN** the chapter shows "CRM Context" read-only, and its link opens the diagram

#### Scenario: Deleted diagram

- **WHEN** the embedded diagram "CRM Context" is deleted
- **THEN** the chapter shows "Diagram not available" in its place

### Requirement: Other code blocks

A code block with any other language, including `plantuml` and `drawio`, SHALL be shown as code.

Trace: REQ-068, owner decision 2026-12-05 (PlantUML and Draw.io in change 3)

#### Scenario: PlantUML block

- **WHEN** a chapter holds a `plantuml` block
- **THEN** it is shown as code, and no request leaves the instance

### Requirement: Sanitized output

All rendered content, including the Mermaid SVG, SHALL pass an allowlist sanitizer before it reaches the page. No script, event handler or unknown element SHALL reach the page.

Trace: REQ-180 AC1

#### Scenario: Payload corpus

- **WHEN** a chapter holds the payloads of the XSS corpus in Markdown and in a `mermaid` block
- **THEN** the page and the editor render them, and no script runs
