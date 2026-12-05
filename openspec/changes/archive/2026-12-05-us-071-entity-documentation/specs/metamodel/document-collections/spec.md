## MODIFIED Requirements

### Requirement: Delete a collection

`metamodel:write` SHALL delete, with `If-Match`, a collection without documentation, with its templates, assignment and labels, audited as `metamodel.document-collection-deleted`. A collection with documentation SHALL be rejected with 422 naming the number of documented entities, and nothing SHALL change. Every read SHALL name that number, which counts deleted entities too.

Trace: REQ-067 AC5, owner decisions 2026-11-29

#### Scenario: Delete

- **WHEN** Kurt deletes "Arc42 Architecture", which has no documentation, with its current version
- **THEN** the collection is gone and `metamodel.document-collection-deleted` is audited

#### Scenario: Collection with documentation

- **WHEN** Kurt deletes a collection with documentation for 3 entities
- **THEN** the request is rejected with 422 naming 3, and the collection stays

#### Scenario: Documentation of a deleted entity

- **WHEN** the only entity documented in a collection is deleted, and Kurt deletes the collection
- **THEN** the request is rejected with 422 naming 1, since the entity can be restored with its documentation
