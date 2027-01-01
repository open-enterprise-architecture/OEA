# Proposal

## Why

S20 change 3 ([sprint plan](../../../../docs/sprint-plan.md), owner decision 2026-12-07). Solution architects write Arc42 chapters in the chapter editor and want their spelling and grammar checked without an external tool. US-082 and REQ-080 ask for the spell checking of the browser as the basis, and an optional self-hosted LanguageTool server for spelling, grammar and style. The owner decided: browser plus optional LanguageTool, configured like PlantUML: a service in `compose.yaml`, the URL in the system settings, and without a URL only the browser.

## Traceability

| Artifact | Reference |
|---|---|
| User story | [US-082](../../../../requirements/user-stories/US-082-spell-checking-wysiwyg.md) |
| Requirement | [REQ-080](../../../../requirements/req/REQ-080-spell-checking-wysiwyg.md); REQ-075 (offline/air-gapped), REQ-079 (UI language), REQ-178 (outbound requests) |
| Use case | [UC-09](../../../../requirements/use-cases/UC-09-document-solution-architecture-arc42.md) |
| Sprint | S20, change 3 |
| Owner decisions | 2026-12-07: "Browser + optional LanguageTool", configured like PlantUML; 2026-12-10: a maintained community image is acceptable, descriptions and free-text properties get the check too (change 3b), external `https` servers are allowed as with PlantUML |
| Screens | SCR-038 (system settings, new section "Spell checking"), SCR-069 (chapter editor toolbar) |
| ADRs | ADR-013 (spec-first), ADR-015 (Flyway), ADR-024 (audit), ADR-043 (licences, runtime images) |

## What Changes

- **Browser spell checking (D6):** the chapter editor sets `spellcheck` and `lang` on its editable root, so the browser marks misspelled words. It is on by default.
- **Settings (D1):** a LanguageTool server URL and its allowed hosts, set by `settings:manage` in a new section "Spell checking" of SCR-038, with `If-Match`, audit and a connection test. The URL rules and the outbound guard are those of the PlantUML server, reused, not copied.
- **Check endpoint (D2, D4):** `POST /documentation/spell-check` forwards text to the configured server through the existing outbound guard and answers a narrow list of matches (offset, length, category, message, suggestions). The browser never talks to LanguageTool, so the content security policy is unchanged. Without a URL nothing is sent anywhere.
- **Editor (D6, D7):** a TipTap extension sends the text blocks of the chapter after an idle pause of 500 ms, in batches. It underlines matches: spelling red, grammar blue, style gray. A click, or `Mod-.` at the caret, opens the suggestions; a suggestion replaces the text. When the server is unreachable, the editor keeps the browser check and shows only a small indicator in the toolbar.
- **Preferences (D8):** a toolbar button switches the check off and on, style hints can be hidden, and the check language can be overridden. The preferences are stored per person on the server; the default language follows the UI language.
- **Compose (D5):** an optional `languagetool` service, digest-pinned, under the Compose profile `spellcheck`, so it starts only when the operator asks for it. The image is chosen against the criteria of D5; as far as known, LanguageTool publishes no official image.

## Capabilities

### New Capabilities

- `platform/spell-checking`: the LanguageTool settings and their section in SCR-038, the check endpoint, the spell checking of the chapter editor and the preferences of a person.

### Modified Capabilities

- `platform/deployment`: ADDED the optional `languagetool` service and its documentation, next to the diagram rendering services.
- `GET /rendering/capabilities` gets a field `spellChecking`, specified in `platform/spell-checking`; no existing requirement changes.

## Impact

- **Contract:** 4 new operations under the new tag `Spell Checking` (`getSpellCheckingSettings`, `updateSpellCheckingSettings`, `testLanguageToolServer`, `checkSpelling`) and 1 for the preferences under `Identity` (`updateMySpellCheckingPreferences`); `RenderingCapabilities.spellChecking`; `Me.spellChecking`. No planned (`x-oea-status`) operation exists for this; nothing planned is implemented.
- **Backend:** migration V65 (settings row, three columns in `persons`), the settings service with audit, the URL rules made reusable, a general POST in `OutboundHttp`, the LanguageTool client and the mapping of its answer, the HttpClient wire loggers capped at `WARN`.
- **Frontend:** a TipTap extension, toolbar controls and the suggestion popover in the chapter editor, the settings section in SCR-038, i18n.
- **Deployment:** the `languagetool` service in `compose.yaml` and its image licence entry.
- **Docs:** user manual (en/de), REQ-080, US-082, data model, audit event catalog, SCREENS.md.
- **Realigned (REQ-080, US-082):** "all WYSIWYG editors" is the chapter editor in this change; descriptions and free-text properties follow in change 3b `us-082-spell-checking-text-fields` (owner decision 2026-12-10); the idle pause "> 500 ms" becomes "after 500 ms"; the language codes are `en-US`, `en-GB`, `de-DE`, `de-AT`, `de-CH`, `fr`, `it` instead of `fr-FR`; the image `languagetool/languagetool` becomes the image chosen in D5; AC2's browser language is complemented by the `lang` attribute of the editor.
