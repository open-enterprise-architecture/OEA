---
id: REQ-080
title: Spell checking in the WYSIWYG editor
type: functional
priority: could
status: realized
version: 0.4.1
use_case: UC-09
created: 2026-06-26
last_updated: 2027-01-01
author: requirements-engineer
---

# REQ-080: Spell checking in the WYSIWYG editor

## Description

The WYSIWYG editors of OEA support spell checking. The base function uses the browser-native spellcheck (no implementation effort). Optionally, a LanguageTool server can be configured for extended grammar and style checking.

Scope (owner decision 2026-12-10): the chapter editor (Arc42 chapters) carries both functions in the change `us-082-spell-checking`. Entity descriptions and free-text properties are plain text fields, which the browser checks by itself (`spellcheck` is on by default for text fields); they get the LanguageTool check as well, in the change `us-082-spell-checking-text-fields`, which reuses the endpoint, the settings and the preferences of this change: the entity description and each free-text property (data type `text`, not entered as tags) in the details panel of a diagram and in the dialogs of a new and a modified entity delta. The preferences are also on the profile page.

## Acceptance Criteria

**AC1** (Browser-native basis):

- TipTap editor element has `spellcheck="true"` set (and `lang` with the check language)
- The browser marks misspelled words with a red underline
- Right-click → browser correction suggestions (default behavior)

**AC2** (Language of the check):

- Browser spellcheck follows the `lang` attribute of the editor, which is the check language; without an override that is the user's UI language (REQ-079)
- If LanguageTool is active: check language follows the user's UI language selected in REQ-079 (`en` is `en-US`, `de` is `de-DE`, `fr` and `it` are `fr` and `it`); explicitly overridable in the editor with `en-US`, `en-GB`, `de-DE`, `de-AT`, `de-CH`, `fr` or `it`

**AC3** (LanguageTool configurable):

- Admin with `settings:manage` can set `languageToolUrl` and its allowed internal hosts in the system settings (e.g., `http://languagetool:8010`, host `languagetool`), with a connection test; an external `https` server is possible (audited, with the notice that chapter text, entity descriptions and free-text properties are sent to it)
- If configured: editor sends text to the LanguageTool API (through the backend, which applies the outbound request controls of REQ-178) and displays errors with colored underlining
- Click on an underlined word → popup with correction suggestions; click on a suggestion → replaces text

**AC4** (Error types with LanguageTool):

- Spelling errors: red underline
- Grammar errors: blue underline
- Style hints: gray underline (can be disabled per user setting)

**AC5** (Fallback when unreachable):

- If LanguageTool is not reachable: no error in the UI; browser-native spellcheck remains active
- Connection error is not displayed prominently (no red banner); optionally: small indicator icon in the toolbar

**AC6** (Offline / air-gapped):

- Self-hosted LanguageTool (LGPL; Compose service `languagetool` under the profile `spellcheck`, image `erikvl87/languagetool`) configurable; consistent with REQ-075
- No external service call if `languageToolUrl` is not set

**AC7** (Can be disabled):

- User can disable spell checking in the editor via a toolbar button (preference is saved)

**AC8** (Limits):

- When: a holder of `entity:write` or `solution:write` checks a text
- Then: 1 to 20,000 characters are accepted; the answer holds at most 200 matches with at most 5 suggestions each; other texts and unknown languages give 400 and are not sent

**AC9** (When it checks):

- Given: a person types in a chapter, an entity description or a free-text property
- When: 500 ms have passed since the last input
- Then: the changed text is checked; code, mentions and references are not marked, and read-only text is never sent

**AC10** (Failure):

- When: no server is configured, or it fails
- Then: the answer is 409 or 502, without the answer of the server; the check of the browser stays on

**AC11** (Own preferences):

- When: a person switches the check or the style hints off or chooses another language in the editor or the profile
- Then: this is stored for the person; switched off, nothing is sent and the browser does not check either

**AC12** (Settings):

- When: the settings are changed
- Then: `settings.spell-checking-changed` is audited; the text itself is never logged

## Technical Notes

- TipTap natively supports the `spellcheck` attribute on the editor root element
- LanguageTool integration: TipTap custom extension; sends text blocks via `POST /v2/check` to the LanguageTool server; errors are displayed as TipTap decorations
- LanguageTool Docker image: the LanguageTool project publishes no image of its own; the community image `erikvl87/languagetool` (public Dockerfile, non-root, no download at start) is pinned by digest in `compose.yaml`; ports: 8010; no API key for self-hosted
- Language codes follow BCP 47 (`en-US`, `en-GB`, `de-DE`, `de-AT`, `de-CH`, `fr`, `it`); mapping from REQ-079 i18n language key → BCP 47 code
- Performance: send text to LanguageTool only after an idle pause (500 ms since the last change), not on every keystroke

## Implementation

- ADR(s): –
- Implemented by: OpenSpec change `us-082-spell-checking` (S20) for the chapter editor and `us-082-spell-checking-text-fields` (S20) for the entity description and free-text properties
- Tests: `SpellCheckingTests`, `LanguageToolClientTests`, `SpellCheckingSchemaTests`, `OutboundHttpTests`, the feature `spell-checking.feature`, the specs of the plugin `spellCheck.spec.ts`, of the chapter editor and of the section of SCR-038, the stories of SCR-005, SCR-021, SCR-038, SCR-061 and SCR-069; for the text fields the specs `spellScheduler.spec.ts`, `SpellTextarea.spec.ts`, `SpellSuggestionPanel.spec.ts`, `SolutionSpellChecking.spec.ts` and `ProfilePage.spell.spec.ts`
- Verification status: verified (chapter editor, entity descriptions and free-text properties)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-26 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-10 | fullstack-engineer | Scope split (chapter editor now, plain text fields in `us-082-spell-checking-text-fields`); the idle pause is "after 500 ms"; language codes `en-US`, `en-GB`, `de-DE`, `de-AT`, `de-CH`, `fr`, `it`; the image is the pinned community image instead of `languagetool/languagetool`; AC2 complemented by the `lang` attribute; external `https` servers allowed as with PlantUML |
| 0.3.0 | 2026-12-10 | fullstack-engineer | Scope realigned: entity descriptions and free-text properties get the LanguageTool check (`us-082-spell-checking-text-fields`); AC3 notice names descriptions and free-text properties; the preferences are also on the profile page; verification complete |
| 0.4.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `platform` added |
| 0.4.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
