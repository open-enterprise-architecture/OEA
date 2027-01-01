---
id: REQ-232
title: Maintain architecture layers
type: functional
priority: should
status: realized
version: 0.1.1
created: 2026-12-31
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-04
  business_objects:
    - metamodel-configuration
  business_rules: []
  stakeholders:
    - SH-03
    - SH-07
  concept:
    - concept/40-extensibility/14-extensibility.md
  adrs:
    - ADR-017
    - ADR-049
supersedes: []
superseded_by: []
---

# REQ-232: Maintain architecture layers

## Statement

The system MUST let holders of `metamodel:write` create, rename, order and delete the architecture layers of the instance and assign each entity type at most one of them. A metamodel package MAY bring layers.

## Rationale

ADR-017 leaves the layers to the organization. Charts group by layer (REQ-053), so the layers must be maintained in the metamodel.

## Context

Recorded afterwards from the specification `metamodel/architecture-layers` (owner decision of 2026-11-18), which had no requirement of its own.

## Type-Specific Fields

### For type=functional

**Trigger**: the section "Architecture layers" of the metamodel configuration (SCR-030), or the import of a package

**Input**: the name of a layer; its position; the layer of an entity type

**Output / Behavior**: the layers in their order for readers with `entity:read` or `metamodel:write`; their names in the language of the reader (REQ-152)

**Error cases**: a taken name 409; a layer still assigned 409 with the number of types; an imported layer 409; an unknown layer 422; a locked metamodel 403

## Acceptance Criteria

**AC1** (Limits):

- When: names of 100 and 101 characters or only blanks are saved, and a 20th and a 21st layer are created
- Then: 100 characters and the 20th layer are accepted, the others are rejected

**AC2** (Unique name):

- Given: the layer "Business"
- When: "business" is created
- Then: it is rejected with 409

**AC3** (In use):

- Given: "Application" is the layer of two entity types
- When: it is deleted
- Then: this is rejected with the number 2

**AC4** (Order):

- When: "Data" is moved before "Application"
- Then: every reader sees this order

**AC5** (Layers of a package):

- When: the TOGAF starter package is imported
- Then: Business, Data, Application and Technology exist read-only, and its types are assigned; a name the organization uses already is a conflict and rejects the import

**AC6** (Re-import):

- Given: a new version of a package no longer has one of its layers
- When: it is imported
- Then: the layer is removed and its types have none; layers of the organization stay

## Verification Method

- [x] Method: test (automated)
- [x] Test setup: integration tests of the metamodel operations and the package import; component tests of SCR-030
- [x] Pass criterion: all acceptance criteria green
- [x] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-032 (entity types), REQ-035 (lock mode)
- **Downstream effects**: REQ-053 (group by layer)

## Risks of Non-Fulfillment

- Charts per layer show only the group "(none)" (medium)

## Trade-offs

- The system gives the layers no meaning of its own, so it offers no checks across layers (ADR-017)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-12-31 | Comparison with the specifications | Recorded from the specification `metamodel/architecture-layers` |
| 0.1.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
