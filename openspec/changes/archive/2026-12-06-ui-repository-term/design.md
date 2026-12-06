# Design

## Context

The term is a wording decision of the owner. Only display texts change; keys, contract values and data stay.

## Decisions

### D1 – Texts

| Key | English | German |
|---|---|---|
| `solutions.baseline.intro` | The current IT landscape this solution builds on: the entities in the repository today. | Die aktuelle IT-Landschaft, auf der diese Lösung aufbaut: die Entitäten, die heute im Repository stehen. |
| `solutions.deltas.newHint` | An entity this initiative introduces. It enters the repository with the go-live. | Eine Entität, die diese Initiative einführt. Sie kommt mit dem Go-live ins Repository. |
| `solutions.deltas.modify.hint` | Enter only what changes. The current values of the repository are kept as the values before the change. | Gib nur ein, was sich ändert. Die aktuellen Werte des Repositorys werden als Werte vor der Änderung festgehalten. |
| `solutions.diff.intro` | Each entity this solution changes: its current state in the repository next to its target state after the solution. | Jede Entität, die diese Lösung ändert: ihr Ist-Stand im Repository neben ihrem Soll-Stand nach der Lösung. |
| `solutions.diff.noLongerInCatalog` | No longer in the repository | Nicht mehr im Repository |
| `solutions.diff.drift` | Changed in the repository since capture | Im Repository seit dem Erfassen geändert |
| `solutions.goLive.merge.intro` | These fields were changed in the repository after the solution captured them. Choose which value goes live. | Diese Felder wurden im Repository geändert, nachdem die Lösung sie erfasst hat. Wähle, welcher Wert live geht. |
| `solutions.plateaus.basisCatalog` | Basis: current repository | Basis: aktuelles Repository |
| `plateaus.basis.catalog` | Current repository | Aktuelles Repository |
| `plateaus.basis.catalogHint` | Its solutions start from the repository as it is now. | Seine Lösungen starten vom Repository, wie es jetzt ist. |

The keys keep their names, so that no component changes; renaming keys would touch code for no visible effect.

### D2 – Manual

The manual pages Solutions and Plateaus (en/de) quote the labels of D1 and say *repository* where their prose means the current state (for example "takes the solution into the repository", "changed in the repository"). The page Navigation tree (en/de) says *repository* where re-parenting "changes the entity itself in the catalog". Mentions of catalogs as table views stay. On the page Concepts (en/de), the bullet that names the old texts is removed, and the plateau-mode bullet quotes the new basis label *Current repository* (*Aktuelles Repository*).

## Risks / Trade-offs

- The screen images of SCR-061, SCR-062, SCR-063 and SCR-065 change; CI regenerates them.
