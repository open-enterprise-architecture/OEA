# Spec: openspec diagram/collaboration-session (us-161-collaboration-presence)
# Source material: requirements/user-stories/US-161-diagram-presence.md; UC-24; REQ-197, REQ-203

@US-161 @UC-24 @diagram
Feature: Collaboration presence on a diagram

  Participants of a diagram see who else has it open, with name, colour, pointer and
  selection. The session needs entity:read, refuses foreign origins and ends within
  5 seconds when access is withdrawn. Kurt is the enterprise architect, Michael a viewer,
  Franz an analyst and Nora has no role; the presence is never stored.

  Background:
    Given an instance for the collaboration of Kurt, Michael, Franz and Nora
    And a diagram exists

  # Requirement: Presence of participants

  @AC1
  Scenario: Participants with a stable colour
    Given Kurt has the diagram open
    When Michael and Franz open the diagram
    Then Kurt, Michael and Franz each see the other two with their names
    And every participant sees the same colour for each of the others

  @AC2
  Scenario: Pointer and selection
    Given Kurt and Michael have the diagram open
    When Michael moves his pointer to 120.5 and 80 and selects a shape
    Then Kurt sees the pointer of Michael at 120.5 and 80 in Michael's colour
    And Kurt sees the shape outlined in Michael's colour

  # Requirement: Join the collaboration session of a diagram

  @AC5
  Scenario: Without read permission
    When Nora attempts to join the diagram
    Then the handshake is refused with 403

  @AC5
  Scenario: Foreign origin
    Given Kurt has the diagram open
    When a page of another origin attempts to join with the session cookie of Michael
    Then the handshake is refused with 403 and the problem "csrf-rejected"
    And Kurt hears nothing of the attempt

  # Requirement: Leaving and withdrawn access

  @AC3
  Scenario: Closing the diagram and losing the connection
    Given Kurt, Michael and Franz have the diagram open
    When Michael closes the diagram and the connection of Franz is lost
    Then within 5 seconds Kurt no longer sees Michael and Franz

  @AC6
  Scenario: Read permission withdrawn
    Given Kurt and Michael have the diagram open
    When the last role with entity:read of Michael is revoked
    Then within 5 seconds the connection of Michael is closed with 4403 "access-withdrawn"
    And Kurt no longer sees Michael

  @AC6
  Scenario: Session ended
    Given Kurt and Michael have the diagram open
    When the session of Michael is revoked
    Then within 5 seconds the connection of Michael is closed with 4401 "session-ended"
    And Kurt no longer sees Michael

  @AC7
  Scenario: Nothing persisted
    Given Kurt and Michael have the diagram open
    When Michael moves his pointer to 1 and 2 and selects a shape
    And both leave the diagram
    Then the audit trail holds no event about the session
