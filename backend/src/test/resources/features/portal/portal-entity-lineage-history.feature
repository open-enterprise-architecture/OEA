# Spec: openspec portal/portal-entity-lineage-history
# Source material: owner decision 2026-12-10, change us-071-portal-entity-lineage-history; US-098, US-099, US-065; REQ-098, REQ-099, REQ-062, REQ-160; UC-14, UC-08

@UC-14 @UC-08 @portal @portal-entity-lineage-history
Feature: History and lineage of an entity in the portal

  Readers of the web portal read the change history, the versions and the data
  lineage of an entity of the current repository state, read-only. The open
  issues, the restricted fields, the override audit and the work area are
  tested in PortalEntityHistoryTests and PortalEntityLineageTests.

  Background:
    Given an instance with the starter package and catalog users logged in through the IdP
    And the portal reader and a person without role are logged in through the IdP

  @US-098
  Scenario: Read the history
    Given the portal history entity "History CRM System" with 3 versions by Kurt and Michael
    When the portal reader reads the portal history of "History CRM System"
    Then the portal history lists the versions 3, 2 and 1 and the actors Kurt and Michael

  @US-098
  Scenario Outline: Page size boundaries
    Given the portal history entity "History Paged System <size>" with 3 versions by Kurt and Michael
    When the portal reader reads the portal history of "History Paged System <size>" with the page size <size>
    Then the portal history request is answered with <status>

    Examples:
      | size | status |
      | 1    | 200    |
      | 200  | 200    |
      | 0    | 400    |
      | 201  | 400    |

  @US-098
  Scenario Outline: Period boundaries
    Given the portal history entity "History Period System <from>" with 3 versions by Kurt and Michael
    When the portal reader reads the portal history of "History Period System <from>" from "<from>" to "<to>"
    Then the portal history request is answered with <status>

    Examples:
      | from                 | to                   | status |
      | 2026-11-02T10:00:00Z | 2026-11-02T10:00:00Z | 200    |
      | 2026-11-02T10:00:01Z | 2026-11-02T10:00:00Z | 400    |

  @US-099
  Scenario Outline: Version boundaries
    Given the portal history entity "History Version System <version>" with 3 versions by Kurt and Michael
    When the portal reader reads the version <version> of "History Version System <version>"
    Then the portal history request is answered with <status>

    Examples:
      | version | status |
      | 1       | 200    |
      | 3       | 200    |
      | 4       | 404    |
      | 0       | 400    |

  @US-099
  Scenario Outline: Compare boundaries
    Given the portal history entity "History Compare System <from><to>" with 3 versions by Kurt and Michael
    When the portal reader compares the versions <from> and <to> of "History Compare System <from><to>"
    Then the portal history request is answered with <status>

    Examples:
      | from | to | status |
      | 1    | 3  | 200    |
      | 2    | 3  | 200    |
      | 3    | 3  | 400    |
      | 0    | 3  | 400    |
      | 1    | 4  | 404    |

  @US-099
  Scenario: Diff of a version
    Given the portal history entity "History Diff System" with 3 versions by Kurt and Michael
    When the portal reader compares the versions 1 and 2 of "History Diff System"
    Then the portal diff lists the field "description" from nothing to "Core CRM"

  Scenario: Deleted entity
    Given the portal history entity "History Gone System" with 3 versions by Kurt and Michael
    And the portal history entity "History Gone System" is deleted
    When the portal reader reads the portal history of "History Gone System"
    Then the portal history request is answered with 404
    When the enterprise architect reads the portal history of "History Gone System"
    Then the portal history request is answered with 404

  Scenario: Without permission
    Given the portal history entity "History Private System" with 3 versions by Kurt and Michael
    When the person without role reads the portal history of "History Private System"
    Then the portal history request is answered with 403

  @US-065 @REQ-062
  Scenario: Downstream lineage
    Given the portal lineage of "Lineage SAP ERP" to "Lineage DWH" to "Lineage BI Tool" carrying "Lineage Customer Master"
    When the portal reader queries the lineage of "Lineage SAP ERP" downstream
    Then the portal lineage has the nodes "Lineage DWH" at depth 1 and "Lineage BI Tool" at depth 2

  @US-065
  Scenario Outline: Depth boundaries
    Given the portal lineage of "Lineage A <depth>" to "Lineage B <depth>" to "Lineage C <depth>" carrying "Lineage Data <depth>"
    When the portal reader queries the lineage of "Lineage A <depth>" with the depth <depth>
    Then the portal history request is answered with <status>

    Examples:
      | depth | status |
      | 1     | 200    |
      | 100   | 200    |
      | 0     | 400    |
      | 101   | 400    |

  @US-065
  Scenario: Lineage of a connection
    Given the portal lineage of "Lineage X" to "Lineage Y" to "Lineage Z" carrying "Lineage Data XYZ"
    When the portal reader queries the lineage of the first flow of "Lineage X"
    Then the portal history request is answered with 422
    And the portal history problem names the field "id"

  @US-065
  Scenario: Lineage without permission
    Given the portal lineage of "Lineage P" to "Lineage Q" to "Lineage R" carrying "Lineage Data PQR"
    When the person without role queries the lineage of "Lineage P" downstream
    Then the portal history request is answered with 403
