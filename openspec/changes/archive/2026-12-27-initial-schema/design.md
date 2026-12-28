# Design

## Context

See the proposal. The migration step runs three migration sets with a history table each (ADR-037 §3); the application checks them at startup.

## Decisions

### D1: One file per migration set

`db/migration/V1__schema.sql` and `db/migration-audit/V1__audit_schema.sql` replace the 81 and 5 files; `db/migration-reporting` has had one file. The files are written to be read: columns and constraints are part of `CREATE TABLE`, the seeds stand at the end.

- **Check:** the schema dump and the rows of a database created from the old files and of one created from the new file are compared by machine; both must be identical apart from times and random IDs. The column removed by D4 is the only intended difference.

### D2: Changes go into the initial schema until the first go-live

A change of the data model is made in the initial schema. With the first go-live the files are frozen, and every later change is a new migration. The rule stands in `AGENTS.md` and in ADR-015.

- **ADR-033 §2:** the rule that the audit schema changes only additively and that no audit migration contains `UPDATE`, `DELETE` or `TRUNCATE` protects recorded audit data. Until the first go-live no such data exists outside development and tests; the merged `V1__audit_schema.sql` keeps the statements of the old files (the update of `audit.chain_head` inside the chain function), and the additive rule applies from the first go-live on (assumption, see the tasks).
- **Alternative:** no Flyway at all. Rejected: the migration step with its owner roles, the history tables and the check at startup are needed from the first go-live on.

### D3: Tests

A test that migrates to a version, inserts data and migrates on is removed. Checks of columns, constraints, defaults and grants stay and run against the migrated template database. `OeaDatabases.freshProvisioned()` has no user left and is removed.

### D4: Every state of a diagram is readable

`diagrams.reconstructable_from_seq` marked the position from which the operation log has all old values, because rows logged before US-166 lack them. In a new database it is always 0. The column, `reconstructableFromSeq` and `state-not-reconstructable` are removed. The positions come from stored checkpoints and versions and are never above the current one; the internal read keeps an assertion for it.

- **Check (2026-12-27):** no main code writes `reconstructable_from_seq`; it was set only by the migration of us-166 (`DiagramRestoreStore.reconstructableFrom` is the only read). `oea_app` holds only `SELECT, INSERT` on `diagram_operations`, and no retention or deletion of its rows exists apart from the cascade of a removed diagram, which takes its checkpoints and versions along. `diagrams.operation_seq` only grows; a checkpoint stores the current `operation_seq`, a version its `last_seq`, both read after the increment has committed. So the check `seq < reconstructableFrom` never fires in a new database, and `seq > head` cannot be reached through the contract.
- **Assertion:** a position below 0 or above the current one throws `IllegalStateException` (500, logged), not a problem type of the contract.

### D5: Mockups and NFR folder

The six screens with an SVG mockup get the status `planned`: they have no story. The status says nothing about the application; `/setup` (SCR-002) exists there. Non-functional requirements are requirements with `type: non-functional`; no NFR file was ever written.

## Security

Roles, grants, triggers and the hash chain are part of the comparison of D1 and unchanged. No authorization changes. No new input.

## Risks

- An error in the merged file would show late. The comparison of D1 covers tables, constraints, indexes, functions, triggers, grants and seeds; the whole test suite runs on the new schema.
