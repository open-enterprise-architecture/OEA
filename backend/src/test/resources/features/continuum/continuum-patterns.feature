# Spec: openspec continuum/architecture-patterns, continuum/reference-architectures, continuum/continuum-library
# (us-109-patterns-reference-architectures)
# Source material: requirements/user-stories/US-109 (AC1 to AC3), US-110 (AC1 to AC3), REQ-109, REQ-110, UC-17 A1, A2
# The scenarios share the instance of the continuum features (see ContinuumSteps) and build building blocks of their own
# names, so that they do not depend on each other. The test database accepts few connections: no instance of its own.

@US-109 @US-110 @REQ-109 @REQ-110 @UC-17 @continuum
Feature: Patterns and reference architectures

  Kurt records the proven solution patterns of the organization and composes reference architectures of ABBs and
  patterns.

  Background:
    Given an instance of its own with the continuum and the TOGAF package

  @US-109 @AC1 @REQ-109 @AC1
  Scenario: Pattern with problem and solution
    When Kurt creates the pattern "Strangler Fig" with the problem "Replace a legacy system step by step" and the solution "Route calls through a facade"
    Then the pattern answer is 201 with 0 connections
    And the library lists the pattern "Strangler Fig" with 0 related patterns

  @US-109 @AC1
  Scenario: Pattern with the problem only
    When Kurt creates the pattern "Sidecar" with the problem "Add capabilities next to a service"
    Then the pattern answer is 201 with 0 connections

  @US-109 @AC2 @REQ-109 @AC2
  Scenario: Pattern without a problem
    When Kurt creates the pattern "API Gateway" without a problem
    Then the pattern answer is 422 "PROBLEM_REQUIRED" at "properties[Pattern Problem]" with the message "Pattern Problem is a mandatory field."
    And the pattern "API Gateway" is not in the library

  @US-109 @AC3 @REQ-109 @AC3
  Scenario: Related patterns
    Given the patterns "Event Sourcing" and "Saga" exist
    When Kurt creates the pattern "CQRS" related to "Event Sourcing" and "Saga"
    Then the pattern answer is 201 with 2 connections
    And the library lists the pattern "CQRS" with 2 related patterns
    And the library lists the pattern "Event Sourcing" with the related pattern "CQRS"

  @US-110 @AC1 @REQ-110 @AC1
  Scenario: Reference architecture with ABBs and a pattern
    Given the ABBs "API Gateway ABB", "Identity Provider ABB" and "Event Bus" on the level "organization"
    And the pattern "Sidecar Pattern"
    When Kurt creates the reference architecture "Cloud-Native Platform" with the status "approved" composed of "API Gateway ABB", "Identity Provider ABB", "Event Bus" and "Sidecar Pattern"
    Then the pattern answer is 201 with 4 connections
    And the library lists the reference architecture "Cloud-Native Platform" with the status "approved", 3 ABBs and 1 patterns
    And the reference architecture "Cloud-Native Platform" is not marked as an empty blueprint

  @US-110 @AC2 @REQ-110 @AC2
  Scenario: Empty reference architecture
    When Kurt creates the reference architecture "Draft Platform" with the status "proposed" composed of nothing
    Then the pattern answer is 201 with 0 connections
    And the reference architecture "Draft Platform" is marked as an empty blueprint

  @US-110 @AC2
  Scenario: ABB added to an empty reference architecture
    Given the ABB "Late ABB" on the level "organization"
    And the reference architecture "Late Platform" with the status "proposed"
    When Kurt connects "Late Platform" to "Late ABB" by "Composed Of"
    Then the connection write is accepted
    And the reference architecture "Late Platform" is not marked as an empty blueprint

  @US-110 @AC3 @REQ-110 @AC3
  Scenario: Target industry missing
    When Kurt creates the reference architecture "Banking Platform" on the level "industry" without industry
    Then the pattern answer is 422 "INDUSTRY_REQUIRED" at "properties[Industry]"
    And the pattern "Banking Platform" is not in the library

  @US-110 @AC3
  Scenario: Target industry given
    When Kurt creates the reference architecture "Banking Platform Plus" on the level "industry" with the industry "Banking"
    Then the pattern answer is 201 with 0 connections

  @US-110 @AC1
  Scenario: Composed building block is an SBB
    Given the SBB "Some Product" with the status "approved"
    When Kurt creates the reference architecture "Wrong Platform" composed of the SBB "Some Product"
    Then the pattern answer is 422 "TARGET_NOT_ALLOWED" at "composedOfIds[0]"

  @US-110 @AC1
  Scenario: Approved reference architectures only
    Given the reference architecture "Approved Filter Platform" with the status "approved"
    And the reference architecture "Proposed Filter Platform" with the status "proposed"
    When Kurt lists only the approved reference architectures named "Filter Platform"
    Then only the reference architecture "Approved Filter Platform" is listed

  @US-111 @AC1 @REQ-111
  Scenario: Problem of an imported pattern
    Given the pattern "Imported Fig"
    And the pattern "Imported Fig" is imported from the package "Cloud Patterns" in version "1.0.0"
    When Kurt changes the problem of "Imported Fig" in a batch
    Then the batch item of the pattern is rejected with "IMPORTED_READ_ONLY"
