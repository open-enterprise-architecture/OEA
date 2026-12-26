# US-111: Protect Imported Continuum Building Blocks from Changes

**ID**: US-111
**Story Points**: 2
**Status**: done
**Sprint**: S20
**Implementation**: OpenSpec changes `us-108-sbb-governance-protection` (AC1, AC2) and `us-115-trm-categories` (AC3)

## Story

As Kurt – Lead Enterprise Architect, I want imported and built-in continuum building blocks to be non-editable and non-deletable, so that the integrity of the originating frameworks and traceability to package updates are preserved.

## Reference

**Use Case**: [UC-17](../use-cases/UC-17-manage-continuum-building-blocks.md)
**Persona**: Kurt – Lead Enterprise Architect (SH-03)
**Requirements**: [REQ-111](../req/REQ-111-continuum-scope-protection.md)

## Acceptance Criteria

**AC1** (API write protection):

- When: a write that changes the name, the description or a package property value of an imported building block, or deletes, restores, re-parents or retires it, is issued on any write path
- Then: the system responds with HTTP 422 `IMPORTED_READ_ONLY`; the values of organization-own properties stay writable (ADR-049, owner decision 2026-12-11)

**AC2** (UI write protection and badge):

- When: I open an imported building block in the UI
- Then: a badge "Imported – TOGAF 10 TRM" is visible; delete, parent change and rename are not offered, and editing is limited to the values of organization-own properties (owner decision 2026-12-11)

**AC3** (SBB assignments editable):

- When: I open a TRM category with `scope=imported`
- Then: I can edit SBB assignments; name and parent category are locked

## Status Note

AC1 and AC2 are realized by change `us-108-sbb-governance-protection` (S20): the origin marking, the write protection and the badge are built now and filled by the content import of S21, which also realizes AC3 (TRM categories). AC3 is realized by change `us-115-trm-categories` (S21): the evaluation criteria and the review date of an imported category and its SBB assignments stay writable; name, description, parent and deletion are `422 IMPORTED_READ_ONLY`.

## Definition of Done

- [ ] AC1–AC3 fulfilled
- [ ] Tests present
- [ ] Code review; linter green; entered in trace matrix
