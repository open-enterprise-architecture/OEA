# Spec: openspec continuum/continuum-model, continuum/building-block-rules, continuum/continuum-library,
# metamodel/starter-packages (us-107-continuum-building-blocks, us-108-sbb-governance-protection)
# Source material: requirements/user-stories/US-107 (AC1 to AC3) and US-108 (AC1), REQ-107, REQ-108 (AC1), UC-17 basic flow
# The scenarios share one instance of their own (the imports change its metamodel). Every scenario builds building
# blocks of its own names, so that the scenarios do not depend on each other.

@US-107 @US-108 @REQ-107 @REQ-108 @UC-17 @continuum
Feature: Continuum building blocks

  Architecture Building Blocks (ABB) and Solution Building Blocks (SBB) are entities of the continuum package. Kurt
  refines ABBs, implements them by SBBs and finds them in the library of the Enterprise Continuum.

  Background:
    Given an instance of its own with the continuum and the TOGAF package

  @US-107 @AC1 @REQ-107 @AC1
  Scenario: Create an ABB with its refined ABB
    Given the ABB "Identity Provider" on the level "common-systems"
    When Kurt creates the ABB "Enterprise IAM" on the level "organization" refining "Identity Provider"
    Then the answer is 201 with one connection
    And the library lists "Enterprise IAM" under "organization" refining "Identity Provider"

  @US-108 @AC1 @REQ-108 @AC1
  Scenario: Create an SBB implementing two ABBs
    Given the ABBs "Directory" and "Token Service" on the level "organization"
    When Kurt creates the SBB "Keycloak" with the status "approved" implementing "Directory" and "Token Service"
    Then the answer is 201 with 2 connections
    And the library lists the SBB "Keycloak" with the status "approved" and 2 implemented ABBs

  @US-107 @AC3 @REQ-107 @AC3
  Scenario: Industry is required on the industry level
    When Kurt creates the ABB "Core Banking" on the level "industry" without industry
    Then the answer is 422 "INDUSTRY_REQUIRED"
    And "Core Banking" is not in the library

  @US-107 @AC3
  Scenario: Industry given on the industry level
    When Kurt creates the ABB "Core Banking Plus" on the level "industry" with the industry "Banking"
    Then the answer is 201 with 0 connections

  @US-107 @AC1
  Scenario: The refined building block is no ABB
    Given the SBB "Product A" with the status "approved"
    When Kurt creates the ABB "Refiner" on the level "organization" refining "Product A"
    Then the answer is 422 "TARGET_NOT_ALLOWED" at "refinesIds[0]"

  @US-107 @AC2 @REQ-107 @AC2
  Scenario: Refinement cycle
    Given the ABBs "Cycle A" and "Cycle B" on the level "organization"
    And "Cycle B" refines "Cycle A"
    When Kurt connects "Cycle A" to "Cycle B" by "Refines"
    Then the connection write is rejected with 422 "REFINEMENT_CYCLE" and the message "Cycle detected: Cycle A → Cycle B → Cycle A"

  @US-107 @AC2
  Scenario: Second refinement
    Given the ABBs "MFA IdP", "Plain IdP" and "Auth Service" on the level "organization"
    And "MFA IdP" refines "Plain IdP"
    When Kurt connects "MFA IdP" to "Auth Service" by "Refines"
    Then the connection write is accepted
    And "MFA IdP" refines 2 building blocks

  @US-107 @AC2
  Scenario: Cycle through a second refinement
    Given the ABBs "Cyc A", "Cyc B", "Cyc C" and "Cyc D" on the level "organization"
    And "Cyc C" refines "Cyc A"
    And "Cyc C" refines "Cyc B"
    And "Cyc B" refines "Cyc D"
    When Kurt connects "Cyc D" to "Cyc C" by "Refines"
    Then the connection write is rejected with 422 "REFINEMENT_CYCLE" and the message "Cycle detected: Cyc D → Cyc C → Cyc B → Cyc D"

  @US-107 @AC2
  Scenario: Shared ancestor without a cycle
    Given the ABBs "Anc A", "Anc B", "Anc C" and "Anc D" on the level "organization"
    And "Anc B" refines "Anc A"
    And "Anc C" refines "Anc A"
    When Kurt connects "Anc D" to "Anc B" by "Refines"
    And Kurt connects "Anc D" to "Anc C" by "Refines"
    Then the connection write is accepted

  @US-107 @AC2
  Scenario: Cascade with a cycle
    Given the ABBs "Cas A", "Cas B" and "Cas C" on the level "organization"
    And "Cas B" refines "Cas A"
    And "Cas C" refines "Cas B"
    And "Cas B" is deleted with its connections
    And "Cas A" refines "Cas C"
    When Kurt restores the deleted "Cas B"
    Then the refinement "Cas B refines Cas A" is restored
    And the refinement "Cas C refines Cas B" stays deleted with the reason "refinement-cycle"

  @US-107 @AC2
  Scenario: Connection restored alone
    Given the ABBs "Alone A" and "Alone B" on the level "organization"
    And the deleted connection "Alone B refines Alone A"
    And "Alone A" refines "Alone B"
    When Kurt restores the deleted connection
    Then the request is rejected with 422 "REFINEMENT_CYCLE"

  @US-107 @AC2
  Scenario: Second refinement restored
    Given the ABBs "Rest IdP", "Rest Auth" and "Rest MFA" on the level "organization"
    And the deleted connection "Rest MFA refines Rest IdP"
    And "Rest MFA" refines "Rest Auth"
    When Kurt restores the deleted connection
    Then the refinement "Rest MFA refines Rest IdP" is restored
    And "Rest MFA" refines 2 building blocks

  @US-108 @AC1
  Scenario Outline: Refined building blocks of the form
    Given <count> ABBs named "Many" on the level "organization"
    When Kurt creates the ABB "Many Refiner" refining all the ABBs named "Many"
    Then the building block answer is <status>

    Examples:
      | count | status |
      | 50    | 201    |
      | 51    | 400    |

  @US-107 @AC2
  Scenario: Several building blocks refine one
    Given the ABBs "Root IdP", "Federated IdP" and "Social IdP" on the level "organization"
    And "Federated IdP" refines "Root IdP"
    When Kurt connects "Social IdP" to "Root IdP" by "Refines"
    Then the connection write is accepted

  @US-107 @AC1
  Scenario Outline: Page sizes of the library
    When the viewer lists the building blocks with the page size <size>
    Then the library answers <status>

    Examples:
      | size | status |
      | 1    | 200    |
      | 200  | 200    |
      | 0    | 400    |
      | 201  | 400    |

  @REQ-107 @AC1
  Scenario: SBB without a governance status
    When Kurt writes the SBB "No Status" through the batch without a governance status
    Then the written SBB is rejected with "MANDATORY_MISSING"

  @US-107
  Scenario: A part of the continuum model of the wrong kind
    When a metamodel administrator sets the connection metatype "Refines" as ABB
    Then the setting is rejected with 422 naming "abb"
