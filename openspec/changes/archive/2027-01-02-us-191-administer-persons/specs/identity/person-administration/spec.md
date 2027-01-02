# identity/person-administration Specification

## Purpose

The pages on which an administrator creates persons and manages their access, and the operations that tell these pages what a person has.

## ADDED Requirements

### Requirement: What the access of a person consists of

The system SHALL tell a holder of `person:manage` for a human person whether password login is possible, whether the person has no, an own or a temporary password and until when, the number of active second factors, of open sessions and of local role assignments that offboarding ends, whether the caller may reset, and the linked element. An unknown person and a service account SHALL answer 404.

Trace: US-191 AC3 AC4 AC5, REQ-245, design D1

#### Scenario: Person with everything

- **GIVEN** Erika has an own password, two second factors, one open and one expired session, one role and one ended role
- **WHEN** Max reads her access
- **THEN** the answer says password `own`, 2 second factors, 1 open session and 1 role assignment

#### Scenario: Temporary password

- **WHEN** Max sets an initial password for Ivo and reads his access
- **THEN** the answer says password `temporary` with its expiry

#### Scenario: Reset not allowed

- **GIVEN** Kurt holds `metamodel-admin` locally
- **WHEN** a person with `security-admin` reads his access, and then the local system admin account
- **THEN** the first answer says that the reset is restricted, the second that it is not

#### Scenario: Missing permission

- **WHEN** a person without `person:manage` reads the access of Erika
- **THEN** the request is rejected with 403

#### Scenario: Service account

- **WHEN** Max reads the access of a service account or of an unknown ID
- **THEN** the request is rejected with 404

### Requirement: Search of elements to link

A holder of `person:manage` SHALL search the active elements of the person metatype and its subtypes that no account is linked to, by 2 to 100 characters of the name, at most 50 results. Another length SHALL be rejected with 400.

Trace: US-191 AC5, REQ-127, design D2

#### Scenario: Only what can be linked

- **GIVEN** "Anna Muster" is free, "Andreas Muster" is deleted, "Eva Muster" is linked to an account, and "Muster ERP" is an application
- **WHEN** Max searches "muster"
- **THEN** he finds "Anna Muster" only

#### Scenario: Length of the search

- **WHEN** Max searches with 1 and with 101 characters
- **THEN** both are rejected with 400, while 2 and 100 characters are accepted

### Requirement: Create a person on the page

The page "Persons" SHALL let a holder of `person:manage` create a person with a name of 1 to 200 characters and an e-mail address, and then show the person with the status "invited". An address that another person has SHALL be rejected with a message in the dialog, which keeps the input.

Trace: US-191 AC1, REQ-245 AC3

#### Scenario: New person

- **WHEN** Max enters "Nora New" and the address `nora@example.org` and chooses "Create"
- **THEN** the page of Nora opens with the status "Invited", and she is in the list

#### Scenario: Address taken

- **WHEN** he enters the address of Erika
- **THEN** the dialog says that a person with this address exists, and nothing is created

### Requirement: Page of a person

Every person in the list SHALL have a page with account, identities, password and second factors and linked element. It SHALL offer only what the state of the person and the permissions of the caller allow, and say why an action is missing. An unknown person SHALL be named as such, and a missing permission SHALL show no data.

Trace: US-191 AC6, REQ-245 AC2, design D3 D4

#### Scenario: Own person

- **WHEN** Max opens his own page
- **THEN** it offers no change of status, password, factors or link and says that another administrator has to do it

#### Scenario: Without the permission

- **WHEN** a person without `person:manage` opens the page
- **THEN** it names the missing permission and shows no data

#### Scenario: Changed meanwhile

- **GIVEN** someone else changed Erika after Max opened her page
- **WHEN** Max changes her status
- **THEN** the dialog says so and offers to reload, and nothing is changed

### Requirement: Manage identities on the page

The page SHALL list the identities of a person with provider, subject and last login, bind a further one from an enabled provider and a subject of 1 to 255 characters, and remove one after a confirmation. A subject that is bound already, and a missing second factor during the setup, SHALL be explained.

Trace: US-191 AC2, REQ-166, design D7

#### Scenario: Bind and remove

- **WHEN** Max binds the subject "abc" of "Corporate IdP" to Ivo and later removes it after confirming
- **THEN** the page shows the identity, and then none

#### Scenario: Subject bound already

- **WHEN** he binds a subject that another person has
- **THEN** the dialog says so and stays open

### Requirement: Manage password and second factors on the page

The page SHALL set an initial password, generated or entered, for an invited or active person without one, reset the password of a person who has one, and reset the second factors. It SHALL show a generated password once with its expiry, say beforehand how many sessions end, and explain a password that violates the rules.

Trace: US-191 AC3, REQ-024, REQ-031, REQ-173, design D5 D6

#### Scenario: Generated initial password

- **WHEN** Max sets a generated initial password for Ivo
- **THEN** the page shows it once with its expiry, and after closing nothing on the page contains it

#### Scenario: Reset

- **GIVEN** Erika has two open sessions
- **WHEN** Max chooses "Reset password"
- **THEN** the dialog says that 2 sessions end, and after confirming the page shows the new password once

#### Scenario: Password login switched off

- **GIVEN** password login of persons is off
- **WHEN** Max opens the page of Ivo
- **THEN** it offers no password and says why

### Requirement: Change the status on the page

The page SHALL set an active person to inactive, an inactive one to active, and any not offboarded one to offboarded, each after a confirmation that names the open sessions and, for offboarding, the role assignments that end. The rejection of the last path to administration SHALL be explained.

Trace: US-191 AC4, UC-23 A2, REQ-004, design D5

#### Scenario: Offboard

- **GIVEN** Erika has 2 open sessions and 1 role assignment
- **WHEN** Max chooses "Offboard"
- **THEN** the dialog names 2 sessions and 1 role assignment and says that it cannot be undone, and after confirming the page shows "Offboarded" without further changes of status

#### Scenario: Last administrator

- **WHEN** the change would remove the last way to administer the instance
- **THEN** the dialog says so and the status stays

### Requirement: Link an element on the page

The page SHALL show the linked element and whether the link was set by hand or comes from the account mapping, link an element found by its name, and remove a link set by hand. While no metatype for persons is set, or the element has been linked meanwhile, the rejection SHALL be explained.

Trace: US-191 AC5, REQ-127, design D2

#### Scenario: Link and remove

- **WHEN** Max searches "anna", links "Anna Muster" and later removes the link
- **THEN** the page shows the element, and then none

#### Scenario: Link of the mapping

- **GIVEN** the link of Erika comes from the account mapping
- **WHEN** Max opens her page
- **THEN** it names the element and the mapping and offers no removal
