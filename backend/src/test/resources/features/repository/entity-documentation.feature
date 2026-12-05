# Spec: openspec repository/entity-documentation (us-071-entity-documentation)
# Source material: requirements/user-stories/US-071 AC1 to AC4 (AC5, the portal, is not part of this change),
# US-129 AC1 to AC3, US-130 AC1 to AC4 (on the API level), REQ-069, REQ-132, REQ-133; owner decisions 2026-11-29 and 2026-12-05
# The scenarios share one instance of their own and every scenario starts from an empty repository. The limits, the
# versions, the read-only cases and the audit are covered by the integration tests EntityDocumentationTests.

@US-071 @US-129 @US-130 @UC-09 @entity-documentation
Feature: Documentation of an entity

  Solution architects document an entity in a collection such as Arc42: the templates seed the chapters, every chapter
  is free to be renamed, moved, nested and deleted, and the progress shows how much is written.

  Background:
    Given an instance of its own for the entity documentation with the Arc42 collection assigned to "Application Component"
    And the documented entity "CRM" of the type "Application Component"

  Scenario: Offered collection (US-071 AC1)
    When the architect opens the documentation of "CRM"
    Then "Arc42 Architecture" is offered with 12 templates and the entity has no document

  Scenario: Start a document in German (US-071 AC1)
    When the architect starts the documentation of "CRM" in German
    Then the document has 12 root chapters from "Einführung und Ziele" to "Glossar" with empty content and the audit records "documentation.document-started"

  Scenario: Reader without entity:write (US-071 AC1)
    When the viewer starts the documentation of "CRM"
    Then the request is rejected with 403 and the entity has no document
    And the viewer can read the documentation list of "CRM"

  Scenario: Write and edit a chapter (US-071 AC2 AC3)
    Given the documentation of "CRM" is started
    When the architect writes "We document CRM." into the chapter "Introduction and Goals"
    Then the chapter "Introduction and Goals" counts as written and has version 2
    When the architect writes "We document CRM in detail." into the chapter "Introduction and Goals"
    Then the chapter "Introduction and Goals" holds "We document CRM in detail." and has 3 versions

  Scenario: Progress (US-071 AC4)
    Given the documentation of "CRM" is started
    When the architect writes content into 3 chapters
    Then the progress reads 3 of 12 written and the other 9 chapters are open

  Scenario: New chapter (US-129 AC1)
    Given the documentation of "CRM" is started
    When the architect adds the chapter "Risks"
    Then "Risks" is the last root chapter at position 12 with empty content

  Scenario: Alias taken (US-129 AC2)
    Given the documentation of "CRM" is started
    And the chapter "Constraints" has the alias "limits"
    When the architect gives the chapter "Glossary" the alias "limits"
    Then the request is rejected with 409 naming "alias" and the chapter "Glossary" has no alias

  Scenario: Chapter navigation (US-129 AC3)
    Given the documentation of "CRM" is started
    When the architect reads the documentation of "CRM"
    Then the chapters are listed by position from "Introduction and Goals" to "Glossary"

  Scenario: Create a subchapter (US-130 AC1)
    Given the documentation of "CRM" is started
    When the architect adds the chapter "Whitebox Overall System" under "Building Block View"
    Then "Whitebox Overall System" is a child of "Building Block View" and follows it in the tree

  Scenario: Move a chapter (US-130 AC2)
    Given the documentation of "CRM" is started
    When the architect moves the chapter "Glossary" under "Quality Requirements"
    Then "Glossary" is the last child of "Quality Requirements" and the tree shows it at once

  Scenario: Depth limit (US-130 AC3)
    Given the documentation of "CRM" is started
    And a chain of subchapters down to level 5 under "Constraints"
    When the architect adds a subchapter under the chapter at level 5
    Then the request is rejected with 422 naming "parentId" and no chapter is added

  Scenario: Cycle
    Given the documentation of "CRM" is started
    And the chapter "Whitebox Overall System" under "Building Block View"
    When the architect moves the chapter "Building Block View" under "Whitebox Overall System"
    Then the request is rejected with 422 naming "parentId" and the tree is unchanged

  Scenario: Delete with subchapters (US-130 AC4)
    Given the documentation of "CRM" is started
    And the chapter "Whitebox Overall System" under "Building Block View"
    And the chapter "Level 3" under "Whitebox Overall System"
    When the architect deletes the chapter "Building Block View"
    Then the chapter and its 2 subchapters are gone and the audit records "documentation.chapter-deleted" naming 2 subchapters

  Scenario: Collection with documentation cannot be deleted
    Given the documentation of "CRM" is started
    When the metamodel administrator deletes the collection "Arc42 Architecture"
    Then the request is rejected with 422 naming "documentedEntityCount" and the collection stays
