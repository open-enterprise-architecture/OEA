# US-108: Manage SBBs with Governance Status

**ID**: US-108
**Story Points**: 5
**Status**: done
**Sprint**: S20

## Story

As Kurt – Lead Enterprise Architect, I want to create and manage `SolutionBuildingBlock` entries with governance status, so that I can enforce technology standards and automatically flag prohibited products in the landscape.

## Reference

**Use Case**: [UC-17](../use-cases/UC-17-manage-continuum-building-blocks.md)
**Persona**: Kurt – Lead Enterprise Architect (SH-03)
**Requirements**: [REQ-108](../req/REQ-108-manage-sbb-governance.md)

## Acceptance Criteria

**AC1** (Create SBB):

- When: I create an SBB with `governanceStatus=approved` and `implements=[ABB-UUID]`
- Then: the system saves it with HTTP 201

**AC2** (Prohibited warning):

- When: I set an SBB to `governanceStatus=prohibited`
- Then: all entities connected to it by "Instance Of" show the note "Product in use is prohibited – migration required"

**AC3** (Warning without ABB reference):

- When: I create an SBB without `implements` ABBs
- Then: the system shows the governance warning "SBB without ABB reference is only a product catalog entry"; saving is not blocked

**AC4** (Where the notes appear):

- When: an entity uses a prohibited product, or an SBB has no ABB
- Then: I see the first note in the entity details, the portal and the catalogs, the second in the form, the details and on the card; no diagram shape shows them

## Definition of Done

- [x] AC1–AC4 fulfilled (AC1 by `us-107-continuum-building-blocks`, AC2 and AC3 by `us-108-sbb-governance-protection`)
- [x] Tests present
- [ ] Code review; linter green; entered in trace matrix
