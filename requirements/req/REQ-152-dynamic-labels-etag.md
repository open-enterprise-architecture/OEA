---
id: REQ-152
title: Dynamic Labels with ETag Caching
type: interface
priority: must
status: realized
version: 0.4.1
created: 2026-06-29
last_updated: 2027-01-01
author: requirements-engineer
references:
  use_cases:
    - UC-04
    - UC-06
  adrs:
    - ADR-025
supersedes: []
superseded_by: []
---

# REQ-152: Dynamic Labels with ETag Caching

## Statement

The system **MUST** provide configurable labels (MetaType names, property labels, enum values) via `GET /api/v1/i18n/{locale}` and **MUST** support ETag-based caching so that unchanged label sets are answered with HTTP 304.

## Rationale

MetaType names and property labels are changed by administrators at runtime. Without a cache mechanism, labels would be displayed stale in the frontend for up to several minutes after an admin change (if updated at all). ETag solves the staleness problem without unnecessary traffic.

## Context

Two label categories: static UI labels (vue-i18n bundle, no API call) and dynamic configuration labels (`i18n_entries` table, via API). ETag value = SHA-256 over `MAX(updated_at)` of all `i18n_entries` for the requested locale. (ADR-025)

## Type-Specific Fields

**Interface**: REST

**Specification**: `api/openapi.yaml` → `GET /i18n/{locale}`

**Contracts**:

- Endpoint: `GET /api/v1/i18n/{locale}` (locale: de | en | fr | it)
- Response schema: I18nBundle (flat key-value map)
- Header: `ETag`, `Cache-Control: max-age=300, stale-while-revalidate=3600`
- 304 Not Modified on unchanged ETag

## Acceptance Criteria

**AC1**:

- Given: label set for `de` not changed since the last request
- When: `GET /api/v1/i18n/de` with `If-None-Match: "<etag>"`
- Then: 304 Not Modified; no response body

**AC2**:

- Given: admin changes a MetaType name in the metamodel editor
- When: `GET /api/v1/i18n/de` without If-None-Match
- Then: 200 OK; new ETag; bundle contains the updated label

**AC3** (SSE, optional):

- Given: client has `GET /api/v1/events/stream` open
- When: admin saves a label change
- Then: SSE event `{"type":"i18n_invalidated","locale":"de"}` received within 2s

**AC4** (Follow changes):

- Given: the portal is open
- When: a label is changed
- Then: it is shown without a reload, at the latest after 5 minutes when the event stream is not available

**AC5** (Maintain labels):

- When: a person with `metamodel:write` sets the text of a type, category, property, value or layer in `de`, `en`, `fr` or `it`
- Then: it is shown in all views; an empty text removes it, an unknown key is rejected and stores nothing

**AC6** (Own before package):

- When: the organization and a package have a text for the same element
- Then: the one of the organization applies until it is removed

**AC7** (Without a text):

- When: a language has no text for an element
- Then: the name in the metamodel is shown

**AC8** (Values everywhere):

- When: a view of the client or the portal shows a value of an enumeration
- Then: it shows the text in the language of the reader; the stored value stays, and is shown when the metamodel no longer has it

## Verification Method

- [ ] Method: test (automated)
- [ ] Test setup: integration test; change a label; send a second request with ETag
- [ ] Pass criterion: 304 on unchanged state; 200 after change
- [ ] Integrated in CI: yes

## Dependencies

- **Prerequisites**: REQ-156 (PostgreSQL; `i18n_entries` table)
- **Consequences**: US-140

## Notes on the Implementation

- Realized by OpenSpec change `us-140-dynamic-labels`: `GET /i18n/{locale}` returns every label key of the metamodel, with the organization label first, then the package label, then the name in the corporate language.
- The ETag is a weak validator over the content of the bundle (refinement of ADR-025, design D3). Unlike `MAX(updated_at)`, it also changes when a label is removed or an element without a translation is renamed.
- AC1 and AC2 are fulfilled; an unsupported locale is answered with 400.
- AC3 (SSE) stays open until the event stream is implemented.
- Implemented by: OpenSpec change `us-140-dynamic-labels`, commit 0f7bbec (#164)

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-29 | requirements-engineer | Initial draft from ADR-025 |
| 0.2.0 | 2026-11-04 | requirements-engineer | Implementation note (change `us-140-dynamic-labels`) |
| 0.3.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `platform` added |
| 0.4.0 | 2026-12-31 | Comparison with the specifications | Details of the specifications of the domain `metamodel` added |
| 0.4.1 | 2027-01-01 | requirements-engineer | Status raised to `realized` after a comparison with the specifications, doubtful points with the code (commit 8048d3fe; owner decision 2027-01-01) |
