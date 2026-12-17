# Spec: openspec continuum/abb-coverage, continuum/standards-drift, continuum/continuum-model
# (us-118-abb-coverage)
# Source material: requirements/user-stories/US-118 (AC1-AC3), US-119 (AC1), REQ-118, REQ-119, UC-20 steps 3-5, A4
# The file name sorts after continuum-building-blocks and before continuum-governance; the instance of this feature is
# closed after its last scenario (see ContinuumSteps). The instance keeps the entities of its scenarios, so the
# scenarios look at named rows and at the change of the summary, not at absolute counts.

@US-118 @US-119 @REQ-118 @REQ-119 @UC-20 @continuum
Feature: Conformance analysis of the Enterprise Continuum

  Kurt sees which approved ABBs are covered by conforming entities or by instances of implementing SBBs, how large the
  gap is, and which entities use prohibited or deprecated SBBs, in the repository or in a plateau or solution.

  Background:
    Given an instance of its own with the continuum and the TOGAF package
    And a plateau baseline for blueprints exists

  @US-118 @AC1 @REQ-118 @AC1
  Scenario: Gap rate
    Given the coverage summary is noted
    And the approved ABBs "Rate A", "Rate B", "Rate C", "Rate D" and "Rate E"
    And the application components "Rate App 1", "Rate App 2" and "Rate App 3"
    And "Rate App 1" conforms to "Rate A"
    And "Rate App 2" conforms to "Rate B"
    And "Rate App 3" conforms to "Rate C"
    When Kurt opens the coverage analysis
    Then the approved ABBs grew by 5 and the ABBs without coverage by 2
    And the gap rate is the rounded share of the ABBs without coverage
    And the coverage lists "Rate D" and "Rate E" as gaps

  @US-118 @AC1
  Scenario: Covered by direct conformance
    Given the approved ABB "Identity Provider Cv"
    And the application components "HR Portal Cv" and "CRM Cv"
    And "HR Portal Cv" conforms to "Identity Provider Cv"
    And "CRM Cv" conforms to "Identity Provider Cv"
    When Kurt opens the coverage analysis
    Then "Identity Provider Cv" is covered with 2 conforming entities, 0 entities via SBB and 0 implementing SBBs

  @US-118 @AC1
  Scenario: Covered through an implementing SBB
    Given the approved ABB "Enterprise IAM Cv"
    And the SBB "Keycloak Cv" with the status "approved"
    And the application component "Portal Cv"
    And "Keycloak Cv" implements "Enterprise IAM Cv"
    And "Portal Cv" is an instance of "Keycloak Cv"
    When Kurt opens the coverage analysis
    Then "Enterprise IAM Cv" is covered with 0 conforming entities, 1 entities via SBB and 1 implementing SBBs

  @US-118 @AC1
  Scenario: SBB without instances
    Given the approved ABB "Message Broker Cv"
    And the SBB "RabbitMQ Cv" with the status "approved"
    And "RabbitMQ Cv" implements "Message Broker Cv"
    When Kurt opens the coverage analysis
    Then "Message Broker Cv" is a gap with 1 implementing SBBs

  @US-118 @AC1
  Scenario: Only approved ABBs
    Given the ABB "Event Mesh Cv" on the level "organization"
    When Kurt opens the coverage analysis
    Then "Event Mesh Cv" is not listed in the coverage

  @US-118 @AC2
  Scenario: Detail with links
    Given the approved ABB "Detail IAM Cv"
    And the SBB "Detail Keycloak Cv" with the status "approved"
    And the application components "Detail HR Cv" and "Detail CRM Cv"
    And "Detail Keycloak Cv" implements "Detail IAM Cv"
    And "Detail HR Cv" conforms to "Detail IAM Cv"
    And "Detail CRM Cv" is an instance of "Detail Keycloak Cv"
    When Kurt opens the coverage detail of "Detail IAM Cv"
    Then the detail lists the implementing SBB "Detail Keycloak Cv", the conforming entity "Detail HR Cv" and the entity "Detail CRM Cv" via "Detail Keycloak Cv"

  @US-118 @AC2
  Scenario: Detail of an SBB
    Given the SBB "Not An ABB Cv" with the status "approved"
    When Kurt opens the coverage detail of "Not An ABB Cv"
    Then the coverage answers 404

  @US-118 @AC1
  Scenario Outline: Page sizes of the coverage
    When the viewer lists the coverage with the page size <size>
    Then the coverage answers <status>

    Examples:
      | size | status |
      | 1    | 200    |
      | 200  | 200    |
      | 0    | 400    |
      | 201  | 400    |

  @UC-20 @A4
  Scenario: Only entities in a target plateau
    Given the approved ABB "CRM Platform Cv"
    And the application component "Legacy CRM Cv"
    And "Legacy CRM Cv" conforms to "CRM Platform Cv"
    And the target plateau "Target Cv" with the active solution "CRM Replacement Cv" that retires "Legacy CRM Cv"
    When Kurt opens the coverage analysis for the plateau "Target Cv"
    Then "CRM Platform Cv" is a gap with 0 implementing SBBs
    When Kurt opens the coverage analysis
    Then "CRM Platform Cv" is covered with 1 conforming entities, 0 entities via SBB and 0 implementing SBBs

  @UC-20 @A4
  Scenario: Plateau scope with entity:read only
    When the viewer opens the coverage analysis for the plateau "Target Cv"
    Then the coverage answers 200
    When the viewer lists the plateaus of the analysis
    Then the plateaus of the analysis include "Target Cv" and no realized plateau

  @UC-20 @A4
  Scenario Outline: Invalid scope
    Given the realized plateau "Realized Cv" without a blueprint
    When Kurt opens the coverage analysis for <scope>
    Then the coverage answers <status> naming "<field>"

    Examples:
      | scope                                   | status | field     |
      | the realized plateau "Realized Cv"      | 422    | plateauId |
      | an unknown plateau                      | 422    | plateauId |
      | an unknown solution                     | 422    | solutionId |
      | a plateau and a solution together       | 400    | plateauId |

  @US-118 @AC1
  Scenario: Without entity:read
    When a portal reader opens the coverage analysis
    Then the coverage answers 403

  @US-119 @AC1 @REQ-119 @AC1
  Scenario: Entities using prohibited products
    Given the SBB "Oracle 11g Cv" with the status "prohibited"
    And the application components "Drift A Cv", "Drift B Cv" and "Drift C Cv"
    And "Drift A Cv" is an instance of "Oracle 11g Cv"
    And "Drift B Cv" is an instance of "Oracle 11g Cv"
    And "Drift C Cv" is an instance of "Oracle 11g Cv"
    When Kurt lists the drift with the status "prohibited"
    Then the drift lists "Drift A Cv", "Drift B Cv" and "Drift C Cv" with the prohibited product "Oracle 11g Cv"

  @US-119 @AC1
  Scenario: Entity with a deprecated and a prohibited product
    Given the SBB "Java 8 Cv" with the status "deprecated"
    And the application component "Both Cv"
    And "Both Cv" is an instance of "Oracle 11g Cv"
    And "Both Cv" is an instance of "Java 8 Cv"
    When Kurt lists the drift
    Then the drift lists "Both Cv" once with "Oracle 11g Cv" as prohibited before "Java 8 Cv" as deprecated

  @US-119 @AC1
  Scenario: Approved products are no drift
    Given the SBB "PostgreSQL Cv" with the status "approved"
    And the application component "Clean Cv"
    And "Clean Cv" is an instance of "PostgreSQL Cv"
    When Kurt lists the drift
    Then the drift does not list "Clean Cv"

  @US-119 @AC1
  Scenario: Drift in a plateau
    Given the target plateau "Target Drift Cv" with the active solution "Oracle Exit Cv" that retires the connection "Drift A Cv" instance of "Oracle 11g Cv"
    When Kurt lists the drift for the plateau "Target Drift Cv"
    Then the drift does not list "Drift A Cv"
    When Kurt lists the drift
    Then the drift lists "Drift A Cv" with the prohibited product "Oracle 11g Cv"

  @US-119 @AC1
  Scenario Outline: Drift status filter
    When Kurt lists the drift with the status "<status>"
    Then the drift answers <answer>

    Examples:
      | status     | answer |
      | prohibited | 200    |
      | deprecated | 200    |
      | obsolete   | 400    |

  @US-119 @AC1
  Scenario: Without entity:read
    When a portal reader lists the drift
    Then the drift answers 403

  @US-118 @US-119
  Scenario: The continuum package fills the deprecated value
    Then the continuum model names the deprecated value "deprecated"

  @US-119
  Scenario: Deprecated value of the continuum model
    When a metamodel administrator sets the deprecated value "deprecated" of "SBB Governance Status"
    Then the continuum model request answers 200
    When a metamodel administrator sets the deprecated value "deprecated" of "ABB Governance Status"
    Then the continuum model request is rejected with 422 naming "deprecatedStatus"

  @US-119
  Scenario: Deprecated equal to prohibited
    When a metamodel administrator sets the prohibited value as deprecated value
    Then the continuum model request is rejected with 422 naming "deprecatedStatus"
    And the continuum model names the deprecated value "deprecated"

  @US-119
  Scenario: Drift without the deprecated value
    Given the deprecated value of the continuum model is unset
    When Kurt lists the drift
    Then the drift names the missing part "deprecatedStatus"
    And the drift lists no deprecated product

  @US-120 @AC2
  Scenario: Classified without product
    Given the TRM category "Dr Database"
    And the application component "Dr Orphan"
    And "Dr Orphan" is classified in "Dr Database"
    When Kurt lists the TRM drift with the status "classified-without-product"
    Then the drift lists "Dr Orphan" with the TRM category "Dr Database"

  @US-120 @AC1
  Scenario: Deviating entity
    Given the TRM category "Tv Database"
    And the SBB "Tv Postgres" with the status "approved"
    And the SBB "Tv Oracle" with the status "approved"
    And the TRM category "Tv Database" is the preferred standard "Tv Postgres"
    And the application component "Tv Billing"
    And "Tv Billing" is classified in "Tv Database"
    And "Tv Billing" is an instance of "Tv Oracle"
    When Kurt lists the TRM drift with the status "trm-deviation"
    Then the drift lists "Tv Billing" with the TRM category "Tv Database"
