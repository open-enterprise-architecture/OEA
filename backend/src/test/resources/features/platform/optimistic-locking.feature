# Spec: openspec platform/optimistic-locking
# Source material: issue #257 (review finding API-2), ADR-052

@platform @optimistic-locking
Feature: Optimistic locking of shared resources

  Shared resources carry a version. A change names the version it is based on with
  If-Match: another version is rejected with 412 and a missing header with 428, and
  nothing changes. Only the own resources under /me/ need no If-Match.

  Background:
    Given a running instance for the locking of shared resources
    And a baseline plateau and the plateau "Target 2027"

  Scenario: Version after a change
    When Kurt renames the plateau "Target 2027" with the version he read
    Then the answer carries version 2 and the ETag "2"
    And a read of the plateau returns version 2

  Scenario: Two architects edit the same plateau
    Given Michael and Anna have read the plateau "Target 2027" in the same version
    When Michael renames the plateau with the version he read
    And Anna renames the plateau with the version she read
    Then Michael's change succeeded with version 2
    And Anna's change is rejected with 412 "stale-version" and the current version 2
    And the plateau keeps Michael's name

  Scenario: Missing If-Match
    When a script renames the plateau without If-Match
    Then the request is rejected with 428 "precondition-required"
    And the plateau has version 1

  Scenario: Go-live with a stale version
    Given Kurt has read the plateau "Target 2027"
    And Anna renamed the plateau meanwhile
    When Kurt confirms the go-live with the version he read
    Then the go-live is rejected with 412 "stale-version"
    And the plateau "Target 2027" is not the baseline

  Scenario: Own preferences
    When Michael changes his language preference without If-Match
    Then the change succeeds
