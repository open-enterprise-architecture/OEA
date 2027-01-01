---
id: REQ-112
title: Activate Embedded Continuum Packages
type: functional
priority: should
status: realized
version: 0.3.1
created: 2026-06-28
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-18
  business_objects:
    - architecture-building-block
    - solution-building-block
    - architecture-pattern
    - reference-architecture
    - trm-category
  stakeholders:
    - SH-03
  adrs:
    - adrs/ADR-002-continuum-repository.md
supersedes: []
superseded_by: []
---

# REQ-112: Activate Embedded Continuum Packages

## Statement

The system MUST offer a list of embedded continuum packages (at least: "OEA Technical Reference Model", `oea-trm`, structured after the TOGAF TRM with source and trademark named; owner decisions 2026-12-14 and 2026-12-16). Before import, each package MUST show a preview: number of ABBs, SBBs, patterns, reference architectures, and TRM categories, as well as the most important category names. Activation MUST be executable by clicking "Import" — without a file upload.

## Rationale

Manually recreating the TOGAF TRM would be prohibitively laborious for operators. Built-in packages lower the entry barrier to a single click and enable immediate productive operation with an industry-recognized standard framework.

## Acceptance Criteria

**AC1** (Package preview):

- When: the package list is opened
- Then: "OEA Technical Reference Model" is visible; its preview shows the source, the version, the numbers per kind and the first 12 main categories, and stores nothing

**AC2** (Import by click):

- When: "Import" is clicked
- Then: the import is executed atomically; an import log shows the result

**AC3** (Already imported package):

- When: a package has already been imported
- Then: the UI shows an "Already imported" badge and a note about conflict handling

**AC4** (Imported ABBs are proposals):

- When: the package is imported
- Then: its ABBs have the governance status `proposed`, and the coverage analysis does not count them as approved

**AC5** (Permission):

- When: a person without `metamodel:write` lists, previews or imports a package
- Then: the answer is 403; the library does not offer "Import package"

## Dependencies

- **Prerequisites**: REQ-111 (scope protection; imported building blocks receive `scope=built-in`)
- **Consequences**: REQ-114 (atomic import transaction also applies to built-in packages)

## Implementation Notes

- Built-in packages embedded as JSON files in the server code (no external download)
- Import log: number of imported building blocks per type + any skipped conflicts
- The starter packages of the metamodel are a different kind of package: see [REQ-233](REQ-233-starter-packages.md).

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-16 | fullstack-engineer | Realized by change us-112-continuum-content-import: the shipped package is "OEA Technical Reference Model" (`oea-trm`) with OEA's own TRM categories and generic ABBs (continuum level `foundation`, governance status `proposed`), the operations are under `/continuum/packages`, imported building blocks carry the origin of the content import instead of a `scope` field. |
| 0.2.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `continuum` added; shipped package named |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `metamodel` added |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
