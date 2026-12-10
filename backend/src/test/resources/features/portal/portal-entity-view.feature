# Spec: openspec portal/portal-entity-view
# Source material: owner decision 2026-12-10, change us-071-portal-entity-view; REQ-160; UC-06

@UC-06 @portal @portal-entity-view
Feature: One entity in the portal

  Readers of the web portal read one entity of the current repository state
  and its connections read-only. A value the reader may not read is
  redacted; a deleted entity is not found, also by a holder of
  "entity:restore". The override audit and the work area are tested in
  PortalEntityViewTests.

  Background:
    Given an instance with the starter package and catalog users logged in through the IdP
    And the portal reader and a person without role are logged in through the IdP

  Scenario: Read an entity
    Given the portal entities "Portal View CRM" and "Portal View Sales Portal" exist
    And "Portal View CRM" serves "Portal View Sales Portal"
    When the portal reader reads the portal entity "Portal View CRM"
    Then the portal entity answer has the name "Portal View CRM", a version, a last change and 1 outgoing "Data Flow" connection

  @REQ-160
  Scenario: Restricted property
    Given the portal entities "Portal View Costly" exist
    And the property "Portal View Annual cost" of "Portal View Costly" is restricted to the enterprise architect
    When the portal reader reads the portal entity "Portal View Costly"
    Then the property "Portal View Annual cost" is redacted without a value
    When the enterprise architect reads the portal entity "Portal View Costly"
    Then the property "Portal View Annual cost" has the value "900"

  Scenario: Deleted entity
    Given the portal entities "Portal View Gone" exist
    And the portal entity "Portal View Gone" is deleted
    When the portal reader reads the portal entity "Portal View Gone"
    Then the portal entity request is answered with 404
    When the enterprise architect reads the portal entity "Portal View Gone"
    Then the portal entity request is answered with 404

  Scenario: Entity ID boundary
    When the portal reader reads the portal entity with the ID 0
    Then the portal entity request is answered with 400
    When the portal reader reads the portal entity with the ID 1
    Then the portal entity request is answered with the entity or 404

  Scenario: Without permission
    Given the portal entities "Portal View Private" exist
    When the person without role reads the portal entity "Portal View Private"
    Then the portal entity request is answered with 403

  Scenario: Connections
    Given the portal entities "Portal View Hub" and "Portal View Spoke" exist
    And "Portal View Hub" serves "Portal View Spoke"
    When the portal reader lists the outgoing "Data Flow" connections of "Portal View Hub"
    Then the portal connection list names "Portal View Spoke"

  Scenario Outline: Page limits
    Given the portal entities "Portal View Pager" and "Portal View Pager End" exist
    And "Portal View Pager" serves "Portal View Pager End"
    When the portal reader lists the outgoing "Data Flow" connections of "Portal View Pager" with <parameter>
    Then the portal entity request is answered with <status>

    Examples:
      | parameter     | status |
      | pageSize=1    | 200    |
      | pageSize=200  | 200    |
      | pageSize=0    | 400    |
      | pageSize=201  | 400    |
      | page=0        | 200    |
      | page=-1       | 400    |
