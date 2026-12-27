---
title: Metamodel packages
covers:
  screens: []
  stories: [US-033, US-057, US-063, US-064, US-075, US-076, US-083]
---

# Metamodel packages

A new instance has no entity types. Before anyone can capture entities, you import a metamodel: the shipped starter package or a package of your own.

Importing packages requires the permission `metamodel:write`, which only the role `metamodel-admin` holds – not the local system admin account. Map an IdP group to `metamodel-admin` (see [Roles and permissions](./roles-and-permissions)); as a privileged role, it needs a second factor at the identity provider.

## Import the starter configuration

OEA ships the starter package `oea-starter-togaf-classic` with the entity types Application Component, Application Service, Data Object, Technology Component, Technology Service, System Software and Network Node, each with the property *Status*. Version 1.5.0 adds the data lineage types (see [Lineage types](#lineage-types)). Version 1.4.0 adds the four [layers](./metamodel-editing#layers) *Business*, *Data*, *Application* and *Technology* with German names and assigns them to the entity types: *Application Component* and *Application Service* to Application, *Data Object* to Data, and *Technology Component*, *Technology Service*, *System Software* and *Network Node* to Technology (*Composition* has none). Importing it again into an instance that has an own layer of the same name, for example *Business*, is refused as a conflict; rename or delete that layer first. Version 1.3.0 adds the connection type *Composition*, marked as the [composition](./metamodel-editing#composition) of the hierarchy of components. Version 1.2.0 adds the two system-defined viewpoints *Application Landscape* and *Technology Landscape* in ArchiMate (see [Viewpoints in packages](#viewpoints-in-packages)). Version 1.1.0 brought German labels for its entity types, *Status* and its values, and English labels for the values (see [Translating labels](./metamodel-editing#translating-labels)). An instance that imported an earlier version receives the labels and viewpoints by importing the package again.

Besides the TOGAF package, OEA ships the starter package `oea-starter-bpmn` (see [The BPMN starter package](#bpmn-package)). While the instance has no entity type, the start page shows *Import starter configuration* to a person with `metamodel:write`. Choose *Import* next to the package; the page confirms how many entity types are now available.

<Screenshot name="starter-import" alt="Start page with the starter configuration ready for import" />

Through the API:

```bash
curl "${auth[@]}" "$OEA/metamodel/starter-packages"                    # list with summary
curl "${auth[@]}" -X POST "$OEA/metamodel/starter-packages/oea-starter-togaf-classic/import"
curl "${auth[@]}" "$OEA/metamodel/metatypes"                                       # imported entity types
```

## Import a starter package later {#starter-packages-section}

A starter package can also be imported into an instance that has entity types already, for example the BPMN package next to the TOGAF package. Choose *Metamodel* in the menu *Metamodel* and the section *Starter packages* (for holders of `metamodel:write`). It lists the shipped packages with name, version, description, the number of entity types and properties, and whether the package is imported, with the version of the last import. Choose *Import* next to a package that is not imported and confirm. A package that is imported in an older version than the shipped one shows *Update to* and the shipped version, for example *Update to 1.5.0*, instead: it imports the shipped version with the strategy `merge`, adds the new content and keeps the IDs of the existing types and the viewpoint, so that diagrams, layouts and entities stay unchanged and get no conflicts. The page then shows how many elements were created; the entity types appear in the metamodel at once. If a name of the package is already taken, by your organization or by another package, nothing is imported and the section lists the conflicting names; rename or delete your own element and try again. The section is available while the metamodel is [locked](./metamodel-editing#lock-mode), as every package import is.

## Lineage types in the TOGAF package {#lineage-types}

Version 1.5.0 of `oea-starter-togaf-classic` adds what [data lineage](../usage/data-lineage) needs; the package then lists ten entity and connection types:

- the connection type *Data Flow* between *Application Component*, *Application Service*, *Technology Component* and *System Software* (their subtypes included), in both directions, with the optional properties *Protocol* (`REST`, `SOAP`, `JDBC`, `FTP`, `Kafka`, `SFTP`, `other`), *Frequency* (`realtime`, `hourly`, `daily`, `weekly`, `on-demand`), *Personal data categories* (up to 500 characters) and *Transformation description* (up to 1000 characters);
- the connection type *Carries Data* from a *Data Flow* to a *Data Object*;
- three optional properties on *Data Object*: *Data classification* (`public`, `internal`, `confidential`, `restricted`), *Personal data categories* and *Data owner* (up to 255 characters). Nothing is mandatory, so no existing data object becomes incomplete;
- *Data Flow* in the viewpoints *Application Landscape* and *Technology Landscape* (ArchiMate *Flow*); *Carries Data* is in no viewpoint;
- German labels, and the section `lineageModel`, which fills the [lineage model](./metamodel-editing#lineage-model) with *Data Object*, *Data Flow* and *Carries Data*.

**Names:** if your organization has an own entity or connection type *Data Flow* or *Carries Data*, or an own property *Protocol* or *Frequency*, the update to 1.5.0 is refused with `409` and nothing is imported, because content of others is never overwritten. Rename your own element first, then update. The update keeps all entities, values and diagrams.

The BPMN package 1.2.0 brings no new types; its section `lineageModel` names the *Data Input Association* and the *Data Output Association* as data input and data output.

A package of your own can fill the parts in the same way with `lineageModel`: per part the ID of an entity type of the package (*dataObject*) or of a connection type (*dataFlow*, *carriesData*, *dataInput*, *dataOutput*); another type or one of the wrong kind answers `422` naming `/lineageModel/<part>`. The import fills only parts that are not set, lists them in `lineageModelFilled` and audits them as `metamodel.lineage-model-updated` with `cause: package-import`.

## The BPMN starter package {#bpmn-package}

The package `oea-starter-bpmn` (*BPMN 2.0 process modeling*) brings the types of business process models:

- 28 entity types: the *BPMN Data Object* (with the optional property *Collection*) and the *BPMN Data Store* (see [Data objects and data stores](../usage/diagrams#data-objects)), *Process*, *Pool*, *Lane*, the activities *Task*, *User Task*, *Service Task*, *Send Task*, *Receive Task*, *Business Rule Task*, *Script Task*, *Sub-Process* and *Call Activity*, the events *Start Event*, *Message Start Event*, *Timer Start Event*, *End Event*, *Message End Event*, *Terminate End Event*, *Intermediate Catch Event* and *Intermediate Throw Event*, the gateways *Exclusive Gateway*, *Parallel Gateway*, *Inclusive Gateway* and *Event-Based Gateway*, and the artifacts *Text Annotation* and *Group*. The task variants have the base type *Task*, the start event variants *Start Event* and the end event variants *End Event*, so that a rule for *Task* also covers *User Task* and the subtypes of your organization.
- the connection types *Sequence Flow*, *Message Flow*, *Association* (from a text annotation), *Calls* (from a call activity to a process) and *References Process* (from a pool to a process), each limited to BPMN elements as source and target; the *Data Input Association* (from any entity type to a task) and the *Data Output Association* (from a task to any entity type), whose open ends let the TOGAF *Data Object* take part without a dependency between the packages, with the properties *Transformation type* (`create`, `enrich`, `overwrite`, `delete`, `read-only`), *Affected attributes* (up to 5049 characters, one per line) and *Condition* (up to 2000 characters) on the output association; and *Realized By* (from any entity type to any entity type, for example from a data store to a *System Software*). The properties of the package are *Association direction* (`none`, `one`, `both`), *Group category* (up to 255 characters), *Collection*, *Transformation type*, *Affected attributes* and *Condition*;
- German labels for all of them, and the system-defined viewpoint *Process Model (BPMN 2.0)* with the notation BPMN 2.0, all these types, BPMN symbols and default sizes. The viewpoint keeps its English name in every language.

**What the package leaves out:** organizational units, roles and the [assignment of lanes](../usage/diagrams#assignments) come with the [organization package](#organization-package). Version 1.2.0 adds the section `lineageModel`; version 1.1.0 added the data types; version 1.0.0 had none. The viewpoint of the package is read-only: to draw the TOGAF *Data Object* as a data object, create a viewpoint of the notation BPMN 2.0 that allows it (see [Data objects and data stores](../usage/diagrams#data-objects)). **Containment is the hierarchy of the entities:** a lane is a child of its pool, a task a child of its lane; the package defines no composition connection, so with this package alone no connection is created for the hierarchy. If the TOGAF package is imported, its connection *Composition* is created as for other entities. The types are imported types like any other: read-only, but you can add properties and subtypes. Import the package from the start page or from the section *Starter packages*; the package and the TOGAF package can be imported in any order.

Through the API, the list of the packages is sorted by `packageId`, so look a package up by its identifier, not by its position.

## The organization starter package {#organization-package}

The package `oea-starter-organization` (*Organization model*) names who performs and who is responsible, in a BPMN diagram and for any architecture object:

- the entity types *Organizational Unit*, *Role* and *Person* (the property *Account ID* of the person has up to 255 characters; it is the property [that links an account to the person](./property-visibility#account-mapping)), and the connection types *Belongs To* (to an organizational unit), *Performs Role* (to a role) and *Responsible* (to a person), each from **any** entity type – a lane, an *Application Component* or any other – so that the package needs neither the BPMN nor the TOGAF package. *Responsible* names persons only, no roles or organizational units. The hierarchy of organizational units is the hierarchy of the entities;
- German labels, no viewpoint;
- the section `organizationModel`, which fills the [organization model](./metamodel-editing#organization-model) of the instance: the import sets the six parts that are not set yet and never overwrites a part that is. The import result lists them in `organizationModelFilled`, and one audit event `metamodel.organization-model-updated` with `cause: package-import` records them.

The package can be imported alone or next to the other packages. A package of your own may fill the parts in the same way with `organizationModel`: per part the ID of an entity type of the package (*orgUnit*, *role*, *person*) or of a connection type (*belongsTo*, *performsRole*, *responsible*); another type or one of the wrong kind answers `422` naming `/organizationModel/<part>`.

## The continuum starter package {#continuum-package}

The package `oea-starter-continuum` 1.3.0 (*Enterprise Continuum building blocks*) brings the types of the [Enterprise Continuum](../usage/continuum) and no building block:

- the entity types *Architecture Building Block* (ABB), *Solution Building Block* (SBB), *Architecture Pattern* and *Reference Architecture* with the category *Continuum* and these properties: *Continuum Level* (*foundation*, *common-systems*, *industry*, *organization*), *Industry* (up to 100 characters), *Maturity Level* (*experimental*, *emerging*, *established*, *industry-standard*), *ABB Governance Status* (*proposed*, *approved*, *deprecated*), *SBB Governance Status* (*approved*, *acceptable*, *deprecated*, *prohibited*), *Specifications* (up to 10000), *Vendor* (up to 255), *Product Version* (up to 100) and *Evaluation Notes* (up to 3000), *Pattern Problem* (up to 3000, shown as *Problem*), *Pattern Solution* (5000), *Pattern Context* (2000) and *Pattern Consequences* (2000). *ABB Governance Status* serves ABBs and reference architectures and is labelled *Architecture Governance Status*. An ABB needs *Continuum Level*, *Maturity Level* and *ABB Governance Status*, and *Industry* when the level is *industry*; an SBB needs *SBB Governance Status*; a pattern needs *Pattern Problem*; a reference architecture needs *Continuum Level*, *Maturity Level* and *ABB Governance Status*, and *Industry* when the level is *industry*;
- the entity type *TRM Category* with the properties *Evaluation Criteria* (up to 2000 characters) and *Last Reviewed* (a date) for the [Technical Reference Model](../usage/continuum#trm), and the connection types *Preferred Standard*, *Accepted Alternative* and *Deprecated Option* (category to SBB) and *Classified In* (any element to a category), besides *Refines* (ABB to ABB), *Implements* (SBB to ABB), *Instance Of* (from any entity type to an SBB) *Conforms To* (from any entity type to an ABB), *Composed Of* (from a reference architecture to ABBs and patterns; not a composition, the parts exist on their own) and *Related To* (from a pattern to a pattern);
- English and German labels, the system-defined viewpoint *Enterprise Continuum* (ArchiMate, building blocks, patterns and reference architectures as boxes, *Refines* as specialization, *Implements* as realization, *Composed Of* as aggregation, *Related To* as association), and the section `continuumModel`, which fills the [continuum model](./metamodel-editing#continuum-model): the import sets the twenty-six parts that are not set yet (including the value *deprecated* of the SBB governance status as the deprecated value) and never overwrites one that is. The import result lists them in `continuumModelFilled`, and one audit event `metamodel.continuum-model-updated` with `cause: package-import` records them.

The package can be imported alone or next to the other packages. The property names are prefixed (*Pattern Problem* and not *Problem*), so that likely names of your own properties stay free; the names *Industry*, *Pattern Problem* and the other properties of the package must be free: an own property of the same name makes the import fail with `409` naming it. A package of your own may fill the parts in the same way with `continuumModel`: per part the ID of an entity type (*abb*, *sbb*, *pattern*, *referenceArchitecture*), of a connection type (*refines*, *implements*, *instanceOf*, *conformsTo*, *composedOf*, *relatedTo*), of an enum property (*continuumLevel*, *governanceStatus*, *architectureGovernanceStatus*), of a string or text property (*industry*, *problem*) or of an enum value of the property of the part above it (*industryLevel*, *prohibitedStatus*, *deprecatedStatus*, *approvedStatus*), all of the package; anything else answers `422` naming `/continuumModel/<part>`.

**Update from 1.0.0.** *Update to 1.1.0* in the section *Starter packages* adds the four types, the four properties, the viewpoint entries, the labels and the seven new parts of the continuum model that are not set. Every ID of 1.0.0, every building block, every value and every diagram stays; a label you gave an element yourself stays too (the package label of *ABB Governance Status* becomes *Architecture Governance Status*). Until the update, the library hides the new kinds.

**Update from 1.1.0.** *Update to 1.2.0* changes no entity type, property, value, label or viewpoint: it only fills the deprecated value of the continuum model when it is not set, which the standards drift of the [conformance analysis](../usage/continuum#conformance-analysis) needs. Every ID, every building block and every diagram stays. A deprecated value you set yourself stays; set it in the [continuum model](./metamodel-editing#continuum-model) if you do not update.

**Update from 1.2.0.** *Update to 1.3.0* adds the type *TRM Category*, its two properties, the four connection types, their labels and the seven new parts of the continuum model that are not set (*trmCategory*, *classifiedIn*, *preferredStandard*, *acceptedAlternative*, *deprecatedOption*, *evaluationCriteria*, *lastReviewed*). Every ID, building block and diagram stays; a part you set yourself stays. Until the update, the page *Technical Reference Model* shows the incomplete model. A package of your own may fill the seven parts with `continuumModel` in the same way (the types of the package, the properties *evaluationCriteria* as text and *lastReviewed* as date).

## Import your own package

Building blocks and TRM categories come in [content packages](./continuum-packages), not in metamodel packages.

Packages of your own use the same JSON format (`MetamodelPackage`, with `packageId`, `packageVersion`, `publisher` and stable UUIDs per element). Import them with `POST /metamodel/import`:

- A package is imported completely or not at all. Imported content gets the scope `imported` and the package as origin.
- Importing the same package again updates its own content. Content of another package or of your organization is never overwritten; the answer is `409` with the problem type `urn:oea:problem:package-conflict` and the list of conflicts in `conflictList`, and nothing of the package is stored.
- A package can name a base type for an entity type (`baseMetatypeId`): an entity type of the same package or a built-in one. Your own properties on its entity types are kept or removed according to the re-import setting (see [Editing the metamodel](./metamodel-editing)).
- Packages larger than `oea.metamodel.import.max-size` (default 10 MB) are rejected with `413`; faulty JSON or content that does not match the format with `422` and the location of the problem.
- A package can bring labels per language in `i18nBundles`, keyed as in [Translating labels](./metamodel-editing#translating-labels), but only for its own elements. A re-import replaces them; your own labels stay.
- The strategy `replace` and shape assignments are not supported yet (`422`).

Every import writes the audit events `metamodel.package-imported` and `metamodel.metatype-imported` with one batch ID.

## Composition in packages {#composition-in-packages}

A connection type of a package may carry `isComposition: true`; a package has at most one. The import is refused when the instance already has another marked connection type. A re-import of the same package moves or removes the mark with the package.

## Layers in packages {#layers-in-packages}

A package can bring architecture layers in `architectureLayers`: each with a stable `id`, a `name` of up to 100 characters and an optional `sortOrder`. The entity types of the package refer to them by `architectureLayerId`. The import installs them as read-only layers with the package as origin (see [Layers](./metamodel-editing#layers)).

- A package has at most 20 layers, and together with the layers of your organization the instance has at most 20 (`422` otherwise). Names are unique within the package regardless of case; an entity type that refers to a layer outside the package is rejected with `422`.
- A layer whose ID or name belongs to a layer of your organization or of another package answers `409` with `package-conflict`, and nothing is imported.
- New layers are placed behind the existing ones in the order of `sortOrder`; layers that are already there keep their position.
- Importing the same package again updates its layers. A layer the new version no longer has is deleted, and every entity type that had it – also those of your organization – loses its layer. Layers of your organization are kept.
- The import result counts the created, updated and deleted layers (`layersCreated`, `layersUpdated`, `layersDeleted`) and the entity types that lost a layer (`layerAssignmentsCleared`). Labels for a layer go in `i18nBundles` under the key `architecture-layer.{id}.name`.

## Viewpoints in packages {#viewpoints-in-packages}

A package can bring viewpoints in `viewpoints`: each with a stable `id`, `name`, optional `description`, `notation`, the allowed `metatypeIds` and `connectionTypeIds` (types of the package or of the instance), optional `mappings` and optional default `sizes` in pt (`metatypeId` with `width` and `height`, or `length`; see [Viewpoints](./metamodel-editing#viewpoints)), the optional `defaultRouting` (`orthogonal`, `straight` or `curved`; without it `orthogonal`; an unknown value rejects the package with 422) and the optional `askNewParent` (`true` or `false`; without it the global setting applies). The import installs them as system-defined, read-only viewpoints with the package as origin (see [Viewpoints](./metamodel-editing#viewpoints)).

- A viewpoint has the same limits as one of your own: name up to 255 characters, description up to 1000, at most 500 entity types, 500 connection types, 1000 mappings and 1000 sizes, sizes of 1 to 2000 pt and colors as `#rrggbb`. A violation or an unknown type is rejected with `422` naming the viewpoint, a faulty size also `sizes`. `defaultWidth` and `defaultHeight` in a mapping are ignored.
- Importing the same package again updates its viewpoints, also when one was renamed, and deletes those the package no longer contains, together with their [diagrams](../usage/diagrams), the deleted ones included; the entities stay. Viewpoints of your organization or of another package are never overwritten: the same ID or name answers `409`.
- The import result counts the created, updated and deleted viewpoints and, as `diagramsDeleted`, the diagrams that were deleted with them. A rejected import deletes nothing.
