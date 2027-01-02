---
title: Property visibility
covers:
  screens: [SCR-032, SCR-040]
  stories: [US-075, US-076, US-098, US-124, US-125, US-126, US-127, US-128]
---

# Property visibility

Some properties should not be visible to everyone who can read an entity, such as investment costs or a security classification. Security administration decides for each property who may see and write its values. You need the role `security-admin` (permission `visibility:configure`); metamodel administrators cannot change the visibility (see [Roles and permissions](./roles-and-permissions)).

## What the visibility does

- **Role-based** properties are enforced in catalogs, in the portal and when writing entities:
  - Without a read role, a column on the property shows a lock and empty cells and cannot be sorted or filtered.
  - Without a write role, a batch or connection that sets or removes its value is rejected with `403`.
  - The old and new values of such a property are stored encrypted in the audit log.
- **Connection-based** properties are enforced per entity on the same channels:
  - A person sees and writes the value only for entities that are connected through the chosen connection type to the element linked to the person's account, in either direction and over one connection (see [The entity type of persons](#person-metatype)).
  - In a catalog the column shows the value in the rows of such entities and an empty cell in all others. Sort and filter treat the empty cells as entries without a value, so the result never depends on a hidden value.
  - Without a linked element, or for the local system admin account, the column behaves like a role-based column without a read role.
  - A batch or connection that sets or removes the value of an entity outside the scope, or of an entity created in the same batch, is rejected with `403`; create the scoping connection first.
  - A new or removed scoping connection applies to the next request.
- **Override roles** read every property, whatever its visibility (see [Override roles](#override-roles)). Nobody else does: neither `system-admin` nor `security-admin` reads restricted values without a read role.

## The page

Open *Property visibility* in the menu *Metamodel*. The page lists every property with the entity types that use it, its visibility and its restriction; restricted properties carry the badge *Restricted*. Filter the list by name.

<Screenshot name="property-visibility" alt="Dialog for the visibility of a property with read and write roles" />

## The entity type of persons {#person-metatype}

Connection-based visibility starts from the element that represents a person in the model, for example a *Business Actor*. Choose this entity type in *Entity type of persons* above the list; *None* switches connection-based visibility off for everyone. Only entity types that are not connection types can be chosen, and an entity type in use here cannot be deleted. The change is written to the audit log as `visibility.person-metatype-changed`.

As long as connection-based properties exist but no entity type is set, the page shows a warning: the values of these properties are visible to nobody.

The account of a person is linked to their element on the [page of the person](./persons#element) or through the [API](./identity-providers#link-an-account-to-an-element). A link counts only while the element exists and is of the chosen entity type or one of its subtypes; changing the entity type keeps the links, but links to elements of another type stop counting.

## Account mapping {#account-mapping}

Besides the manual link, an account can be linked to its person element **through a property**: the element whose value of a chosen *string* property equals an attribute of the account. Next to the entity type of persons, *Account mapping* sets the property (a text property of the entity type of persons, for example *Account ID* of the [organization package](./metamodel-packages#organization-package)) and the attribute: the **e-mail address** (compared ignoring case) or the **IdP subject** of an identity binding of the account. Employee ID and external reference follow with the provisioning that fills them. With *No mapping* all links through the mapping end; manual links stay.

- **Who is linked:** an account in status `invited` or `active` that has no manual link, if **exactly one** active person element, not linked manually to another account, has that value and no other account has the same attribute. A value that matches several elements or several accounts gives **no link**; the person view then shows the conflict (`mappingConflict` with the element IDs and the number of accounts). A manual link always takes precedence, and linking an element that another account holds through the mapping by hand answers `409`.
- **Follows the data:** the links are recomputed in the same step as the write of the value (also in batch writes, diagram saves and when a solution goes live), as the element is deleted or restored (also by cascade), as an identity binding is added or removed, as the status of an account changes and as the mapping or the entity type of persons changes. Every change is audited as `person.account-linked` with `source: mapping` (a manual link with `source: manual`).
- **Responsibilities stay with the elements:** deactivating or offboarding an account, or unbinding its identity, only ends the link; the person element and its *Responsible* connections stay unchanged, and the link returns when the account is active again.
- **The property must be write-restricted:** it needs the visibility mode *Role-based* (otherwise `422` naming `propertyDefId`), so that only the roles you chose can write values that link accounts. While it is the mapping property, its mode cannot leave *Role-based* (`422` naming `visibilityMode`). Deleting the property, or removing it from the entity type of persons, clears the mapping and its links.
- **Separation of duties:** a request that would give **your own** account a new link – writing your own value, restoring an element, a go-live or binding an identity to your own account – is refused with `403`, recorded as `authz.denied` with the reason `self-administration`, and nothing changes. Together with the write restriction, a writer cannot link their own account to an element that carries scope. A service account with a write role writes values for others; choose the write roles with care.
- The change of the mapping is audited as `visibility.person-link-mapping-changed`. `GET` and `PUT /admin/property-visibility/person-link-mapping` read (`visibility:configure` or `person:manage`) and set (`visibility:configure`, with `If-Match`) it: `{"propertyDefId": "<ID>", "accountAttribute": "idp-subject"}`, or `{"propertyDefId": null}` to clear it. `GET /admin/persons/{personId}` shows `mappedEntityId`, `linkSource` (`manual` or `mapping`) and `mappingConflict`; the link that counts for visibility is `entityId` if set, else `mappedEntityId`.

## Override roles {#override-roles}

Exceptional work, such as an error analysis or a data migration, may need someone to see every restricted value without changing the read roles of each property. For this, security administration puts a role on the override list: open *Override roles* in the menu *Metamodel*, or follow the link on the page *Property visibility*.

<Screenshot name="override-roles" alt="Override roles with the audit warning and the role selection" />

- Tick the roles and choose *Save*. The list is empty after the installation and holds at most 20 roles. Usually you use a [role of your own](./roles-and-permissions#custom-roles), such as `migration-support`, and assign it only for the duration of the work.
- Holders of an override role see every value in catalogs and in the portal and can sort and filter by it, but only of the entities they can read anyway: the override role grants no access to entities, and it does not allow writing restricted values.
- Every query that shows a value only because of an override role writes one entry `property-override-access` to the audit log, with the properties and the entities whose values were shown. A value the person could read through a read role or a connection does not count.
- Every change of the list is written to the audit log as `visibility.override-changed`, with the old and the new list; adding one of your own roles is marked as self-benefiting.
- A change applies to the next request.

## Change the visibility

Click the pencil of a property and choose the visibility:

- **Public:** everyone who can read the entity sees the value. This is the default of every property.
- **Role-based:** only holders of the chosen read roles see the value, and only holders of the chosen write roles may change it. Choose at least one read role; every write role must also be a read role. Without a write role nobody may change the value.
- **Connection-based:** only persons connected to the entity through the chosen connection type see and change the value, for example a domain architect connected through *Domain Assignment*. Only connection types can be chosen.

The dialog shows only the fields of the chosen visibility and points out a missing selection before it saves. Every change is written to the audit log as `visibility.changed`; a change that grants one of your own roles is marked as self-benefiting.

As long as a connection type is used for a connection-based property, creating connections of that type needs the permission `visibility-scope:assign` (role `security-admin`), so that nobody grants themselves access. Such a connection type cannot be deleted.

In the metamodel configuration, restricted properties show the badge *Restricted*, and the dialog of a property shows its visibility read-only (see [Editing the metamodel](./metamodel-editing)).

## Change history {#change-history}

The [change history](../usage/change-history) of an entity names the fields each version changed, never their values. For a field the reader may not read, the section *Change history* below the list decides how it appears:

1. Choose the entity type.
2. For every role, choose *Restricted* (the field appears with the badge *Restricted*) or *Hidden* (the field is left out).
3. Choose *Save*. Only the changed roles are saved; a rejected entry is marked at its row, and then nothing is saved.

Without a setting, every role shows *Restricted*. A person with several roles sees the more open setting: the field is hidden only when every one of their roles hides it for the entity type. A setting applies to exactly one entity type, not to its subtypes, and a package import keeps it. Every changed entry is written to the audit log as `visibility.history-changed`; setting one of your own roles back to *Restricted* is marked as self-benefiting.

## Through the API

- `GET /admin/property-visibility` lists the visibility of every property with `visibilityMode`, `readRoles`, `writeRoles`, `scopingConnectionType` and the entity types in `metatypes`.
- `PUT /admin/property-visibility` changes the listed properties in one step, for example:

  ```bash
  # the version of the whole configuration is the ETag of the list
  ETAG=$(curl "${auth[@]}" -s -o /dev/null -D - "$OEA/admin/property-visibility" | tr -d '\r' | awk -F': ' 'tolower($1) == "etag" {print $2}')
  jq -n --arg id "$PROPERTY_ID" '[{propertyDefId: $id, visibilityMode: "role-restricted",
    readRoles: ["enterprise-architect", "auditor"], writeRoles: ["enterprise-architect"]}]' |
    curl "${auth[@]}" -X PUT -H "If-Match: $ETAG" -d @- "$OEA/admin/property-visibility"
  ```

  The list is one resource with one version, carried only in the `ETag` of the answer; `PUT` needs it as `If-Match`. An invalid entry answers `422` with the field in `invalidFields`, such as `[0].readRoles`, and nothing changes.

- `GET` and `PUT /admin/property-visibility/person-metatype` read and set the entity type of persons, for example `{"metatypeId": "<entity type ID>"}`, or `{"metatypeId": null}` for none. A connection type or an unknown entity type answers `422` with `metatypeId` in `invalidFields`. The setting has its own `version`, which `PUT` needs as `If-Match`.

- `GET` and `PUT /admin/property-visibility/override-roles` read and replace the override roles, for example `{"roles": ["migration-support"]}`. An unknown role answers `422` with `roles` in `invalidFields`; more than 20 roles answer `400`. The list has its own `version` for `If-Match`.

- `GET` and `PUT /admin/history-visibility` read and change the settings of the change history, for example `{"entries": [{"roleId": "viewer", "metatypeId": "<entity type ID>", "mode": "hide"}]}`. `show-restricted` removes an entry. A change holds 1 to 500 entries; an unknown role, entity type or mode answers `422` with the entry in `invalidFields`, such as `entries[0].roleId`, and nothing changes. The settings have their own `version` for `If-Match`.

All need `visibility:configure`. Every `PUT` of this page needs the header `If-Match` with the version read (see [the version round trip](../api/#versions)); the account mapping, the override roles, the person metatype, the history settings and the list of properties each have their own, so that saving one does not invalidate the others. If someone else changed the setting after you opened the page, the page says "Changed by someone else meanwhile" and offers *Reload*; your input stays until you reload.
