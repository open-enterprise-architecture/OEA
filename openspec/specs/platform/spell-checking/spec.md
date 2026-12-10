# platform/spell-checking Specification

## Purpose

Spell checking of the chapter editor: the check of the browser as the basis and an optional self-hosted LanguageTool server for spelling, grammar and style, reached only through the backend under the outbound request controls, its settings and the section "Spell checking" of the system settings (US-082, REQ-080).

## Requirements

### Requirement: Spell checking settings

`settings:manage` SHALL read and write the LanguageTool URL (`languageToolUrl`, null means not configured, at most 2000 characters) and its allowed hosts (at most 20 of 1–253 characters) with `If-Match` (428 without, 412 when stale). A change SHALL be audited as `settings.spell-checking-changed` with old and new values; a write without change SHALL keep the version and audit nothing.

Trace: US-082, REQ-080 AC3 AC6, owner decision 2026-12-07

#### Scenario: Store the URL

- **WHEN** Kurt, holding `settings:manage`, stores `http://languagetool:8010` with `languagetool` allowed and the current version
- **THEN** the settings are stored with the next version and audited with the old and new values

#### Scenario: Default

- **WHEN** the settings of a new installation are read
- **THEN** `languageToolUrl` is null and `allowedHosts` is empty

#### Scenario: Without permission

- **WHEN** Michael, without `settings:manage`, reads or writes the settings
- **THEN** the request answers 403 and nothing changes

#### Scenario: Stale version

- **WHEN** Kurt writes with an outdated `If-Match`
- **THEN** the request answers 412 and nothing changes

#### Scenario: Limits

- **WHEN** Kurt stores a URL of 2000 characters and 20 allowed hosts of which one has 253 characters, and then a URL of 2001 characters, 21 allowed hosts or a host of 254 characters
- **THEN** the first is stored, and each of the others answers 400 and changes nothing

### Requirement: LanguageTool server URL rules

`languageToolUrl` SHALL be an absolute `https` URL, or an `http` URL whose host is in `allowedHosts`, without user info, query or fragment; otherwise the write and the connection test SHALL answer 422 naming `languageToolUrl`. An `allowedHosts` entry SHALL be a hostname or IP literal without scheme, port or path, and unique ignoring case; otherwise 422 naming `allowedHosts`.

Trace: REQ-178, REQ-080 AC6

#### Scenario: http outside the allowed hosts

- **WHEN** Kurt stores `http://languagetool:8010` without allowing `languagetool`
- **THEN** the request answers 422 naming `languageToolUrl` and nothing changes

#### Scenario: User info

- **WHEN** Kurt stores `https://user:secret@lt.example.org`
- **THEN** the request answers 422 naming `languageToolUrl` and nothing changes

#### Scenario: Duplicate host

- **WHEN** Kurt allows `LanguageTool` and `languagetool`
- **THEN** the request answers 422 naming `allowedHosts` and nothing changes

### Requirement: LanguageTool outbound controls

Every request to the LanguageTool server SHALL go through the outbound request controls of the PlantUML server: one resolution at request time, connection only to the checked addresses, non-public addresses refused unless the host is allowed, no redirects, 10 s timeout. It SHALL accept only a JSON answer of at most 2 MB. The text SHALL NOT be logged, and SHALL be sent nowhere when no URL is configured.

Trace: REQ-178 AC1 to AC4, REQ-080 AC6, REQ-075

#### Scenario: Private address

- **WHEN** the configured host resolves to `10.0.0.5` at request time and is not allowed
- **THEN** no request is sent, and the check fails with `address-not-allowed`

#### Scenario: Redirect

- **WHEN** the server answers with a redirect
- **THEN** the redirect is not followed, and the check fails with `invalid-response`

#### Scenario: Response size

- **WHEN** the server answers with JSON of 2 MB, and then with JSON of 2 MB and 1 byte
- **THEN** the first is used, and the second fails with `invalid-response`

### Requirement: LanguageTool connection test

`settings:manage` SHALL test the LanguageTool server URL, also unsaved, in the backend with a fixed short text under the outbound controls. The test SHALL report success or one reason of `address-not-allowed`, `unreachable`, `timeout`, `invalid-response` or `not-https`, never the server's response, and SHALL NOT be audited.

Trace: REQ-080 AC3, REQ-178

#### Scenario: Successful test

- **WHEN** Kurt tests a reachable LanguageTool server
- **THEN** the test reports success

#### Scenario: Failed test

- **WHEN** Kurt tests a host that does not answer
- **THEN** the test reports `unreachable` or `timeout`, without the server's response

### Requirement: Spell check of a text

A holder of `entity:write` or `solution:write` SHALL check a text of 1–20 000 UTF-16 code units in one of `en-US`, `en-GB`, `de-DE`, `de-AT`, `de-CH`, `fr`, `it`. The answer SHALL list at most 200 matches inside the text, each with UTF-16 offset, length, category (`spelling`, `grammar`, `style`), a message of at most 500 characters and up to 5 suggestions of at most 100. Without a server: 409; on a failure: 502.

Trace: US-082, REQ-080 AC3 AC4

#### Scenario: Spelling and grammar

- **WHEN** Michael, holding `entity:write`, checks "Das ist ein Fehlr. Er gehen." in `de-DE`, and the server reports a `misspelling` on "Fehlr" with the replacement "Fehler" and a grammar rule on "gehen"
- **THEN** the answer holds a `spelling` match for "Fehlr" with the suggestion "Fehler" and a `grammar` match for "gehen", and nothing is audited

#### Scenario: Without permission

- **WHEN** a person with only `entity:read` checks a text
- **THEN** the request answers 403 and nothing is sent to the server

#### Scenario: Not configured

- **WHEN** Michael checks a text while no LanguageTool URL is set
- **THEN** the request answers 409 `spell-checking-not-configured` and nothing is sent anywhere

#### Scenario: Text limits

- **WHEN** Michael checks a text of 20 000 code units and one of 1, and then one of 20 001 or of 0
- **THEN** the first two are checked, and the others answer 400 without a request to the server

#### Scenario: Answer limits

- **WHEN** the server reports 201 matches, one of them with 6 suggestions, and one outside the text
- **THEN** the answer holds 200 matches, each with at most 5 suggestions, and none outside the text

#### Scenario: Unsupported language

- **WHEN** Michael checks a text in `xx-YY`
- **THEN** the request answers 400 and nothing is sent to the server

#### Scenario: Server error

- **WHEN** the server answers a check with 400 or 500
- **THEN** the request answers 502 with the reason `invalid-response`, without the server's response

### Requirement: Spell checking capability

`GET /rendering/capabilities` SHALL report `spellChecking: true` exactly when a LanguageTool URL is configured.

Trace: REQ-080 AC5 AC6

#### Scenario: Configured and not configured

- **WHEN** the capabilities are read with and without a stored LanguageTool URL
- **THEN** `spellChecking` is true and false

### Requirement: Spell checking in the chapter editor

The chapter editor SHALL let the browser check spelling. When editable with `spellChecking`, it SHALL send changed non-code text blocks 500 ms after the last input and underline matches: spelling red, grammar blue, style gray. A click or `Mod-.` SHALL show message and suggestions; a suggestion SHALL replace the text. Matches on mentions, references or inline code SHALL be dropped. A failure SHALL keep the browser check and only show a toolbar indicator.

Trace: US-082, REQ-080 AC1 AC3 AC4 AC5

#### Scenario: Idle pause

- **WHEN** Michael types and stops for 499 ms, and then for 500 ms
- **THEN** no check is sent after 499 ms, and one after 500 ms

#### Scenario: Replace by a suggestion

- **WHEN** Michael clicks the red underline under "Fehlr" and chooses "Fehler"
- **THEN** the text reads "Fehler" and the underline is gone

#### Scenario: Server unreachable

- **WHEN** the check answers 502
- **THEN** the editor shows no error message, keeps `spellcheck` on its root and shows the indicator in the toolbar

#### Scenario: Without LanguageTool

- **WHEN** `spellChecking` is false
- **THEN** the editor sends no check and the browser check stays on

#### Scenario: Read-only document

- **WHEN** Michael opens a read-only document, or the preview, with `spellChecking` true
- **THEN** no check is sent

#### Scenario: Mentions are not checked

- **WHEN** a paragraph holds `[[Krm#entity:7]]` and the server reports a spelling match on "Krm"
- **THEN** no underline is shown for it

### Requirement: Spell checking preferences

A person SHALL switch the check on and off, hide style hints and override the check language in the editor toolbar and on the profile page, stored per person, returned in `GET /me`; service accounts and the system admin account SHALL get 403 on storing. Off SHALL remove the browser check and send nothing. Without an override, the language SHALL follow the UI language (`en-US`, `de-DE`, `fr`, `it`).

Trace: US-082, REQ-080 AC2 AC4 AC7, REQ-079

#### Scenario: Switch off

- **WHEN** Michael switches the spell checking off and reloads the page
- **THEN** the editor root has `spellcheck="false"`, no check is sent and the button shows the check as off

#### Scenario: Language override

- **WHEN** Michael, with the UI in German, chooses `de-CH`
- **THEN** the checks are sent with `de-CH` and the root has `lang="de-CH"`

#### Scenario: Hide style hints

- **WHEN** Michael hides style hints
- **THEN** `style` matches are not underlined, while spelling and grammar matches are

#### Scenario: Invalid language

- **WHEN** a person stores the language `de-CH`, and then `xx-yy` or `de-ch`
- **THEN** the first is stored, and the others answer 400 and change nothing

#### Scenario: Service account

- **WHEN** a service account stores spell checking preferences
- **THEN** the request answers 403

#### Scenario: Profile page

- **WHEN** Michael switches the spell checking off on the profile page
- **THEN** it is stored, and the chapter editor and the text fields use the check as off

#### Scenario: System admin account on the profile page

- **WHEN** the system admin account switches the spell checking off on the profile page
- **THEN** the change applies for the session, a note says it is not stored, and nothing is sent

### Requirement: Section "Spell checking"

SCR-038 "System settings" SHALL show the section "Spell checking" to holders of `settings:manage`, with the LanguageTool server URL, the allowed internal hosts, "Test connection", "Save" and the 412 dialog, and the hint that chapter text, entity descriptions and free-text properties are sent to this server.

Trace: REQ-080 AC3 AC6, owner decisions 2026-12-07 and 2026-12-10

#### Scenario: Section

- **WHEN** Kurt opens the system settings
- **THEN** the section "Spell checking" shows the URL, the allowed hosts, "Test connection" and the hint that chapter text, descriptions and free-text properties are sent to the server

#### Scenario: Test result

- **WHEN** Kurt tests an unsaved URL whose host does not answer
- **THEN** the section shows the reason `unreachable` or `timeout` as text, and nothing is stored

### Requirement: Spell checking in text fields

The entity description and free-text properties SHALL be checked in the entity details panel and the dialogs of a new and a modified entity delta: while editable with `spellChecking` and the check on, a changed non-empty field is sent 500 ms after the last input and its matches underlined by category. A click or `Mod-.` SHALL show message and suggestions as text; a failure SHALL keep the browser check.

Trace: US-082, REQ-080 AC1 AC3 AC4 AC5, owner decision 2026-12-10

#### Scenario: Description underlined

- **WHEN** Michael types "Das ist ein Fehlr." into the description of an entity in the details panel and stops for 500 ms, and the server reports a `misspelling` on "Fehlr"
- **THEN** "Fehlr" is underlined red, and no check was sent after 499 ms

#### Scenario: Replace by a suggestion

- **WHEN** Michael clicks into the underline under "Fehlr" and chooses "Fehler"
- **THEN** the field reads "Das ist ein Fehler.", the underline is gone, and one undo restores "Fehlr"

#### Scenario: Suggestion beyond the limit

- **WHEN** a description of 2000 characters has an underline whose suggestion is one character longer than the underlined text
- **THEN** the suggestion cannot be chosen and the text stays unchanged

#### Scenario: Free-text property

- **WHEN** Michael edits a free-text property in the dialog of a new entity delta
- **THEN** it is checked like the description, while a property entered as tags in the details panel is not

#### Scenario: Escape in a dialog

- **WHEN** the suggestions of a field in the dialog of a modified entity delta are open and Michael presses Escape
- **THEN** only the suggestions close, the dialog stays open and the focus returns to the field

#### Scenario: Read-only field

- **WHEN** Michael views an entity in the details panel without `entity:write`
- **THEN** no check is sent

#### Scenario: Server unreachable

- **WHEN** the check answers 502
- **THEN** the field keeps `spellcheck`, shows no error message and shows the icon that extended checking is unavailable

#### Scenario: Check off

- **WHEN** Michael has switched the spell checking off
- **THEN** the fields have `spellcheck="false"` and send no check
