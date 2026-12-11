---
identifier: plateau
name_de: Plateau
name_en: Architecture Plateau
version: 0.4.0
status: draft
maturity: initial
owner_role: Business Engineer
aliases:
  - Architektur-Plateau
  - Architektur-Zustand
  - Baseline
  - Target Architecture
related_capabilities: []
references:
  - concept: concept/20-entities/06-core-entity-types.md
  - concept: concept/40-extensibility/15-schema-evolution.md
---

# Business Object: Plateau

## Definition

A `Plateau` is a relatively stable, named state of the enterprise architecture of an OEA instance at a specific point in time or period. It describes which entities and relationships exist in this state, and whether they are active or out of service.

## Description

The plateau concept originates from TOGAF and ArchiMate and forms the basis for time-structured EA work. At any point in time, an OEA instance has exactly one **baseline plateau** (the current production state) and any number of **target or transition plateaus** (planned states).

**Plateau types**:

| Status | Meaning | Editability |
|---|---|---|
| `baseline` | Current production state (AS-IS); the only active baseline plateau | Only via a controlled process; usually locked |
| `target` | Desired target state (TO-BE); may not yet be productive | Editable by solution architects |
| `transition` | Intermediate state on the way from baseline to target | Editable by solution architects |
| `realized` | Former target state that has become productive; the new baseline replaces the old baseline | Archived, read-only |

**Relationship to solutions**: Plateaus are stable states. [Solutions](./solution.md) are the work units that change entities *from one plateau to another*. A solution architect works in a solution that is assigned to a target plateau.

**Effective content of a plateau**: The set of all entities that are `active` or `retiring` in this plateau state. Entities from the baseline plateau are inherited into target plateaus (they exist there until they are explicitly changed or `retired` by a solution).

**Basis of a plateau** (US-155, owner decision 2026-11-17): a target or transition plateau is based either on the current catalog (`catalog`) or on the content of its predecessor (`predecessor`). The content of a plateau is its basis with the deltas of the active solutions that target it; the content of the baseline is the catalog. The solutions of a plateau see its basis as their baseline. The basis is chosen at creation and can be changed until the plateau is realized.

**Plateau mode** (owner decision 2026-11-17): there is no instance setting; creating the first baseline turns plateau mode on, and solutions without plateaus keep working as in project mode.

## Attributes

| Attribute | Type | Optional | Default | Constraints | Description |
|---|---|---|---|---|---|
| id | string | required | | UUID v4, globally unique | Internal primary key |
| name | string | required | | max. 255 characters; unique within the instance | Readable name (e.g. "Baseline 2026-Q1", "Target Cloud Migration 2027") |
| description | string | optional | | max. 2000 characters | Purpose and scope of the plateau |
| status | enum | required | | `[baseline, transition, target, realized]` | Type of the plateau |
| validFrom | date | optional | | ISO 8601 | Valid from (for baseline: date of the last go-live; for target: planned go-live) |
| validTo | date | optional | | ISO 8601; only if status=realized or superseded baseline | Valid until |
| basis | enum | optional | | `[catalog, predecessor]`; required for `target` and `transition`, absent for `baseline` | What the solutions of the plateau build on (US-155) |
| createdAt | datetime | required | | ISO 8601, UTC | Time of creation |
| createdBy | reference | required | | target: person | Creating person |
| blueprint | reference | optional | null | an active [reference-architecture](./reference-architecture.md) that was approved when chosen (V68, `blueprint_entity_id`); set, changed and cleared until the plateau is realized, kept by the go-live; the state `approved`, `not-approved`, `unknown` or `deleted` is derived when read | The blueprint the plateau instantiates; only the link is stored, the plateau shows the ABBs and patterns of the reference architecture as its target (change us-109-patterns-reference-architectures) |
| version | integer | required | 1 | >= 1; raised by every change by one (ADR-052) | Version for optimistic locking: the `If-Match` of every write, also the `ETag` (V60); a go-live also raises the realized baseline and the plateaus that follow |

## Relationships

| Relationship | Target Object | Cardinality | Optional | Description |
|---|---|---|---|---|
| isTargetOf | [solution](./solution.md) | 1:0..n | yes | Solutions that work toward this plateau |
| succeeds | Plateau | 0..1:1 | yes | Predecessor plateau (for transition/target: the baseline from which work proceeds) |
| instantiates | [reference-architecture](./reference-architecture.md) | 0..1:n | yes | The blueprint of the plateau (attribute `blueprint`) |

## Business Rules

| Rule ID | Statement | Trigger | Compliance Reference |
|---|---|---|---|
| BR-01 | An OEA instance has exactly one plateau with `status=baseline` at any point in time | onStatusChange | – |
| BR-02 | A plateau with `status=baseline` can only be set to `status=realized` through a controlled go-live process; at the same time an existing target or transition plateau becomes the new baseline. Only the plateau that succeeds the baseline goes live, together with its active solutions, in one transaction; it loses its predecessor and basis, and the plateaus that succeeded the old baseline succeed it (US-157; owner decisions 2026-11-17) | onStatusChange | – |
| BR-03 | A plateau with `status=realized` is read-only; no entity changes possible | onUpdate | – |
| BR-04 | A `target` or `transition` plateau has a predecessor that is not realized; the chain of predecessors has no cycle; the predecessor does not change while a solution targets the plateau (US-084; change us-084-plateaus) | onCreate, onUpdate | – |
| BR-05 | The status is set at creation (`baseline`, `target` or `transition`) and changed only by the plateau go-live; creating and editing plateaus needs `plateau:write` (owner decision 2026-11-17) | onCreate, onUpdate | – |

## Lifecycle

```text
target / transition → realized → (becomes the new baseline)
                                  old baseline → realized
```

The transition `target → realized` corresponds to go-live: the planned architecture becomes the new reality.

## Delimitation

- **NOT** a [Solution](./solution.md): A plateau is the stable state; a solution is the change process between two plateaus.
- **NOT** a time series of individual entities: Bitemporality (validity time vs. recording time) is an open question (§23 Open Issues, item 3); the plateau concept abstracts from it.

## Usage in Use Cases

- Future: UC for plateau management (create, go-live process)
- [UC-04](../requirements/use-cases/UC-04-configure-metamodel.md) (metamodel is instance-wide; plateau-specific extensions run via solutions)

## Notes

TOGAF reference: "Plateau" in the migration layer (TOGAF 10, Part IV). ArchiMate 3.x: `Plateau` element in the motivation and migration layer. The open questions on bitemporality (§23 items 3–6) will further refine the plateau mechanism.

## Coverage of the target ABBs

Since change us-118-abb-coverage the target of a plateau (the ABBs of its blueprint) carries a derived coverage per ABB, nothing stored: an ABB is covered when an active entity of the content of the plateau conforms to it or is an instance of an SBB that implements it, whatever the status of the ABB. The content of a plateau is its basis (the catalog, or its predecessor plateaus) with the deltas of the active solutions that target it: an entity or connection that such a solution retires is absent, so an ABB can be a gap in the plateau and covered in the repository. A realized plateau has no coverage, because its content is not stored.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-25 | Business Engineer | Initial draft |
| 0.2.0 | 2026-11-17 | Change us-084-plateaus | Attribute `basis`; plateau mode starts with the first baseline; BR-04 predecessor chain, BR-05 status and permission (V37) |
| 0.3.0 | 2026-11-17 | Change us-086-plateau-go-live | BR-02: the go-live of the next plateau with its solutions; `retired` is the soft deletion of the entity (V38) |
| 0.4.0 | 2026-12-06 | Change api-2-if-match-shared-resources | Attribute `version` (V60, ADR-052) |
| 0.5.0 | 2026-12-11 | Change us-109-patterns-reference-architectures | Attribute `blueprint`, relation `instantiates` (V68) |
| 0.6.0 | 2026-12-11 | Change us-118-abb-coverage | Coverage of the target ABBs as a derived read (D8) |
