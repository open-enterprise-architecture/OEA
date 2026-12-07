# Spec: openspec solution/solution-documentation "Chapter references in solution copies" (us-131-chapter-cross-references)
# Source material: requirements/user-stories/US-131, REQ-134, REQ-206; owner decisions 2026-12-07
# The scenarios share one instance of their own and every scenario starts from an empty repository and a baseline of its
# own. The reference IDs of each kind of chapter, the rewrite at the go-live and the migration are covered by the
# integration tests ChapterReferenceTests and ChapterReferenceIdsMigrationTests and the unit tests SolutionDocumentMergeTests.

@US-131 @UC-09 @chapter-references
Feature: Chapter references in solution copies

  A reference in the text of a chapter points to a chapter of the same document. It keeps pointing to the same chapter in
  the copy of the document in a solution and in the repository after the go-live.

  Background:
    Given an instance of its own for the plateau documentation with the Arc42 collection assigned to "Application Component"
    And the repository entity "CRM" of the type "Application Component" holds "Original text" in its chapter "Introduction and Goals"
    And the plateau "Target 2027" succeeds "baseline" with the basis "catalog"
    And the plateau "Target 2028" succeeds "Target 2027" with the basis "predecessor"
    And the solution "CRM Replacement" targets the plateau "Target 2027"
    And the solution "Analytics Platform" targets the plateau "Target 2028"

  Scenario: The solution copy refers to its own chapter (US-131 AC2)
    Given the repository chapter "Introduction and Goals" of "CRM" refers to its chapter "Context and Scope"
    When the architect starts the documentation of "CRM" in "CRM Replacement" without choosing a source
    Then the start answers 201
    And the chapter "Introduction and Goals" of "CRM" in "CRM Replacement" refers to the reference ID of its chapter "Context and Scope"

  Scenario: A chapter created in a solution is the same chapter in the repository after the go-live (US-131 AC2)
    Given the solution "CRM Replacement" documents "CRM" with "Plain text" in its chapter "Introduction and Goals"
    And the solution "CRM Replacement" adds the chapter "Risks" to its document of "CRM"
    And the solution "CRM Replacement" refers from its chapter "Introduction and Goals" of "CRM" to its chapter "Risks"
    When the architect takes the plateau "Target 2027" live
    Then the plateau go-live answers 200
    And the repository chapter "Introduction and Goals" of "CRM" refers to the repository chapter "Risks"

  Scenario: A chapter created in a plateau solution resolves in the later copy and after each go-live (US-131 AC2)
    Given the solution "CRM Replacement" documents "CRM" with "Plain text" in its chapter "Introduction and Goals"
    And the solution "CRM Replacement" adds the chapter "Risks" to its document of "CRM"
    And the solution "CRM Replacement" refers from its chapter "Introduction and Goals" of "CRM" to its chapter "Risks"
    When the architect starts the documentation of "CRM" in "Analytics Platform" without choosing a source
    Then the start answers 201
    And the chapter "Introduction and Goals" of "CRM" in "Analytics Platform" refers to the reference ID of its chapter "Risks"
    When the architect takes the plateau "Target 2027" live
    Then the plateau go-live answers 200
    And the repository chapter "Introduction and Goals" of "CRM" refers to the repository chapter "Risks"
    When the architect takes the plateau "Target 2028" live
    Then the plateau go-live answers 200
    And the repository chapter "Introduction and Goals" of "CRM" refers to the repository chapter "Risks"
