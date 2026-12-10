# Spec: openspec portal/portal-entity-documentation
# Source material: owner decision 2026-12-10, change us-071-portal-entity-documentation; US-071 AC5, US-072 AC5; REQ-160; UC-09

@UC-09 @portal @portal-entity-documentation
Feature: Documentation of an entity in the portal

  Readers of the web portal read the documentation of an entity read-only,
  resolve the names of mentioned entities and read the OEA diagrams embedded
  in the chapters, always in the current repository state. The solution
  revision, the visibility of values and the audit are tested in
  PortalEntityDocumentationTests and PortalEntityDiagramTests.

  Background:
    Given an instance with the starter package and catalog users logged in through the IdP
    And the portal reader and a person without role are logged in through the IdP

  Scenario: Read a document
    Given the portal documentation entity "Docs CRM System" with the document "Docs Arc42" and the chapter "Introduction" reading "Hello portal"
    When the portal reader lists the documents of "Docs CRM System"
    Then the portal document list names "Docs Arc42" and offers no collection
    When the portal reader reads the chapter "Introduction" of "Docs Arc42" of "Docs CRM System"
    Then the portal chapter has the content "Hello portal" and no version header

  Scenario: Unknown document
    Given the portal documentation entity "Docs Bare System" with the document "Docs Bare Arc42" and the chapter "Introduction" reading "Text"
    And the portal documentation entity "Docs Other System" with the document "Docs Other Arc42" and the chapter "Introduction" reading "Text"
    When the portal reader reads the document "Docs Other Arc42" of "Docs Bare System"
    Then the portal documentation request is answered with 404
    When the portal reader reads the chapter "Introduction" of "Docs Other Arc42" of "Docs Bare System"
    Then the portal documentation request is answered with 404

  Scenario: Without permission
    Given the portal documentation entity "Docs Private System" with the document "Docs Private Arc42" and the chapter "Introduction" reading "Secret"
    When the person without role lists the documents of "Docs Private System"
    Then the portal documentation request is answered with 403
    When the person without role reads the document "Docs Private Arc42" of "Docs Private System"
    Then the portal documentation request is answered with 403

  Scenario Outline: Name resolution limits
    When the portal reader resolves <count> entity IDs
    Then the portal documentation request is answered with <status>

    Examples:
      | count | status |
      | 1     | 200    |
      | 200   | 200    |
      | 0     | 400    |
      | 201   | 400    |

  Scenario: Name of a mentioned entity
    Given the portal documentation entity "Docs PostgreSQL" exists
    When the portal reader resolves the name of "Docs PostgreSQL"
    Then the portal names answer holds "Docs PostgreSQL"

  Scenario: Diagram in a chapter
    Given the portal diagram "Docs Context View" exists
    When the portal reader reads the portal diagram "Docs Context View"
    Then the portal diagram answer has the name "Docs Context View" and no version header

  Scenario Outline: Diagram not available
    When the portal reader reads the portal diagram with the ID "<id>"
    Then the portal documentation request is answered with <status>

    Examples:
      | id                                   | status |
      | 00000000-0000-4000-8000-0000000d1a99 | 404    |
      | abc                                  | 400    |

  Scenario: Diagram without permission
    Given the portal diagram "Docs Closed View" exists
    When the person without role reads the portal diagram "Docs Closed View"
    Then the portal documentation request is answered with 403
