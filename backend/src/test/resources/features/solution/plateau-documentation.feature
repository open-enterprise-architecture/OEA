# Spec: openspec solution/solution-documentation, solution/plateau-go-live (us-071-plateau-documentation)
# Source material: requirements/user-stories/US-159, US-158, US-157, REQ-206; owner decisions 2026-12-05 and 2026-12-06
# The scenarios share one instance of their own and every scenario starts from an empty repository and a baseline of its
# own. The limits, the read-only cases, the conflict kinds, the merge rules and the audit are covered by the integration
# tests PlateauDocumentationTests and PlateauDocumentationMigrationTests and the unit tests PlateauDocumentMergeTests.

@US-159 @US-158 @US-157 @UC-09 @UC-11 @plateau-documentation
Feature: Documentation within a plateau solution

  A solution architect documents an entity in a solution of a plateau. The solution copies from the state of the plateau
  before it, and the go-live of the plateau applies the documents of its solutions in order.

  Background:
    Given an instance of its own for the plateau documentation with the Arc42 collection assigned to "Application Component"
    And the repository entity "CRM" of the type "Application Component" holds "Original text" in its chapter "Introduction and Goals"
    And the plateau "Target 2027" succeeds "baseline" with the basis "catalog"
    And the plateau "Target 2028" succeeds "Target 2027" with the basis "predecessor"
    And the solution "CRM Replacement" targets the plateau "Target 2027"
    And the solution "ERP Extension" targets the plateau "Target 2027"
    And the solution "Analytics Platform" targets the plateau "Target 2028"

  Scenario: The copy comes from the document of the chosen predecessor solution (US-159)
    Given the solution "CRM Replacement" documents "CRM" with "Text of CRM Replacement" in its chapter "Introduction and Goals"
    And the solution "ERP Extension" documents "CRM" with "Text of ERP Extension" in its chapter "Introduction and Goals"
    When the architect starts the documentation of "CRM" in "Analytics Platform" without choosing a source
    Then the start answers 422 naming "sourceDocumentId"
    When the architect starts the documentation of "CRM" in "Analytics Platform" copying the document of "ERP Extension"
    Then the start answers 201
    And the document of "CRM" in "Analytics Platform" holds "Text of ERP Extension" in its chapter "Introduction and Goals"

  Scenario: A proposed entity of the predecessor is documented and bound at its go-live (US-159)
    Given the solution "CRM Replacement" proposes the new entity "Salesforce" documented with "Text of Salesforce" in its chapter "Introduction and Goals"
    When the architect starts the documentation of the proposed entity "Salesforce" in "Analytics Platform"
    Then the start answers 201
    When the architect takes the plateau "Target 2027" live
    Then the plateau go-live answers 200
    When the architect takes the plateau "Target 2028" live
    Then the plateau go-live answers 200
    And the repository text of the chapter "Introduction and Goals" of the proposed entity "Salesforce" is "Text of Salesforce"

  Scenario: Two solutions of a plateau changing the same chapter need a merge (US-157, US-159)
    Given the solution "CRM Replacement" documents "CRM" with "Text of CRM Replacement" in its chapter "Introduction and Goals"
    And the solution "ERP Extension" documents "CRM" with "Text of ERP Extension" in its chapter "Introduction and Goals"
    When the architect takes the plateau "Target 2027" live
    Then the plateau go-live is stopped with a documentation conflict for "Introduction and Goals" in "ERP Extension" originating from "CRM Replacement"
    And the repository text of the chapter "Introduction and Goals" of "CRM" is "Original text"
    When the architect resolves the conflict of "Introduction and Goals" in "ERP Extension" with the merged text "Text of both"
    And the architect takes the plateau "Target 2027" live
    Then the plateau go-live answers 200
    And the repository text of the chapter "Introduction and Goals" of "CRM" is "Text of both"

  Scenario: A source that never went live is taken over (US-159)
    Given the solution "CRM Replacement" documents "CRM" with "Text of CRM Replacement" in its chapter "Introduction and Goals"
    When the architect starts the documentation of "CRM" in "Analytics Platform" without choosing a source
    And the architect archives the solution "CRM Replacement"
    And the architect takes the plateau "Target 2027" live
    And the architect takes the plateau "Target 2028" live
    Then the plateau go-live answers 200
    And the repository text of the chapter "Introduction and Goals" of "CRM" is "Text of CRM Replacement"

  Scenario: An orphaned document is assigned to another entity (US-159)
    Given the repository entity "ERP-Core" of the type "Application Component" holds "ERP text" in its chapter "Introduction and Goals"
    And the solution "CRM Replacement" proposes the new entity "Salesforce" documented with "Text of Salesforce" in its chapter "Introduction and Goals"
    When the architect starts the documentation of the proposed entity "Salesforce" in "Analytics Platform"
    And the architect removes the proposed entity "Salesforce" from "CRM Replacement"
    Then the document of "Salesforce" in "Analytics Platform" is marked as no longer in the baseline
    When the architect assigns the orphaned document of "Salesforce" in "Analytics Platform" to the entity "CRM"
    Then the assignment answers 200 and the document of "CRM" in "Analytics Platform" is no longer orphaned

  Scenario: The notice names the chapters the source changed since the copy (US-159)
    Given the solution "CRM Replacement" documents "CRM" with "First text" in its chapter "Introduction and Goals"
    When the architect starts the documentation of "CRM" in "Analytics Platform" without choosing a source
    And the solution "CRM Replacement" writes "Second text" into its chapter "Introduction and Goals" of "CRM"
    Then the document of "CRM" in "Analytics Platform" shows the notice that "CRM Replacement" changed "Introduction and Goals"
