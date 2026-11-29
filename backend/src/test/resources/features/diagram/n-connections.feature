# Spec: openspec diagram/n-connections, diagram/diagram-connections (us-066-lineage-view)
# Source material: US-066, US-067, REQ-063, ADR-010
# The scenarios share the instance of its own of repository/entity-details.feature. The save rules with their codes,
# the removal rights, the stale version, the limits of 500 and the target search are covered in detail by the
# integration test NConnectionTests.

@US-066 @US-067 @REQ-063 @n-connections
Feature: n-connections on the edge of a data flow

  An edge carries the number of the connections that start at its connection, and the save of the diagram creates and
  removes them.

  Background:
    Given an instance of its own for the entity views

  @nconn-indicator
  Scenario: Indicator shown and no indicator
    Given the view entity "ERP" of the type "Application Component"
    And the view entity "DWH" of the type "Application Component"
    And the view entity "Customer Master" of the type "Data Object"
    And the view entity "Invoice" of the type "Data Object"
    And a view connection "ERP to DWH" of the type "Data Flow" from "ERP" to "DWH"
    And a view connection "Carries 1" of the type "Carries Data" from "ERP to DWH" to "Customer Master"
    And a view connection "Carries 2" of the type "Carries Data" from "ERP to DWH" to "Invoice"
    And a view diagram showing the data flow "ERP to DWH"
    Then the edge of "ERP to DWH" has 2 n-connections
    And the edge of "ERP to DWH" carries "Carries Data" 2

  @nconn-no-indicator
  Scenario: No indicator
    Given the view entity "ERP" of the type "Application Component"
    And the view entity "DWH" of the type "Application Component"
    And a view connection "ERP to DWH" of the type "Data Flow" from "ERP" to "DWH"
    And a view diagram showing the data flow "ERP to DWH"
    Then the edge of "ERP to DWH" has 0 n-connections

  @nconn-add
  Scenario: Add carries data
    Given the view entity "ERP" of the type "Application Component"
    And the view entity "DWH" of the type "Application Component"
    And the view entity "Order Item" of the type "Data Object"
    And a view connection "ERP to DWH" of the type "Data Flow" from "ERP" to "DWH"
    And a view diagram showing the data flow "ERP to DWH"
    When the architect adds "Carries Data" from the edge of "ERP to DWH" to "Order Item" and saves
    Then the view answer is 200
    And the edge of "ERP to DWH" has 1 n-connections
    And the view has no edge for the n-connection

  @nconn-type-not-allowed
  Scenario: Type not allowed
    Given the view entity "ERP" of the type "Application Component"
    And the view entity "DWH" of the type "Application Component"
    And a view connection "ERP to DWH" of the type "Data Flow" from "ERP" to "DWH"
    And a view diagram showing the data flow "ERP to DWH"
    When the architect adds "Data Flow" from the edge of "ERP to DWH" to "DWH" and saves
    Then the view answer is 422 naming "newConnections[0]"
    And the view issue is "SOURCE_NOT_ALLOWED"

  @nconn-edge-not-in-diagram
  Scenario: Edge not in the diagram
    Given the view entity "ERP" of the type "Application Component"
    And the view entity "DWH" of the type "Application Component"
    And the view entity "Order Item" of the type "Data Object"
    And a view connection "ERP to DWH" of the type "Data Flow" from "ERP" to "DWH"
    And a view connection "DWH to ERP" of the type "Data Flow" from "DWH" to "ERP"
    And a view diagram showing the data flow "ERP to DWH"
    When the architect adds "Carries Data" from the connection "DWH to ERP" to "Order Item" and saves
    Then the view answer is 422 naming "newConnections[0].sourceEdgeConnectionId"
    And the view issue is "EDGE_NOT_IN_LAYOUT"

  @nconn-remove
  Scenario: Remove
    Given the view entity "ERP" of the type "Application Component"
    And the view entity "DWH" of the type "Application Component"
    And the view entity "Order Item" of the type "Data Object"
    And a view connection "ERP to DWH" of the type "Data Flow" from "ERP" to "DWH"
    And a view connection "Carries 1" of the type "Carries Data" from "ERP to DWH" to "Order Item"
    And a view diagram showing the data flow "ERP to DWH"
    When the architect removes the n-connection "Carries 1" and saves
    Then the view answer is 200
    And the edge of "ERP to DWH" has 0 n-connections
    And the view entity "Carries 1" is soft-deleted

  @nconn-allowed-targets
  Scenario: Allowed targets
    Given the view entity "Order" of the type "Data Object"
    And the view entity "Order Item" of the type "Data Object"
    And the view entity "Order System" of the type "Application Component"
    And the view entity "ERP" of the type "Application Component"
    And the view entity "DWH" of the type "Application Component"
    And a view connection "ERP to DWH" of the type "Data Flow" from "ERP" to "DWH"
    And a view diagram showing the data flow "ERP to DWH"
    When the viewer searches the targets of "Carries Data" with "Ord"
    Then the found names are "Order, Order Item"

  @nconn-target-type
  Scenario: Type not starting at a connection
    Given the view entity "ERP" of the type "Application Component"
    And the view entity "DWH" of the type "Application Component"
    And a view connection "ERP to DWH" of the type "Data Flow" from "ERP" to "DWH"
    And a view diagram showing the data flow "ERP to DWH"
    When the viewer searches the targets of "Composition" with "x"
    Then the view answer is 422 naming "connectionMetatypeId"
