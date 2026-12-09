## ADDED Requirements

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
