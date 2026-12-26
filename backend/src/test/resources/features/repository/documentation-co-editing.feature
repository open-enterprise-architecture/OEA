# Spec: openspec repository/documentation-co-editing (us-178-document-co-editing)
# Source material: requirements/user-stories/US-178-write-document-together.md; UC-24; REQ-197, REQ-199, REQ-202, REQ-203

@US-178 @UC-24 @repository
Feature: Writing a document together

  Several persons write the same chapter of a document at the same time. The session needs
  entity:read, refuses foreign origins and saves the text continuously. Kurt is the enterprise architect, Michael a viewer and Nora has no role.

  Background:
    Given an instance for the collaboration of Kurt, Michael, Franz and Nora
    And the document "Architecture" of an entity with the chapter "Introduction" exists

  # Requirement: Session of a document

  @AC9
  Scenario: Reader joins
    When Michael opens the chapter "Introduction" of the document for reading
    Then he joins as a reader

  @AC9
  Scenario: Without read permission
    When Nora attempts to join the document
    Then the document handshake is refused with 403

  @AC9
  Scenario Outline: Foreign or missing origin
    When Michael attempts to join the document from the origin "<origin>"
    Then the document handshake is refused with 403 and the problem "csrf-rejected"

    Examples:
      | origin                   |
      | https://evil.example.org |
      | null                     |

  @AC10
  Scenario: Unknown document
    When Michael attempts to join a document that does not exist
    Then the document handshake is refused with 404

  # Requirement: Continuous saving

  @AC2
  Scenario: Pause
    Given Kurt and Michael have the chapter "Introduction" open, Kurt for writing
    When Kurt types and sends the text "A new first paragraph"
    Then the chapter "Introduction" holds the text "A new first paragraph" in a new version
    And Michael sees the saved text "A new first paragraph"

  @AC2
  Scenario Outline: Limit of the text
    Given Kurt has the chapter "Introduction" open for writing
    When Kurt sends a text of <characters> characters
    Then the text is <outcome>

    Examples:
      | characters | outcome  |
      | 100000     | saved    |
      | 100001     | rejected |

  # Requirement: Access in the session

  @AC9
  Scenario: Reader sends a change
    Given Kurt has the chapter "Introduction" open for writing
    And Michael has the chapter "Introduction" open for reading
    When Michael sends a change to the shared text
    Then the change is rejected as forbidden
    And Kurt hears nothing of it

  # Requirement: Limits of a document session

  @AC8
  Scenario Outline: Size of an update
    Given Kurt has the chapter "Introduction" open for writing
    When Kurt sends an update of <bytes> bytes
    Then the update is <outcome>

    Examples:
      | bytes  | outcome  |
      | 524288 | accepted |
      | 524289 | rejected |

  @AC8
  Scenario: Full document
    Given 50 participants have the document open
    When one more participant attempts to join the document
    Then the connection is closed with 1013 "document-full"
