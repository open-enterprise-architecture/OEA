# Spec: openspec platform/spell-checking (us-082-spell-checking)
# Source material: requirements/user-stories/US-082 AC3 AC4 AC6, REQ-080, REQ-178 AC1 to AC4, owner decisions 2026-12-07 and 2026-12-10
# The scenarios share one instance of their own and reset the settings. The rules, the limits, the boundaries and the
# mapping are covered by the integration tests SpellCheckingTests, LanguageToolClientTests and OutboundHttpTests; the
# behavior of the chapter editor by the component tests of the frontend.

@REQ-080 @REQ-178 @US-082 @UC-09 @spell-checking
Feature: Spell checking through a LanguageTool server

  An administrator configures a LanguageTool server for the instance. Nothing is preconfigured: without a server no
  chapter text leaves the instance, and the server is reached only under the outbound request controls.

  Background:
    Given an instance of its own for the spell checking with a stub LanguageTool server

  Scenario: Nothing is configured by default
    When the spell checking administrator reads the settings
    Then no LanguageTool server is configured and no host is allowed
    And the editor is offered no LanguageTool check, and a text is answered with 409 and sent nowhere

  Scenario: Store the URL
    When the spell checking administrator stores the stub server with its host allowed
    Then the spell checking settings are stored with the next version and the audit records "settings.spell-checking-changed"
    And the editor is offered the LanguageTool check

  Scenario: Stale version
    When the spell checking administrator stores the settings with a stale version
    Then the spell checking call is rejected with 412 and nothing is stored

  Scenario: Without permission
    When the spell checking viewer reads the settings
    Then the spell checking call is rejected with 403

  Scenario: Plain HTTP only for an allowed host
    When the spell checking administrator stores the server "http://languagetool:8010" without allowing "languagetool"
    Then the spell checking call is rejected with 422 naming "languageToolUrl"
    When the spell checking administrator stores the server "https://user:secret@lt.example.org" without allowing "languagetool"
    Then the spell checking call is rejected with 422 naming "languageToolUrl"
    When the spell checking administrator stores the server "http://languagetool:8010" and allows "languagetool"
    Then the spell checking settings are stored with the next version

  Scenario: Duplicate host
    When the spell checking administrator allows "LanguageTool" and "languagetool"
    Then the spell checking call is rejected with 422 naming "allowedHosts"

  Scenario: Spelling and grammar
    Given the stub LanguageTool server is configured and its host allowed
    And the stub server reports a misspelling on "Fehlr" with the replacement "Fehler" and a grammar rule on "gehen"
    When the architect checks "Das ist ein Fehlr. Er gehen." in "de-DE"
    Then the answer holds a "spelling" match for "Fehlr" with the suggestion "Fehler" and a "grammar" match for "gehen"
    And nothing about the check is audited

  Scenario: The server receives a form
    Given the stub LanguageTool server is configured and its host allowed
    When the architect checks "Fehlr ä" in "de-CH"
    Then the server received the text and the language "de-CH" as a form at "/v2/check"

  Scenario: Not configured
    When the architect checks "Fehlr" in "en-US"
    Then the spell checking call is rejected with 409 and the server received nothing

  Scenario: Without permission to write
    Given the stub LanguageTool server is configured and its host allowed
    When the spell checking viewer checks "Fehlr" in "en-US"
    Then the spell checking call is rejected with 403 and the server received nothing

  Scenario: Text limits
    Given the stub LanguageTool server is configured and its host allowed
    When the architect checks a text of 20000 characters in "en-US"
    And the architect checks a text of 1 characters in "en-US"
    Then both texts are checked
    When the architect checks a text of 20001 characters in "en-US"
    Then the spell checking call is rejected with 400 and the server received no further request
    When the architect checks a text of 0 characters in "en-US"
    Then the spell checking call is rejected with 400 and the server received no further request

  Scenario: Unsupported language
    Given the stub LanguageTool server is configured and its host allowed
    When the architect checks "Fehlr" in "xx-YY"
    Then the spell checking call is rejected with 400 and the server received nothing

  Scenario: Server error
    Given the stub LanguageTool server is configured and its host allowed
    And the stub server answers with status 500
    When the architect checks "Fehlr" in "en-US"
    Then the check fails with 502 and the reason "invalid-response" without the server's answer

  Scenario: Metadata address
    Given the LanguageTool server "https://169.254.169.254/" is configured
    When the architect checks "Fehlr" in "en-US"
    Then the check fails with 502 and the reason "address-not-allowed" without the server's answer

  Scenario: Test connection
    When the spell checking administrator tests the stub server with its host allowed
    Then the spell checking test reports success without the server's response
    When the spell checking administrator tests the server "https://127.0.0.1:1" without allowing hosts
    Then the spell checking test reports the reason "address-not-allowed"

  Scenario: Preferences
    When the architect stores the spell checking preferences off, without style hints and the language "de-CH"
    Then the spell checking preferences of the architect read back as stored
    When the architect stores the spell checking language "xx-yy"
    Then the spell checking call is rejected with 400 and the preferences are unchanged
