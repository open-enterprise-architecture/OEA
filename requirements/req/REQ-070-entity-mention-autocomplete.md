---
id: REQ-070
title: Entity mention via [[ in the WYSIWYG editor (autocomplete + linking)
type: functional
priority: should
status: accepted
version: 0.4.0
created: 2026-06-26
last_updated: 2026-12-10
author: requirements-engineer
references:
  use_cases:
    - UC-09
  business_objects:
    - arc42
    - entity
  business_rules:
    - arc42:BR-07
    - arc42:BR-08
  stakeholders:
    - SH-04
  concept: []
  adrs: []
supersedes: []
superseded_by: []
---

# REQ-070: Entity mention via [[ in the WYSIWYG editor (autocomplete + linking)

## Statement

The system MUST, in the WYSIWYG editor of a chapter — in Markdown free-text sections, in inline code and in Mermaid/PlantUML code blocks — open a list when `[[` is typed, which live-searches the active element entities of the architecture repository by name (at most 10, ordered by name). After an entity is selected, the system MUST insert the mention context-dependently: as `[[Name#entity:ID]]` in free text, as the plain name in code. When rendering free-text mentions, the entity's current name MUST be resolved via ID. In the documentation of a solution, the search MUST offer the entities in the state of the solution with their planned names and the entities the solution proposes whose entity type is mentionable before the go-live; a proposed entity is stored as `[[Name#delta:UUID]]`.

In the Draw.io editor, the same list opens under a shape label that is edited when `[[` is typed, provided the administrator switched on "Entity search in Draw.io labels" and the editor is the container shipped with OEA (AC10). The rendering in the web portal (AC9) follows with the portal change and reuses the rendering described here.

## Rationale

Arc42 documentation describes systems that are modeled in the EA repository. Without `[[` linking, names are maintained twice: the architect writes "CRM-System" as text, while the model knows the entity with id=1. On renaming, documentation and model diverge. ID-stable linking in free text ensures that renamings in the repository are automatically carried over into all documents. In code blocks this is technically not possible (diagram languages have no link concept), so a plain text name is used there as a pragmatic solution.

## Context

`[[` (double square bracket) is the trigger for entity mentions (owner decision 2026-12-07; the earlier `/@` pattern was discarded: it appears in GitHub routing URLs and overlaps with OEA slash commands). The syntax is known from wiki tools (Obsidian, Confluence, Logseq, Roam Research). Two diagram syntaxes use `[[` themselves, the Mermaid subroutine node `A[[Check order]]` and the PlantUML link `[[https://example.org]]`; the list therefore closes as soon as a `]` follows the `[[`, and Enter then keeps its normal meaning.

The separator in the stored form is `#`, not `|`: a `|` splits a cell of a GFM table. The same choice was made for chapter references ([REQ-134](./REQ-134-document-item-cross-reference.md)).

## Type-Specific Fields

### Autocomplete Behavior

| Phase | Behavior |
|---|---|
| User types `[[` | The list opens after 150 ms; shows the first 10 entities ordered by name |
| User keeps typing (e.g., `[[CRM`) | Live search `GET /views/entities?q=CRM&pageSize=10` (in a solution `GET /solutions/{id}/mention-targets?q=CRM&pageSize=10`); the answer to an older query is discarded |
| User selects entity | Mention is inserted; `[[CRM` is replaced by the mention; list closes |
| User presses ESC | List closes; `[[` text remains as raw text |
| A `]` follows `[[`, or the query has more than 255 characters | List closes without a request |
| The search fails | The list shows "Search failed"; the typed text stays |

- Search: case-insensitive, the name contains the query (`%` and `_` are literal); no relevance order, by name ignoring case, then ID
- Scope: active element entities (connections are not offered)
- No search in the XML of `drawio` and `oea-diagram` blocks (the search in the labels of a Draw.io diagram is the Draw.io context below)

### Dropdown Display

Each result shows the entity name, the entity type name (gray, small) and the entity ID (right, e.g. "#1"), or "proposed" for a proposed entity.

### Insertion Format per Context

**Markdown free text** (outside code blocks): `[[CRM-System#entity:1]]`. The name is the name at the insertion, with `[`, `]`, `|` and line breaks replaced by a space, 1 to 255 characters; it is only a fallback for the raw text. Rendering: a button with the current name that opens the details of the entity. If the entity does not exist (any more): `[deleted]` in red, no link.

**Proposed entity** (solution documents): `[[Customer Portal#delta:UUID]]`, the UUID of the delta `new`.

**Code blocks and inline code** (Mermaid, PlantUML): the plain name, without markup.

### Name Resolution

`POST /views/entities/names` (`resolveEntityNames`): 1 to 200 entity and delta IDs, optionally with a `solutionId`, answers the names that can be resolved:

- Entity exists + name unchanged or renamed: the current name (in a solution: the name in the state of the solution)
- Entity deleted or unknown: left out, rendered as `[deleted]` in red font and without a link
- Delta of the solution or of a predecessor-plateau solution: the proposed name; once it has gone live, its entity

At the go-live, `#delta:UUID]]` of a delta that became an entity is rewritten to `#entity:ID]]` in the text written to the repository.

### Draw.io Context

A plugin of OEA in the shipped Draw.io container (`deploy/drawio/oea-entity-search.js`, mounted read-only, loaded with `p=rnd`) opens, while a shape label is edited and `[[` is typed, a list under the label with at most 10 entities (name and entity type, the first preselected) from the search of the free text, in a solution document from the solution's state. Arrow keys move, Enter, Tab or a click replaces `[[query` with the plain name as text; Escape closes the list and keeps the text; `A[[x]]` is typed as it is. The label holds the plain name: it does not follow renames (synchronization is v2.0, US-077). The plugin sends only the search text (at most 255 characters) to the OEA window and receives only names and entity types (at most 10); both sides check origin and window. With the setting off, or with another Draw.io server, there is no search.

## Acceptance Criteria

**AC1** (List opens in free text):

- When: Michael types `[[` in the Markdown free text of the editor
- Then: the list appears with the first 10 entities ordered by name

**AC2** (Live search filters results):

- When: Michael types `[[CRM`
- Then: the list shows only entities whose name contains "CRM" (case-insensitive), at most 10; the search is sent 150 ms after the last keystroke

**AC3** (Mention in free text — ID-stable):

- When: Michael selects "CRM-System" (id=1) in the list
- Then: `[[CRM-System#entity:1]]` is inserted; rendering shows a button "CRM-System" that opens the entity details

**AC4** (Renaming is reflected in rendering):

- Given: Entity id=1 is renamed from "CRM-System" to "Salesforce CRM"
- When: Michael reopens the chapter
- Then: The button shows "Salesforce CRM"; the stored text remains `[[CRM-System#entity:1]]`

**AC5** (Deleted entity):

- Given: Entity id=1 was deleted
- When: a chapter with `[[CRM-System#entity:1]]` is opened
- Then: `[deleted]` in red font; no link; no exception; after a restore the name shows again

**AC6** (List in a code block):

- When: Michael types `[[CRM` inside a Mermaid or PlantUML code block (or in inline code)
- Then: after selection only the text name `CRM-System` is inserted (no markup); typing `A[[Check order]]` and pressing Enter keeps the text and inserts a line break

**AC7** (Solution documents):

- Given: the solution "CRM Renewal" renames "CRM-System" to "CRM Cloud" and proposes "Customer Portal" of an entity type that is mentionable before the go-live
- When: Michael types `[[Cust` in the documentation of "CRM Renewal" and selects "Customer Portal"
- Then: `[[Customer Portal#delta:UUID]]` is inserted; the badge opens its details in the state of "CRM Renewal"; a mention of "CRM-System" shows "CRM Cloud" there and "CRM-System" in the repository

**AC8** (ESC closes the list without change):

- When: Michael types `[[CR` and presses ESC
- Then: the list closes; `[[CR` remains as raw text

**AC9** (Web portal: mentions rendered, no edit):

- When: CIO opens the documentation in the web portal
- Then: Mentions rendered as badges (with current name); a badge opens the entity detail (follows with the portal change)

**AC10** (Draw.io label):

- Given: the setting "Entity search in Draw.io labels" is on and the editor is the shipped container
- When: Michael edits a shape label in the Draw.io editor, types `[[CR` and selects "CRM-System"
- Then: the label reads "CRM-System" (plain text), and after "Save & Exit" the block holds it; Escape instead keeps `[[CR`, and `A[[x]]` stays as typed; with the setting off or an external Draw.io URL no search is sent

## Dependencies

- **Prerequisites**: REQ-068 (WYSIWYG editor exists); REQ-069 (Arc42 tab)
- **Backend operations**: `searchEntities` (repository), `searchSolutionMentionTargets` (solution), `resolveEntityNames` (names); the metatype setting `mentionableBeforeGoLive` (`updateMetatypeMentionBeforeGoLive`)
- **Rendering resolution**: client-side, one request per 200 distinct IDs of a chapter

## Implementation Notes

- Implemented by change `us-073-entity-mentions` (S20): a TipTap node and the `[[` suggestion (`@tiptap/suggestion`) in the chapter editor, a markdown-it rule and a sanitizer rule in the read view, the rewrite in `SolutionDocumentMerge`
- Editor extension: the list is searched with the debounce of the suggestion plugin (150 ms); in code the plain name is inserted; the cursor position decides
- XSS: names are set as text and never part of the HTML; the placeholder carries only a decimal ID or a UUID

## Implementation

- ADR(s): –
- Implemented by: OpenSpec changes `us-073-entity-mentions` and `us-077-drawio-entity-search` (S20)
- Tests: `EntityMentionTests`, `MentionSettingsTests`, `SolutionDocumentMergeTests`, the specs of the editor, the read view and the page, the stories of SCR-069; for AC10 the specs of the plugin, the bridge and `DrawioEditorModal` and the smoke test `frontend/scripts/drawio-plugin-smoke.mjs`
- Verification status: verified (AC9 outstanding)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-26 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-06-26 | requirements-engineer | Trigger changed from `/@` to `[[`; storage format `[[Name\|entity:ID]]`; Draw.io code block added as a further context |
| 0.3.0 | 2026-12-07 | change us-073-entity-mentions | Realigned to the implementation: format `[[name#entity:id]]` and `[[name#delta:uuid]]`, order by name, element entities only, `resolveEntityNames`, solution mentions, code behavior and the closing on `]`; the Draw.io label search moved to change us-077-drawio-entity-search |
| 0.4.0 | 2026-12-10 | change us-077-drawio-entity-search | Draw.io context (plugin of the shipped container, setting, bridge) and AC10 |
