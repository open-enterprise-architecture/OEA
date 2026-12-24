# Spec: openspec repository/entity-write (Change one entity by its ID); change us-174-edit-in-properties-panel

@US-174 @REQ-216 @repository
Feature: Changing one entity by its ID

  The properties panel changes the name, the description and values of one entity
  with the version the person read (If-Match). One change is one new version with
  one audit event; a stale version, a deleted entity and a missing permission are
  rejected without any change.

  Background:
    Given an instance with the starter package, an enterprise architect and a viewer logged in through the IdP

  Scenario: Two fields changed
    Given an "Application Component" "Patch Billing" with external ID "patch:two" and "Status" "active" exists
    When the enterprise architect changes "patch:two" with the version 1 to the description "Handles invoices" and the "Status" "retired"
    Then the change is answered with 200 and the version 2
    And the entity "patch:two" has version 2
    And the history of version 2 of "patch:two" contains the previous "Status" "active" and the description

  Scenario: Stale version
    Given an "Application Component" "Patch Stale" with external ID "patch:stale" exists
    When the enterprise architect changes "patch:stale" with the version 3 to the description "Late"
    Then the change is answered with 412
    And the entity "patch:stale" has version 1

  Scenario: Missing version
    Given an "Application Component" "Patch Unversioned" with external ID "patch:none" exists
    When the enterprise architect changes "patch:none" without a version to the description "Late"
    Then the change is answered with 428

  Scenario: Deleted entity
    Given an "Application Component" "Patch Deleted" with external ID "patch:deleted" exists
    And the entity with the external ID "patch:deleted" is deleted
    When the enterprise architect changes "patch:deleted" with the version 3 to the description "Late"
    Then the change is answered with 404

  Scenario: Viewer may not change
    Given an "Application Component" "Patch Viewer" with external ID "patch:viewer" exists
    When the viewer changes "patch:viewer" with the version 1 to the description "Nope"
    Then the change is answered with 403
    And the entity "patch:viewer" has version 1

  Scenario Outline: Length of the name
    Given an "Application Component" "Patch Length <length>" with external ID "patch:length:<length>" exists
    When the enterprise architect changes "patch:length:<length>" with the version 1 to a name of <length> characters
    Then the change is answered with <status>

    Examples:
      | length | status |
      | 255    | 200    |
      | 256    | 422    |

  Scenario: No difference
    Given an "Application Component" "Patch Same" with external ID "patch:same" and "Status" "active" exists
    When the enterprise architect changes "patch:same" with the version 1 to the "Status" "active"
    Then the change is answered with 200 and the version 1
    And the entity "patch:same" has version 1 and one audit event
