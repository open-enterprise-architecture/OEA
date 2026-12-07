## ADDED Requirements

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
