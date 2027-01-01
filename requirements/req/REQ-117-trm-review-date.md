---
id: REQ-117
title: Automatically Set and Filter TRM Category Review Date
type: functional
priority: must
status: realized
version: 0.3.1
created: 2026-06-28
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-19
  business_objects:
    - trm-category
  stakeholders:
    - SH-03
supersedes: []
superseded_by: []
---

# REQ-117: Automatically Set and Filter TRM Category Review Date

## Statement

The system MUST automatically set `lastReviewedAt` to the current UTC date on every save of a TRM category entry. The system MUST offer a filter "Last reviewed more than N months ago" (configurable, default: 12 months) in the TRM overview that highlights categories with an outdated or missing review date.

## Rationale

Without review date tracking, the TRM becomes outdated silently and unnoticed. The filter makes outdated categories directly findable and supports periodic TRM governance reviews.

## Acceptance Criteria

**AC1** (Automatic lastReviewedAt):

- When: a TRM category is saved
- Then: `lastReviewedAt` is set to the current UTC date

**AC2** (Filter by review date):

- When: the filter "Last reviewed more than 12 months ago" is activated in the TRM overview
- Then: categories with `lastReviewedAt` < today − 12 months or `lastReviewedAt = null` are highlighted

**AC3** (Reviewed without change):

- When: a category is saved or marked as reviewed without a change
- Then: the review date is the current UTC date

**AC4** (Boundary of the period):

- When: today is 2026-12-14, the period is 12 months, and categories were reviewed on 2025-12-13 and on 2025-12-14
- Then: the first is due, the second is not

**AC5** (Range of the period):

- When: the tree is requested with 1 and 120 months, and with 0 and 121
- Then: the first two are answered, the others are rejected with 400

## Dependencies

- **Prerequisites**: REQ-115 (TRM categories must exist)
- **Consequences**: none

## Implementation Notes

- `lastReviewedAt` as a UTC timestamp; set server-side, not taken from the request body
- Filter: query parameter `?staleSince=12` (months); SQL: `WHERE last_reviewed_at < NOW() - INTERVAL '12 months' OR last_reviewed_at IS NULL`
- UI: highlight as a yellow border or icon in the category list
- Implemented by change `us-115-trm-categories`: the TRM form and *Mark as reviewed* set the review date to the current UTC date; the filter is *Not reviewed for 6, 12 or 24 months* (default 12), highlights the due categories and filters the tree to them and their ancestors (owner decision 2026-12-14). A category without a review date, or one the reader may not read, is due. A created category starts with today's date.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-28 | requirements-engineer | Initial draft |
| 0.2.0 | 2026-12-14 | fullstack-engineer | Implementation notes of change us-115-trm-categories |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `continuum` added |
| 0.3.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
