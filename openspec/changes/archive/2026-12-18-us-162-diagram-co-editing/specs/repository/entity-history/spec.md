## ADDED Requirements

### Requirement: Diagram session groups in the history

Each version of the history SHALL name its diagram session group: none for a version not written through a diagram session, else the group of its version per author with the number of entity versions in the group, independent of filters and paging, and the diagram. The data and the restore of single versions SHALL stay unchanged.

Trace: US-162 AC6, REQ-199 AC6, ADR-047 version granularity, owner decision 2026-12-17, design D7

#### Scenario: Versions of one window

- **WHEN** Kurt changes "Status" and then "Owner" of "ERP" in the diagram "Order to Cash" within one minute, and the history of "ERP" is read
- **THEN** both versions name the same group with 2 versions and the diagram "Order to Cash"

#### Scenario: Separate windows

- **WHEN** Kurt changes "Status" of "ERP" in the diagram, pauses for 2 minutes and changes "Owner"
- **THEN** the two versions name two different groups

#### Scenario: Version outside a session

- **WHEN** "ERP" is changed through the entity form or the batch API
- **THEN** its version names no group

#### Scenario: Count independent of paging

- **GIVEN** a group of 3 versions of "ERP"
- **WHEN** the history is read with a page size of 2
- **THEN** the versions on both pages name the group with 3 versions

### Requirement: Grouped entries on the page "Change history"

The page "Change history" (SCR-026) SHALL show consecutive listed versions of one group as one entry with author, time span, the changed fields, "N versions" and "Changed in diagram <name>", expandable to the single versions; restore, partial restore and "Compare" SHALL be offered on the single versions only.

Trace: US-162 AC6, SCR-026, SCR-027, SCR-029, owner decision 2026-12-17, design D7

#### Scenario: Two versions grouped

- **WHEN** Anna opens the history of "ERP" with a group of 2 versions by Kurt
- **THEN** she sees one entry "2 versions" by Kurt with "Changed in diagram Order to Cash", and expanding it shows both versions

#### Scenario: One version

- **WHEN** a group has 1 version
- **THEN** it is shown as a single version with "Changed in diagram Order to Cash" and without "1 versions"

#### Scenario: Group across a page

- **GIVEN** a group of 51 versions and a page size of 50
- **WHEN** Anna chooses "Load more"
- **THEN** the 51st version joins the same entry, which shows "51 versions"

#### Scenario: Restore a single version

- **WHEN** Anna expands a group and chooses "Restore this version" on its first version
- **THEN** the restore dialog (SCR-027) opens for that version, and the group entry itself offers no restore
