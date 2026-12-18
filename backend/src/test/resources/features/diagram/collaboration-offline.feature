# Spec: openspec diagram/collaboration-editing (us-164-offline-diagram-editing)
# Source material: requirements/user-stories/US-164-offline-diagram-editing.md; UC-24 E1; REQ-199 AC4, REQ-203

@US-164 @UC-24 @diagram
Feature: Merge of the changes made offline

  A participant who may edit keeps editing while the connection is lost and sends the changes
  on reconnect as a replay, grouped per element. A group another person changed meanwhile is
  not applied: online wins. Kurt and Franz are enterprise architects, Michael is a viewer.

  Background:
    Given an instance for the collaboration of Kurt, Michael, Franz and Nora
    And a diagram with the shapes "CRM" and "ERP" exists
    And Kurt, Franz and Michael have the diagram open for editing

  @AC2
  Scenario: Merged on reconnect
    Given the connection of Franz is lost
    When Kurt renames the entity "CRM" to "CRM System" meanwhile
    And the connection of Franz returns and he replays his move of "ERP" to 300 and 50 and his new entity "Billing"
    Then the replay applies both groups
    And the position of "ERP" is stored as 300 and 50
    And the entity "Billing" exists once
    And the entity "CRM" is now named "CRM System"

  @AC3
  Scenario: Online wins per element
    Given the connection of Franz is lost
    When Kurt moves the shape "ERP" to 40 and 40 meanwhile
    And the connection of Franz returns and he replays his rename of the entity "ERP" to "ERP Core"
    Then the replay does not apply the group and names Kurt
    And the entity "ERP" keeps the name "ERP"
    And the position of "ERP" is stored as 40 and 40

  @AC9
  Scenario: Reader
    When Michael sends a replay of a move of the shape "CRM" to 5 and 5
    Then his replay is rejected as forbidden
    And the position of "CRM" is stored as 0 and 0
