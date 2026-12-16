---
title: Content packages
covers:
  screens: [SCR-035]
  stories: [US-112, US-113, US-114]
---

# Content packages

A **content package** brings building blocks and categories of the [Technical Reference Model](../usage/continuum#trm) into the Enterprise Continuum: Architecture Building Blocks (ABB), Solution Building Blocks (SBB), patterns, reference architectures, TRM categories and the connections between them. It is different from a [metamodel package](./metamodel-packages), which defines entity types; the content package fills them. The [continuum starter package](./metamodel-packages#continuum-package) and the [continuum model](./metamodel-editing#continuum-model) must be in place first: the import refuses a package while a part it needs is not set.

Importing needs the permission `metamodel:write` (role `metamodel-admin`). The action **Import package** on the page *Enterprise Continuum* opens the page with the three steps *Choose*, *Preview* and *Result*.

## The package shipped with OEA {#shipped}

OEA ships the package **OEA Technical Reference Model** (`oea-trm`): about 40 categories of platform services in up to three levels (for example *Data Management*, *Security*, *Network Services*) and about 40 generic ABBs classified in them, such as *Authentication Service* or *Relational Database Service*. The names, descriptions and evaluation criteria are written for OEA; the structure follows the Technical Reference Model of the TOGAF Standard. TOGAF is a registered trademark of The Open Group; the package names this as its source.

The ABBs come with the continuum level *foundation*, the maturity *established* and the governance status **proposed**, so no ABB counts as approved until your organization approves it. The imported TRM categories start as **never reviewed**; they appear in the review filter until someone reviews them.

Choose *Preview* on the card of the package. The card shows the counts, the main categories, the version, the publisher, the source and *Already imported – version X* once the package was imported.

## Upload a file {#upload}

Choose *Choose file* and select a `.json`, `.yaml` or `.yml` file in the format below. Other file types are refused. The size is limited by `oea.metamodel.import.max-size` (default 10 MB, see [Operations](./operations)); a larger file is refused with `413`.

YAML files must not use anchors, aliases, tags or merge keys, and a key must not occur twice. The nesting is limited to 20 levels.

### The format {#format}

```json
{
  "formatVersion": "1",
  "kind": "continuum-content",
  "packageId": "acme-building-blocks",
  "packageVersion": "1.0.0",
  "name": "ACME building blocks",
  "publisher": "ACME",
  "description": "Building blocks of our platform team",
  "source": "Own work of the platform team",
  "elements": [
    {
      "id": "6f1c8c42-6b0a-4d56-9d2b-5f5e0a4f1a01",
      "part": "abb",
      "name": "Messaging Service",
      "description": "Delivers messages between components.",
      "values": {
        "continuumLevel": "foundation",
        "architectureGovernanceStatus": "proposed",
        "89cb9355-6ca8-570a-81d7-0a16009f1d9b": "established"
      }
    }
  ],
  "connections": []
}
```

- `packageId` has 2 to 63 characters (lower-case letters, digits, hyphen; it starts with a letter or digit), `packageVersion` 1 to 32, `name` and `publisher` at most 200.
- An element has a stable UUID as `id`, a `part` (`abb`, `sbb`, `pattern`, `referenceArchitecture` or `trmCategory`), a `name` of at most 255 and a `description` of at most 2000 characters. A TRM category may name its `parentId`; the tree has at most five levels.
- `values` maps the name of a property (or the ID of its definition) to a value of at most 10000 characters; an element has at most 100.
- A connection has an `id`, a `part` (`refines`, `implements`, `composedOf`, `relatedTo`, `classifiedIn`, `preferredStandard`, `acceptedAlternative` or `deprecatedOption`), a `sourceId` and a `targetId` of elements of the package.
- A package has at most 5000 elements and 20000 connections.

The `id` is stored as the **external ID** of the entity. Importing again recognizes the entity by it.

## Rejected packages {#errors}

The import checks the whole package before it stores anything. For a faulty package the page shows a table with the **line**, the **field**, the **code** and the **message** of each error, for example a name that is too long, an unknown `parentId`, a connection between elements that do not fit, two preferred standards on one category or a refinement cycle (*Cycle detected: A → B → C → A*). At most 100 errors are listed; the page says when more exist. Choose *Choose another file* after fixing the file. Nothing is stored for a rejected package.

A missing value of a property that the package marks as mandatory is an error; one that only your organization marked as mandatory is a warning and does not stop the import.

## Preview and conflicts {#conflicts}

The preview stores nothing. It shows the counts per kind and the **conflicts**: elements whose external ID exists already.

| Reason | Meaning | Can be updated |
|---|---|---|
| *An entity of your own has this ID* | an entity that no package brought | no |
| *Imported from another package* | the entity belongs to another package | no |
| *Deleted* | the entity was deleted | no |
| *Another type* | the entity has another type than the element | no |
| *Other connection ends* | the connection joins other entities | no |
| *Blocked* | the package content cannot be replaced | no |
| (none) | the entity came from an earlier version of the same package | yes |

Every conflict is **skipped** by default and stays as it is. Choose *Update* for an element that can be updated: the package content (name, description and the values of the package) is replaced, and the origin moves to the new version. Your own values, the documentation, your own connections and a changed review date stay. *Update all updatable* and *Skip all* set the choice for all rows.

A skipped element has consequences: a connection to a skipped foreign element is skipped, and a child of a skipped foreign category is placed at the top level. The import log names each of them.

Elements that an earlier version of the package imported and the new version no longer contains stay **unchanged**; the preview names them (up to 100 names, then the count).

## Result and log {#result}

The import runs completely or not at all. The result lists per kind how many elements were created, updated, left unchanged, skipped, left incomplete and no longer in the package, and the skipped elements with their reason. Two imports of the same package at the same time run one after the other; a write of your own that takes part of the package during the import answers `409` and stores nothing, and you import again.

Each successful import writes the audit event `continuum.package-imported` with one batch ID that all entity events of the import carry, and a rejected import `continuum.package-rejected`.

## Imported content {#imported-content}

Imported entities carry the badge *Imported – package name*; their package content is read-only everywhere except in a later import of the same package (see [Imported building blocks](../usage/continuum#imported)).

## Through the API {#api}

| Operation | Purpose |
|---|---|
| `GET /continuum/packages` | the shipped packages with the version of their latest import |
| `GET /continuum/packages/{packageId}/preview` | preview of a shipped package |
| `POST /continuum/packages/{packageId}/import` | import of a shipped package; body `{"update": [ ... ]}` |
| `POST /continuum/packages/preview` | preview of an uploaded file (`multipart/form-data`, part `file`) |
| `POST /continuum/packages/import` | import of an uploaded file; parts `file` and optionally `update` (a JSON array of at most 25000 IDs) |

Answers: `404` for an unknown shipped package, `413` `package-too-large`, `422` `invalid-package` with `errors` (`line`, `field`, `code`, `message`) and `truncated`, `409` `conflict`.
