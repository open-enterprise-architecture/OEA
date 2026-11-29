# Spec: openspec repository/entity-details (us-066-lineage-view): the reads of one entity
# Source material: owner decision 2026-11-28, UC-06, REQ-160
# The scenarios share one instance of their own (the imports change its metamodel). Every scenario builds its own
# entities, so that the scenarios do not depend on each other. The access, the diagram counts, the audit of the override
# read and the solution reads are covered by the integration tests EntityDetailsTests and SolutionEntityDetailsTests.

@UC-06 @REQ-160 @entity-details
Feature: Details of an entity

  The details of an entity name its connections per connection type and direction, and the list of its connections of
  one type is paged and ordered by the name of the other end.

  Background:
    Given an instance of its own for the entity views

  @details-counts
  Scenario: Details of a system
    Given the view entity "SAP ERP" of the type "Application Component"
    And the view entity "Billing" of the type "Application Component"
    And the view entity "CRM" of the type "Application Component"
    And the view entity "DWH" of the type "Application Component"
    And the view entity "Suite" of the type "Application Component"
    And a view connection "SAP to Billing" of the type "Data Flow" from "SAP ERP" to "Billing"
    And a view connection "SAP to CRM" of the type "Data Flow" from "SAP ERP" to "CRM"
    And a view connection "SAP to DWH" of the type "Data Flow" from "SAP ERP" to "DWH"
    And a view connection "Suite has SAP" of the type "Composition" from "Suite" to "SAP ERP"
    When the viewer reads the details of "SAP ERP"
    Then the view answer is 200
    And the details count "Data Flow" "outgoing" 3
    And the details count "Composition" "incoming" 1

  @details-deleted
  Scenario: Deleted entity
    Given the view entity "Old system" of the type "Application Component"
    And the view entity "Old system" is deleted
    When the viewer reads the details of "Old system"
    Then the view answer is 404
    When the architect reads the details of "Old system"
    Then the view answer is 200
    And the details are marked as deleted

  @details-unknown
  Scenario: Unknown entity
    When the viewer reads the details of the ID 2000000000
    Then the view answer is 404
    When the viewer reads the details of the ID 0
    Then the view answer is 400

  @details-connections
  Scenario: Outgoing data flows
    Given the view entity "SAP ERP" of the type "Application Component"
    And the view entity "DWH" of the type "Application Component"
    And the view entity "Billing" of the type "Application Component"
    And the view entity "CRM" of the type "Application Component"
    And a view connection "SAP to DWH" of the type "Data Flow" from "SAP ERP" to "DWH"
    And a view connection "SAP to Billing" of the type "Data Flow" from "SAP ERP" to "Billing"
    And a view connection "SAP to CRM" of the type "Data Flow" from "SAP ERP" to "CRM"
    When the viewer lists the "Data Flow" connections of "SAP ERP" in the direction "outgoing"
    Then the view answer is 200
    And the other ends are "Billing, CRM, DWH" in this order

  @details-connection-of-connection
  Scenario: Connection of a connection
    Given the view entity "SAP ERP" of the type "Application Component"
    And the view entity "DWH" of the type "Application Component"
    And the view entity "Customer Master" of the type "Data Object"
    And a view connection "SAP to DWH" of the type "Data Flow" from "SAP ERP" to "DWH"
    And a view connection "Carries" of the type "Carries Data" from "SAP to DWH" to "Customer Master"
    When the viewer lists the "Carries Data" connections of "SAP to DWH" in the direction "outgoing"
    Then the other ends are "Customer Master" in this order
    When the viewer lists the "Carries Data" connections of "Customer Master" in the direction "incoming"
    Then the first other end is a connection

  @details-metatype
  Scenario: Not a connection metatype
    Given the view entity "SAP ERP" of the type "Application Component"
    When the viewer lists the "Application Component" connections of "SAP ERP" in the direction "outgoing"
    Then the view answer is 422 naming "metatypeId"

  @details-paging
  Scenario Outline: Page limits
    Given the view entity "SAP ERP" of the type "Application Component"
    When the viewer lists the "Data Flow" connections of "SAP ERP" in the direction "outgoing" with the page size <size>
    Then the view answer is <status>

    Examples:
      | size | status |
      | 1    | 200    |
      | 200  | 200    |
      | 0    | 400    |
      | 201  | 400    |
