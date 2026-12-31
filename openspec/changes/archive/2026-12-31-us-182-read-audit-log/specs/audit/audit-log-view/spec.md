# audit/audit-log-view Specification Delta

## Purpose

Defines how holders of `audit:read` read the audit log in the client and in the web portal: list, filters, details with changed values, protection of restricted values, and the record of the reading itself.

## ADDED Requirements

### Requirement: List of the audit events

`listAuditEvents` SHALL list the audit events for a holder of `audit:read`, the latest first, page by page with a cursor and without a total, each with time, actor, event, object, severity and outcome. Names of actors SHALL be resolved when reading. The list SHALL NOT contain IP addresses or details. A page size below 1 or above 100 SHALL answer 400.

Trace: US-182 AC1, REQ-228 AC1, REQ-189, owner decision 2026-12-31

#### Scenario: Latest first

- **GIVEN** Anna changed "SAP ERP" and afterwards an administrator assigned a role
- **WHEN** Max, holding `audit:read`, opens the audit log
- **THEN** the role assignment is listed above the change of "SAP ERP", each with time, actor, event, object and outcome

#### Scenario: Next page while events are written

- **GIVEN** Max has loaded the first page
- **WHEN** new events are written and Max loads more
- **THEN** the list continues with the next older event, without a repeated or a missing one

#### Scenario: Name resolved when reading

- **GIVEN** Anna caused an event and her name was changed afterwards to "Anna Meier"
- **WHEN** Max lists the events
- **THEN** the event is listed with the name "Anna Meier"

#### Scenario: No IP address in the list

- **WHEN** Max lists events of logins
- **THEN** no item contains the IP address or the details

#### Scenario: Cursor of other filters

- **WHEN** an API call sends the cursor of a page together with other filters
- **THEN** the response is 400 and names `cursor`

### Requirement: Filters of the audit log

The list SHALL be filterable by period, actor, kind of event, severity and outcome; only events matching all filters SHALL be listed. A start after the end SHALL answer 400, as SHALL more than 20 event types. `searchAuditActors` SHALL find actors with events by name, at most 20, for 2 to 100 characters, optionally of one `actorType`, without e-mail addresses.

Trace: US-182 AC2, REQ-228 AC1

#### Scenario: Person and period

- **GIVEN** events of Anna and of Kurt on several days
- **WHEN** Max filters by Anna and by yesterday
- **THEN** only the events of Anna of yesterday are listed, the latest first

#### Scenario: Denied accesses

- **WHEN** Max filters by the outcome "denied" and the severity "warning"
- **THEN** only events with both are listed

#### Scenario: Invalid period

- **WHEN** an API call has a start after the end
- **THEN** the response is 400 and names `from`

#### Scenario: Search of an actor

- **GIVEN** Anna caused events and Beat, whose name also contains the text, caused none
- **WHEN** Max searches the text in the filter by actor
- **THEN** Anna is offered and Beat is not, and no e-mail address is returned

#### Scenario: Search of one kind among many

- **GIVEN** 21 persons and one service account with events have names containing the text
- **WHEN** Max searches the text with `actorType` service account
- **THEN** the service account is offered, and a search with `actorType` `system` answers 400 naming `actorType`

### Requirement: Details of an event

`getAuditEventChanges` SHALL return an event with its details, its IP address and the changed properties with old and new value. `audit:read` SHALL suffice for values of public properties and system fields. An unknown event SHALL answer 404.

Trace: US-182 AC3, REQ-228 AC2, owner decisions 2026-12-31

#### Scenario: Changed entity

- **GIVEN** Max holds only the role `auditor`, and Anna changed the public property "Vendor" of "SAP ERP" from "SAP" to "SAP SE"
- **WHEN** Max opens the event
- **THEN** "Vendor" is shown with the old value "SAP" and the new value "SAP SE"

#### Scenario: IP address

- **WHEN** Max opens the event of a login
- **THEN** the details show the IP address of the login

#### Scenario: Unknown event

- **WHEN** an API call asks for an event that does not exist
- **THEN** the response is 404

### Requirement: Restricted values in the audit log

A value of a property the caller may not read under the current visibility SHALL NOT be returned; the property SHALL be named and marked as redacted, also when stored before the restriction, and an encrypted value of a deleted property always. Values read through an override role SHALL be audited as `property-override-access`. An encrypted value without its key SHALL be marked unreadable.

Trace: US-182 AC3, REQ-228 AC2, REQ-160 AC4, ADR-033 §3

#### Scenario: Restricted property

- **GIVEN** `investmentCost` is restricted to a role Max does not hold, and Anna changed it
- **WHEN** Max opens the event
- **THEN** "Investment cost" is listed with "Restricted" and without values

#### Scenario: Restricted later

- **GIVEN** "Vendor" was public when Anna changed it and is restricted now
- **WHEN** Max, who may not read it, opens the event
- **THEN** the change is shown as "Restricted"

#### Scenario: Deleted property

- **GIVEN** `investmentCost` was restricted when Anna changed it and its definition was deleted afterwards
- **WHEN** Petra, who held its read role, opens the event
- **THEN** the change is shown as "Restricted"

#### Scenario: Connection-scoped property

- **GIVEN** "Owner contact" is `connection-scoped`, Max is linked to an element in scope of "SAP ERP" but not of "CRM", and Anna changed it on both
- **WHEN** Max opens the two events
- **THEN** the values are shown for "SAP ERP" and "Restricted" for "CRM"

#### Scenario: Reader of the property

- **GIVEN** Petra holds `audit:read` and a role that reads `investmentCost`
- **WHEN** Petra opens the event
- **THEN** the old and the new value are shown

#### Scenario: Override role

- **GIVEN** Petra reads `investmentCost` only through an override role
- **WHEN** Petra opens the event
- **THEN** the values are shown, and `property-override-access` names the property and the channel `audit-log`

#### Scenario: Destroyed key

- **GIVEN** the audit value key of an old event was destroyed
- **WHEN** Petra opens the event
- **THEN** the change is shown as no longer readable and the rest of the event is shown

### Requirement: Reading the audit log is recorded

The first authorized and valid read of the audit log in a session SHALL write one event `audit.read` with the reader before events are returned; further reads of the session SHALL write none. For a service account its access token SHALL take the place of the session. If the event cannot be written, no event SHALL be returned.

Trace: ADR-033 §8, REQ-175, owner decision 2026-12-31

#### Scenario: Once per session

- **WHEN** Max opens the audit log, filters it and opens an event in one session
- **THEN** the audit log contains one event `audit.read` by Max

#### Scenario: New session

- **WHEN** Max logs out, logs in again and opens the audit log
- **THEN** a second event `audit.read` is written

#### Scenario: Rejected request

- **WHEN** Anna, without `audit:read`, or Max with a start after the end calls `listAuditEvents`
- **THEN** no event `audit.read` is written

#### Scenario: Service account

- **GIVEN** a service account with the role `auditor`
- **WHEN** it reads the audit log twice with one access token and once with a new one
- **THEN** two events `audit.read` are written

#### Scenario: Event cannot be written

- **WHEN** the event `audit.read` cannot be written
- **THEN** the response is 500 without events, and the next successful read writes the event

### Requirement: Access to the audit log

The operations SHALL need `audit:read` and answer 403 without it. No operation SHALL change or delete an event. The menu SHALL offer the page only with the permission, and the page opened by its address without it SHALL show no event and request none.

Trace: US-182 AC4, AC5, REQ-228 AC3, AC4, ADR-032

#### Scenario: Without permission

- **GIVEN** Anna does not hold `audit:read`
- **WHEN** Anna opens the address of the page or calls the API
- **THEN** the page shows no events, the API answers 403, and the menu does not offer the page

#### Scenario: Role auditor only

- **GIVEN** Max holds only the role `auditor`, without `entity:read` and `portal:read`
- **WHEN** Max logs in to the client
- **THEN** Max reaches the audit log through the menu "Administration"

#### Scenario: Read-only

- **WHEN** Max looks at an event
- **THEN** no action changes or deletes it, and `DELETE`, `PUT` and `PATCH` on an event answer 405

### Requirement: Audit log in the web portal

The web portal SHALL offer the audit log to holders of `audit:read` in its frame, with the same page, list, filters and details as the client.

Trace: owner decision 2026-12-31, US-182 AC1–AC5

#### Scenario: Auditor in the portal

- **GIVEN** Max holds `audit:read` and `portal:read`, without `entity:read`
- **WHEN** Max opens the audit log from the menu of the portal and filters by the severity "high"
- **THEN** the page opens in the frame of the portal and lists the same events as in the client with this filter

#### Scenario: Portal reader

- **GIVEN** Franz holds only `portal:read`
- **WHEN** Franz opens the portal
- **THEN** the portal does not offer the audit log
