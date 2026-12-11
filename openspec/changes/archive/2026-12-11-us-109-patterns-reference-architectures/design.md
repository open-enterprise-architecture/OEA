# Design

## Context

- **Owner decisions** (see the proposal): building blocks are entities of metatypes of `oea-starter-continuum` (2026-12-07), the package holds types only and names are not enforced (2026-12-10), multiple refinement and the protection of imported building blocks (2026-12-11), and the decisions of 2026-12-11 for change 6: the pattern with the mandatory problem and optional solution, context and consequences, related patterns as a connection with multiple selection, 422 without a problem; the reference architecture composed of ABBs and patterns by a connection type, its governance status and continuum level like those of ABBs, 422 for an industry-level one without its target industry; an approved reference architecture chosen as blueprint at plateau creation only links the plateau, whose view shows its ABBs and patterns as a target without creating entities; the warning for an empty composition like the one for an SBB without ABB, never blocking. Answers to the check of the change (2026-12-11): a blueprint can be set on every plateau, the baseline included, kept at the go-live and changed or cleared while the plateau is not realized; readers of plateaus without `entity:read` see the names of the blueprint and of its ABBs and patterns, as entity names in solutions, while property values stay protected.
- **Predecessor 5a** (`openspec/changes/archive/2026-12-11-us-107-continuum-building-blocks/`): the package `oea-starter-continuum` 1.0.0 (D1); the continuum model `ContinuumModels` with eleven parts (V66, D2), filled by a package section (D3); the industry rule in `EntityValidator` through `MetatypeRules.IndustryRule` (D4); `ContinuumLibrary` with `listContinuumBuildingBlocks` and `createContinuumBuildingBlock` through `EntityBatch.createWithConnections` (D5, D9); SCR-034 (D6); the SCR-030 section (D8).
- **Predecessor 5b** (`openspec/changes/archive/2026-12-11-us-108-sbb-governance-protection/`): `ContinuumNotices` derives the warning for an SBB without ABB (`EntityDetails.withoutAbbReference`, `ContinuumBuildingBlock.withoutAbbReference`; D3), the read rule of D2 (values only when readable without an override role, deleted entities never named or counted), the origin marking and `ImportedEntities` (D4, D5) for every entity with an origin, regardless of its metatype.
- **Plateaus** (`solution/plateaus`, `Plateaus`, `PlateauStore`, `PlateauController`, V37, V60): created and edited with `plateau:write` and `If-Match`, read with `plateau:write`, `plateau:go-live` or `solution:write`, audited as `plateau.created` and `plateau.updated`; `PlateauUpdate` replaces the fields. SCR-065 (`PlateausPage`, `PlateauDialog`) is the only plateau screen of the client; plateaus are not part of the web portal.
- **Package updates.** A re-import of a package in another version updates its elements in place by stable ID, adds new ones, replaces package labels and mappings, keeps organization additions (ADR-049) and fills unset parts of instance models (precedent: `oea-starter-bpmn` 1.0.0 → 1.1.0 → 1.2.0); SCR-030 offers "Update to <version>".

## Goals / Non-Goals

**Goals:** patterns with problem, solution, context, consequences and related patterns (US-109 AC1–AC3); reference architectures with composition, level, status, industry and the warning of an empty composition (US-110 AC2, AC3); the blueprint of a plateau with its target (US-110 AC1).

**Non-Goals:**

- the coverage analysis of a plateau against its blueprint (change 7, US-118); creating entities from a blueprint;
- tags, a Markdown rendering of text properties and the `appliedIn` link of the pattern BO; a "conflicts with" relation;
- filters by maturity level or governance status on SCR-034; a filter by blueprint on SCR-065;
- the blueprint in the navigation sidebar (SCR-055), in the solution page (SCR-061), in the go-live dialog (SCR-066) and in the web portal (plateaus are not part of it);
- a warning on deleting or un-approving a reference architecture that is a blueprint;
- the warning of an empty composition in SCR-051 (as for the SBB warning, 5b Non-Goals);
- content packages with pattern or reference architecture entities (S21).

## Decisions

### D1 – Package `oea-starter-continuum` 1.1.0

1.1.0 adds to 1.0.0 (stable UUID v5 IDs generated as in 1.0.0; every 1.0.0 ID unchanged):

| Element | Content |
|---|---|
| "Pattern Problem" | text, at most 3000 characters; label en "Problem", de "Problem" |
| "Pattern Solution" | text, at most 5000; label en "Solution", de "Lösung" |
| "Pattern Context" | text, at most 2000; label en "Context", de "Kontext" (BO `applicability`) |
| "Pattern Consequences" | text, at most 2000; label en "Consequences", de "Konsequenzen" |
| "Architecture Pattern" (AP) | element, sort order 70; mandatory Pattern Problem; optional Pattern Solution, Pattern Context, Pattern Consequences, Continuum Level, Maturity Level; label de "Architekturmuster" |
| "Reference Architecture" (RA) | element, sort order 80; mandatory Continuum Level, Maturity Level, ABB Governance Status; optional Industry; label de "Referenzarchitektur" |
| "Composed Of" (CO) | connection, sort order 90, not a composition (`isComposition` false: the parts exist on their own); source RA, targets ABB and AP; label de "Besteht aus" |
| "Related To" (RT) | connection, sort order 100; source AP, target AP; label de "Verwandt mit" |
| "ABB Governance Status" | unchanged name and values; label en "Architecture Governance Status", de "Architektur-Governance-Status" (it now serves ABBs and reference architectures) |
| Viewpoint "Enterprise Continuum" | adds AP (`generic:Box`, `#7c3aed`), RA (`generic:Box`, `#b45309`), "Composed Of" (`archimate:Aggregation`), "Related To" (`archimate:Association`) |
| `continuumModel` | the eleven parts of 1.0.0 and the seven of D2 |
| Description | names patterns, reference architectures and the two connection types; still "Types only, no building block entities" |

- **Prefixed property names:** property names are unique in an instance; "Problem", "Solution" or "Context" are likely names of organization properties (a 409 at import), and "Solution" is an OEA term. The labels show the short names.
- **One connection type "Composed Of" for ABBs and patterns** (owner decision: "a connection type such as Composed Of"): one type keeps the composition one relation for diagrams, the coverage analysis and the empty-composition rule; the library separates ABBs and patterns by the kind of the target.
- **"Related To" is directed in storage, symmetric in meaning:** the library and SCR-012 show related patterns in both directions; no rule on self-relations or reverse duplicates (REQ-109: "no cycle check necessary"), the library lists a pattern once.
- **Governance status of reference architectures:** "work like those of ABBs" – the same property with the same values, so one lifecycle (`proposed → approved → deprecated`) and one approved value serve both; a second property with the same values would have to be kept in step. The label changes because the name "ABB Governance Status" no longer fits; the name stays to keep the 1.0.0 ID and any organization reference.
- **Target industry = "Industry":** the industry of an industry-level ABB and the target industry of an industry-level reference architecture are the same fact; one property keeps the industry rule one rule (D5).
- **Pattern level and maturity optional:** the pattern BO has no continuum level and a maturity default; both are offered optional so that a pattern can stand in a level column, and the owner named only the problem as mandatory.
- **Update from 1.0.0:** "Update to 1.1.0" on SCR-030 (and the package import of `metamodel/package-import`) adds the new elements, the mappings and the viewpoint entries, replaces the package labels (the organization's own labels stay), keeps every existing ID, entity, value and diagram, and fills the unset parts of the continuum model (D3). An instance that never imported 1.0.0 imports 1.1.0 directly. The organization starter configuration (`metamodel/starter-packages`) lists 1.1.0.

### D2 – Continuum model parts

Migration **V68 `continuum_patterns_blueprint`** adds to `continuum_model` (nullable, `ON DELETE SET NULL` as V66):

| Part | Column | Kind |
|---|---|---|
| `pattern` | `pattern_metatype_id` | element metatype |
| `referenceArchitecture` | `reference_architecture_metatype_id` | element metatype |
| `composedOf` | `composed_of_metatype_id` | connection metatype |
| `relatedTo` | `related_to_metatype_id` | connection metatype |
| `problem` | `problem_property_id` | string or text property |
| `architectureGovernanceStatus` | `architecture_governance_status_property_id` | enum property |
| `approvedStatus` | `approved_status_value_id` | an enum value of `architectureGovernanceStatus` |

- **`ContinuumModels.Part`** gains the seven parts after the eleven (API order); `ContinuumModelStore.Parts` and `Names`, `ContinuumModel` and `ContinuumModelWrite` follow. `approvedStatus` is a value part of `architectureGovernanceStatus` (`Part.property()`).
- **Distinct element parts:** `abb`, `sbb`, `pattern` and `referenceArchitecture` name four different metatypes; a repeated one gives 422 naming the later part in this order (today only `sbb` against `abb`).
- **Kept rules:** wrong kind, value part without or outside its property → 422 naming the part; `If-Match` 428/412; `import-only` 403; an unchanged write keeps the version; a change audits `metamodel.continuum-model-updated` with the changed parts; deletions unset the part (and the value part with its property).
- **`ContinuumModelWrite` replaces the whole setting** (a missing part is unset): the client sends all eighteen parts; SCR-030 is the only client.
- **SCR-030 section "Continuum model"** gains the seven selects in two groups – "Patterns and reference architectures" (pattern, reference architecture, composed of, related to, problem) and "Governance" (the architecture governance status with its approved value, next to the SBB governance status with its prohibited value) – with the hint that the approved value decides which reference architectures can be blueprints.
- **What reads the new parts:** the problem rule (D4) needs `pattern` and `problem`; the industry rule for reference architectures (D5) `referenceArchitecture`; the warning (D6) `referenceArchitecture` and `composedOf`; the library (D6) all; the blueprint (D7) `referenceArchitecture`, `architectureGovernanceStatus`, `approvedStatus` and, for the target, `composedOf`, `abb`, `pattern`. A rule whose parts are unset does not apply, as in 5a.

### D3 – Package section and audit

- **Package section `continuumModel`:** the seven parts are accepted with the checks of 5a D3 (a part outside the package or of the wrong kind → 422 naming `/continuumModel/<part>`); `continuumModelFilled` lists them; one `metamodel.continuum-model-updated` per import with `cause` `package-import`.
- **Update 1.0.0 → 1.1.0:** the eleven parts set by 1.0.0 stay, the seven new parts are unset after V68 and are filled; `approvedStatus` is filled because `architectureGovernanceStatus` names "ABB Governance Status" afterwards.
- **Audit catalog:** `metamodel.continuum-model-updated` lists the seven part names.

### D4 – Problem rule

An entity of the `pattern` metatype (or a subtype) SHALL have a value of the `problem` property after every write; otherwise 422 with the code **`PROBLEM_REQUIRED`** on `properties[<problem property name>]` and the message "<property name> is a mandatory field." (US-109 AC2).

- **Where:** in `EntityValidator` beside `INDUSTRY_REQUIRED` (`MetatypeRules.ProblemRule(pattern, problem)`), so on every entity write: batch items and upserts, the diagram save (also a new entity, which a missing mandatory property does not block), `createContinuumBuildingBlock`, version and partial restores (`EntityRestore` accepts `PROBLEM_REQUIRED` as it accepts `INDUSTRY_REQUIRED` and answers 422), solution deltas `new` and `modified`.
- **One error per field:** "Pattern Problem" is mandatory in the package too (so the UI marks it and completeness counts it); where the rule applies, the validator does not add `MANDATORY_MISSING` for the same property, so a batch item names one error.
- **Why a rule and not only the mandatory mapping:** a missing mandatory value is a warning on the canvas and in restores (the entity is created incomplete), but the owner wants 422 – the same reason as the industry rule (5a D4).
- **Existing data:** none (the type is new); a pattern that lacks a problem because the model was set later is rejected at its next write.
- **Restricted problem property:** the rule checks the stored state after the write, not the writer's access, as the industry rule.

### D5 – Industry rule for reference architectures

The rule of 5a D4 applies to an entity of the `abb` **or** `referenceArchitecture` metatype (or a subtype) whose continuum level is the industry level: it needs a value of `industry` (`INDUSTRY_REQUIRED`, 422, every write path). `MetatypeRules.IndustryRule` holds the set of both metatypes; the message names the kind ("A reference architecture on the industry level needs a value of Industry."). US-110 AC3.

### D6 – Library and form

**`listContinuumBuildingBlocks`:**

| Change | |
|---|---|
| `kind` | `abb`, `sbb`, `pattern`, `referenceArchitecture`; a kind whose part is unset gives an empty page |
| `approved` (new, boolean) | `true` keeps the building blocks whose value of `architectureGovernanceStatus` is `approvedStatus` and readable without an override role (D10); 422 naming `approved` while either part is unset; `false` or absent: no filter |
| `governanceStatus` | the SBB governance status of an SBB (unchanged), the architecture governance status of an ABB and a reference architecture (new), null for a pattern; restricted as today |
| `related`, `relatedCount` | a pattern's related patterns in both directions, active only, each once, by name then ID, at most 20, with the number |
| `composedOfAbbs`, `composedOfAbbCount`, `composedOfPatterns`, `composedOfPatternCount` | a reference architecture's active composed-of targets of the `abb` and of the `pattern` metatype (or subtypes), each at most 20, with the numbers |
| `withoutComposition` | the warning below: a reference architecture without active composed-of connection to an active ABB or pattern |

Patterns and reference architectures follow the existing level columns (a pattern without level under "No level"), the name filter, the sort and the paging. The empty lists and counts of the other kinds are `[]` and 0, `withoutComposition` false.

**`createContinuumBuildingBlock`:**

- `kind` `pattern` creates an entity of the `pattern` metatype with 0–50 distinct `relatedIds` (each an active pattern, connections of `relatedTo` from the new pattern), `kind` `referenceArchitecture` an entity of `referenceArchitecture` with 0–100 distinct `composedOfIds` (each an active ABB or pattern, connections of `composedOf`), in one atomic batch as today.
- **Errors** as for `refinesIds`: 51 related, 101 composed or a duplicate → 400 naming the list; an entry of another kind, deleted or unknown → 422 naming `relatedIds[i]` or `composedOfIds[i]` (`TARGET_NOT_ALLOWED`, `TARGET_NOT_FOUND`); a list on another kind → 422 naming the list; the kind's part or a needed connection part unset → 422 naming `kind` or the list; `PROBLEM_REQUIRED` and `INDUSTRY_REQUIRED` at the property; nothing stored on a failure.
- **Limits:** related patterns 50 as the other lists; the composition 100, because reference architectures aggregate more building blocks than one ABB refines (the BO examples hold 3 to 6, TOGAF platforms dozens) – a limit against oversized requests, not a business limit; the batch can add more.
- `connectionIds` follow the order of the list.

**SCR-034:**

- **Kind filter:** "All", "ABB", "SBB", "Pattern", "Reference architecture" (only kinds whose part is set), in the URL.
- **Cards:** a pattern shows "Related <names>" with "+n" beyond 20 and no status; a reference architecture shows its status and "Composed of" with the ABBs and the patterns (each "+n" beyond 20) and, with `withoutComposition`, a warning icon labelled with the text of the warning below; the badge of an imported one as for ABBs.
- **Form "New building block":** the kind select offers the four kinds whose part is set; for a pattern the mapped properties ("Problem" marked required while the problem part names a mapped property) and "Related patterns" (multiple selection of up to 50, searched with `kind=pattern`); for a reference architecture the properties ("Industry" required on the industry level, as for ABBs) and "Composed of" (multiple selection of up to 100 ABBs and patterns, searched with `kind=abb` and `kind=pattern` and merged by name), with the warning while none is chosen (saving enabled); errors at their field, also `composedOfIds[i]` at the chosen entry; a 51st related or 101st composed entry is refused with a message.

**Warning of an empty composition:** a reference architecture is **without composition** when it is active, of the `referenceArchitecture` metatype (or a subtype), the parts `referenceArchitecture` and `composedOf` are set, and it is the source of no active `composedOf` connection (or subtype) to an active entity of `abb` or `pattern` (or subtypes). Text: "Reference architecture without ABBs and patterns is an empty blueprint" (de: "Referenzarchitektur ohne ABBs und Muster ist eine leere Vorlage"). `ContinuumNotices.withoutComposition(entityIds)` computes it for `EntityDetails.withoutComposition` (SCR-012, tab "Overview", permanent warning; false in the portal) and for the library. It never blocks; connections are not restricted, so it reveals nothing.

### D7 – Blueprint of a plateau

Migration V68 adds **`plateaus.blueprint_entity_id INTEGER NULL REFERENCES entities (id) ON DELETE SET NULL`** with an index. No CHECK on the status: every plateau may have a blueprint, and a plateau keeps it through its go-live (the new baseline and later the realized plateau show which blueprint they realized).

- **Write:** `PlateauCreate.blueprintId` and `PlateauUpdate.blueprintId` (integer ≥ 1 or null; `PlateauUpdate` replaces it like the other fields, null or missing clears it). A blueprint can be **set, changed or cleared** on every plateau that is not realized – `baseline`, `target` and `transition` (owner decision 2026-12-11), also on the initial baseline at its creation. **Realized** means the status `realized`: the current baseline is not realized and stays editable; it becomes realized only when the go-live of its successor replaces it, and from then on its blueprint is read-only with the rest of the plateau (422 "Realized plateau is read-only", BR-03).
- **Selectable:** a new or changed `blueprintId` must name an active entity of the `referenceArchitecture` metatype (or a subtype) whose `architectureGovernanceStatus` value is `approvedStatus` and readable by the writer without an override role, at the time of the write; otherwise, or with one of the three parts unset, 422 naming `blueprintId` with the detail "The blueprint must be an approved reference architecture." The answer does not tell an unknown, deleted, unapproved or unreadable entity apart. An unchanged `blueprintId` is not checked again, so a plateau whose blueprint was un-approved can still be renamed.
- **Later changes of the reference architecture:** the link stays. Un-approved (`proposed` or `deprecated`): the plateau shows "No longer approved". Deleted (also by the go-live of a retiring delta): the plateau shows "Blueprint deleted" without name or target; a restore brings both back. Removed for good: the FK clears the link. No warning or block on the reference architecture's side (Non-Goals).
- **Read:** `Plateau.blueprint` (`PlateauBlueprintRef` or null): `entityId`, `name` (null while deleted), `state` – `approved`, `not-approved`, `unknown` (a part unset, or the status not readable without an override role) or `deleted`. `listPlateaus` reads all blueprints of the page with one query for names and one for the status values.
- **Target:** `getPlateauBlueprint` (`GET /plateaus/{id}/blueprint`, the read permissions of `getPlateau`): the `blueprint` ref, `abbs` and `patterns` – the active composed-of targets of the reference architecture of the `abb` and `pattern` metatypes (or subtypes), by name then ID, each at most 200 as `ContinuumBuildingBlockRef`, with `abbCount` and `patternCount`. Without blueprint, with a deleted one or with `composedOf` unset: empty lists and 0. 404 for an unknown plateau. Nothing is created, nothing is audited.
- **Audit:** `plateau.created` gains `blueprintId` in its details (null without); `plateau.updated` names `blueprint` in `fields` when it changes. No new event.
- **Optimistic locking:** a blueprint change raises the plateau version as every edit (ADR-052).
- **Concurrency:** the status is checked inside the write transaction; an un-approval committed right after is shown as "No longer approved", which matches "approved at the time of choosing".

### D8 – SCR-065

- **Dialog "New plateau", "Create initial baseline" and "Edit":** for every plateau that is not realized, the baseline included, the optional field "Blueprint" (de "Vorlage"): a search of approved reference architectures (`listContinuumBuildingBlocks?kind=referenceArchitecture&approved=true&q=`, 10 hits) with "Clear"; shown when the continuum model has the three parts of D7 and the person holds `entity:read`; otherwise the current blueprint is shown read-only and sent unchanged. A 422 naming `blueprintId` is shown at the field.
- **Plateau entries:** "Blueprint: <name>" with the badge "No longer approved" or "Blueprint deleted" (no badge for `approved` and `unknown`), on the baseline, the planned and the realized plateaus; the disclosure "Target building blocks" loads `getPlateauBlueprint` on opening and lists "ABBs (n)" and "Patterns (n)" with each name as `EntityName` ("Show details", SCR-012), "+n more" beyond 200 with "Show details" of the reference architecture; nothing for a deleted blueprint.

### D9 – Imported patterns and reference architectures

The origin marking and the write protection of 5b apply to every entity with an origin, so imported patterns, reference architectures and their imported "Composed Of" and "Related To" connections are protected without new code (owner decision 2026-12-11 "applies to the new metatypes too"): name, description and package property values (Pattern Problem, Solution, Context, Consequences, Continuum Level, Maturity Level, ABB Governance Status, Industry) locked with `IMPORTED_READ_ONLY`; organization-own values, documentation and own connections to them (an own reference architecture composed of an imported pattern, a plateau blueprint that is an imported reference architecture) allowed. Verified by tests only.

### D10 – Read restrictions

Following 5b D2:

- **Status values:** the library shows a governance status only when readable (`governanceStatusRestricted` otherwise, override reads audited with the channel `continuum-library` as today); the filter `approved`, the blueprint check and `Plateau.blueprint.state` count a status only when readable **without** an override role and are not audited, so an approval the reader may not see is `unknown` or not selectable, and the answers do not tell restriction from absence.
- **Entities:** deleted entities are never named or counted – not in `related`, the composition lists, the warning, `getPlateauBlueprint` or a deleted blueprint's ref (name null); names of active entities are not restricted (as in catalogs and connections), so naming the blueprint and its building blocks to a plateau reader reveals nothing an entity reader cannot list; plateau readers without `entity:read` see these names too, while property values stay protected (owner decision 2026-12-11).
- **Problem and other text values:** read with the reader's access as every property in SCR-012; the library lists no text values.

### D11 – Authorization and audit

| Operation | Permission | Audit |
|---|---|---|
| `listContinuumBuildingBlocks` | `entity:read` (unchanged) | override reads only (unchanged) |
| `createContinuumBuildingBlock` | `entity:write` and the batch conditions (unchanged) | `entity.created` per entity and connection with one batch ID (unchanged) |
| `getContinuumModel`, `updateContinuumModel` | unchanged | `metamodel.continuum-model-updated` with the new parts |
| `createPlateau`, `updatePlateau` | `plateau:write` (unchanged) | `plateau.created` with `blueprintId`, `plateau.updated` naming `blueprint` |
| `getPlateauBlueprint` (new) | any of `plateau:write`, `plateau:go-live`, `solution:write` | none |
| `getEntityDetails`, `getPortalEntityDetail` | unchanged | unchanged |

Rejected writes write nothing. No new permission and no new audit event type.

## Assumptions and owner answers

- **Owner decision 2026-12-11 (formerly A1) – Blueprint on every plateau:** the baseline included; a plateau keeps its blueprint at the go-live; it can be changed or cleared while the plateau is not realized (D7).
- **A2 – Blueprint changeable:** "only links the plateau" – as every other field of a plateau that is not realized, the blueprint can be changed or cleared by `updatePlateau` with `plateau:write`.
- **Owner decision 2026-12-11 (formerly A3) – Plateau readers see blueprint names without `entity:read`:** the names of the blueprint and of its ABBs and patterns, as entity names in solutions; property values stay protected (D10).
- **A4 – Composition targets of other kinds:** an organization may widen "Composed Of" to other targets; the library, the warning and the target count only ABBs and patterns.

## Data Model

- **`docs/data-model.puml`:** `continuum_model` gains the seven columns of D2; `plateaus` gains `blueprint_entity_id` (FK `entities.id`, `ON DELETE SET NULL`, V68) with a note on D7.
- **`business-objects/architecture-pattern.md`:** realized as entities of "Architecture Pattern" (D1): `problem` mandatory, `solution` optional (owner decision 2026-12-11), `applicability` as "Pattern Context", `relatedPatterns` as "Related To", `maturityLevel` optional; `tags`, `appliedIn` not realized; `scope`, `sourcePackage` as the origin marking of 5b; BR-02 realigned.
- **`business-objects/reference-architecture.md`:** realized as "Reference Architecture" (D1); `composedOf` and `basedOnPatterns` as "Composed Of", `targetIndustry` as "Industry", `governanceStatus` as "ABB Governance Status" (label "Architecture Governance Status"); `instantiatedAs` as the plateau blueprint (D7); BR-03 the warning of D6, BR-04 approved only at the time of choosing.
- **`business-objects/plateau.md`:** attribute `blueprint` (reference to a reference architecture, optional, D7) and relation `instantiates`.

## API Changes (delta to `api/openapi.yaml`)

- **New operation** `getPlateauBlueprint` (`GET /plateaus/{id}/blueprint`, tag "Plateaus", `x-oea-authorization` `anyOfPermissions` `plateau:write`, `plateau:go-live`, `solution:write`); schemas `PlateauBlueprintRef` (`entityId`, `name` string or null, `state` enum `approved`, `not-approved`, `unknown`, `deleted`) and `PlateauBlueprint` (`blueprint` ref or null, `abbs` and `patterns` arrays of `ContinuumBuildingBlockRef` with `maxItems: 200`, `abbCount`, `patternCount` integer ≥ 0).
- **Plateaus:** `Plateau.blueprint` (required, `PlateauBlueprintRef` or null); `PlateauCreate.blueprintId` and `PlateauUpdate.blueprintId` (`[integer, 'null']`, `minimum: 1`); the 422 descriptions of `createPlateau` and `updatePlateau` name `blueprintId`; the descriptions of `listPlateaus`, `getPlateau`, `createPlateau` (audit `blueprintId`), `updatePlateau` (audit `blueprint`).
- **Continuum model:** `ContinuumModel` (required) and `ContinuumModelWrite` gain `pattern`, `referenceArchitecture`, `composedOf`, `relatedTo` (metatype parts), `problem`, `architectureGovernanceStatus` (property parts), `approvedStatus` (value part); the package schema section `continuumModel` the same seven; `continuumModelFilled` the seven enum values; the descriptions of `updateContinuumModel` (distinct element parts, eighteen parts) and of the package section.
- **Library:** `listContinuumBuildingBlocks` `kind` enum with `pattern`, `referenceArchitecture`, new query parameter `approved` (boolean); `ContinuumBuildingBlock.kind` the same enum, `governanceStatus` described for ABBs and reference architectures, new required `related`, `relatedCount`, `composedOfAbbs`, `composedOfAbbCount`, `composedOfPatterns`, `composedOfPatternCount` (arrays `maxItems: 20`, counts `minimum: 0`), `withoutComposition`; `ContinuumBuildingBlockCreate.kind` the same enum, `relatedIds` (`maxItems: 50`), `composedOfIds` (`maxItems: 100`), no `uniqueItems` (5b D8); `ContinuumBuildingBlockCreated.connectionIds` described for all four lists; the descriptions of both operations.
- **Entity details:** `EntityDetails.withoutComposition` (boolean, required); the descriptions of `getEntityDetails` and `getPortalEntityDetail` (always false in the portal).
- **Codes:** `PROBLEM_REQUIRED` in the descriptions of `batchWriteEntities`, `saveDiagramView`, `createContinuumBuildingBlock`, `previewEntityRestore`, `restoreEntity`, `createSolutionDelta`, `updateSolutionDelta` and the planned `createEntity`, `replaceEntity`, `patchEntity`, `upsertEntityByExternalId` (their `x-oea-status: planned` stays); `INDUSTRY_REQUIRED` described for reference architectures wherever it is named.
- **Tag** "Enterprise Continuum" names change us-109-patterns-reference-architectures.
- **Unchanged:** no other operation is added or removed; no `x-oea-authorization` of an existing operation changes; no planned operation becomes implemented.

## Security

- **Authorization:** D11; `getPlateauBlueprint` reads with the plateau read permissions; the blueprint write rides on `plateau:write`; `check_openapi_authorization.py` and its test cover the new operation (one more implemented operation in the summary line).
- **Audit:** D11; `docs/audit-event-catalog.md` updates `plateau.created` / `plateau.updated` and `metamodel.continuum-model-updated`.
- **Information leak:** D10; the 422 of a blueprint does not reveal whether an entity exists, is deleted or carries a status the writer may not read.
- **Input limits:** `relatedIds` 0–50 and `composedOfIds` 0–100 distinct (51, 101 and duplicates → 400); `blueprintId` an integer ≥ 1 or null (0 → 400); `approved` a boolean (another value → 400); the new text properties 3000, 5000, 2000 and 2000 characters (one more → 422 naming the property); names 1–255 and descriptions 2000 as every entity; `getPlateauBlueprint` lists at most 200 per group, the library 20 per list; the existing `q` 0–100, `pageSize` 1–200.
- **Integrity:** the blueprint check and the rules run inside the write transaction; the FK clears a link to an entity removed for good.

## Risks / Trade-offs

- **Relabelling "ABB Governance Status":** organizations see "Architecture Governance Status" after the update; the name stays for references. Accepted for one lifecycle of ABBs and reference architectures.
- **Blueprint check without override:** a holder of an override role who reads statuses through it cannot choose a reference architecture whose status they read only that way; deliberate, as in 5b D2.
- **`listPlateaus` cost:** two additional queries per list (names and statuses of the blueprints); plateaus are few.
- **Package update on SCR-030:** the update to 1.1.0 is a manual step of the metamodel administrator; the library hides the new kinds until their parts are set.
