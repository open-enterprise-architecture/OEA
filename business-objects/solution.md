---
identifier: solution
name_de: Lösung / Solution Architecture
name_en: Solution
version: 0.13.0
status: draft
maturity: initial
owner_role: Business Engineer
aliases:
  - Solution Architecture
  - Architecture Initiative
  - Lösungsarchitektur
  - Projekt (KMU)
related_capabilities: []
references:
  - concept: concept/20-entities/06-core-entity-types.md
  - concept/40-extensibility/14-extensibility.md
---

# Business Object: Solution

## Definition

A `Solution` is a named architecture initiative that describes which entities are created, change, or go out of service as part of a project or a transition. It is the primary workspace of a solution architect.

## Description

A solution supports two **operating modes**, chosen depending on the organization's maturity:

---

### Mode A: Plateau Mode (Enterprise)

`fromPlateauId` and `toPlateauId` are set. The solution describes the **delta** from a baseline [plateau](./plateau.md) to a target plateau. Entities of the baseline plateau are inherited; the solution describes only the changes.

Suitable for: organizations that manage formal architecture states (baseline / target) and need governance over plateau transitions (TOGAF maturity).

```text
Baseline P0 (currently productive)
  │
  └── Solution "Salesforce Introduction" (plateau mode)
        fromPlateau: P0 → toPlateau: P1 (Target 2027)
        deltas:
          CRM-Legacy:  retiring
          Salesforce:  new
```

---

### Mode B: Project Mode (SME)

`fromPlateauId` and `toPlateauId` are both `null`. The solution is a free project workspace. There is no formal baseline plateau; the baseline is the current catalog, that is the entities that are not deleted. The go-live of a solution (S14) applies its deltas to the catalog, so the catalog always holds the current overall state (owner decision 2026-11-12). The solution models entities and their changes directly, without a formal plateau framework.

Suitable for: SMEs and organizations that do not work with the plateau principle but carry out projects and continuously evolve the landscape.

```text
Solution "Salesforce Introduction" (project mode, no plateau)
  deltas:
    CRM-Legacy:  retiring
    Salesforce:  new
    [after implemented: the go-live applies the deltas to the catalog]
```

---

### Comparison of Modes

| Characteristic | Plateau Mode | Project Mode |
|---|---|---|
| Plateau references | `fromPlateauId` + `toPlateauId` set | both `null` |
| Baseline inheritance | Entities from `fromPlateau` | none; standalone workspace |
| Effective overall state | Baseline ∪ solution deltas | The current catalog, updated by the go-live of each solution |
| Suitable for | Enterprise, TOGAF governance | SME, project-based way of working |
| Plateau required | yes | no |

---

**Meaning of status**:

| Status | Meaning |
|---|---|
| `draft` | Idea, still incomplete |
| `proposed` | Fully described, submitted for review |
| `approved` | Approved for implementation |
| `in-progress` | Implementation under way |
| `implemented` | Go-live done; delta is part of the realized state |
| `archived` | Solution abandoned or replaced |

**Metamodel extension**: A solution can have its own [`MetamodelConfiguration`](./metamodel-configuration.md) with `scope=solution`. This allows the solution architect to try out new entity types without changing the locked instance default metamodel (REQ-037). These types are visible exclusively within this solution.

## Attributes

| Attribute | Type | Optional | Default | Constraints | Description |
|---|---|---|---|---|---|
| id | string | required | | UUID v4, globally unique | Internal primary key |
| name | string | required | | max. 255 characters; unique within the instance | Readable name (e.g. "Cloud Migration Infrastructure 2027") |
| description | string | optional | | max. 2000 characters | Goal and scope of the solution |
| status | enum | required | `draft` | `[draft, proposed, approved, in-progress, implemented, archived]` | Current progress |
| fromPlateauId | reference | **optional** | null | target: Plateau (status=baseline or transition); null = project mode | Starting state (plateau mode); null = no formal baseline plateau |
| toPlateauId | reference | **optional** | null | target: Plateau (status=target or transition); null = project mode | Target state (plateau mode); null = no formal target plateau |
| ownerId | reference | required | | target: person | Responsible person (solution architect) |
| createdAt | datetime | required | | ISO 8601, UTC | Time of creation |
| createdBy | reference | required | | target: person | Creating person |

## Relationships

| Relationship | Target Object | Cardinality | Optional | Description |
|---|---|---|---|---|
| startsFrom | [plateau](./plateau.md) | n:0..1 | yes | Starting state (plateau mode only) |
| targetsTo | [plateau](./plateau.md) | n:0..1 | yes | Target state (plateau mode only) |
| ownedBy | [person](./person.md) | n:1 | no | Responsible person |
| hasMetamodelExtension | [metamodel-configuration](./metamodel-configuration.md) | 1:0..1 | yes | Optional metamodel extension; the extension names its solution (`solutionId`), the solution keeps no pointer of its own |
| containsDeltas | EntityDelta[] | 1:n | yes | Set of entity changes (new / modified / retiring) |

### EntityDelta (value object, no BO of its own)

Stored in `entity_deltas` and `entity_delta_property_values` (V26). A delta is removed physically; the audit events `solution.delta-added`, `solution.delta-updated` and `solution.delta-removed` keep the record, with old and new value of the changed attributes (US-168, `audit.event_changes`; values of properties that are not public are stored encrypted).

| Attribute | Type | Description |
|---|---|---|
| deltaType | enum `[new, modified, retiring]` | Kind of change |
| entityId | integer, nullable | FK → [ArchitectureEntity](./entity.md).id (sequential integer ≥ 1) for `modified` and `retiring`: an entity of the baseline. Null for `new` until the go-live (S14) creates the entity (owner decision 2026-11-12) |
| metatypeId | reference, `new` only | The element metatype of the proposed entity |
| name | string 1–255, `new` only | The name of the proposed entity; unique per solution and metatype, case-insensitively; changes with the edit of the proposal (US-177) |
| description | string ≤ 2000, `new` only | The description of the proposed entity |
| properties | PropertyValue[], `new` only | The values of the proposed entity, checked against the metamodel and the property visibility rules like the write of a new entity |
| changes | Change[], `modified` only | The changed fields – name, description or a property – each with the before value the server records from the catalog at capture and the after value; no value on either side means none (owner decision 2026-11-12) |
| lastEditedBy (per field) | reference → person, nullable | For a delta `new` (US-177): the person who last set the name (`name_edited_by`), the description (`description_edited_by`, also the one who cleared it) or a value (`edited_by`, set for a value the capture or edit sent and not for a stored default); NULL for rows from before V77 and not exposed for a value the reader may not read. For a delta `modified`: column `edited_by` of the value (V76, US-168): the person who last set the attribute to its after value. Capture names the capturing person; an edit names the editor only for an added attribute or another value and keeps the person for a value sent unchanged, a hidden one and one the editor may not write. NULL for deltas from before V76 and shown as `null` for a redacted change. Not the audit trail: the audit events record old and new value of every save |
| createdAt | datetime | Time of capture |
| createdBy | reference → person | The capturing person (`solution:write`) |
| updatedAt | datetime, nullable | Last edit of a delta `modified` or `new` (an edit without a difference does not set it) |
| updatedBy | reference → person, nullable | The person of the last edit |
| version | integer ≥ 1 | Version for optimistic locking (V60, ADR-052): raised by one by every change of the delta, its values included, also by a go-live or a metamodel decision that changes it; the `If-Match` of the edit, the removal and the resolution of its conflicts. A solution itself has no version |

## Business Rules

| Rule ID | Statement | Trigger | Compliance Reference |
|---|---|---|---|
| BR-01 | `fromPlateauId` and `toPlateauId` MUST either **both be set** or **both be null** (no mixed state) | onCreate, onUpdate | – |
| BR-02 | If both plateau IDs are set: `toPlateauId` is a `target` or `transition` plateau that is not realized, and `fromPlateauId` is its predecessor (`succeeds`); the references do not change after the creation. The baseline of such a solution is the basis of its target plateau (US-038 AC3, US-155; owner decisions 2026-11-17) | onCreate | – |
| BR-03 | A solution with `status=implemented` or `status=archived` is read-only, including its deltas (409) | onUpdate | – |
| BR-04 | A `MetamodelConfiguration` naming a solution (`solutionId`) has `scope=solution` | onCreate, onUpdate | – |
| BR-05 | Entities of a solution are visible to other solutions (basis for collision detection on parallel changes to the same entity). A delta `modified` or `retiring` conflicts with every delta `modified` or `retiring` on the same entity in another active solution (status not `implemented` or `archived`); a delta `new` never conflicts. The conflicts are computed on each read and never block a write (US-044, REQ-042; owner decision 2026-11-13) | onRead | – |
| BR-07 | A solution that targets a plateau goes live only with its plateau (409 `plateau-solution`, US-157 AC3; the plateau go-live needs `plateau:go-live`). The go-live of a solution in project mode needs `solution:write`, is possible from every status except `implemented` and `archived`, and is refused (409) while a field of a delta `modified` has a value in its entity other than the recorded before value; the values of the deltas are taken as captured (US-152, owner decision 2026-11-16) | onGoLive | – |
| BR-08 | An open issue of a go-live blocks its entity while its violation holds and it is not resolved: the entity is written only by resolving its issues, no solution captures a new delta `modified` or `retiring` of it, and no other solution with such a delta goes live (409 `entity-blocked`). An issue is resolved with a valid value, by removing an optional or kept value, or automatically once its violation no longer holds (computed on read); `not-in-metamodel` is never resolved automatically (US-153, US-154 AC4; owner decision 2026-11-17) | onWrite | – |
| BR-09 | A metamodel change that removes values an active solution uses asks per affected solution, once per plateau for the solutions that target a plateau (US-156): `apply` removes the values from its deltas, `keep` stores a snapshot of the property or enumeration value, which the checks of its deltas and its extension accept until its go-live drops it (US-154; owner decision 2026-11-17) | onMetamodelChange | – |
| BR-06 | A solution holds at most one delta per entity, at most one `new` delta per metatype and name (case-insensitive), and any number of deltas; the rule also holds when a proposal is renamed by an edit (another delta of the name answers 422 `DELTA_EXISTS` with its `deltaId`; the own delta and a change of case are no collision) | onCreate, onUpdate | – |

## Lifecycle

```text
draft → proposed → approved → in-progress → implemented
              ↘ archived (abandoned)
```

**Plateau mode after `implemented`**: The go-live process sets `toPlateauId.status` from `target` to `realized`; the old baseline plateau becomes `realized`; the realized plateau becomes the new baseline.

**Project mode after `implemented`**: The solution is completed; its deltas are a permanent part of the realized overall state (no plateau transitions needed). The go-live sets the status in one transaction with the entity writes: a delta `new` creates its entity and records its ID, a delta `modified` writes its after values, a delta `retiring` soft-deletes its entity and that entity's connections (ADR-019). A field changed in the catalog after the capture must be merged first; metamodel violations are taken live and kept as open issues of the solution (US-152; owner decisions 2026-11-16).

## Examples

**Project mode (SME, no plateau)**:

```yaml
Solution: "Salesforce Introduction" (project mode)
  fromPlateau: null
  toPlateau:   null
  status: draft → implemented
  deltas:
    - CRM-Legacy:  deltaType=retiring
    - Salesforce:  deltaType=new, type=ApplicationComponent
    - Integration: deltaType=new, type=Interface
```

After `implemented`, the go-live has applied the deltas to the catalog, which is the realized overall state of the instance and the baseline of the next solution.

**Plateau mode (Enterprise)**:

```text
Baseline P0: CRM-Legacy [active], ERP-Core [active]

Solution: "Salesforce Introduction" (plateau mode)
  fromPlateau: P0  →  toPlateau: P1 (Target 2027)
  deltas:
    - CRM-Legacy:  deltaType=retiring
    - Salesforce:  deltaType=new, type=ApplicationComponent
    - Integration: deltaType=new, type=Interface

Target P1 (after go-live):
  - ERP-Core    [active]    ← inherited from P0
  - Salesforce  [active]    ← new through solution
  - CRM-Legacy  [retiring]  ← being taken out of service
```

## Delimitation

- **NOT** a [Plateau](./plateau.md): A plateau is a stable state; a solution is the change process. In project mode, solutions exist without any plateau.
- **NOT** a project**: A solution is an architecture description; the project (budget, timeline, teams) is external (PPM tool integration is noted in §23 as an open question).
- **NOT** an ADR: Architecture decisions accompany a solution but are separate artifacts.

## Usage in Use Cases

- [UC-05](../requirements/use-cases/UC-05-describe-architecture-vision.md) (create a solution and describe its architecture vision, US-038)
- [UC-04](../requirements/use-cases/UC-04-configure-metamodel.md) (metamodel extension for solution, REQ-037)

## Notes

TOGAF reference (plateau mode): "Solution Architecture" in phase E/F. The `EntityDelta` structure corresponds to TOGAF Architecture Change Request + Gap Analysis. The questions on referential integrity across plateaus (§23 item 6) concern plateau mode exclusively; in project mode there are no plateau boundaries.

## Change History

| Version | Date | Author | Change |
|---|---|---|---|
| 0.1.0 | 2026-06-25 | Business Engineer | Initial draft |
| 0.2.0 | 2026-06-25 | Business Engineer | Made `fromPlateauId` + `toPlateauId` optional; introduced project mode (SME); adapted BR-01 (either both set or both null); comparison table of the modes |
| 0.3.0 | 2026-11-12 | Change us-038-create-solution | Project mode implemented (table `solutions`, V25): name unique case-insensitively after trimming, owner and creator the creating person, BR-01 as a database check; `metamodelExtensionId` removed in favor of the extension's `solutionId`; plateau references without foreign keys until S14 |
| 0.4.0 | 2026-11-12 | Change us-039-solution-baseline | Baseline in project mode realigned: the current catalog instead of the sum of all `implemented` solutions |
| 0.5.0 | 2026-11-12 | Change us-040-entity-deltas | EntityDelta stored (V26): `entityId` null for `new`, which carries metatype, name, description and property values; `createdAt`, `createdBy`; BR-03 extended to `archived`; BR-06 (one delta per entity, at most 1000) |
| 0.6.0 | 2026-11-13 | Change us-041-modified-delta | `changes` of a delta `modified`: name, description and properties with recorded before values; `updatedAt`, `updatedBy` |
| 0.7.0 | 2026-11-13 | Change us-043-diff-view | BR-06 without the limit of 1000 deltas (owner decision 2026-11-13); the diff of a solution is computed and not stored |
| 0.8.0 | 2026-11-13 | Change us-044-conflict-warning | BR-05: what conflicts between parallel solutions; the conflicts are computed and not stored (owner decision 2026-11-13) |
| 0.9.0 | 2026-11-16 | Change us-152-solution-go-live | Go-live in project mode: BR-07, the effects on entities, open issues (V35) |
| 0.10.0 | 2026-11-17 | Change us-153-open-issues | BR-08 open issues block their entities until resolved; BR-09 snapshots of metamodel changes in active solutions (V36) |
| 0.11.0 | 2026-11-17 | Change us-084-plateaus | BR-02: the start is the predecessor of the target plateau, the baseline is its basis; BR-09 asked once per plateau (US-156); plateau foreign keys (V37) |
| 0.12.0 | 2026-11-17 | Change us-086-plateau-go-live | BR-07: a plateau solution goes live with its plateau, in the order of the go-live |
| 0.13.0 | 2026-12-06 | Change api-2-if-match-shared-resources | Attribute `version` of the entity delta (V60, ADR-052) |
