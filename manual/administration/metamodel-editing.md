---
title: Editing the metamodel
covers:
  screens: [SCR-030, SCR-031]
  stories: [US-075, US-076, US-032, US-057, US-034, US-035, US-036, US-037, US-135, US-090, US-091, US-092, US-093, US-137, US-140, US-154, US-156, US-070, US-073, US-079, US-189]
---

# Editing the metamodel

Besides importing packages (see [Metamodel packages](./metamodel-packages)), you maintain the entity types and properties of your own organization on the page *Metamodel* of the web portal. Everyone with read access (permission `entity:read`, for example the role `viewer`) sees the metamodel there; changes need `metamodel:write` (role `metamodel-admin`). Every change is recorded in the audit trail with your name.

## The metamodel page {#the-metamodel-page}

Choose *Metamodel* in the menu *Metamodel*. The page has these sections:

| Section | Content |
|---|---|
| Entity types | the list of all entity types with abbreviation and origin, and the selected entity type with its properties |
| Properties | all properties with data type, category, values and limits |
| Categories | the categories that group properties |
| Layers | the [architecture layers](#layers) that entity types belong to |
| Organization model | the [organization model](#organization-model): which types play the parts of an assignment |
| Lineage model | the [lineage model](#lineage-model): which types play the parts of data lineage |
| Continuum model | the [continuum model](#continuum-model): which types, properties and values play the parts of the Enterprise Continuum, patterns and reference architectures included |
| Document collections | the [document collections](#document-collections) with their chapter templates |
| Viewpoints | the [viewpoints](#viewpoints) with their notation |
| Translations | the names of all elements per language |
| Starter packages | the packages shipped with OEA and their [import](./metamodel-packages#starter-packages-section) (administrators only) |
| Changes | who changed the metamodel and when (administrators only) |
| Settings | the lock mode, and what happens to your own properties when a package is imported again (administrators only) |

The origin tells you what you may change: *Own* content belongs to your organization. *Built-in* content is part of OEA, and content of a package (*Package oea-starter-togaf-classic 1.1.0*) comes from an import. Built-in and imported content is read-only; you can still add your own properties to such entity types. On a narrow screen, the page shows the list and the selected entity type one after the other.

<Screenshot name="metamodel-entity-type" alt="Metamodel page with the list of entity types and the selected entity type Security Zone with its properties" />

## Entity types

The field *Search…* above the list narrows it to the entity types whose name, translated name or abbreviation contains your text, regardless of upper and lower case; *Nothing found.* means that none does. Choose an entity type in the list to see its properties.

1. In *Entity types*, choose *New*.
2. Enter the name, an optional abbreviation of up to 10 characters, the sort order, an optional base type and an optional [layer](#layers).
3. Choose *Save*. The entity type appears in the list and can be used for entities and catalogs at once.

<Screenshot name="metamodel-entity-type-new" alt="Dialog New entity type with name, abbreviation, sort order, base type and layer" />

- Names are unique across all entity types, regardless of upper and lower case: *application component* is rejected while *Application Component* exists.
- You change (*Edit*) and delete (*Delete*) only your own entity types.
- An entity type with entities – also deleted ones –, one used by a catalog or one that is the base type of another type cannot be deleted. The message names the number of entities.

### Connection types {#connection-types}

A connection type describes directed relationships that are objects of their own: a data flow between two applications with its protocol, a network connection, or "a security zone contains technology components". Its entities – connections – always have one source and one target.

1. In *Entity types*, choose *New* and switch on *Connection type*. This cannot change later.
2. Under *Allowed sources* and *Allowed targets*, choose the entity types a connection may start and end at. Leave a list empty to allow every entity type.
3. Choose *Save*. The list marks the type with *Connection*, and its detail names the allowed sources and targets.

- An allowed entity type also allows its subtypes.
- A connection type may itself be an allowed source or target, so that one connection can start or end at another (for example, a data flow branching off another one). To allow the type itself, edit it after creating it.
- A relation between entity types, such as *contains*, is a connection type. There are no cardinalities.
- The base type of a connection type is a connection type, the base type of another entity type is not.
- An entity type that is an allowed source or target of a connection type cannot be deleted; remove it from the connection type first.
- Connections are written through the API, see [Writing entities in batch](../usage/entities-batch#connections).

### Composition {#composition}

One connection type of the instance can be marked as *Composition*. When someone places a component under another one in the [browser](../usage/navigation#arrange-components), OEA then creates a connection of this type from the parent to the child, if the type allows both entity types (see above). Without a marked type, only the hierarchy is stored.

1. Open a connection type of your own and switch on *Composition* (also when creating it).
2. Choose *Save*. Changing the mark is a change of the type and raises its version.

At most one connection type of the instance is the composition; marking a second one, an entity type or a type of a solution extension is refused. The starter package brings the connection type *Composition*, already marked and without restriction of its endpoints. The built-in entity type *Structuring aid* is read-only and has no properties; it cannot be a base type or an allowed source or target.

### Mandatory connections {#mandatory-connections}

Some information is a relation and not a value: every application should belong to a domain, for example. Domains are entities of an entity type of your own. For such a rule, make the connection mandatory.

1. Open the entity type that needs the connection, also an imported one, and choose *Add mandatory connection* in the section *Mandatory connections*.
2. Choose the *Connection type*. The list offers the types that allow this entity type, with the direction: *outgoing* when the entity is the source, *incoming* when it is the target.
3. If needed, choose the *Type at the other end*, for example *Domain*. *Any type* accepts every connection of this type.
4. Choose *Save*.

- The rule also applies to the subtypes, where it shows *Inherited from*. A subtype of the connection type or of the type at the other end fulfils it.
- Existing entities stay. One without the connection is **incomplete**: its details, its shape in a diagram and the [message log](../usage/interface#message-log) name the missing connection.
- Changing an incomplete entity requires the connection, unless it is added in the same step. A batch reports `MANDATORY_CONNECTION_MISSING`, see [Writing entities in batch](../usage/entities-batch#mandatory-connections). Add the missing connection in the [properties panel](../usage/interface#edit-in-panel) or draw it on a diagram.
- The last connection that fulfils a rule cannot be deleted, nor can the entity at its other end. Create another one first.
- The connection type must keep allowing the entity type. Changing it otherwise, or deleting a type that a rule names, is refused until you remove the rule.
- An entity type has at most 20 mandatory connections of its own.

### Base types

An entity type inherits all properties of its base type and of the base type's own base types. The detail names the base type, and inherited properties show *Inherited from* with the base type. A property may appear only once in a chain; base types cannot form a cycle. Packages can name a base type of the same package or a built-in one.

If you change the base type of your own entity type, it loses the properties of the old base type – with their values, see below – and gains those of the new one.

## Properties

1. In *Properties*, choose *New*.
2. Enter the name and choose the data type: *Text (short)*, *Text (long)*, *Whole number*, *Yes/no*, *Date*, *URL* or *Selection list*. Depending on the type, you set a maximum length, a minimum and maximum, or a pattern (a regular expression).
3. For a selection list, enter the values one by one and choose *Add*.
4. Choose *Save*.

<Screenshot name="metamodel-property-new" alt="Dialog New property of type selection list with the values low, medium and high" />

- OEA derives a storage name from the name, for example `trust_level`. It is used in reports and never changes, even if you rename the property.
- You cannot change the data type once entities have values for the property, also in their history.
- In an existing selection list, you add and delete values directly in the dialog. Entities that have a deleted value lose it.
- A property that is still assigned to an entity type cannot be deleted. A property that appears in the history of entities is retired instead: it disappears from the lists, and its name stays taken.
- *Categories* group properties; a category with properties cannot be deleted.
- A property whose values only some persons may see carries the badge *Restricted*; its dialog shows the visibility read-only. Security administration changes it on the page [Property visibility](./property-visibility).

## Assigning properties to entity types

1. Select the entity type and choose *Add property*.
2. Choose one of your own properties, the necessity, the date from which it applies and an optional default value.
3. Choose *Save*.

<Screenshot name="metamodel-mapping-new" alt="Dialog Add property with the property, the necessity Mandatory and the valid-from date" />

- You assign your own properties to any entity type, also to imported and built-in ones. The properties of a package stay unchanged.
- The necessity is *Mandatory*, *Warning* or *Optional*.

### A new mandatory property

Assigning a mandatory property always succeeds, even if entities exist. OEA marks every existing entity of the type and its subtypes without a value; the confirmation states their number. A marked entity keeps working until someone changes it: saving it without the value is rejected. Setting the value removes the mark.

Mandatory properties are checked only where the writer can change them. Properties with restricted visibility cannot be written yet, so they are never reported as missing.

### Changing the necessity by effective date

A metamodel evolves: a property that is optional today can become mandatory from a certain date. In the row of the property, choose *Add dated entry* and enter the new necessity and the date from which it applies.

- The earlier entries stay; the entry with the latest date not after today applies. Each entry shows its state: *active*, *future* or *past*. *Show past entries* lists the entries that no longer apply. A second entry with the same date is rejected.
- A date in the past applies at once. On a future date, OEA marks the entities without a value when the date is reached – at the latest about ten minutes after midnight (UTC). If a property is no longer mandatory, its marks disappear.
- This also works for the properties of a package, for example to make *Status* mandatory. Your entry is your own; the package stays unchanged. If the package itself brings an entry on the same date, yours wins.
- Entries are made on the entity type that holds the property, not on its subtypes.
- To correct an entry, remove it and add a new one. Removing one of several entries of a property deletes no values.

### Removing a property {#removing-a-property}

You can always remove your own entries of a property (*Remove entry*).

::: warning Values are deleted
If the entity type then no longer has the property and entities of the type or its subtypes have values for it, these values are deleted. Every affected entity gets a new version; the removed value remains visible in its history. The dialog warns you before. Deleting a value of a selection list works the same way for the entities that hold this value.
:::

If active [solutions](../usage/solutions) use the values, the dialog lists them after your first confirmation, and you decide for each one. This also applies when a changed base type takes properties away:

- **Apply to this solution:** the values are removed from the changes of the solution as well. A modification that changed nothing else is removed.
- **Keep as snapshot:** the solution keeps the property, or the value of the selection list, until its go-live. Its changes keep their values and can still set them. At the go-live, each such value is either discarded or becomes an [open issue](../usage/solutions#open-issues).

Solutions that work toward the same [plateau](../usage/plateaus) are decided together: the dialog asks once for the plateau and names its solutions. A solution without a plateau is still asked on its own.

A property that a solution keeps as a snapshot cannot be deleted until that solution went live. Changes inside the extension of a solution, and package imports, do not ask.

## Layers {#layers}

Architecture layers sort entity types by their kind of content, for example *Business*, *Data*, *Application* and *Technology*, and charts on dashboards group by them. The section *Layers* of the metamodel page lists the layers of the instance in their order, with their origin and the number of entity types that have each; everyone who may read the metamodel sees them. An entity type has at most one layer, or none; you set it in the dialog of the entity type (*Layer*), and the list and the detail of the entity type show it.

1. In *Layers*, choose *New* and enter the name.
2. Choose *Save*. The layer appears at the end of the list.
3. Move a layer with the arrows, rename it with the pencil or delete it with the bin.

- The name has 1 to 100 characters and is unique regardless of upper and lower case: *business* is rejected while *Business* exists.
- An instance has at most 20 layers. At the limit, *New* is switched off.
- You change only your own layers. Layers of a [package](./metamodel-packages#layers-in-packages) (for example those of the starter package) are read-only, and so are the entity types of a package: to give an imported entity type another layer, import a new version of the package.
- A layer that an entity type – of the instance or of a solution extension – still has cannot be deleted. The message names the number of entity types; remove the layer from them first.
- In a [locked](#lock-mode) metamodel, layers cannot be changed either; the section stays readable.
- Layers have translations like other elements: open [Translations](#translating-labels) and enter the name per language.

## Viewpoints {#viewpoints}

A viewpoint names the entity types and connection types that belong to a view, for example "Application Landscape" with applications, data objects and their data flows, together with its notation and the element each type is drawn with. The section *Viewpoints* of the metamodel page lists them in two groups; everyone who may read the metamodel sees them:

- **System-defined:** viewpoints installed by a [metamodel package](./metamodel-packages#viewpoints-in-packages), marked with a lock and their package. They are read-only; only a new version of their package changes them.
- **Organization:** the viewpoints of your organization.

You need the permission `viewpoint:manage` (for example the role `enterprise-architect`) to change viewpoints; the [lock mode](#lock-mode) of the metamodel does not apply to them.

- *New viewpoint* asks for a name (up to 255 characters, unique regardless of upper and lower case), an optional description (up to 1000 characters), at least one entity type and any number of connection types of the instance.
- *Notation* is *Generic*, *ArchiMate 3*, *UML* or *BPMN 2.0*. Viewpoints created before notations existed have *Generic*.
- *Notation mapping* is optional: for each selected type you choose an *Element* of the notation, for example *Application Component* of ArchiMate, and optionally a *Color*. The list offers only the elements of the chosen notation that fit the type (shapes for entity types, relationships for connection types) and the generic box or arrow. A type without an element is drawn as a generic box, a connection type as a generic arrow. Changing the notation clears the elements that no longer fit.
- *Ask 'New parent?'* decides whether the [diagram editor](../usage/diagrams#nested-shapes) asks when a shape is moved into a container or out of it: *Global setting* (the default), *Ask* or *Do not ask*. The global setting is the switch *Ask 'New parent?' when moving shapes* in the section *Diagram settings* above the list; it is on by default. A viewpoint overrides the global setting only with *Ask* or *Do not ask*. Everyone who may read the metamodel sees the global setting; changing it needs `viewpoint:manage`, and the switch is not shown to others. A system-defined viewpoint takes the value from its package.
- *Course of new connections* decides how a new connection in a [diagram](../usage/diagrams#connections) runs: *Right-angled* (preselected), *Straight* or *Curved*. It sets the course of new edges only; edges that exist keep theirs. A system-defined viewpoint takes the value from its package, and the list shows it.
- *Default sizes* are optional and independent of the notation mapping. For each entity type you can enter a *Width* and a *Height* in pt (1 to 2000, both or neither), for each connection type a *Length* in pt (1 to 2000), which is the distance at which a connected new element is placed from its source. A type without a size gets 90 × 30 pt, a connection type 90 pt, whatever its element; the empty fields show these values. Changing the notation keeps the sizes, and removing a type from the viewpoint removes its sizes.
- *Edit* changes them. If someone else changed the viewpoint meanwhile, the dialog shows the [current state](#concurrent-changes).
- *Delete* removes the viewpoint after a confirmation. If [diagrams](../usage/diagrams) use the viewpoint, the confirmation says how many *diagrams will be deleted with the viewpoint*; they are deleted for good, the deleted ones included, and the entities stay. A viewpoint that no diagram uses is deleted without this warning.
- When you remove an entity type or connection type from a viewpoint that diagrams use, the dialog warns *N diagrams affected – their shapes of removed types become conflicts*. N is the number of diagrams that show a shape or edge of a removed type; a diagram that shows none, or only shapes of deleted entities, is not counted, and without such diagrams there is no warning. The warning does not block saving. Their shapes and edges become *conflicts*: until they are removed from the diagram or the type is allowed again, the diagram cannot be saved (see [Change the viewpoint](../usage/diagrams#change-the-viewpoint)). Through the API, `POST /admin/viewpoints/{id}/affected-diagrams/query` (`viewpoint:manage`) counts them for the allowed types you propose in `metatypeIds` and `connectionTypeIds` (at most 500 each, 400 beyond); it only reads and answers `{"count": N}`.

When an entity type is deleted, it disappears from the viewpoints that named it, together with its mapping.

Through the API, `GET /admin/diagram-settings` reads the global setting `askNewParent` with its version as `ETag` (`entity:read` or `viewpoint:manage`), and `PUT /admin/diagram-settings` with `If-Match` changes it (`viewpoint:manage`; 412 for a stale version, 428 without one). A change is recorded as `diagram.settings-updated` with the old and the new value; writing the current value changes nothing. A viewpoint carries `defaultRouting` (`orthogonal`, `straight` or `curved`; a write that omits it stores `orthogonal`, an unknown value answers 400; a change is named among the `fields` of `viewpoint.updated`) and `askNewParent`: `true`, `false` or `null` for the global setting; a write replaces it like the other fields, so an omitted value stores `null`. A package may name it per viewpoint. `GET /admin/viewpoints/notations` lists the elements of all notations with key (for example `archimate:ApplicationComponent`), notation, label and kind. A viewpoint carries `diagramCount` (the number of diagrams that use it and are not deleted), `notation`, `mappings`, `sizes` (`metatypeId` with `width` and `height`, or `length`, in pt) and, per allowed type, the `effectiveMappings` with the element actually used and its effective size (`width`, `height` or `length`, and `sizeStored`, which is `false` for the default). A size of the wrong kind, for a type the viewpoint does not allow, or two sizes for one type are rejected with 422 naming `sizes`; values outside 1 to 2000 answer 400. A mapping that still carries `defaultWidth` or `defaultHeight` is accepted, and these fields are ignored. An element of another notation or of the wrong kind is rejected with 422 naming `mappings`; changing or deleting a system-defined viewpoint is rejected with 422 and the problem type `urn:oea:problem:read-only-viewpoint`.

### Exporting and importing a viewpoint {#viewpoint-exchange}

To hand a viewpoint to another team or another OEA instance, export it as a file and import the file there. You need the permission `viewpoint:manage` for both; the [lock mode](#lock-mode) does not apply. To move many viewpoints at once, use the [export of the whole metamodel](./metamodel-export) with the own content.

**Export.** Every viewpoint in the list, those of packages included, has the button *Export* with the menu *YAML* and *JSON*. The file holds exactly this viewpoint with its notation mappings and sizes, and the name, kind and package of every type it uses, so that another instance can find them. It is named `oea-viewpoint-<name>-<date>.yaml` (or `.json`). The export is recorded in the audit trail.

**Import.**

1. Choose *Import viewpoint* beside *New viewpoint*, then choose a YAML or JSON file or drop it into the dialog. Nothing is stored yet.
2. The preview names the viewpoint, its notation and the numbers of its types, and lists every type of the file: *Found*, *Found by name* (the instance has no type with this ID, but one of the same name and kind) or *Missing*. If the file comes from a metamodel export, the dialog points you to the tab *Import* of the metamodel page.
3. If a type is missing, the dialog names all missing types with their packages, and *Import* stays disabled. Import the [metamodel package](./metamodel-packages) or the [metamodel file](./metamodel-import) that holds them first. A viewpoint is never imported partly.
4. If no viewpoint of this name exists, press *Import*. The viewpoint appears in the list, and a message names it.
5. If a viewpoint with the same ID or name exists, choose between two options; none is preselected, and *Import* stays disabled until you choose:
   - *Overwrite the existing viewpoint* takes the fields of the file and names them, for example *description, entity types*, and how many diagrams stay. What only the instance has stays: entity types, connection types, mappings and sizes that the file does not mention, and all diagrams. This option is not offered if both viewpoints are the same, or if the existing viewpoint comes from a package.
   - *Import under another name* creates a second viewpoint. The field is filled with a free name such as *Cloud View (2)*; the name has 1 to 255 characters.

The import always creates an **own** viewpoint, which you can edit and delete, also when the file comes from a viewpoint of a package: such a viewpoint needs another name, because the name of the package viewpoint is taken. The viewpoint of the package stays unchanged. If the viewpoint is changed by someone else between the preview and *Import*, the dialog says so and shows a new preview; check it and choose again. A file that cannot be read is listed with the line of each error (up to 100); a file above the size limit of imports or too many requests give a message.

Through the API, `GET /admin/viewpoints/{id}/export?format=yaml|json` downloads the file; `POST /admin/viewpoints/import/preview` (multipart, part `file`) returns the preview, and `POST /admin/viewpoints/import` imports it with the parts `file`, `mode` (`create` or `overwrite`), for `create` an optional `name`, and for `overwrite` `targetId` and `targetVersion` from the preview. The answer is 201 for a new viewpoint and 200 for an overwrite; 422 names missing types (`UNKNOWN_TYPE`) or an invalid result (`INVALID_VIEWPOINT`), 409 a taken name (`urn:oea:problem:viewpoint-name-taken` with `suggestedName`) or a viewpoint changed since the preview (`preview-outdated`). The audit trail holds `viewpoint.exported`, `viewpoint.imported` and, for a rejected import, `viewpoint.import-rejected`.

## Translating labels {#translating-labels}

Users see the names of entity types, categories and properties and the values of selection lists in the language of their user interface (see [Your profile](../usage/login#your-profile)).

1. Open *Translations* and choose the language: German, English, French or Italian.
2. Enter the translations. The placeholder shows the translation of the package or the name.
3. Choose *Save*.

<Screenshot name="metamodel-translations" alt="Section Translations with the German name Sicherheitszone for the entity type Security Zone" />

- You can translate every element, also those of a package. Your translation wins over the one of the package; without either, users see the name in your corporate language. Clearing a field removes your translation.
- The translations of one language have one version. If someone else saved translations of the same language after you opened the section, it says "Changed by someone else meanwhile" and offers *Reload*; what you entered stays until you reload. Importing a package that has labels in a language also changes its version.
- Texts have at most 200 characters.
- Your portal shows the new names at once; other open portals pick them up within five minutes, without a reload.

## Organization model {#organization-model}

The section *Organization model* says which entity types play which part in [assignments](../usage/diagrams#assignments): the element parts *organizational unit*, *role* and *person*, and the connection parts *belongs to*, *performs role* and *responsible*. Everyone who reads the metamodel sees them; holders of `metamodel:write` choose a type per part (or *Not set*) and choose *Save*, which writes all six parts with the version read. A locked metamodel offers no change.

- A part of the first kind needs an entity type, a part of the second kind a connection type; otherwise the page names the part (`422`). A connection part whose allowed targets exclude its element part and the base types of it is refused too, unless its target list is empty (it then reaches every type). The check applies whenever both parts are set.
- The import of the [organization package](./metamodel-packages#organization-package) fills the parts that are not set. Without an organizational unit, a role or a person no assignment is offered for it, and a missing connection part blocks assignments of that part.
- The **person** here is separate from the [entity type of persons](./property-visibility#person-metatype) of property visibility, which belongs to security administration; when both are set and differ, the section shows a hint. Account links use the one of property visibility.
- If the entity type of a part is deleted, the part is not set any more. Every change is audited as `metamodel.organization-model-updated` with the changed parts; `GET` and `PUT /metamodel/organization-model` read and set the setting (`If-Match` with the version; `412` and `428` as for other settings, `403` with `urn:oea:problem:metamodel-locked` in a locked metamodel).

## Lineage model {#lineage-model}

The section *Lineage model*, next to the organization model, says which types play which part in [data lineage](../usage/data-lineage): the entity type of the *data object* and the connection types of the *data flow*, *carries data*, *data input* and *data output*. Everyone who reads the metamodel sees them; holders of `metamodel:write` choose a type per part (or *Not set*) and choose *Save*, which writes all five parts with the version read. A locked metamodel offers no change.

- The data object needs an entity type, the other parts a connection type; otherwise the page names the part (`422`). *Carries data* must allow the data flow as source and the data object as target, *data input* the data object as source and *data output* the data object as target, each unless its list is empty (it then reaches every type); base types count. The check applies whenever both parts are set.
- The import of the TOGAF package 1.5.0 fills data object, data flow and carries data, the import of the BPMN package 1.2.0 data input and data output, in each case only parts that are not set. A part you set to an own type stays. The lineage query needs data object, data flow and carries data (otherwise `422 LINEAGE_MODEL_INCOMPLETE`); without data input or data output it returns no readers or no writers.
- If the entity type of a part is deleted, the part is not set any more. Every change is audited as `metamodel.lineage-model-updated` with the changed parts; `GET` and `PUT /metamodel/lineage-model` read and set the setting (`If-Match` with the version; `412` and `428` as for other settings, `403` with `urn:oea:problem:metamodel-locked` in a locked metamodel).

## Continuum model {#continuum-model}

The section *Continuum model* says which types, properties and values play which part in the [Enterprise Continuum](../usage/continuum): the entity types of the *Architecture Building Block* (ABB), the *Solution Building Block* (SBB), the *pattern* and the *reference architecture*, the connection types *refines*, *implements*, *instance of*, *conforms to*, *composed of* and *related to*, the enum properties *continuum level*, *SBB governance status* and *architecture governance status*, the string or text properties *industry* and *problem*, and the values that mean the *industry level*, a *prohibited* SBB, a *deprecated* SBB and an *approved* architecture. The page groups the twenty-six parts as *Building blocks and connections*, *Patterns and reference architectures*, *Governance* and *Technical Reference Model* (the *TRM category* type, the connections *classified in*, *preferred standard*, *accepted alternative* and *deprecated option*, the text property *evaluation criteria* and the date property *last reviewed*). Everyone who reads the metamodel sees them; holders of `metamodel:write` choose a type, property or value per part (or *Not set*) and choose *Save*, which writes all twenty-six parts with the version read. A locked metamodel offers no change.

- The ABB, the SBB, the pattern and the reference architecture need four different entity types (a repeated one is refused naming the later part), the six connections connection types, the continuum level, the SBB governance status and the architecture governance status enum properties, the industry and the problem a string or text property; otherwise the page names the part (`422`). A value part needs its property: the industry level is a value of the continuum level, the prohibited value and the deprecated value two different values of the SBB governance status (the same value for both is refused naming the deprecated value) and the approved value a value of the architecture governance status. The approved value decides which reference architectures can be chosen as the [blueprint of a plateau](../usage/plateaus#blueprint) and which ABBs the [conformance analysis](../usage/continuum#conformance-analysis) counts; the prohibited and the deprecated value decide which SBBs count as standards drift. A value select offers only the values of the property chosen above it and is cleared when that property changes.
- The import of the [continuum package](./metamodel-packages#continuum-package) fills the parts that are not set. A part you set to an own type or property stays; a value of the package is filled only when its property part names the property of the value. The library needs the building block types and the continuum level; the [rules](../usage/continuum#refinement) read *refines*, the continuum level, the industry level, the industry, the pattern and the problem, and a part that is not set switches its rule off.
- The TRM category needs an entity type different from the four building block types, *classified in* a connection type from any element to it, the three standard connections connection types from it to the SBB, *evaluation criteria* a text property and *last reviewed* a date property. The [Technical Reference Model](../usage/continuum#trm) needs all seven; while one is not set, its page and its operations report `CONTINUUM_MODEL_INCOMPLETE`, and the deviation notice is off.
- If a type, property or value of a part is deleted, the part is not set any more (a value is also lost when its property is deleted). Every change is audited as `metamodel.continuum-model-updated` with the changed parts; `GET` and `PUT /metamodel/continuum-model` read and set the setting (`If-Match` with the version; `412` and `428` as for other settings, `403` with `urn:oea:problem:metamodel-locked` in a locked metamodel).

## Document collections {#document-collections}

A document collection is a documentation type: an ordered list of chapter templates that is offered for the entity types it is assigned to, for example the chapters of *Arc42* for application components. The section *Document collections* lists them by name with their number of chapters and the entity types they are offered for; everyone who may read the metamodel sees them. The documentation of an entity itself follows with a later release.

1. In *Document collections*, choose *New*.
2. Enter a name, an optional description, choose the entity types the collection is offered for and add the chapters. Each chapter has a title, an *ID* (derived from the title until you edit it) and a *guiding question*, which is shown to the author as a hint.
3. Choose *Save*.

- Name and description: the name has 1 to 200 characters and is unique regardless of upper and lower case; the description has up to 2000.
- Entity types: up to 200. A collection is also offered for the subtypes of its entity types. Without a selection it is offered for no entity type; connection types cannot be selected.
- Chapters: up to 100. The ID is lower case letters and digits separated by single hyphens (for example `building-blocks`), 1 to 60 characters, and unique in the collection; the title has 1 to 200 characters, the guiding question up to 2000. Change the order by dragging a chapter, with the arrows, or with Alt+Arrow up and Alt+Arrow down on a chapter. A chapter keeps its identity while its ID stays; changing the ID removes the chapter and adds a new one.
- An instance has at most 50 document collections, archived ones included.
- Changes follow the [lock mode](#lock-mode) and need the permission `metamodel:write`; in a locked metamodel and for readers the section is read-only. If someone else changed the collection meanwhile, the dialog shows the [current state](#concurrent-changes).

### Import standard Arc42 {#arc42}

*Import standard Arc42* creates an editable copy named *Arc42 Architecture* with the twelve chapters of the [arc42](https://arc42.org) structure, from *Introduction and Goals* to *Glossary*. A second import is named *Arc42 Architecture (2)*, a third *(3)*. The copy is assigned to no entity type, so that it does not appear for every type at once; assign it in the dialog. The chapter names are those of arc42; the guiding questions are written by OEA and are not the help texts of arc42. The structure follows arc42 (arc42.org), which is the source named in the description of the copy.

### Texts in several languages {#document-collection-languages}

A collection keeps its texts in the language of the screen it was created or imported in. When you edit it with the screen in another language, the changes to the name, the description, the chapter titles and the guiding questions are stored as translations for that language, and the texts of the first language stay as they are; the dialog says so. A text that you enter equal to the original, or an empty description or guiding question, removes the translation. An imported Arc42 collection has English and German texts, so that everyone reads it in their language. The name is unique among the original names only.

### Archiving and deleting {#archiving-collections}

A collection without documentation can be deleted with *Delete*; its chapters, assignment and translations go with it. A collection that entities already have documentation for cannot be deleted: *Delete* is switched off and the row says how many entities have documentation. Use *Archive* instead. An archived collection is read-only, is not offered for any entity type any more and is listed only with *Show archived*; its existing documentation stays readable. *Unarchive* makes it active again. An archived collection counts towards the limit of 50 and keeps its name.

Through the API, `GET /metamodel/document-collections` lists the collections by name (`entity:read` or `metamodel:write`); `locale` (`de`, `en`, `fr`, `it`) returns the texts of that language, `includeArchived=true` adds archived collections, and `metatypeId` keeps those offered for that entity type or one of its base types (never archived ones). Each collection carries its `chapters` in order, its `metatypes`, `baseLocale`, `documentedEntityCount`, `archived`, `archivedAt` and `version`, which is also the `ETag`. `POST` creates one; `PUT /metamodel/document-collections/{id}` writes the whole collection with `If-Match` and the `locale` of the texts; `DELETE` needs `If-Match`; `POST …/{id}/archive` and `…/{id}/unarchive` need `If-Match` as well. `GET /metamodel/document-collection-templates` lists the shipped templates and `POST /metamodel/document-collection-templates/arc42/import` with `{"locale": "en"}` imports one (`metamodel:write`). The answers are `409` with `name-taken`, `409` with `conflict` for a change of an archived collection and for archiving twice, `422` naming `metatypeIds`, `chapters/{index}/chapterId` or `documentedEntityCount`, `428` and `412` for the version, `403` with `urn:oea:problem:metamodel-locked` in a locked metamodel and `404` for an unknown template. The audit events are `metamodel.document-collection-created`, `-updated`, `-deleted`, `-archived` and `-unarchived`, listed by `GET /metamodel/changes?kind=document-collection`.

## Locking the metamodel {#lock-mode}

If your organization maintains its metamodel in a versioned repository and imports it as a package, lock the metamodel, so that nobody changes it by hand:

1. In *Settings*, switch on *Lock metamodel (changes only through package import)*.
2. While the metamodel is locked, every section shows the notice *Metamodel locked*, and nothing can be created, changed or deleted: entity types, assignments, properties, values, categories and translations. Through the API, such a change is rejected with `403` (`metamodel-locked`), whatever your permissions.
3. Package imports keep working (see [Metamodel packages](./metamodel-packages)), and so do the re-import settings, the setting of parallel changes and the setting of mentions before the go-live.

To unlock, switch the setting off again. Only metamodel administrators (`metamodel:write`) switch the lock mode, and every switch is recorded in the audit trail (`metamodel.edit-mode-changed`).

## Organization properties at a package re-import

When a package is imported again, it replaces its own properties of its entity types. Whether your own properties and entries on these types stay depends on the way you work, so you configure it:

- **Globally** in *Settings*: *Keep own properties* (default) or *Remove own properties*.
- **Per entity type** in the detail under *Re-import of packages*: *Like the base type* (default), *Keep own properties* or *Remove own properties*. *Like the base type* takes the setting of the base type; at the top of the chain the global setting applies. *Applies* shows the setting in effect.

Removing at a re-import deletes the values as described above.

## Parallel changes in the baseline {#parallel-changes}

When several solutions change the same entity, the solutions warn their architects (see [Solutions](../usage/solutions#parallel-changes)). In addition, the baseline of a solution can mark entities that another active solution changes, before the architect captures anything. You switch this marker on per entity type: in its detail under *Parallel changes*, switch on *Show parallel changes in the baseline*.

- It is off for every entity type until you switch it on, also for new and imported ones.
- It works for built-in and imported entity types as well, and while the metamodel is locked. A re-import of the package keeps it.
- A subtype has its own setting; it does not follow its base type.
- It affects only the marker in the baseline; the warnings on the changes themselves always show.

## Mentions before the go-live {#mention-before-go-live}

In the documentation of an entity, `[[` mentions other entities (see [Documenting entities](../usage/entity-documentation#mention-another-entity)). In the documentation of a solution, the list also offers the entities that the solution proposes, if their entity type allows it. You switch this on per element type: in its detail under *Mentions*, switch on *Mentionable before go-live*.

- It is off for every entity type until you switch it on, also for new and imported ones. For example, switch it on for a planning type such as *Logical Application* and leave it off for *Application*; an entity of another type can be mentioned as soon as the solution has gone live.
- It exists for element types only; a connection type has no such setting (`422` through the API).
- It works for built-in and imported entity types as well, and while the metamodel is locked.
- A package can ship the setting on an element type (`mentionableBeforeGoLive`): the first import sets it, a re-import keeps your choice.
- A subtype has its own setting; it does not follow its base type.
- Turning it off hides the proposed entities of the type from the list; mentions that were already written keep working.
- Every change raises the version of the entity type and is recorded in the audit trail (`metamodel.metatype-mention-before-go-live-changed`).

## Tracing changes {#tracing-changes}

Every change of the metamodel is recorded in the audit trail together with the change itself: if the record cannot be written, the change is not made either. Metamodel administrators read these records in the section *Changes*:

- Each row shows the time, the person, the kind of change (for example *Entity type deleted*), the element and details such as the changed fields or the imported package. *System* marks changes OEA made itself, for example an assignment taking effect on its date.
- Filter by kind, by person, and with *From* and *To* by period.
- The changes of one package import belong to one import batch. Choose *Import batch* in a row to list the whole import; the chip *Import batch …* above the list names the filter, and its × (*Show all changes*) removes it.
- *Load more* shows older changes.

The section lists only metamodel changes. The whole audit log needs the permission `audit:read`.

## When someone else changed it {#concurrent-changes}

Two administrators may open the same element. If someone else saved it after you opened it, OEA does not overwrite their change silently: the dialog warns *Changed by someone else meanwhile* and shows the current state. You decide:

- *Overwrite with my input* saves your input over the other change.
- *Discard my input* closes the dialog; you see the current state.

The same applies when you delete an element that was changed meanwhile.

## Scripting the metamodel {#scripting}

Everything on the page is also available through the API, for example for scripts that set up an instance:

```bash
curl "${auth[@]}" -X POST "$OEA/metamodel/metatypes" -H 'Content-Type: application/json' \
  -d '{"name": "SecurityZone", "abbreviation": "SZ", "configId": "00000000-0000-0000-0000-000000000001"}'
curl "${auth[@]}" -X POST "$OEA/metamodel/property-definitions" -H 'Content-Type: application/json' \
  -d '{"name": "Trust Level", "dataType": "enum"}'
curl "${auth[@]}" -X POST "$OEA/metamodel/property-definitions/$PROPERTY/enum-values" \
  -H 'Content-Type: application/json' -H 'If-Match: "1"' -d '{"value": "high"}'
curl "${auth[@]}" -X POST "$OEA/metamodel/metatypes/$TYPE/property-mappings" -H 'Content-Type: application/json' -H 'If-Match: "1"' \
  -d '{"propertyDefId": "'"$PROPERTY"'", "necessity": "mandatory", "validFrom": "2027-01-01"}'
# the version of the language is the ETag of the labels
ETAG=$(curl "${auth[@]}" -s -o /dev/null -D - "$OEA/metamodel/labels/de" | tr -d '\r' | awk -F': ' 'tolower($1) == "etag" {print $2}')
curl "${auth[@]}" -X PUT "$OEA/metamodel/labels/de" -H 'Content-Type: application/json' -H "If-Match: $ETAG" \
  -d '{"labels": {"metatype.'"$TYPE"'.name": "Sicherheitszone"}}'
```

- Entity types, properties and categories carry a `version`, also returned as `ETag`. Send it back with `If-Match: "<version>"` when you change or delete an element, an assignment, a value or a re-import setting: if someone changed the element meanwhile, the request is rejected with `412` (`stale-version`, with `currentVersion`) and nothing changes. Without `If-Match` the request is rejected with `428` (`precondition-required`), also for the re-import settings and the labels: the version of the labels of a language is the `ETag` of `GET /metamodel/labels/{locale}`, the global re-import setting has the `version` of the instance configuration (see [the version round trip](../api/#versions)).
- Rejections use the problem types `name-taken`, `read-only-metatype`, `in-use` (with the number of entities in `count`), `conflict` and `validation-failed` (with `invalidFields`).
- A label key names the element by its identifier: `metatype.{id}.name`, `property-category.{id}.name`, `property-def.{id}.label`, `enum-value.{id}.label` or `architecture-layer.{id}.name`; an empty text removes your label, and an unknown key rejects the whole change.
- Connection types are created with `"isConnection": true` and the lists `allowedSourceMetatypeIds` and `allowedTargetMetatypeIds`; `GET /metamodel/allowed-connections?sourceMetatypeId=…&targetMetatypeId=…` answers which connection types may connect two entity types, in which direction.
- `GET /metamodel/metatypes/{id}/property-mappings?includeHistory=true` lists all entries of the assignments with their `state`. The re-import settings are `PUT /metamodel/settings/reimport-policy` and `PUT /metamodel/metatypes/{id}/reimport-policy`. `PUT /metamodel/metatypes/{id}/parallel-changes` with `{"showInBaseline": true}` and `If-Match` sets the marker of parallel changes; the entity type shows it as `showParallelChanges`, and the change is recorded as `metamodel.metatype-parallel-changes-changed`. `PUT /metamodel/metatypes/{id}/mention-before-go-live` with `{"mentionableBeforeGoLive": true}` and `If-Match` sets the mention setting of an element type; the entity type shows it as `mentionableBeforeGoLive`, and the change is recorded as `metamodel.metatype-mention-before-go-live-changed`.
- Layers: `GET /metamodel/architecture-layers` lists them in their order with `metatypeCount` and `version` (permission `entity:read` or `metamodel:write`); `POST /metamodel/architecture-layers` with `{"name": "Business"}` creates one at the end, and `PUT /metamodel/architecture-layers/{id}` with `{"name": "Business", "sortOrder": 0}` renames and moves it. `PUT` and `DELETE` need `If-Match` (`428` without, `412` for an old version) and answer `409` with `read-only-metatype` for a layer of a package, `in-use` (with the number of entity types in `count`) for a layer that entity types have and `name-taken` for a taken name. A name with more than 100 characters, a blank name and the 21st layer give `422`. An entity type carries its layer as `architectureLayerId` (`null` for none) and, read-only, `architectureLayerName`; an unknown ID gives `422` naming `architectureLayerId`. Audit events: `metamodel.layer-created`, `metamodel.layer-updated` and `metamodel.layer-deleted`, listed by `GET /metamodel/changes?kind=layer`.
- Every change writes an audit event, for example `metamodel.metatype-updated`, `metamodel.mapping-deleted` with the number of affected entities, `metamodel.mapping-effective` when an entry takes effect, or `metamodel.labels-changed`.
- `GET /metamodel/configurations` lists the instance configuration and the extensions with their `editMode`. `PUT /metamodel/configurations/{id}` with `{"name": "Instance metamodel", "editMode": "import-only"}` and `If-Match` locks a configuration; `gui-and-import` unlocks it.

### Extensions of solutions {#extensions}

An extension lets architects try out new entity types for one solution without changing the instance metamodel. Extensions are prepared for the solutions of a later release and have no page in the portal yet. They need `solution-metamodel:write`, held by the roles `enterprise-architect` and `metamodel-admin`:

```bash
curl "${auth[@]}" -X POST "$OEA/metamodel/configurations" -H 'Content-Type: application/json' \
  -d '{"solutionId": "'"$SOLUTION"'", "name": "Cloud Migration 2027"}'
curl "${auth[@]}" -X POST "$OEA/metamodel/metatypes" -H 'Content-Type: application/json' \
  -d '{"name": "CloudService", "configId": "'"$EXTENSION"'", "baseMetatypeId": "'"$COMPONENT"'"}'
curl "${auth[@]}" "$OEA/metamodel/metatypes?configId=$EXTENSION"
```

- `GET /metamodel/metatypes?configId=<extension>` returns the effective metamodel: the entity types of the instance and those of the extension, each with its `configId`. Without `configId`, the list contains only the entity types of the instance.
- An extension cannot use a name of the instance, nor one name twice (`409`, `name-taken`). An entity type of the instance cannot take a name used in an extension. Different extensions may use the same name.
- Base types and allowed sources and targets come from the instance or the same extension. An entity type keeps its configuration.
- Properties, categories and translations belong to the instance. You assign existing properties to the entity types of an extension.
- An extension has its own lock mode, so it stays editable while the instance is locked. You can delete an extension while it has no entity types.
- The entity types of an extension are not used for entities yet. The batch rejects such an entity with `METATYPE_NOT_FOUND`.
- Audit events: `metamodel.configuration-created`, `metamodel.configuration-updated` and `metamodel.configuration-deleted`.

`GET /metamodel/changes` lists the changes of the section *Changes*, newest first, with the filters `kind` (for example `metatype`, `mapping` or `package`), `actorRef`, `from`, `to` and `batchId` and the paging parameters `page` and `pageSize`. `actors` names every person who changed the metamodel. It needs `metamodel:write`.
