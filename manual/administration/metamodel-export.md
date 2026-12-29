---
title: Exporting the metamodel
covers:
  screens: []
  stories: [US-078]
---

# Exporting the metamodel

The export writes the metamodel of the instance into a file. You keep it as a backup outside the database, version it in Git, compare two instances or take it as the starting point for another instance. Exporting requires the permission `metamodel:write`, as importing does (see [Metamodel packages](./metamodel-packages)). It changes nothing, so it also works while the metamodel is [locked](./metamodel-editing#lock-mode).

## Export in the application

Choose *Metamodel* in the menu *Metamodel* and the section *Export*. Choose what the file holds:

- *Everything* (preselected): the whole metamodel with the origin of every element, that is your own content, the content of imported packages and the built-in types.
- *Own content only*: what your organization created, its additions to the types of packages (for example a property you added to an imported entity type), the assignments of the organization, lineage and continuum model, the document collections and your own labels. The file lists the packages your content refers to, so you see which packages another instance needs.

Then choose the format, *YAML* (preselected, easy to read and to compare in Git) or *JSON* (the same data, for programs), and choose *Export metamodel*. The browser downloads the file, and the page shows its name. The file name is `oea-metamodel-<instance>-<date>.yaml` (or `.json`) with the instance name and the date in UTC. If you export too often in a short time, the page asks you to try again later.

## What the file holds

The file has its own format, `oea-metamodel-export` in version 1.0. It differs from a metamodel package: it names the origin of every element, so that an import can treat your own content as editable and the content of packages as read-only. It holds:

- the layers, categories, properties with their values, entity types and connection types with their properties, past and future entries and default values, and the allowed connections;
- the viewpoints with notation, entity types, connection types, mappings and default sizes;
- the document collections with chapter templates and translations;
- the labels (translations) of the elements.

The file leaves out what belongs to the instance and not to the metamodel: the lock mode, the re-import settings, the settings of diagrams and spell checking, the visibility of properties, persons and the content of solutions. Retired properties are not exported either.

The order is fixed: two exports of an unchanged metamodel differ only in the export time, so a diff in Git shows real changes. In a YAML file, the first line is a comment with the instance, the time and the OEA version; all texts are quoted, so that values such as `No` or `1.0` stay texts.

## Export through the API

```bash
curl "${auth[@]}" -OJ "$OEA/metamodel/export?format=yaml&content=all"
curl "${auth[@]}" -OJ "$OEA/metamodel/export?format=json&content=organization"
```

`format` is `yaml` or `json` (default `yaml`), `content` is `all` or `organization` (default `all`). Any other value answers `400`; without the permission the answer is `403`. Every export writes the audit event `metamodel.exported` with the format, the content and the number of exported elements. If the event cannot be written, no file is sent.

Another instance reads the file with the import, see [Importing a metamodel file](./metamodel-import). The round trip is tested: an export that is imported again gives the same export.
