# Spec: openspec platform/presence (us-168-presence-and-concurrent-editing)
# Source material: requirements/user-stories/US-168-presence-and-concurrent-editing.md; REQ-197, REQ-203; UC-24

@US-168 @UC-24 @platform
Feature: Presence on an entity

  Persons who have the same entity open see each other with name and colour.
  A person leaves within 5 seconds; the focus of a field the viewer may not
  read is never relayed, and nothing of it is stored. Kurt is the enterprise
  architect, Michael a viewer and Franz an analyst.

  Background:
    Given an instance for the collaboration of Kurt, Michael, Franz and Nora
    And an entity with the property "Cost" that only enterprise architects may read

  @AC1 @REQ-197
  Scenario: Who is here
    Given Kurt has the entity open
    When Michael opens the entity
    Then Kurt and Michael see each other with their names and the colours stay the same

  @AC3 @REQ-197
  Scenario: A field in edit is marked
    Given the entity is shown in the state of a solution
    And Kurt and Michael have the entity open
    When Kurt places the cursor in the field "Description"
    Then Michael sees the field "Description" marked with the name of Kurt

  @AC7 @REQ-197
  Scenario: Closing the entity
    Given Kurt and Michael have the entity open
    When Michael closes the entity
    Then within 5 seconds Kurt no longer sees Michael

  @AC7 @REQ-197
  Scenario: Losing the connection
    Given Kurt and Michael have the entity open
    When the connection of Michael is lost
    Then within 5 seconds Kurt no longer sees Michael

  @AC7 @REQ-203
  Scenario: Losing the permission
    Given Kurt and Michael have the entity open
    When the session of Michael on the entity is revoked
    Then within 5 seconds the connection of Michael is closed with 4401

  @AC8 @REQ-203
  Scenario: A field the others may not read
    Given the entity is shown in the state of a solution
    And Kurt, Michael and Franz have the entity open
    When Kurt places the cursor in the field "Cost"
    Then Michael and Franz see no marker of the field "Cost"
    And the database and the audit trail hold nothing about the presence or the focus
