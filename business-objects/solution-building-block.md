---
identifier: solution-building-block
name_de: Lösungs-Baustein (SBB)
name_en: Solution Building Block
version: 0.1.0
status: draft
maturity: initial
owner_role: Business Engineer
aliases:
  - SBB
  - Solution Building Block
  - Produkt-Baustein
references:
  - concept: concept/10-foundations/04-enterprise-continuum-trm.md
  - adr: adrs/ADR-002-continuum-repository.md
---

# Business Object: SolutionBuildingBlock (SBB)

## Definition

A `SolutionBuildingBlock` (SBB) is the concrete implementation of one or more `ArchitectureBuildingBlocks` (ABBs) by a product, an open-source component, or a self-developed solution. SBBs form the **Solutions Continuum**: from universal product categories to organization-specifically evaluated and approved products.

## Description

While an ABB describes *what* a component must deliver, an SBB describes *with what* this can be realized. SBBs are the link between the abstract Architecture Continuum and concrete repository instances:

```text
ABB "Identity Provider"
  ├── SBB "Keycloak 23.0"      (approved; community-supported)
  ├── SBB "Azure AD B2C"       (acceptable; vendor lock-in risk)
  └── SBB "LDAP standalone"    (deprecated; no MFA support)
```

The `ArchitectureEntity` "acme-keycloak-prod" is an instance of the SBB "Keycloak 23.0" (`entity.instanceOfSBBId`). Via the SBB-ABB chain, ABB conformance can also be derived.

**Governance status** controls which SBBs are usable for new projects:

| governanceStatus | Meaning | Usable for new projects? |
|---|---|---|
| `approved` | Preferred choice; recommended | yes, preferred |
| `acceptable` | Permitted with justification | yes, with restriction |
| `deprecated` | Being phased out; only in existing systems | existing only; no new implementation |
| `prohibited` | Prohibited (security, license, EOL) | no; existing systems must migrate |

## Attributes

| Attribute | Type | Optional | Default | Constraints | Description |
|---|---|---|---|---|---|
| id | UUID | required | | v4, globally unique | Primary key |
| name | string | required | | max. 255 characters | Product name (e.g. "Keycloak", "Azure API Management") |
| vendor | string | optional | null | max. 255 characters | Manufacturer or community (e.g. "Red Hat", "Microsoft", "Apache Foundation") |
| version | string | optional | null | max. 100 characters | Product version or version range (e.g. "23.x", ">= 3.2.0") |
| description | string | optional | null | max. 5000 characters; Markdown | Properties, license terms, known restrictions |
| continuumLevel | enum | required | `organization` | `[foundation, common-systems, industry, organization]` | Placement in the Solutions Continuum |
| maturityLevel | enum | required | `experimental` | `[experimental, emerging, established, industry-standard]` | Maturity level of the product |
| governanceStatus | enum | required | `acceptable` | `[approved, acceptable, deprecated, prohibited]` | Approval status for new projects |
| evaluationNotes | string | optional | null | max. 3000 characters; Markdown | Rationale for the governance status; trade-offs |
| scope | enum | required | `organization` | `[built-in, imported, organization]` | Origin, analogous to ABB |
| sourcePackage | string | optional | null | max. 255 characters; only if `scope=imported` | Source package |
| createdAt | datetime | required | | ISO 8601, UTC | Time of creation |
| createdBy | reference | required | | target: person | Creating person |

## Relationships

| Relationship | Target Object | Cardinality | Optional | Description |
|---|---|---|---|---|
| implements | [architecture-building-block](./architecture-building-block.md) | n:m | yes | ABBs whose requirements this SBB satisfies |
| instantiatedAs | [entity](./entity.md) | 1:n | yes | Concrete instances in the repository that reference this SBB (`entity.instanceOfSBBId`) |
| trmCategories | [trm-category](./trm-category.md) | n:m | yes | TRM categories under which this SBB falls: the category assigns the SBB as preferred standard, accepted alternative or deprecated option by a connection (at most once per category, us-115-trm-categories) |

## Business Rules

| Rule ID | Statement | Trigger |
|---|---|---|
| BR-01 | An SBB with `governanceStatus=prohibited` produces a blocking warning if it is to be set as `instanceOfSBBId` of a new entity | onEntityCreate, onEntityUpdate |
| BR-02 | An SBB with `governanceStatus=deprecated` produces a governance warning on new use but does not block | onEntityCreate |
| BR-03 | SBBs with `scope=imported` or `scope=built-in` are read-only | onUpdate, onDelete |
| BR-04 | An SBB SHOULD reference at least one implemented ABB; SBBs without an ABB reference are merely a product catalog entry without architectural statement (governance warning) | onCreate |

## Lifecycle

```text
acceptable → approved → deprecated → prohibited
```

Imported SBBs start as `acceptable`. The organization evaluates and sets the governance status. When a product reaches EOL or security problems occur, it is set to `deprecated` or `prohibited`; existing instances receive a notice in the UI.

## Analyses (Concept §4.5)

- **SBB diversity**: How many SBBs implement the same ABB? (standardization potential)
- **Standards drift**: Instances whose `instanceOfSBBId` points to a `deprecated` or `prohibited` SBB. Since change us-118-abb-coverage a derived read: an active entity that is the source of an active *Instance Of* connection to an active SBB whose governance status is the prohibited or the deprecated value of the continuum model (the new part `deprecatedStatus`, V69; both values differ), counted per status; readable without an override role only, in a plateau or solution scope with the planned statuses
- **TRM coverage**: Which TRM categories have approved SBBs, which do not?

## Realization

Since change us-107-continuum-building-blocks the building blocks are **entities** of the metatypes of the shipped package `oea-starter-continuum`: the attributes below are its property definitions (`description` is the entity description of at most 2000 characters; `specifications`, `evaluationNotes` are text properties), the relations are its connection types (*Refines*, *Implements*, *Instance Of*, *Conforms To*), and which types play which part is the instance setting `continuum_model` (`docs/data-model.puml`). `scope` and `sourcePackage` are realized as the origin marking of change us-108-sbb-governance-protection: the columns `source_package_id`, `source_package_version` and `source_package_name` of `entities` (V67; imported = set, otherwise own), set only by the content import (S21); BR-03 is the write protection with `IMPORTED_READ_ONLY`. The notice for entities that are an instance of a prohibited SBB ("Product in use is prohibited – migration required") and the warning of BR-04 ("SBB without ABB reference is only a product catalog entry") are derived when an entity is read and never block a write; creation time and person come from the entity history. Names are not unique per continuum level (owner decision 2026-12-10). Since change us-112-continuum-content-import the content import sets the origin: the shipped package `oea-trm` and uploaded content packages create, and for the same package ID update, building blocks, TRM categories and their connections with an external ID (`entities.external_id`, the ID of the element in the package) and the origin marking; an entity not in a newer version of the package stays unchanged; imported TRM categories start never reviewed; `continuum_package_imports` records each import.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | Business Engineer | Initial draft; based on Enterprise Continuum §4 (concept); ADR-002 |
| 0.2.0 | 2026-12-11 | Fullstack Engineer | Realized as entities of the continuum package (change us-107-continuum-building-blocks) |
| 0.3.0 | 2026-12-11 | Fullstack Engineer | Origin marking and write protection, prohibited notice and warning without ABB as derived reads (change us-108-sbb-governance-protection) |
| 0.4.0 | 2026-12-11 | Fullstack Engineer | Deprecated value of the continuum model (V69) and the standards drift as a derived read (change us-118-abb-coverage) |
