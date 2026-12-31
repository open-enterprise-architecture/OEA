---
title: Reading the audit log
covers:
  screens: [SCR-074]
  stories: [US-182]
---

# Reading the audit log

OEA records who did what and when: logins, changes of entities, role assignments, imports and more. These **audit events** cannot be changed or deleted. On the page **Audit log** you read and filter them without access to the database.

You need the permission `audit:read`, which the role `auditor` has. Open the page from the menu *Administration*. The page is available in the client and in the web portal; a person whose only role is `auditor` reaches it from the start page.

## The list

The list shows the latest events first, with time, actor, event, object, severity and outcome. The actor is shown with the current name of the person or service account. Choose **Load more** for older events and **Refresh** to read the first page again. Events that other people write while you read do not shift the pages you already loaded.

## Filters

Above the list you narrow the events down; all filters can be combined, and they are kept in the address of the page, so a link or a reload shows the same list.

- **From** and **To**: a period of whole days in your time zone. Both days are included, and one day for both is valid. A period that ends before it starts is refused.
- **Kind of actor** and **Actor**: choose a person, a service account or a local administrator and search by name (from 2 characters); choose *System* or *Not logged in* for events that have no person.
- **Event types**: up to 20 kinds of event, for example *Role assigned* or *Access denied*.
- **Category**, **Severity** and **Outcome**.

**Reset filters** removes all of them. If nothing matches, the page says so. If a query takes too long, narrow the period or the filters and try again.

## Details of an event

Choose a row, or move with the arrow keys and press Enter, to open the details beside the list.

- **Changed properties** with the old and the new value. The role `auditor` alone is enough to read them, including the values of an entity you may not open.
- A value of a property that is restricted for you is shown as **Restricted**: your roles do not allow reading it. A role that may read the property, or a role that overrides the visibility, shows the values.
- **No longer readable** means that the value was stored encrypted and cannot be decrypted any more.
- **Not recorded** means that the change is recorded without values. This is the case for the name of a person in the model: OEA keeps no names of modeled persons in the audit log, but still shows that the name changed. The name stays in the change history of the entity.
- Under **Technical details** you find the IP address of the request, the request ID, the agent that made the request, the position and hash in the audit chain, and the details of the event. The IP address is shown only here, not in the list.

With the permission `entity:read` the details link to the change history of the entity.

Nothing on the page changes or deletes an event.

## Reading is recorded

Reading the audit log is itself recorded: the first read of a session writes the event `audit.read` with your name and the time. Further reads in the same session write nothing more. A request that is refused, for example for a missing permission, does not count as a read; the refused attempt is recorded as an access denied.

## Through the API

The operations `listAuditEvents`, `getAuditEventChanges` and `searchAuditActors` read the same data. A service account with the role `auditor` is recorded once per access token.
