# Tasks: US-141 AC3 Dry run of the batch write

## 1. Contract

- [x] 1.1 `api/openapi.yaml`: `dryRun`, `valid`, description (D3). Redocly lint, conventions, authorization check and its test

## 2. Backend

- [x] 2.1 Dry run in `EntityBatch`, savepoint in `EntityStore`, no audit in `EntityWriter` (D1, D2). Tests: 5 of 100 entities with an error, `atomic` false and true, nothing written and nothing audited; same status as the write for updated, unchanged, created and duplicate; strategies; 500 entities accepted and 501 rejected; 403; connections between entities of the batch; restore with cascade; external ID taken meanwhile

## 3. Documentation

- [x] 3.1 US-141, US-138, REQ-149, REQ-154, manual en/de
- [x] 3.2 Planning of S30: US-069 and REQ-066 realigned, US-189, US-190, REQ-243, REQ-244, UC-04, UC-06, metamodel configuration, sprint plan, traceability

## 4. Verification

- [x] 4.1 All gates of AGENTS.md "Before Pushing", backend `verify`, `openspec validate us-141-batch-dry-run --strict`
