# Spec: openspec continuum/content-packages (us-112-continuum-content-import): the size limit of the import, on both sides

@US-113 @REQ-113 @REQ-184 @UC-18 @continuum
Feature: Size limit of content packages

  A file of exactly the limit is read, a file one byte larger is refused before it is parsed.

  Background:
    Given an instance of its own with the continuum model and the package limit of 2000 bytes

  @US-113 @AC1
  Scenario: File of exactly the limit
    Given the package "limit-exact" in version "1.0.0"
    And the package has the ABB "A"
    When the metamodel administrator uploads the built package padded to 2000 bytes
    Then the request is answered with status 200

  @US-113 @AC1
  Scenario: File one byte above the limit
    Given the package "limit-over" in version "1.0.0"
    And the package has the ABB "A"
    When the metamodel administrator uploads the built package padded to 2001 bytes
    Then the request is answered with status 413 and the problem "package-too-large"
