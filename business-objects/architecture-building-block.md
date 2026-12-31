---
identifier: architecture-building-block
name_de: Architektur-Baustein (ABB)
name_en: Architecture Building Block
version: 0.1.0
status: draft
maturity: initial
owner_role: Business Engineer
aliases:
  - ABB
  - Architecture Building Block
  - Wiederverwendbarer Baustein
references:
  - concept: concept/10-foundations/04-enterprise-continuum-trm.md
  - adr: adrs/ADR-002-continuum-repository.md
---

# Business Object: ArchitectureBuildingBlock (ABB)

## Definition

An `ArchitectureBuildingBlock` (ABB) is a reusable, technology-neutral architecture specification that describes *what* a building block must deliver and *which properties* it must have — without prescribing how it is implemented. ABBs form the **Architecture Continuum**: from universal foundation building blocks to organization-specific specifications.

## Description

ABBs sit at a higher level of abstraction than concrete `ArchitectureEntity` instances. The relationship chain is:

```text
ABB „Identity Provider"          ← specification: what must it be able to do?
  └── SBB „Keycloak 23.0"        ← concrete implementation (implements ABB)
        └── Entity „acme-iam"    ← production instance (instanceOf SBB, conformsTo ABB)
```

**Continuum hierarchy** (from generic to specific):

| Level | Meaning | Example |
|---|---|---|
| `foundation` | Universal, defined on the framework side (e.g. TOGAF TRM) | "Security Service", "Data Exchange Service" |
| `common-systems` | Reusable across industries | "Identity Provider", "API Gateway" |
| `industry` | Industry-specific (e.g. banking, telecommunications) | "Core Banking System", "BSS/OSS" |
| `organization` | Organization-specific; can be promoted back into the continuum | "Acme Central IAM Service" |

Foundation and common-systems ABBs are typically imported from continuum packages (ADR-002: `scope=imported`); organization-specific ABBs are created in-house (`scope=organization`).

ABBs can refine each other: a specialized ABB `MFA-capable Identity Provider` refines the more generic `Identity Provider`. This creates a refinement hierarchy within the Architecture Continuum: an ABB refines any number of ABBs (owner decision 2026-12-11), so the hierarchy is a directed acyclic graph, not a tree.

## Attributes

| Attribute | Type | Optional | Default | Constraints | Description |
|---|---|---|---|---|---|
| id | UUID | required | | v4, globally unique | Primary key |
| name | string | required | | max. 255 characters; not unique (owner decision 2026-12-10) | Readable name (e.g. "Identity Provider") |
| description | string | optional | null | max. 5000 characters; Markdown | Purpose and business positioning |
| continuumLevel | enum | required | `organization` | `[foundation, common-systems, industry, organization]` | Placement in the Architecture Continuum |
| industry | string | optional | null | max. 100 characters; only relevant if `continuumLevel=industry` | Industry (e.g. "Banking", "Telecommunications", "TM Forum") |
| maturityLevel | enum | required | `experimental` | `[experimental, emerging, established, industry-standard]` | Maturity level of the building block |
| governanceStatus | enum | required | `proposed` | `[proposed, approved, deprecated]` | Approval status in the organization |
| specifications | string | optional | null | max. 10000 characters; Markdown | Requirements and constraints that implementations (SBBs) must satisfy |
| scope | enum | required | `organization` | `[built-in, imported, organization]` | Origin: `built-in` = OEA standard; `imported` = from continuum package; `organization` = created in-house |
| sourcePackage | string | optional | null | max. 255 characters; only if `scope=imported` | Source package (e.g. "TOGAF 10 TRM", "TM Forum Frameworx 23.0") |
| createdAt | datetime | required | | ISO 8601, UTC | Time of creation |
| createdBy | reference | required | | target: person | Creating person |

## Relationships

| Relationship | Target Object | Cardinality | Optional | Description |
|---|---|---|---|---|
| refines | [architecture-building-block](./architecture-building-block.md) | n:0..n | yes | This ABB refines a more generic ABB (refinement hierarchy in the continuum) |
| refinedBy | [architecture-building-block](./architecture-building-block.md) | 1:n | yes | Specializations of this ABB |
| implementedBy | [solution-building-block](./solution-building-block.md) | 1:n | yes | Concrete products / components that implement this ABB |
| usedIn | [reference-architecture](./reference-architecture.md) | n:m | yes | Reference architectures in which this ABB occurs |
| conformingEntities | [entity](./entity.md) | 1:n | yes | Instances explicitly declared conformant to this ABB (via `entity.conformsToABBId`) |

## Business Rules

| Rule ID | Statement | Trigger |
|---|---|---|
| BR-01 | ABBs with `scope=imported` or `scope=built-in` are read-only; editing and deletion are blocked | onUpdate, onDelete |
| BR-02 | The `industry` field MUST be set if `continuumLevel=industry` | onCreate, onUpdate |
| BR-03 | An ABB must not refine itself — no direct or indirect cycle in the `refines` graph | onCreate, onUpdate |
| BR-04 | ABBs with `governanceStatus=deprecated` are selectable but produce a warning on new use | onUse |
| BR-05 | ABBs with `continuumLevel=foundation` or `common-systems` SHOULD originate from continuum packages (`scope=imported`); manual creation produces a governance warning | onCreate |

## Lifecycle

```text
proposed → approved → deprecated
```

- `imported` ABBs start directly as `approved` (validated by the package)
- `organization` ABBs go through `proposed → approved`
- `deprecated` ABBs cannot be deleted as long as entities reference them

## Analyses (Concept §4.5)

- **ABB coverage gap**: since change us-118-abb-coverage an approved ABB (architecture governance status = the approved value) is **covered** when an active entity conforms to it directly (*Conforms To*) or is an instance (*Instance Of*) of an active SBB that implements it (*Implements*); otherwise it is a gap in architecture delivery. Derived read, nothing is stored: the conforming entities, the entities via SBB (each entity once per count), the implementing SBBs and `covered`. Refinement does not pass coverage on, the status of the SBB does not matter, subtypes of the connection types count, deleted entities and connections never count. The **gap rate** is the approved ABBs without coverage divided by the approved ABBs in percent, one decimal, half up. In the scope of a plateau or solution the content of the scope applies (what its solutions retire is absent) with the planned governance statuses
- **Refinement tree**: hierarchy from `foundation` → `organization` as tree view
- **Conformance check**: entities without `conformsToABBId` even though a matching ABB exists

## Realization

Since change us-107-continuum-building-blocks the building blocks are **entities** of the metatypes of the shipped package `oea-starter-continuum`: the attributes below are its property definitions (`description` is the entity description of at most 2000 characters; `specifications`, `evaluationNotes` are text properties), the relations are its connection types (*Refines*, *Implements*, *Instance Of*, *Conforms To*), and which types play which part is the instance setting `continuum_model` (`docs/data-model.puml`). `scope` and `sourcePackage` are realized as the origin marking of change us-108-sbb-governance-protection: the columns `source_package_id`, `source_package_version` and `source_package_name` of `entities` (imported = set, otherwise own; OEA ships no built-in building blocks), set only by the content import (S21); BR-01 is the write protection with `IMPORTED_READ_ONLY` (the values of organization-own properties and the documentation stay writable, ADR-049); creation time and person come from the entity history. Names are not unique per continuum level (owner decision 2026-12-10). Since change us-112-continuum-content-import the content import sets the origin: the shipped package `oea-trm` and uploaded content packages create, and for the same package ID update, building blocks, TRM categories and their connections with an external ID (`entities.external_id`, the ID of the element in the package) and the origin marking; an entity not in a newer version of the package stays unchanged; imported TRM categories start never reviewed; `continuum_package_imports` records each import.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | Business Engineer | Initial draft; based on Enterprise Continuum §4 (concept); ADR-002 (scope-based) |
| 0.2.0 | 2026-12-11 | Fullstack Engineer | Realized as entities of the continuum package (change us-107-continuum-building-blocks) |
| 0.3.0 | 2026-12-11 | Fullstack Engineer | `refines` n:0..n, acyclic graph; origin marking and write protection (change us-108-sbb-governance-protection) |
| 0.4.0 | 2026-12-11 | Fullstack Engineer | Coverage and gap rate as derived reads (change us-118-abb-coverage) |
| 0.5.0 | 2026-12-16 | Fullstack Engineer | Content import sets and moves the origin (us-112-continuum-content-import) |
