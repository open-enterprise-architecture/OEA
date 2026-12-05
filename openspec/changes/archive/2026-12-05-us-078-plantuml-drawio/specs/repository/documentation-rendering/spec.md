## REMOVED Requirements

### Requirement: Other code blocks

**Reason**: PlantUML and Draw.io blocks are rendered now; the remaining languages move to "Plain code blocks".

**Migration**: see "Plain code blocks".

## ADDED Requirements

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

A `drawio` block SHALL hold `<mxGraphModel>` XML and show its diagram as a preview rendered within the instance, without the Draw.io service. A label SHALL NOT run a script, whether HTML (`html=1`) or not. Invalid XML SHALL show the code with an error mark, and an empty block SHALL show "Add Draw.io diagram".

Trace: REQ-078 AC1 AC6 AC8 AC9, REQ-180 AC2

#### Scenario: Preview

- **WHEN** a chapter holds a `drawio` block with two shapes and a connection
- **THEN** the preview shows the two shapes and the connection, without XML text

#### Scenario: HTML label

- **WHEN** a cell has `style="html=1"` and `value="<img src=x onerror=alert(1)>"` or `value="<svg onload=alert(1)>"`, or a cell has `value="<script>alert(1)</script>"`
- **THEN** the preview renders, and no script runs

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
