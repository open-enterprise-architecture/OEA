---
id: REQ-233
title: Import and update the shipped starter packages
type: functional
priority: must
status: realized
version: 0.1.1
created: 2026-12-31
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-02
    - UC-04
  business_objects:
    - metamodel-configuration
  business_rules: []
  stakeholders:
    - SH-03
  concept:
    - concept/40-extensibility/14-extensibility.md
  adrs:
    - ADR-002
    - ADR-005
    - ADR-049
supersedes: []
superseded_by: []
---

# REQ-233: Import and update the shipped starter packages

## Statement

The system MUST offer holders of `metamodel:write` the starter packages shipped with OEA and import or update them without a file. The packages MUST be `oea-starter-togaf-classic`, `oea-starter-bpmn`, `oea-starter-organization` and `oea-starter-continuum`, each importable alone or beside the others.

## Rationale

A new instance has no entity types. The packages give an organization a working start without enforcing a view (ADR-005).

## Context

Recorded afterwards from the specification `metamodel/starter-packages`. The content of the packages is described in REQ-060 and REQ-061 (TOGAF), REQ-076 and REQ-081 (BPMN), REQ-077 (organization) and REQ-107 to REQ-119 (continuum); packages with building blocks are REQ-112. The package `oea-starter-product-org` of ADR-005 is not shipped.

## Type-Specific Fields

### For type=functional

**Trigger**: the card "Import starter configuration" on the start page while the instance has no entity type, or the section "Starter packages" of the metamodel configuration (SCR-030)

**Input**: the chosen package

**Output / Behavior**: the list of the packages with description, content and imported version; the number of created and updated types; the conflicts

**Error cases**: without `metamodel:write` 403; an unknown package 404; a name used by the organization or another package 409

## Acceptance Criteria

**AC1** (List):

- When: an administrator opens the list
- Then: each package shows name, version, description, the numbers of types and properties, the names of its types and whether and in which version it is imported

**AC2** (Import):

- When: a package is imported
- Then: its content is read-only and names the package; the import runs completely or not at all and is audited with one batch ID

**AC3** (Beside other content):

- Given: the instance already has types
- When: another starter package is imported
- Then: the existing content is unchanged

**AC4** (Name taken):

- Given: the organization has its own type "Task"
- When: `oea-starter-bpmn` is imported
- Then: it is rejected, names "Task" and imports nothing

**AC5** (Update):

- Given: an older version is imported and used by entities and diagrams
- When: "Update to <version>" is chosen
- Then: the new types and properties are added; the IDs, entities, values and diagrams stay as they are, and properties of the organization stay by its re-import setting

**AC6** (Without permission):

- When: a person without `metamodel:write` opens the start page or the configuration
- Then: no starter packages are offered

## Verification Method

- [x] Method: test (automated)
- [x] Test setup: integration tests of the import and the updates per package; component tests of the start page and SCR-030
- [x] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-033 (rules of an import), REQ-013 (first setup)
- **Downstream effects**: REQ-076, REQ-077, REQ-081, REQ-107

## Risks of Non-Fulfillment

- A new instance cannot be used before its types are entered by hand (high)

## Trade-offs

- Types of a package are read-only; own additions are kept as separate entries (ADR-049)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-31 | Comparison with the specifications | Recorded from the specification `metamodel/starter-packages` |
| 0.1.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
