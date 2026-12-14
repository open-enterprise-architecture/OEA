# Spec: openspec continuum/trm-categories (us-115-trm-categories)
# Source material: requirements/user-stories/US-115, US-116, US-117 (AC1 to AC3), REQ-115, REQ-116, REQ-117, UC-19
# The scenarios share the instance of the continuum features. Every scenario builds categories and SBBs of its own
# names. The last scenario of the feature closes the instance (see ContinuumSteps).

@US-115 @US-116 @US-117 @REQ-115 @REQ-116 @REQ-117 @UC-19 @continuum
Feature: Technical Reference Model categories

  TRM categories are entities in a hierarchy of at most five levels; each lists one preferred standard, accepted
  alternatives and deprecated options as SBB assignments, and the tree shows when it was last reviewed.

  Background:
    Given an instance of its own with the continuum and the TOGAF package

  @US-115 @AC1
  Scenario: Automatic level
    Given the TRM category "Lv Platform"
    And the TRM category "Lv Database" under "Lv Platform"
    Then the TRM category "Lv Platform" has the level 1
    And the TRM category "Lv Database" has the level 2
    And the TRM tree lists "Lv Platform" before "Lv Database"

  @US-115 @AC1
  Scenario: Move under a descendant
    Given the TRM category "Mv Platform"
    And the TRM category "Mv Database" under "Mv Platform"
    When Kurt moves the TRM category "Mv Platform" under "Mv Database"
    Then the TRM answer is 422 "parentEntityId"

  @US-115 @AC1
  Scenario Outline: Depth boundary
    Given a chain of <parentLevel> TRM categories named "Dp<parentLevel>-"
    When Kurt creates the TRM category "Dp<parentLevel> new" under "Dp<parentLevel>-<parentLevel>"
    Then the TRM answer is <status>

    Examples:
      | parentLevel | status |
      | 4           | 201    |
      | 5           | 422    |

  @US-115 @AC1
  Scenario: Parent of another metatype
    Given the TRM category "Pm Orphan"
    And the ABB "Pm Application" on the level "organization"
    When Kurt moves the TRM category "Pm Orphan" under "Pm Application"
    Then the TRM answer is 422 "TRM_PARENT_INVALID"

  @US-116 @AC1
  Scenario: Assignments stored
    Given the TRM category "As Database"
    And the SBB "As PostgreSQL" with the status "approved"
    When Kurt assigns the SBB "As PostgreSQL" to "As Database" as "Preferred Standard"
    Then the TRM answer is 200
    And the TRM tree shows "As PostgreSQL" as the preferred standard of "As Database"

  @US-116 @AC1
  Scenario: Second preferred standard through the batch
    Given the TRM category "Pf Database"
    And the SBB "Pf PostgreSQL" with the status "approved"
    And the SBB "Pf MySQL" with the status "approved"
    And the TRM category "Pf Database" is the preferred standard "Pf PostgreSQL"
    When Kurt assigns the SBB "Pf MySQL" to "Pf Database" as "Preferred Standard"
    Then the TRM answer is 422 "TRM_PREFERRED_NOT_UNIQUE"

  @US-116 @AC1
  Scenario: Same SBB in two lists
    Given the TRM category "Ex Database"
    And the SBB "Ex PostgreSQL" with the status "approved"
    And the TRM category "Ex Database" is the preferred standard "Ex PostgreSQL"
    When Kurt assigns the SBB "Ex PostgreSQL" to "Ex Database" as "Accepted Alternative"
    Then the TRM answer is 422 "TRM_SBB_NOT_EXCLUSIVE"

  @US-116 @AC1
  Scenario: Same SBB in two categories
    Given the TRM category "Tc Database"
    And the TRM category "Tc Cache"
    And the SBB "Tc Redis" with the status "approved"
    And the TRM category "Tc Database" is the preferred standard "Tc Redis"
    When Kurt assigns the SBB "Tc Redis" to "Tc Cache" as "Preferred Standard"
    Then the TRM answer is 200

  @US-117 @AC1
  Scenario: Stale categories
    Given the TRM category "St Old"
    And the TRM category "St New"
    And the TRM category "St Old" was last reviewed 400 days ago
    And the TRM category "St New" was last reviewed 10 days ago
    Then the TRM category "St Old" is "stale" in the tree
    And the TRM category "St New" is "fresh" in the tree

  @US-117 @AC1
  Scenario Outline: Stale-month limits
    When the viewer opens the TRM tree with the interval of <months> months
    Then the TRM answer is <status>

    Examples:
      | months | status |
      | 0      | 400    |
      | 1      | 200    |
      | 120    | 200    |
      | 121    | 400    |

  @US-117 @AC2
  Scenario: Create with review date
    When Kurt creates the TRM category "Cr Messaging"
    Then the TRM answer is 201
    And the TRM category "Cr Messaging" has the review date of today

  @US-117 @AC2
  Scenario: Mark as reviewed without change
    Given the TRM category "Mr Messaging"
    And the TRM category "Mr Messaging" was last reviewed 300 days ago
    When Kurt marks the TRM category "Mr Messaging" as reviewed
    Then the TRM answer is 200
    And the TRM category "Mr Messaging" has the review date of today

  @US-115 @AC2
  Scenario Outline: Name limit
    When Kurt creates a TRM category with a name of <length> characters
    Then the TRM answer is <status>

    Examples:
      | length | status |
      | 255    | 201    |
      | 256    | 400    |

  @US-117 @AC2
  Scenario: Stale version
    Given the TRM category "Sv Messaging"
    When Kurt saves the TRM category "Sv Messaging" with a stale version
    Then the TRM answer is 412

  @US-117 @AC2
  Scenario: Without permission
    When the viewer creates the TRM category "Np Messaging"
    Then the TRM answer is 403

  @US-115 @AC3
  Scenario: Preview and cascade
    Given the TRM category "Dl Platform"
    And the TRM category "Dl Database" under "Dl Platform"
    And the SBB "Dl PostgreSQL" with the status "approved"
    When Kurt deletes the TRM category "Dl Platform"
    Then the TRM category "Dl Database" is deleted and the entity "Dl PostgreSQL" is not
