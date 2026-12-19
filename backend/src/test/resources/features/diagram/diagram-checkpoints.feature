# Spec: openspec diagram/diagram-checkpoints (us-166-diagram-checkpoints)
# Source material: requirements/user-stories/US-166-diagram-checkpoints.md; UC-24; REQ-204

@US-166 @UC-24 @diagram
Feature: Name, compare and restore states of a diagram

  Kurt and Franz are enterprise architects, Michael is a viewer who reads along.

  Background:
    Given an instance for the collaboration of Kurt, Michael, Franz and Nora
    And a diagram with the shapes "CRM" and "ERP" exists
    And Kurt, Franz and Michael have the diagram open for editing

  @AC1
  Scenario: Name a state
    When Kurt names the current state "Workshop result"
    Then the checkpoint list names "Workshop result" with the position of the state
    And one "diagram.checkpoint-created" audit event exists for the diagram

  @AC2
  Scenario: Unique name
    Given Kurt names the current state "Workshop result"
    When Kurt names the current state "workshop RESULT"
    Then the checkpoint answer is 409

  @AC9
  Scenario: Read-only participant
    Given Kurt names the current state "Workshop result"
    When Michael names the current state "Mine"
    Then the checkpoint answer is 403
    And Michael compares the checkpoint "Workshop result" and gets 200

  @AC4
  Scenario: Compare
    Given Kurt names the current state "Workshop result"
    And Franz moves the shape "ERP" to 500 and 300
    When Michael compares the checkpoint "Workshop result"
    Then the comparison names one moved shape

  @AC6 @AC7
  Scenario: Restore
    Given Kurt names the current state "Workshop result"
    And Franz moves the shape "ERP" to 500 and 300
    When Kurt restores the checkpoint "Workshop result" after its preview
    Then the shape "ERP" is stored at 0 and 0
    And Michael receives the restored message
    And one "diagram.state-restored" audit event exists for the diagram

  @AC7
  Scenario: Restore with a stale preview
    Given Kurt names the current state "Workshop result"
    And Franz moves the shape "ERP" to 500 and 300
    When Kurt previews the checkpoint "Workshop result" and Franz moves the shape "ERP" to 600 and 400
    And Kurt restores with the old preview
    Then the checkpoint answer is 412
