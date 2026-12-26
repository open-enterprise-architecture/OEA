# Delta: repository/documentation-rendering

## ADDED Requirements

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

## MODIFIED Requirements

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
