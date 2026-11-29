# Spec: openspec lineage/lineage-view, requirement "Entity search for the lineage start" (us-066-lineage-view)
# Source material: US-065, owner decisions 2026-11-28
# The scenarios share the instance of its own of entity-details.feature.

@US-065 @entity-search
Feature: Entity search for the lineage start

  The search finds active element entities by a part of the name, without connections.

  Background:
    Given an instance of its own for the entity views

  @search-find
  Scenario: Find a data object
    Given the view entity "Cust Master Record" of the type "Data Object"
    And the view entity "Cust Portal" of the type "Application Component"
    And the view entity "Cust DWH" of the type "Application Component"
    And a view connection "Cust flow" of the type "Data Flow" from "Cust Portal" to "Cust DWH"
    When the viewer searches the entities for "cust ma"
    Then the found names are "Cust Master Record"
    When the viewer searches the entities for "cust"
    Then the found names are "Cust DWH, Cust Master Record, Cust Portal"

  @search-literal
  Scenario: Wildcards are literal
    Given the view entity "Sale 50% off" of the type "Application Component"
    And the view entity "Sale 5000 off" of the type "Application Component"
    When the viewer searches the entities for "50%"
    Then the found names are "Sale 50% off"

  @search-limits
  Scenario Outline: Search limits
    When the viewer searches the entities for <length> characters with the page size <size>
    Then the view answer is <status>

    Examples:
      | length | size | status |
      | 255    | 1    | 200    |
      | 255    | 200  | 200    |
      | 256    | 50   | 400    |
      | 10     | 0    | 400    |
      | 10     | 201  | 400    |

  @search-metatype
  Scenario: A connection metatype
    When the viewer searches the entities of the metatype "Data Flow"
    Then the view answer is 422 naming "metatypeId"
