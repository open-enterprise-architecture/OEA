# Spec: openspec diagram/collaboration-session (us-163-live-shape-movement)
# Source material: requirements/user-stories/US-163-live-shape-movement.md; UC-24; REQ-199, REQ-202, REQ-203

@US-163 @UC-24 @diagram
Feature: Drag positions of a diagram

  While a participant who may edit drags or resizes a shape, the others receive its geometry
  at once. The positions in between are relayed like pointers and never stored. Kurt and Franz
  are enterprise architects, Michael is a viewer who reads along.

  Background:
    Given an instance for the collaboration of Kurt, Michael, Franz and Nora
    And a diagram with the shapes "CRM" and "ERP" exists
    And Kurt, Franz and Michael have the diagram open for editing

  @AC1
  Scenario: Moving live
    When Franz drags the shape "CRM" to 50 and 25, then to 150 and 75 and drops it at 200 and 100
    Then Kurt receives the geometry of "CRM" with the participant of Franz while Franz drags, then the move, then the end of the drag

  @AC2
  Scenario: Resizing live
    When Franz resizes the shape "CRM" from the left edge to x 20 and width 180 and releases the handle
    Then Kurt receives the changed size of "CRM" during the drag of the handle

  @AC6
  Scenario: Nothing stored
    When Franz sends 45 drag positions of the shape "CRM" over 2 seconds and drops it at 200 and 100
    Then the operation log holds only the two attributes of the drop and the audit trail one event for it

  @AC7
  Scenario: Reader
    When Michael sends 12 valid drag positions of the shape "CRM"
    Then Kurt and Franz receive no drag position and the connection of Michael stays open
