---
id: US-082
title: Spell Checking in the WYSIWYG Editor
use_case: UC-09
requirement: REQ-080
priority: could
status: done
story_points: 3
sprint: S20
created: 2026-06-26
last_updated: 2026-12-10
---

# US-082: Spell Checking in the WYSIWYG Editor

**As** a Solution Architect (Michael, SH-04)  
**I want** to use spell checking when writing Arc42 chapter texts,  
**so that** documentation quality is ensured without external tools.

## Acceptance Criteria

- [x] The TipTap editor of the chapters has `spellcheck="true"` and `lang` → the browser marks errors natively (0 additional effort); the entity description and free-text properties (details panel of a diagram, dialogs of a new and a modified entity delta) are plain text fields with `spellcheck` and `lang` as well
- [x] Admin can optionally configure `languageToolUrl` (self-hosted LanguageTool server, or an external `https` server) with its allowed hosts, in the system settings
- [x] If configured: errors appear inline in the chapter editor and in the entity description and free-text properties (spelling red, grammar blue, style gray); click → correction suggestions
- [x] Check language follows the user's UI language (REQ-079); can be overridden in the editor
- [x] Text is sent to LanguageTool only after an idle pause (500 ms after the last change)
- [x] If LanguageTool is unreachable: browser spellcheck stays active, no error in the UI (only a small indicator in the toolbar)
- [x] User can disable the check via a toolbar button, and on the profile page (together with the style hints and the language)

## Implementation Notes

Realized for the chapter editor on 2026-12-10 by change `us-082-spell-checking` (owner decisions 2026-12-07 and 2026-12-10): the browser checks the root of the editor (`spellcheck`, `lang`); an administrator with `settings:manage` sets the LanguageTool URL and its allowed hosts in the section "Spell checking" of SCR-038 (configured like PlantUML, with a connection test and an audit event); the editor sends the changed text blocks through `POST /documentation/spell-check` of the backend, which applies the outbound request controls, so the browser never talks to LanguageTool. A toolbar button, a menu for the language and the style hints and the preferences per person (`PUT /me/preferences/spell-checking`) complete it. Entity descriptions and free-text properties got the LanguageTool check on 2026-12-10 by change `us-082-spell-checking-text-fields`: the component `SpellTextarea` draws the underlines of the matches over the text field and shows the suggestions inside the field, with the scheduling (pause, cache, concurrency, timeout, retry) shared with the chapter editor; the profile page (SCR-005) has the same three preferences as the toolbar.

## Technical Notes

- TipTap custom extension for LanguageTool (`POST /v2/check`)
- Docker image: the community image `erikvl87/languagetool`, pinned by digest (LanguageTool is LGPL, self-hostable, REQ-075-compliant); started with the Compose profile `spellcheck`
- Derive BCP-47 language codes from the REQ-079 i18n key
