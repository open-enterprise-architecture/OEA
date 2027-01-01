---
id: REQ-089
title: Realized plateau read-only
type: functional
priority: must
status: realized
version: 0.3.1
created: 2026-06-28
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-11
  business_objects:
    - plateau
    - architecture
  stakeholders:
    - SH-03
  adrs: []
supersedes: []
superseded_by: []
---

# REQ-089: Realized plateau read-only

## Statement

Plateaus with `status=realized` MUST be locked for all write operations (read-only). Attempts to change the name, description, `validFrom` or linked solutions of a realized plateau MUST be rejected with HTTP 422.

## Rationale

Realized plateaus represent immutable architecture history. Subsequent changes would undermine the audit integrity of the repository and invalidate compliance evidence.

## Acceptance Criteria

**AC1** (API write protection):

- When: a PUT request is sent to `/plateaus/{id}` for a realized plateau
- Then: the API responds with HTTP 422 "Realized plateau is read-only"

**AC2** (UI write protection):

- When: a realized plateau is displayed in the overview
- Then: no edit button is visible

**AC3** (Status):

- When: an edit changes the status of a plateau
- Then: it is rejected with 422; the status changes only through the go-live

## Dependencies

- **Prerequisites**: REQ-088 (go-live transition sets plateau to realized)
- **Downstream effects**: none

## Implementation Notes

- Write protection does not apply to internal system updates (e.g., setting `validTo` by go-live)
- Implement guard logic in the service layer before every write endpoint
- Hide UI buttons via plateau status check when rendering the overview

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-11-17 | Change us-084-plateaus | Implemented: `updatePlateau` answers 422 "Realized plateau is read-only"; SCR-065 shows no "Edit" for a realized plateau |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `solution` added |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
