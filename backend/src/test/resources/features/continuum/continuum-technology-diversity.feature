# Spec: openspec continuum/technology-diversity (us-120-technology-diversity)
# Source material: requirements/user-stories/US-120 (AC1 to AC3), REQ-120, UC-19
# The scenarios share the instance of the continuum features and use names of their own. The boundaries and the
# fine points (view values, name limit, restricted status) are tested at API level in ContinuumDiversityTests.

@US-120 @REQ-120 @UC-19 @continuum
Feature: Technology diversity

  The diversity counts the SBBs in use per TRM category, subcategories included, and marks leaf categories with
  more than one SBB as standardization potential.

  Background:
    Given an instance of its own with the continuum and the TOGAF package

  @US-120 @AC1
  Scenario: Standardization potential
    Given the TRM category "Dv Orchestration"
    And the SBB "Dv EKS" with the status "approved"
    And the SBB "Dv AKS" with the status "approved"
    And the application components "Dv Cluster A" and "Dv Cluster B"
    And "Dv Cluster A" is classified in "Dv Orchestration"
    And "Dv Cluster B" is classified in "Dv Orchestration"
    And "Dv Cluster A" is an instance of "Dv EKS"
    And "Dv Cluster B" is an instance of "Dv AKS"
    When Kurt opens the technology diversity
    Then the diversity answers 200
    And the diversity shows "Dv Orchestration" with 2 SBBs in use and 2 classified entities
    And "Dv Orchestration" shows standardization potential

  @US-120 @AC1
  Scenario: Same SBB counted once
    Given the TRM category "Dv Single"
    And the SBB "Dv Postgres" with the status "approved"
    And the application components "Dv One" and "Dv Two"
    And "Dv One" is classified in "Dv Single"
    And "Dv Two" is classified in "Dv Single"
    And "Dv One" is an instance of "Dv Postgres"
    And "Dv Two" is an instance of "Dv Postgres"
    When Kurt opens the technology diversity
    Then the diversity shows "Dv Single" with 1 SBBs in use and 2 classified entities
    And "Dv Single" shows no standardization potential

  @US-120 @AC1
  Scenario: Subcategories count and the parent has no badge
    Given the TRM category "Dv Data"
    And the TRM category "Dv Relational" under "Dv Data"
    And the SBB "Dv MariaDB" with the status "approved"
    And the SBB "Dv MySQL" with the status "approved"
    And the application components "Dv Db A" and "Dv Db B"
    And "Dv Db A" is classified in "Dv Relational"
    And "Dv Db B" is classified in "Dv Relational"
    And "Dv Db A" is an instance of "Dv MariaDB"
    And "Dv Db B" is an instance of "Dv MySQL"
    When Kurt opens the technology diversity
    Then the diversity shows "Dv Data" with 2 SBBs in use
    And "Dv Data" shows no standardization potential
    And "Dv Relational" shows standardization potential

  @US-120 @AC1
  Scenario: Deleted connection
    Given the TRM category "Dv Deleted"
    And the SBB "Dv Old" with the status "approved"
    And the SBB "Dv New" with the status "approved"
    And the application components "Dv Del A" and "Dv Del B"
    And "Dv Del A" is classified in "Dv Deleted"
    And "Dv Del B" is classified in "Dv Deleted"
    And "Dv Del A" is an instance of "Dv Old"
    And "Dv Del B" is an instance of "Dv New"
    And the instance-of connection of "Dv Del A" to "Dv Old" is deleted
    When Kurt opens the technology diversity
    Then the diversity shows "Dv Deleted" with 1 SBBs in use
    And "Dv Deleted" shows no standardization potential

  @US-120 @AC2
  Scenario: Entities grouped by SBB
    Given the TRM category "Dv Grouped"
    And the SBB "Dv Group One" with the status "approved"
    And the SBB "Dv Group Two" with the status "approved"
    And the application components "Dv Grp A" and "Dv Grp B"
    And "Dv Grp A" is classified in "Dv Grouped"
    And "Dv Grp B" is classified in "Dv Grouped"
    And "Dv Grp A" is an instance of "Dv Group One"
    And "Dv Grp B" is an instance of "Dv Group Two"
    When Kurt opens the diversity detail of "Dv Grouped"
    Then the diversity answers 200
    And the detail lists "Dv Group One" as "not-listed" with 1 entities

  @US-120 @AC2
  Scenario: Not a category
    Given the SBB "Dv Not A Category" with the status "approved"
    When Kurt opens the diversity detail of "Dv Not A Category"
    Then the diversity answers 404

  @US-120 @AC3
  Scenario: Parts unset
    Given the "trmCategory" part of the continuum model is unset
    When Kurt opens the technology diversity
    Then the diversity answers 200
    And the diversity names the missing part "trmCategory"

  @US-120 @AC3
  Scenario: Without entity:read
    When a portal reader opens the technology diversity
    Then the diversity answers 403
