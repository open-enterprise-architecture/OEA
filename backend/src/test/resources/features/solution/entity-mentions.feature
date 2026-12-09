# Spec: openspec solution/solution-documentation "Mentions at the go-live" (us-073-entity-mentions)
# Source material: requirements/user-stories/US-073, REQ-070, REQ-206; owner decisions 2026-12-07
# The scenarios share one instance of their own and every scenario starts from an empty repository and a baseline of its
# own. The names (resolveEntityNames), the search (searchSolutionMentionTargets), the metatype setting and the rewrite in
# detail are covered by the integration tests EntityMentionTests and MentionSettingsTests and the unit tests
# SolutionDocumentMergeTests.

@US-073 @UC-09 @entity-mentions
Feature: Mentions of proposed entities at the go-live

  A solution document can mention an entity that the solution proposes. The mention names the delta; at the go-live it
  names the entity the delta became.

  Background:
    Given an instance of its own for the plateau documentation with the Arc42 collection assigned to "Application Component"
    And the repository entity "CRM" of the type "Application Component" holds "Original text" in its chapter "Introduction and Goals"
    And the plateau "Target 2027" succeeds "baseline" with the basis "catalog"
    And the plateau "Target 2028" succeeds "Target 2027" with the basis "predecessor"
    And the solution "CRM Replacement" targets the plateau "Target 2027"
    And the solution "Analytics Platform" targets the plateau "Target 2028"

  Scenario: The plateau go-live rewrites the mention without a documentation conflict (US-073 AC3)
    Given the solution "CRM Replacement" documents "CRM" with "Plain text" in its chapter "Introduction and Goals"
    And the solution "CRM Replacement" proposes the new entity "Customer Portal" documented with "Portal" in its chapter "Introduction and Goals"
    And the solution "CRM Replacement" mentions its proposed entity "Customer Portal" in its chapter "Introduction and Goals" of "CRM"
    When the architect starts the documentation of "CRM" in "Analytics Platform" copying the document of "CRM Replacement"
    Then the start answers 201
    And the document of "CRM" in "Analytics Platform" mentions the proposed entity "Customer Portal" by its delta in its chapter "Introduction and Goals"
    When the architect takes the plateau "Target 2027" live
    Then the plateau go-live answers 200
    And the repository text of the chapter "Introduction and Goals" of "CRM" mentions the created entity "Customer Portal" by its ID
    When the architect takes the plateau "Target 2028" live
    Then the plateau go-live answers 200
    And the repository text of the chapter "Introduction and Goals" of "CRM" mentions the created entity "Customer Portal" by its ID

  Scenario: A mention of an entity stays unchanged at the go-live (US-073 AC3)
    Given the solution "CRM Replacement" documents "CRM" with "See [[CRM#entity:1]]" in its chapter "Introduction and Goals"
    When the architect takes the plateau "Target 2027" live
    Then the plateau go-live answers 200
    And the repository text of the chapter "Introduction and Goals" of "CRM" is "See [[CRM#entity:1]]"
