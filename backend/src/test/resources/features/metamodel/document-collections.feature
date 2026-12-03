# Spec: openspec metamodel/document-collections
# Source material: requirements/user-stories/US-070 AC1 to AC3, REQ-067; owner decisions 2026-11-29

@US-070 @UC-04 @UC-09 @metamodel @document-collections
Feature: Document collections

  Metamodel administrators define documentation types as document collections with
  chapter templates and assign them to element types; OEA ships the Arc42 structure
  as a template. The documentation of an entity follows with US-071, so the tab of an
  entity is not part of these scenarios.

  Background:
    Given a repository instance for document collections with the metamodel administrator Sabine and the viewer Franz

  Scenario: Create a collection and assign it to a type (US-070 AC1)
    Given the element metatype "Application Component" exists
    When Sabine creates the collection "Arc42 Standard" with 12 chapters and assigns it to "Application Component"
    Then the collection "Arc42 Standard" is stored with version 1 and 12 chapters, is offered for "Application Component" and the audit records "metamodel.document-collection-created"

  Scenario: Import the standard Arc42 template (US-070 AC2)
    When Sabine imports the standard Arc42 template in English
    Then "Arc42 Architecture" exists with 12 chapters from "Introduction and Goals" to "Glossary", is assigned to no type and Sabine can edit it

  Scenario: German reader of an imported template
    Given Sabine imported the standard Arc42 template in English
    When Franz reads the collection "Arc42 Architecture" in German
    Then he sees "Einführung und Ziele" as the first chapter

  Scenario: Change the order of the chapters (US-070 AC3)
    Given the collection "Arc42 Standard" with the chapters "Introduction and Goals", "Constraints" and "Context and Scope"
    When Sabine moves the chapter "Constraints" before "Introduction and Goals"
    Then Franz sees the chapters "Constraints", "Introduction and Goals" and "Context and Scope" in this order

  Scenario: Reader without metamodel:write
    When Franz creates the collection "Arc42 Standard"
    Then the request is rejected with 403, no collection exists and Franz can still list the collections

  Scenario: Locked metamodel
    Given the collection "Arc42 Standard" with the chapters "Introduction and Goals", "Constraints" and "Context and Scope"
    And the instance metamodel is locked
    When Sabine moves the chapter "Constraints" before "Introduction and Goals"
    Then the request is rejected with 403 "metamodel-locked" and the chapters stay in their order

  Scenario: Archive a collection
    Given the collection "Arc42 Standard" with the chapters "Introduction and Goals", "Constraints" and "Context and Scope"
    When Sabine archives the collection "Arc42 Standard"
    Then the list without archived collections is empty, the list with them shows "Arc42 Standard" and a change of it is rejected with 409
