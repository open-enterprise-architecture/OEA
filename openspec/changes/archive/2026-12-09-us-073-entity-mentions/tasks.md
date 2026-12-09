# Tasks

## 1. Contract

- [x] 1.1 `api/openapi.yaml`: `resolveEntityNames` (`POST /views/entities/names`, `EntityNameQuery`, `EntityNameList`), `searchSolutionMentionTargets` (`GET /solutions/{id}/mention-targets`, `SolutionMentionTargetPage`), `updateMetatypeMentionBeforeGoLive` (`PUT /metamodel/metatypes/{id}/mention-before-go-live`), `mentionableBeforeGoLive` on `MetatypeDetail` and in the package metatype; Redocly lint, `python3 scripts/check_openapi_authorization.py`, `python3 scripts/test_check_openapi_authorization.py`.

  Verification: lint and both scripts pass (the summary line counts three operations more).

## 2. Backend

- [x] 2.1 Migration V63 `metatypes.mentionable_before_go_live BOOLEAN NOT NULL DEFAULT false`; `updateMetatypeMentionBeforeGoLive` (D5) with audit; package validation and import (first import sets, re-import keeps); `docs/data-model.puml` and `business-objects/metamodel-configuration.md`.

  Verification: integration tests: on and off with the version raised by 1 and the audit event with before and after; a new metatype and a new subtype of an "on" base type are off; a connection metatype gives 422; without `metamodel:write` 403, stale `If-Match` 412, missing 428; works while the metamodel is locked; a package with the setting on an element metatype sets it on first import, a re-import keeps an administrator's "off"; the setting on a connection metatype of a package makes the package invalid.
- [x] 2.2 `resolveEntityNames` (D4).

  Verification: integration tests (parameterized for the boundaries): 1 and 200 items (entity and delta IDs mixed) answer 200, 0 and 201 give 400; IDs 1 and 2147483647 accepted, 0 and 2147483648 and a malformed UUID give 400; unknown and deleted IDs left out, a restored entity answered again; a connection answered; duplicates answered once; a renamed entity answers the new name; without `solutionId` a pending delta is left out and a delta that went live answers its entity; with `solutionId` a delta `modified` answers the planned name, a delta `new` of the solution and of a predecessor-plateau solution its proposed name, an entity not in the content is left out, an unknown solution gives 404; without `entity:read` 403; no property values, no audit event.
- [x] 2.3 `searchSolutionMentionTargets` (D2).

  Verification: integration tests: content entities with planned names; a retiring entity offered; a delta `new` of a mentionable metatype offered with `deltaId`, of a non-mentionable metatype not; a predecessor-plateau delta `new` offered in plateau mode; a connection not offered; `q` of 255 characters accepted, 256 gives 400; `pageSize` 1 and 200 accepted, 0 and 201 give 400; ordered by name, then ID; unknown solution 404; without `entity:read` 403.
- [x] 2.4 Rewrite and comparison at the go-live (D7) in `SolutionDocumentMerge` (`apply`, `merge`, `mergePlateau`, `applyInMemory`) and the conflict texts for SCR-070.

  Verification: integration tests: after a project go-live the repository chapter holds `#entity:<new id>` for its own proposal; a `#delta:` of a removed delta and an `#entity:` mention stay unchanged; plateau go-live with a plateau-2 solution holding an unchanged copy of a plateau-1 chapter with a `#delta:` mention: no documentation conflict and the repository text holds `#entity:`; a chapter changed on both sides still conflicts and the conflict texts are in the rewritten form; a solution-to-solution copy is byte-identical.

## 3. Frontend

- [x] 3.1 The pattern of D1 (`shared/state/entityMention.ts`), the markdown-it rule and the sanitizer rule in `renderDocument()`, the TipTap node `entityMention`.

  Verification: unit tests (parameterized): a name of 1 and 255 characters recognized, 0 and 256 stay text; a name with `[`, `]`, `|` or a line break stays text, one with `#` is recognized; entity ID 1 and 2147483647 recognized, 0, 01 and 2147483648 stay text; a delta UUID (also upper case) recognized, 35 characters or non-hex stay text; inside inline code, a code block and a link label it stays text; Mermaid `A[[Check order]]` in a code block stays code; two mentions in one line, one in a table cell; `renderMarkdown()` of the text widget leaves it as text; the sanitizer drops `data-oea-entity` / `data-oea-delta` with an invalid value or on another element; the editor round trip of a chapter with both forms gives back the same Markdown.
- [x] 3.2 `[[` suggestion (D2, D6), repository and solution search, in text, inline code and code blocks, off in `drawio` and `oea-diagram` blocks; the editor node.

  Verification: component tests (fake timers): `[[CRM` searches once with `q=CRM`, `pageSize=10` after 150 ms, not after 149 ms; a query of 255 characters is searched, 256 sends no request; an older answer arriving last is discarded; Enter inserts `[[CRM-System#entity:<id>]]`, in a solution document a proposed entity `[[Customer Portal#delta:<id>]]`; `[`, `]`, `|` in a name become spaces; Escape keeps `[[CR`; a failed search shows the message and keeps the text; in a Mermaid block and inline code the plain name replaces `[[CRM`; `A[[Check order]]` and Enter in a Mermaid block gives that text and a line break; `[[` in a `drawio` and an `oea-diagram` block sends no request; the node shows the resolved name or "[deleted]" while the saved Markdown is unchanged.
- [x] 3.3 `EntityMention.vue`, `MarkdownView`, `VersionsPanel` and `EntityDocumentationPage` with the resolution of D4 (batches of 200, `solutionId` in a solution document, none in "Show repository state") and the details modal (D3); i18n `documentation.mention.deleted` (en "[deleted]", de "[gelöscht]").

  Verification: component tests: a resolved entity mention shows the current name and a click or Enter opens SCR-012 with the badge as opener; in a solution document the planned name and the modal in the solution's context, a delta mention with `deltaId`; deleted, unknown and removed-delta targets show red "[deleted]" without a button; 200 distinct IDs send one request, 201 two; a pending or failed resolution shows the stored name without action; a source name `<script>x</script>` never reaches the DOM; the versions panel renders mentions.
- [x] 3.4 The switch "Mentionable before go-live" in `MetatypeDetail.vue` (element metatypes, `metamodel:write`), i18n.

  Verification: component tests: the switch saves with `If-Match` and shows the new version; hidden for a connection metatype; read-only without `metamodel:write`; a 412 shows the reload message.
- [x] 3.5 SCR-069 story: resolved and deleted mentions, a proposed-entity mention in a solution, the open `[[` search.

  Verification: `python3 scripts/check_screens.py` passes; the story renders in light and dark.

## 4. Wrap-up

- [x] 4.1 Manual (en/de): *Documenting entities* (mentions with `[[`, code blocks and Mermaid subroutines, "[deleted]", mentions in solutions with proposed entities and the go-live) and the metamodel administration (the setting); US-073 in `covers.stories`; VitePress build.
- [x] 4.2 Doc sync: REQ-070 realigned (format with `#entity:` and `#delta:`, ordering by name, element entities only, `resolveEntityNames`, solution mentions, code-block behavior of D6; the Draw.io context moved to change 2b); US-073 realigned (`[[`, format) and done; SCREENS.md SCR-069 names the mentions.
- [x] 4.3 `python3 scripts/generate_traceability.py`, `python3 scripts/validate_links.py`, `python3 scripts/check_screens.py`, markdownlint on the changed Markdown, `openspec validate us-073-entity-mentions --strict`, `openspec validate --specs --strict`.
