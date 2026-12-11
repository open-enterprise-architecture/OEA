# Spec: openspec solution/plateau-blueprint (us-109-patterns-reference-architectures)
# Source material: requirements/user-stories/US-110 (AC1), REQ-110, UC-11 A2, A3, UC-17 A2
# The file name sorts after continuum-patterns and before imported-building-blocks, so that the scenarios share the
# instance of the continuum features before its last scenario closes it (see ContinuumSteps).

@US-110 @REQ-110 @UC-11 @UC-17 @continuum
Feature: Blueprint of a plateau

  Kurt chooses an approved reference architecture as the blueprint of a plateau; the plateau shows its ABBs and
  patterns as its target without creating entities.

  Background:
    Given an instance of its own with the continuum and the TOGAF package
    And a plateau baseline for blueprints exists

  @US-110 @AC1
  Scenario: Approved reference architecture as blueprint
    Given the reference architecture "Blueprint Platform" with the status "approved"
    When Kurt creates the target plateau "Target 2027" with the blueprint "Blueprint Platform"
    Then the blueprint request answers 201
    And the plateau "Target 2027" has the blueprint "Blueprint Platform" in the state "approved"

  @US-110 @AC1
  Scenario: Reference architecture that is not approved
    Given the reference architecture "Unapproved Platform" with the status "proposed"
    When Kurt creates the target plateau "Target Unapproved" with the blueprint "Unapproved Platform"
    Then the blueprint request answers 422 naming "blueprintId"

  @US-110 @AC1
  Scenario: Unknown blueprint
    When Kurt creates the target plateau "Target Unknown" with the unknown blueprint ID 2147000000
    Then the blueprint request answers 422 naming "blueprintId"

  @US-110 @AC1
  Scenario: Blueprint changed and cleared
    Given the reference architecture "First Platform" with the status "approved"
    And the reference architecture "Second Platform" with the status "approved"
    And Kurt creates the target plateau "Target Change" with the blueprint "First Platform"
    When Kurt changes the blueprint of the plateau "Target Change" to "Second Platform"
    Then the blueprint request answers 200
    And the plateau "Target Change" has the blueprint "Second Platform" in the state "approved"
    When Kurt clears the blueprint of the plateau "Target Change"
    Then the blueprint request answers 200
    And the plateau "Target Change" has no blueprint

  @US-110 @AC1
  Scenario: Blueprint of a realized plateau
    Given the reference architecture "Realized Platform" with the status "approved"
    And the realized plateau "Realized 2025" with the blueprint "Realized Platform"
    When Kurt clears the blueprint of the plateau "Realized 2025"
    Then the blueprint request answers 422 with the detail "Realized plateau is read-only"
    And the plateau "Realized 2025" has the blueprint "Realized Platform" in the state "approved"

  @US-110 @AC1
  Scenario: Blueprint no longer approved
    Given the reference architecture "Aging Platform" with the status "approved"
    And Kurt creates the target plateau "Target Aging" with the blueprint "Aging Platform"
    And the reference architecture "Aging Platform" is set to the status "deprecated"
    Then the plateau "Target Aging" has the blueprint "Aging Platform" in the state "not-approved"
    When Kurt renames the plateau "Target Aging" to "Target Aged"
    Then the blueprint request answers 200

  @US-110 @AC1
  Scenario: Blueprint deleted and restored
    Given the reference architecture "Fragile Platform" with the status "approved"
    And Kurt creates the target plateau "Target Fragile" with the blueprint "Fragile Platform"
    When the reference architecture "Fragile Platform" is deleted
    Then the plateau "Target Fragile" has the deleted blueprint without a name
    When the reference architecture "Fragile Platform" is restored
    Then the plateau "Target Fragile" has the blueprint "Fragile Platform" in the state "approved"

  @US-110 @AC1
  Scenario: Approved status of the continuum model unset
    Given the reference architecture "Incomplete Platform" with the status "approved"
    And the approved status of the continuum model is unset
    When Kurt creates the target plateau "Target Incomplete" with the blueprint "Incomplete Platform"
    Then the blueprint request answers 422 naming "blueprintId"

  @US-110 @AC1
  Scenario: Target building blocks of a plateau
    Given the ABBs "Target ABB One", "Target ABB Two" and "Target ABB Three" on the level "organization"
    And the pattern "Target Pattern"
    And Kurt creates the reference architecture "Target Platform" with the status "approved" composed of "Target ABB One", "Target ABB Two", "Target ABB Three" and "Target Pattern"
    And Kurt creates the target plateau "Target Blocks" with the blueprint "Target Platform"
    When Michael reads the target of the plateau "Target Blocks"
    Then the target lists 3 ABBs and 1 patterns

  @US-110 @AC1
  Scenario: Target without permission
    Given the reference architecture "Hidden Platform" with the status "approved"
    And Kurt creates the target plateau "Target Hidden" with the blueprint "Hidden Platform"
    When a person with entity:read only reads the target of the plateau "Target Hidden"
    Then the blueprint request answers 403
