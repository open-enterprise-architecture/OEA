# Proposal

## Why

The owner decided on 2026-12-06 that the current state of the architecture is called **Repository**; the manual page Concepts introduced the term. Several texts of the solution and plateau screens still call this state *catalog*, although a catalog is a table view of the repository. This mixes two concepts.

## Traceability

| Artifact | Reference |
|---|---|
| Decision | owner decision 2026-12-06 (the main state is called Repository) |
| Requirements | REQ-041 (solution diff) |
| Screens | SCR-061 (solution), SCR-062 (solution diff), SCR-063 (go-live merge), SCR-065 (plateau dialog) |
| Manual | [Concepts](../../../../manual/introduction/concepts.md) |

## What Changes

- The UI texts that mean the current state say *repository* instead of *catalog*, in English and German:
  - the intro of the solution baseline, the hint of a new entity and of the modify dialog;
  - the intro of the solution diff, "No longer in the repository" and "Changed in the repository since capture";
  - the intro of the go-live merge dialog;
  - the plateau basis "Current repository" with its hint, and "Basis: current repository" on the solution page.
- The manual pages Solutions, Plateaus and Navigation tree (en/de) quote the new texts and say *repository* where they mean the current state; the page Concepts drops its note on the old texts and quotes the new basis label.

**Not in this change:**

- the contract: the basis value `catalog` of a plateau and the field `inCatalog` of the diff stay as they are;
- texts about catalogs as table views, for example "Back to the catalog" in the change history;
- the wording of other specs, where "catalog" describes the data and not a screen text.

## Capabilities

### New Capabilities

None.

### Modified Capabilities

- `solution/solution-diff`: the screen texts of the drift markings.

## Impact

- **Frontend:** `en.json`, `de.json`, the unit specs and stories that assert the texts.
- **Manual:** Solutions, Plateaus, Navigation tree and Concepts (en/de).
- No contract, database or backend change.
