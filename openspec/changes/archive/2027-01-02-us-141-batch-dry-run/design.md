# Design: US-141 AC3 Dry run of the batch write

## Context

With `atomic=false` every item is checked and written in its own transaction, the connections after the entities. Later checks depend on earlier writes: endpoints by external ID, refinement cycles, the restore of a deleted entity with its cascade, `unchanged` against `updated`.

## Decisions

### D1: Write and roll back

The dry run writes the items in turn like the real batch, in one transaction that is always rolled back. The result follows from the same code and state as the write, so the two cannot drift apart.

A violated unique constraint would end the transaction. Each item therefore runs behind a savepoint: an external ID taken by another request at the same moment is an error of this item (`CONCURRENT_WRITE`), and the next ones are still tried. The savepoint is set by the store, because the JPA transaction manager offers none.

Alternative: checks only, without writing. Rejected: results that depend on earlier items would need a second implementation.

### D2: No audit event

An event of a write that did not happen has no value. Appending and rolling back would also hold the audit chain for the whole run and keep other writers waiting. The entity writer therefore appends nothing in a dry run. The restore of a deleted entity still appends its event, which is rolled back.

### D3: Answer

The same `BatchWriteResponse` with status 200, also for `atomic=true`. `valid` is false when an item has an error. With `atomic=true` the items carry the status they would get on their own; the real batch would be rejected as a whole, which `valid=false` tells. An item that would be created has no `id`.

`ValidationResult` named by US-141 AC3 is not used: it cannot say per item what would happen.

### D4: Access and limits

`entity:write` and the further permissions of the batch, the limits and the rate limit apply as for the write. A missing permission answers 403 for the whole batch and is audited as a denial.

## Risks

- The dry run locks the named entities until its end, as an atomic batch does.
- Numbers of the ID sequence are used up; gaps have no meaning.
- Another writer can change the outcome before the real write. Documented in the contract.
