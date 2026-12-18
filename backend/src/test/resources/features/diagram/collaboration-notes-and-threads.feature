# Spec: openspec diagram/collaboration-session and diagram/comment-threads (us-165-diagram-notes-and-threads)
# Source material: requirements/user-stories/US-165-diagram-notes-and-threads.md; UC-24; REQ-200, REQ-201

@US-165 @UC-24 @diagram
Feature: Sticky notes and comment threads of a diagram

  Notes are co-edited like shapes and change no entity. Threads are opened by everybody who may read the diagram and
  are announced to the open diagram. Kurt is an enterprise architect, Franz too, Michael is a viewer who reads along.

  Background:
    Given an instance for the collaboration of Kurt, Michael, Franz and Nora
    And a diagram with the shapes "CRM" and "ERP" exists
    And Kurt, Franz and Michael have the diagram open for editing

  @AC1
  Scenario: Sticky note
    When Kurt places a note "Assumption: event bus available in 2027", links it to the shape "CRM" and colours it blue
    Then Michael sees the three changes of the note live
    And the note is stored blue with a link to "CRM" and no entity was created

  @AC2
  Scenario: Note for readers
    When Michael tries to place a note
    Then the note is rejected as forbidden and no note exists

  @AC4
  Scenario: Thread with a mention
    When Michael opens a thread on the shape "CRM" with the text "Who owns this interface?" and mentions Kurt
    Then Kurt receives the thread live and a notification that he was mentioned

  @AC9
  Scenario: Own comments only
    Given Michael opens a thread on the shape "CRM" with the text "Who owns this interface?" and mentions Kurt
    When Kurt tries to edit the comment of Michael
    Then the edit is rejected with 403 and the comment keeps its text "Who owns this interface?"

  @AC7
  Scenario: Detached
    Given Michael opens a thread on the shape "CRM" with the text "Is this still needed?" and mentions Kurt
    When Kurt removes the shape "CRM" from the diagram
    Then the thread of Michael stays at the top right corner of the removed shape marked detached
