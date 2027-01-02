---
title: Importing a metamodel file
covers:
  screens: []
  stories: [US-033]
---

# Importing a metamodel file

The import reads a file into the metamodel of the instance: the file of the [export](./metamodel-export) of another instance (or of the same one, for a restore) or a metamodel package. It shows what it would do before it writes anything, lets you choose the entries to take over and imports them in one step. Importing requires the permission `metamodel:write`. It also works while the metamodel is [locked](./metamodel-editing#lock-mode): the import is the way to change a locked metamodel.

## Import in the application

Choose *Metamodel* in the menu *Metamodel* and the section *Import*. Choose a YAML or JSON file, or drop it on the area. The page reads it at once and shows the preview. A file that cannot be read shows its errors with the line of each one, and nothing is imported.

The preview lists the entries by kind: packages, layers, categories, properties, entity types, viewpoints, document collections, additions to packages, mandatory connections, translations of packages and the three model assignments. Every entry has one of four states, written out and marked with an icon:

- *New*: the instance has no such element.
- *Changed*: the instance has the element, and the file differs. The entry names the fields that change.
- *Unchanged*: the instance has the element as the file has it.
- *Not importable*: the entry names the reason, for example that the name belongs to a built-in type or to a package, or that it refers to an element that does not exist. Such an entry cannot be chosen.

The new entries and the packages that are new or changed are chosen already. A filter shows one state only, and *All* and *None* choose or remove a whole kind. Choosing an entry also chooses what it needs: if you choose an entity type, its new properties are chosen too, and a line under the list says so. Removing an entry removes what needs it. An entry that needs one that cannot be imported cannot be chosen. The button *Import N entries* is disabled as long as nothing is chosen.

Elements are matched by their ID, and an element without a match with the same name is the same element. Two instances that created the same type independently have different IDs; the import joins them by the name and shows the changed fields first.

## What an import changes

All chosen entries are written in one transaction: either everything is imported or nothing. If someone changes the metamodel between the preview and the import, the import is not done, the page says so and shows the new preview; your choice stays where it is still possible.

**Own content** of the file (scope *organization*) is created and changed like content you enter on the screen, and stays editable. If the instance has the element already, the import overwrites the fields the file carries. What only the instance has stays: a property that the instance added to an entity type and the file does not know is kept, and so is a field the file leaves out. Allowed connections are united. The import never deletes own content; deleting is possible on the screen only. If a part of the entries would take a property from an entity type, the whole import is rejected and nothing is stored; choose the base types it names as well.

**Packages** stay read-only. A package the instance lacks is installed from the file. A package in another version is brought to the version of the file, also when that version is older than the installed one. The preview then names what that deletes: the values of entities for properties the older version lacks, viewpoints and their diagrams, assignments of your organization that a re-import removes (see [Metamodel packages](./metamodel-packages)), and the layer of entity types. A package with such losses asks for a confirmation that names the numbers, and only the confirmation starts the import. A package in the same version is unchanged.

After the import the page shows the numbers by kind and the batch. Every import has one batch ID: the file, its packages and its entity types carry it in the audit trail, and the list of changes in *Changes* can be filtered by it.

## Limits

The file may have at most the size configured for imports (10 MB by default); a larger file is rejected before it is read. A file has at most 10,000 entries. The limits of the metamodel hold after the import: at most 20 layers and 50 document collections (archived ones included) per instance. An entry that would exceed a limit is not importable.

## Import through the API

```bash
# the preview: nothing is written
curl "${auth[@]}" -F file=@metamodel.yaml "$OEA/metamodel/import/file/preview"

# the import of the chosen keys of the preview, with its fingerprint
curl "${auth[@]}" -F file=@metamodel.yaml \
  -F 'entries=["metatype:3f1e7c52-0b0e-4f8e-9a40-5c0f4f2d7a11"];type=application/json' \
  -F 'fingerprint=<fingerprint of the preview>' \
  "$OEA/metamodel/import/file"
```

The preview answers every entry with `key`, `status`, `reason` and `requires`. The import needs the `fingerprint` of the preview: when the metamodel or the file differs from the preview, it answers `409` (`preview-outdated`) and stores nothing. A file or a choice that is not valid answers `422` (`invalid-metamodel-file`) with the list of errors; a file above the limit answers `413`. A principal without a person, such as the local system admin account, cannot import (`403`). The audit trail holds `metamodel.file-imported` with the batch ID, `metamodel.package-imported` per package and `metamodel.metatype-imported` per entity type; a rejected import writes `metamodel.file-rejected`.
