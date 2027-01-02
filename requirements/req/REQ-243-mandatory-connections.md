---
id: REQ-243
title: Mandatory connections
type: functional
priority: must
status: realized
version: 0.2.0
created: 2027-01-02
last_updated: 2027-01-02
author: requirements-engineer
references:
  use_cases:
    - UC-04
    - UC-06
    - UC-22
  business_objects:
    - metamodel-configuration
    - entity
  business_rules: []
  stakeholders:
    - SH-03
    - SH-07
  concept:
    - concept/40-extensibility/14-extensibility.md
  adrs: []
supersedes: []
superseded_by: []
---

# REQ-243: Mandatory connections

## Statement

The system MUST let authorized persons define for an entity type that its entities need at least one connection of a given connection type, and MUST treat a missing mandatory connection like a missing mandatory property.

## Rationale

Some information is not a value but a relation, for example the domain of an application. Without a rule such gaps are found only in an evaluation.

## Context

The business object [metamodel-configuration](../../business-objects/metamodel-configuration.md) describes the rule as `MandatoryConnectionConstraint`. Architecture domains need no concept of their own: they are entities of a metatype, connected by a connection type (owner decision 2027-01-02).

## Type-Specific Fields

### For type=functional

**Trigger**: an entity or a connection is written, or a rule changes

**Input**: entity type, connection type, direction, optionally the type at the other end

**Output / Behavior**:

- A rule applies to the subtypes of its entity type; a subtype of the connection type and of the type at the other end fulfils it
- Entities without the connection when the rule is created stay and are marked as incomplete
- Entity and connections can be written together, in one batch or in one step of the interface
- A connection that is removed and replaced in the same step leaves no gap
- An entity created on the canvas, by a content package, a restore or a go-live may be incomplete, as with mandatory properties; it is marked
- An entity type has at most 20 rules of its own; the same rule occurs once in a chain of base types
- A change of the metamodel that would make a rule impossible to fulfil is rejected, as is the deletion of a type that a rule names
- The metamodel file carries the rules; an import adds rules and deletes none

**Error cases**: entity written without the connection → `MANDATORY_CONNECTION_MISSING`; last fulfilling connection deleted → rejected; rule that the connection type does not allow → rejected

## Acceptance Criteria

**AC1** (Both sides of the limit):

- When: an entity is written with one fulfilling connection, or with none
- Then: the first is accepted, the second rejected, and nothing is written

**AC2** (Existing entities):

- When: a rule is created
- Then: no entity changes; those without the connection are marked as incomplete

**AC3** (Delete):

- When: one of two fulfilling connections is deleted, and then the other
- Then: the first deletion is accepted, the second rejected

**AC4** (Packages):

- When: the metamodel is exported and imported into another instance
- Then: the rules apply there

## Verification Method

Automated tests of the API and of the metamodel page

## Traceability

- User Stories: [US-189](../user-stories/US-189-mandatory-connections.md) (all), [US-069](../user-stories/US-069-capture-entity-in-catalog.md) (capture)
- Related: [REQ-149](REQ-149-property-validation-necessity.md), [REQ-066](REQ-066-entity-creation-workflow.md)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2027-01-02 | Change us-141-batch-dry-run | Initial version (owner decisions 2027-01-02) |
| 0.2.0 | 2027-01-02 | Change us-189-mandatory-connections | Implemented; replacement in one step, incomplete creation, limit of 20 rules, protection of the rules and the metamodel file added |
