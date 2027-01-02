# US-141 AC3: Dry run of the batch write

## Why

A source system learns only from the real import which items are wrong. With `atomic=false` the valid items are then already written. The contract promises `dryRun=true`, but it is answered with 422 (US-141 AC3, US-138 AC3, UC-22 A1).

## What Changes

- `POST /entities/batch?dryRun=true` performs every check of the write and keeps nothing. It answers 200 with the status each item would get, and `valid`.
- **Changed contract:** the answer of the batch write names `dryRun` and `valid` in both modes.
- Planning of sprint S30 after the owner decisions of 2027-01-02: entities are captured in the row of the catalog instead of a wizard (US-069, REQ-066), mandatory connections (US-189, REQ-243), editing existing rows (US-190, REQ-244).

Not included: `dryRun` on other operations, `validateEntity` (planned).

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `repository/entity-batch-write`: dry run; no longer listed among the unsupported parts

## Impact

- Contract: `batchWriteEntities`, `BatchWriteResponse`
- Backend: `app/entity`, `core/entity`; no change of the schema
- Documentation: US-141, US-138, REQ-149, REQ-154, manual; planning of S30
