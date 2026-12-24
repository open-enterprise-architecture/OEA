# Spec: openspec catalog/catalog-definition (Change name and description of a catalog); change us-174-edit-in-properties-panel

@US-174 @REQ-043 @catalog
Feature: Changing the name and the description of a catalog

  The properties panel renames a catalog and changes its description with the
  version the person read. The configuration of the catalog stays; a name that
  another catalog holds in another case is rejected.

  Background:
    Given an instance with the starter package and catalog users logged in through the IdP

  Scenario: Renamed
    Given the enterprise architect has created the catalog "Update Applications" with scope "instance"
    When the enterprise architect renames the catalog "Update Applications" to "Update Application Inventory" with the description "All applications"
    Then the catalog change is answered with 200 and the version 2
    And the catalog "Update Application Inventory" has the description "All applications"

  Scenario: Name taken in another case
    Given the enterprise architect has created the catalog "Update First" with scope "instance"
    And the enterprise architect has created the catalog "Update Second" with scope "instance"
    When the enterprise architect renames the catalog "Update Second" to "UPDATE FIRST" with the description ""
    Then the catalog change is answered with 422 naming "name"

  Scenario: Not permitted
    Given the enterprise architect has created the catalog "Update Protected" with scope "instance"
    When the viewer renames the catalog "Update Protected" to "Update Taken Over" with the description ""
    Then the catalog change is answered with 403

  Scenario Outline: Length of the description
    Given the enterprise architect has created the catalog "Update Described <length>" with scope "instance"
    When the enterprise architect renames the catalog "Update Described <length>" to "Update Described <length>" with a description of <length> characters
    Then the catalog change is answered with <status>

    Examples:
      | length | status |
      | 1000   | 200    |
      | 1001   | 422    |
