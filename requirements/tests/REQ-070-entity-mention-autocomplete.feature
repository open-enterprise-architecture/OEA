# Derived from: requirements/req/req-070-*.md
# V-model system test specification – created 2026-06-30

@functional @should @UC-09
Feature: REQ-070 – Entity mention via [[ in the WYSIWYG editor (autocomplete + linking)

  In the WYSIWYG editor of a chapter — in Markdown free-text sections,
  in inline code and in Mermaid/PlantUML code blocks — the system MUST
  open a list when typing `[[` that searches the active element
  entities of the architecture repository live. After an entity is
  selected, the system MUST insert the mention depending on context:
  as `[[Name#entity:ID]]` in free text, as plain text name in code.
  In a solution document the proposed entities are offered as well
  and stored as `[[Name#delta:UUID]]`. The Draw.io label search moved
  to change us-077-drawio-entity-search.

  Background:
    Given a running OEA instance
    And a user with the required role is logged in

  @AC1
  Scenario: AC1 – List opens in free text – Michael types `[[` in the Markdown free text of the editor
    Given the precondition according to the requirement is met
    When  Michael types `[[` in the Markdown free text of the editor
    Then  the list appears with the first 10 entities ordered by name

  @AC2
  Scenario: AC2 – Live search filters results – Michael types `[[CRM`
    Given the precondition according to the requirement is met
    When  Michael types `[[CRM`
    Then  the list shows only entities whose name contains "CRM" (case-insensitive), at most 10; the search is sent 150 ms after the last keystroke

  @AC3
  Scenario: AC3 – Mention in free text — ID-stable – Michael selects "CRM-System" (id=1) in the dropdown
    Given the precondition according to the requirement is met
    When  Michael selects "CRM-System" (id=1) in the dropdown
    Then  `[[CRM-System#entity:1]]` is inserted; rendering shows a button "CRM-System" that opens the entity details

  @AC4
  Scenario: AC4 – Rename is reflected in rendering – entity id=1 is renamed from "CRM-S...
    Given entity id=1 is renamed from "CRM-System" to "Salesforce CRM"
    When  Michael opens the Arc42 answer again
    Then  the button shows "Salesforce CRM"; the stored text remains `[[CRM-System#entity:1]]`

  @AC5
  Scenario: AC5 – Deleted entity – entity id=1 was deleted
    Given entity id=1 was deleted
    When  a chapter with `[[CRM-System#entity:1]]` is opened
    Then  `[deleted]` in red text; no link; no exception; after a restore the name shows again

  @AC6
  Scenario: AC6 – List in a code block – Michael types `[[CRM` inside a Mermaid or PlantUML block
    Given the precondition according to the requirement is met
    When  Michael types `[[CRM` inside a Mermaid or PlantUML code block (or in inline code)
    Then  after selection only the text name `CRM-System` is inserted (no markup); typing `A[[Check order]]` and pressing Enter keeps the text and inserts a line break

  @AC7
  Scenario: AC7 – Solution documents – Michael types `[[Cust` in the documentation of a solution
    Given the solution "CRM Renewal" renames "CRM-System" to "CRM Cloud" and proposes "Customer Portal" of an entity type that is mentionable before the go-live
    When  Michael types `[[Cust` in the documentation of "CRM Renewal" and selects "Customer Portal"
    Then  `[[Customer Portal#delta:UUID]]` is inserted; the badge opens its details in the state of "CRM Renewal"; a mention of "CRM-System" shows "CRM Cloud" there and "CRM-System" in the repository

  @AC8
  Scenario: AC8 – ESC closes the list without change – Michael types `[[CR` and presses ESC
    Given the precondition according to the requirement is met
    When  Michael types `[[CR` and presses ESC
    Then  the list closes; `[[CR` remains as raw text

  @AC9
  Scenario: AC9 – Web portal: mentions rendered, no edit – CIO opens Arc42 documentation in the web portal
    Given the precondition according to the requirement is met
    When  CIO opens Arc42 documentation in the web portal
    Then  mentions rendered as badges (with current name); a badge opens the entity detail (follows with the portal change)
