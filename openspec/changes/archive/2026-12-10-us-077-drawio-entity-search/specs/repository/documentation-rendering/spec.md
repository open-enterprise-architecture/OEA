## ADDED Requirements

### Requirement: Entity search in Draw.io labels

With the entity search setting on, typing `[[` in a Draw.io shape label SHALL list up to 10 entities from the mention search, in a solution document in the solution's state; a selection SHALL replace `[[query` with the plain name, Escape SHALL keep the text. The editor SHALL only send queries and receive names, with origin and window checked on both sides.

Trace: US-077, REQ-070, REQ-078, owner decisions 2026-12-07

#### Scenario: Insert a name into a label

- **WHEN** Michael edits a shape label in the Draw.io editor, types `[[CR` and selects "CRM-System"
- **THEN** the label reads "CRM-System", and after "Save & Exit" the block holds it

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
