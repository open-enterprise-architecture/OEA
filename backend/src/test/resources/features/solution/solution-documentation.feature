# Spec: openspec solution/solution-documentation, solution/solution-go-live (us-071-solution-documentation)
# Source material: requirements/user-stories/US-071, US-158, REQ-206; owner decisions 2026-12-05
# The scenarios share one instance of their own and every scenario starts from an empty repository. The limits, the
# read-only cases, the conflict kinds, the merge rules and the audit are covered by the integration tests
# SolutionDocumentationTests and SolutionDocumentGoLiveTests and the unit tests SolutionDocumentMergeTests.

@US-071 @US-158 @UC-09 @UC-05 @solution-documentation
Feature: Documentation within a solution

  A solution architect documents the planned state of an entity inside a solution. The repository stays unchanged until
  the go-live, which takes the changes over; where the repository changed meanwhile, the go-live needs a merge.

  Background:
    Given an instance of its own for the solution documentation with the Arc42 collection assigned to "Application Component"
    And the revised entity "CRM" of the type "Application Component"
    And the repository chapter "Introduction and Goals" of "CRM" holds "Original text"
    And the architect created the solution "CRM Renewal" for the documentation

  Scenario: Copy of the repository document (US-158)
    When the architect starts the solution documentation of "CRM"
    Then the solution document has 12 chapters and its chapter "Introduction and Goals" holds "Original text"
    And the repository chapter "Introduction and Goals" of "CRM" still holds "Original text"

  Scenario: Editing leaves the repository unchanged (US-158)
    Given the solution documentation of "CRM" is started
    When the architect writes "Planned text" into the solution chapter "Introduction and Goals"
    Then the solution chapter "Introduction and Goals" holds "Planned text"
    And the repository chapter "Introduction and Goals" of "CRM" still holds "Original text"

  Scenario: The go-live takes the change over (US-071, US-158)
    Given the solution documentation of "CRM" is started
    When the architect writes "Planned text" into the solution chapter "Introduction and Goals"
    And the architect takes the documented solution live
    Then the go-live answer is 200
    And the repository chapter "Introduction and Goals" of "CRM" now holds "Planned text"

  Scenario: A conflict blocks the go-live and is resolved in the merge (US-158)
    Given the solution documentation of "CRM" is started
    And the architect writes "Planned text" into the solution chapter "Introduction and Goals"
    And the architect writes "Text of Anna" into the repository chapter "Introduction and Goals" of "CRM"
    When the architect takes the documented solution live
    Then the go-live answer is 409 with a documentation conflict "changed-in-both" for "Introduction and Goals"
    And the repository chapter "Introduction and Goals" of "CRM" now holds "Text of Anna"
    When the architect resolves the conflict of "Introduction and Goals" with the merged text "Planned text and text of Anna"
    And the architect takes the documented solution live
    Then the go-live answer is 200
    And the repository chapter "Introduction and Goals" of "CRM" now holds "Planned text and text of Anna"

  Scenario: The repository names the solution (US-158)
    Given the solution documentation of "CRM" is started
    Then the repository documentation of "CRM" is being revised in the solution "CRM Renewal"
    When the architect takes the documented solution live
    Then the repository documentation of "CRM" is being revised in no solution
