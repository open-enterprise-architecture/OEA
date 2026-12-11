# continuum/continuum-library Specification

## Purpose

The Enterprise Continuum library (SCR-034): the list of ABBs, SBBs, patterns and reference architectures with filters for readers with `entity:read`, restricted values kept hidden, the form "New building block" that creates a building block with its refinement and implemented ABBs in one batch, and the continuum model section on SCR-030.

## Requirements

### Requirement: Building blocks of the library

`listContinuumBuildingBlocks` SHALL list for `entity:read` the active ABBs, SBBs, patterns and reference architectures of the continuum model and subtypes, by name, with kind, level, status, origin, markers and their related building blocks (at most 20 per list, with counts), filtered by kind, level or `none`, approval and a name part of 0–100 characters, in pages of 1–200.

Trace: US-107, US-108, US-109, US-110, US-111 AC2, UC-17

#### Scenario: ABB in the library

- **GIVEN** Kurt saved the ABB "Enterprise IAM" with the level `organization`, refining "Identity Provider" and "Authentication Service"
- **WHEN** Michael lists the building blocks of the level `organization`
- **THEN** "Enterprise IAM" is listed as ABB with "Authentication Service" and "Identity Provider" as refined ABBs and the number 2

#### Scenario: SBB with implemented ABB

- **GIVEN** Kurt saved the SBB "Keycloak" with the governance status `approved` and connected it to "Enterprise IAM" and "Identity Provider" by "Implements"
- **WHEN** Michael lists the SBBs
- **THEN** "Keycloak" is listed with the status `approved`, the two ABBs and the number 2, and not marked as without ABB reference

#### Scenario: Refined ABBs beyond 20

- **GIVEN** one ABB refines 20 ABBs and another refines 21
- **WHEN** Michael lists the ABBs
- **THEN** the first lists 20 refined ABBs with the number 20, and the second lists 20 with the number 21

#### Scenario: Pattern in the library

- **GIVEN** the pattern "CQRS" without level is related to "Event Sourcing"
- **WHEN** Michael lists the patterns of the level `none`
- **THEN** "CQRS" is listed as pattern with "Event Sourcing" as related pattern, the number 1 and no governance status

#### Scenario: Reference architecture in the library

- **GIVEN** "Cloud-Native Platform" with the status `approved` is composed of three ABBs and the pattern "Sidecar"
- **WHEN** Michael lists the reference architectures
- **THEN** it is listed with the status `approved`, three ABBs with the number 3, "Sidecar" with the number 1, and not marked as empty

#### Scenario: Status of an ABB

- **GIVEN** the ABB "Enterprise IAM" has the architecture governance status `proposed`
- **WHEN** Michael lists the ABBs
- **THEN** "Enterprise IAM" is listed with the status `proposed`

#### Scenario: Approved only

- **GIVEN** "Cloud-Native Platform" is `approved`, "Draft Platform" `proposed`, and the status of "Secret Platform" is readable through an override role only
- **WHEN** Kurt lists the reference architectures with `approved=true`
- **THEN** only "Cloud-Native Platform" is listed

#### Scenario: Approved filter without its parts

- **GIVEN** the approved value of the continuum model is unset
- **WHEN** Michael lists with `approved=true`
- **THEN** the request is rejected with 422 naming `approved`

#### Scenario: Limits

- **WHEN** Michael lists with page sizes 1, 200, 0 and 201, and with name parts of 100 and 101 characters
- **THEN** 1, 200 and the 100 characters are answered, and 0, 201 and the 101 characters are rejected with 400

#### Scenario: Level of another property

- **WHEN** Michael lists with the ID of a value of "SBB Governance Status" as level
- **THEN** the request is rejected with 422 naming `level`

#### Scenario: Kind part unset

- **GIVEN** the pattern part of the continuum model is unset
- **WHEN** Michael lists with the kind `pattern`
- **THEN** the page is empty

#### Scenario: Without entity:read

- **WHEN** a person without `entity:read` lists the building blocks
- **THEN** the request is rejected with 403

#### Scenario: Deleted building block

- **WHEN** the ABB "Enterprise IAM" is deleted
- **THEN** it is no longer listed, and an SBB that implemented it lists one ABB fewer

### Requirement: Restricted values in the library

A continuum level or SBB governance status the reader may not read SHALL be left out of the item and marked restricted, and the filter by level SHALL treat it as empty. A read through an override role SHALL be audited as `property-override-access` with the channel `continuum-library`; other reads SHALL NOT be audited.

Trace: REQ-160, REQ-127, REQ-128

#### Scenario: Restricted level

- **GIVEN** "Continuum Level" is readable by the role `architect-reader` only
- **WHEN** a viewer without that role lists the building blocks of the level `organization`, and then of `none`
- **THEN** the first page does not list "Enterprise IAM", and the second lists it with no level and marked restricted

#### Scenario: Override read

- **WHEN** a holder of an override role lists the building blocks
- **THEN** the levels are listed, and one `property-override-access` event with the channel `continuum-library` is written

### Requirement: Library page

SCR-034 SHALL show for `entity:read` one column per level and "No level", 50 cards each with "Load more"; a card SHALL show name, kind, its refined, implemented, related or composed building blocks, status, the badge of an imported one and the marker of an SBB without ABB or an empty reference architecture. Filters by kind and name SHALL stay in the URL; no edit or delete action.

Trace: US-107, US-108 AC3, US-109, US-110 AC2, US-111 AC2, UC-17

#### Scenario: Browse the library

- **WHEN** Michael opens "Enterprise Continuum"
- **THEN** the columns "Foundation", "Common Systems", "Industry", "Organization" and "No level" are shown, and "Enterprise IAM" appears under "Organization" with "Refines Authentication Service, Identity Provider"

#### Scenario: Details of a building block

- **WHEN** Michael chooses "Show details" on "Identity Provider"
- **THEN** SCR-012 opens, and its tab "Connections" lists "Enterprise IAM" under "Refines" and "Keycloak" under "Implements"

#### Scenario: Filter by kind and name

- **WHEN** Michael chooses "SBB" and types "Key"
- **THEN** only SBBs whose name contains "Key" are shown, and reloading the page keeps both filters

#### Scenario: Four kinds

- **WHEN** Michael opens the kind filter
- **THEN** it offers "All", "ABB", "SBB", "Pattern" and "Reference architecture", and choosing "Pattern" shows only patterns

#### Scenario: Cards of a pattern and a reference architecture

- **WHEN** Michael opens "Enterprise Continuum"
- **THEN** the card of "CQRS" shows "Related Event Sourcing", and the card of "Cloud-Native Platform" shows its status and "Composed of" with its ABBs and "Sidecar"

#### Scenario: Name filter limit

- **WHEN** Michael types a name of 100 characters, and then one of 101
- **THEN** the first is searched, and the 101st character is not accepted

#### Scenario: Incomplete continuum model

- **GIVEN** the ABB and SBB parts of the continuum model are unset
- **WHEN** Kurt, holding `metamodel:write`, opens "Enterprise Continuum"
- **THEN** the page says "The continuum model is incomplete" with a link to the metamodel configuration, and Michael sees the notice without the link

#### Scenario: Empty library

- **WHEN** Michael opens "Enterprise Continuum" after the import of `oea-starter-continuum` without any building block
- **THEN** the page says "No building blocks yet."

#### Scenario: No edit or delete action

- **WHEN** Kurt, holding `entity:write` and `entity:delete`, opens "Enterprise Continuum"
- **THEN** the page offers "New building block" and no edit or delete action, and Michael, without `entity:write`, is not offered "New building block"

#### Scenario: SBB without ABB on a card

- **GIVEN** the SBB "Legacy FTP Server" implements no ABB
- **WHEN** Michael opens "Enterprise Continuum"
- **THEN** its card is marked "SBB without ABB reference is only a product catalog entry", and the card of "Keycloak" is not

#### Scenario: Empty reference architecture on a card

- **GIVEN** the reference architecture "Draft Platform" is composed of nothing
- **WHEN** Michael opens "Enterprise Continuum"
- **THEN** its card is marked "Reference architecture without ABBs and patterns is an empty blueprint", and the card of "Cloud-Native Platform" is not

#### Scenario: Imported building block on a card

- **GIVEN** the ABB "Identity Provider" is imported from the package "TOGAF 10 TRM"
- **WHEN** Michael opens "Enterprise Continuum"
- **THEN** its card shows the badge "Imported – TOGAF 10 TRM", and the card of "Enterprise IAM" shows none

### Requirement: Create a building block

`createContinuumBuildingBlock` SHALL create for `entity:write` an ABB with 0–50 refined ABBs, an SBB with 0–50 implemented ABBs, a pattern with 0–50 related patterns, or a reference architecture with 0–100 ABBs and patterns, with its connections in one transaction, the checks, rules and audit of the batch, and answer 201. A failed check SHALL answer 422 naming the field; nothing SHALL be stored.

Trace: US-107, US-108 AC1, US-109, US-110, UC-17 A1, A2

#### Scenario: Create an ABB with its refined ABB

- **WHEN** Kurt creates the ABB "Enterprise IAM" with the level `organization`, the maturity level `established`, the governance status `proposed` and "Identity Provider" as refined ABB
- **THEN** the answer is 201, the ABB and the connection "Enterprise IAM refines Identity Provider" exist, both audited as `entity.created` with one batch ID, and the library lists the ABB under "Organization"

#### Scenario: Create an ABB with several refined ABBs

- **WHEN** Kurt creates the ABB "Enterprise IAM" with "Identity Provider" and "Authentication Service" as refined ABBs
- **THEN** the answer is 201 with the IDs of both "Refines" connections in the order given, and the library lists both refined ABBs

#### Scenario: Create an SBB implementing two ABBs

- **WHEN** Kurt creates the SBB "Keycloak" with the governance status `approved`, the vendor "Red Hat", the product version "23.x" and the implemented ABBs "Enterprise IAM" and "Identity Provider"
- **THEN** the answer is 201, and "Keycloak" has two "Implements" connections

#### Scenario: Create an SBB without ABB

- **WHEN** Kurt creates the SBB "Legacy FTP Server" with the governance status `deprecated` and no implemented ABB
- **THEN** the answer is 201, and the SBB is stored without "Implements" connections

#### Scenario: Create a pattern with related patterns

- **WHEN** Kurt creates the pattern "CQRS" with a problem and "Event Sourcing" and "Saga" as related patterns
- **THEN** the answer is 201 with the IDs of both "Related To" connections in the order given, each audited as `entity.created` with the batch ID of the pattern

#### Scenario: Create a reference architecture

- **WHEN** Kurt creates the reference architecture "Cloud-Native Platform" with the level `organization`, the maturity level `established`, the status `approved`, three ABBs and one pattern
- **THEN** the answer is 201 with four "Composed Of" connections in the order given

#### Scenario: Industry missing

- **WHEN** Kurt creates an ABB or a reference architecture with the level `industry` and without "Industry"
- **THEN** each answer is 422 `INDUSTRY_REQUIRED` naming "Industry", and nothing is stored

#### Scenario: Refined building block is not an ABB

- **WHEN** Kurt creates an ABB with "Identity Provider" and the SBB "Keycloak" as refined ABBs
- **THEN** the answer is 422 naming `refinesIds[1]`, and nothing is stored

#### Scenario: Wrong building block in a list

- **WHEN** Kurt creates a pattern with the ABB "API Gateway" as second related pattern, and a reference architecture with the SBB "Keycloak" as first composed building block
- **THEN** the answers are 422 naming `relatedIds[1]` and `composedOfIds[0]`, and nothing is stored

#### Scenario: List of another kind

- **WHEN** Kurt creates an ABB with `composedOfIds`, or a pattern with `refinesIds`
- **THEN** each answer is 422 naming the list

#### Scenario: Limits

- **WHEN** Kurt creates building blocks with names of 255 and 256 characters, descriptions of 2000 and 2001, ABBs with 50 and 51 refined ABBs, SBBs with 50 and 51 implemented ABBs, patterns with 50 and 51 related patterns, reference architectures with 100 and 101 composed building blocks, and lists naming one entry twice
- **THEN** the 255, the 2000 and the lists of 50 and 100 are accepted, the 256 and the 2001 are rejected with 422 naming the field, the lists of 51 and 101 and the duplicates with 400, and nothing rejected is stored

#### Scenario: Same name on another level

- **GIVEN** the ABB "Identity Provider" exists on the level `common-systems`
- **WHEN** Kurt creates an ABB "Identity Provider" on the level `organization`
- **THEN** the answer is 201, and the library lists both (owner decision 2026-12-10)

#### Scenario: Without entity:write

- **WHEN** Michael, holding `entity:read` only, creates a building block
- **THEN** the answer is 403, and nothing is stored

#### Scenario: Incomplete continuum model

- **GIVEN** the SBB part and the reference architecture part of the continuum model are unset
- **WHEN** Kurt creates an SBB, and then a reference architecture
- **THEN** both answers are 422 naming `kind`

### Requirement: Form "New building block"

SCR-034 SHALL offer `entity:write` holders the form "New building block" with kind, name, description, the metatype's properties, and the refined, implemented or related building blocks (up to 50) or the composition (up to 100). "Industry" and "Problem" SHALL be marked required; an SBB without ABB and an empty reference architecture SHALL warn without blocking; a 422 SHALL show at its field.

Trace: US-107, US-108 AC3, US-109, US-110, UC-17 A1, A2

#### Scenario: Create from the library

- **WHEN** Kurt chooses "New building block", selects ABB, enters "Enterprise IAM", chooses the level "Organization", the maturity level "Established", the status "Proposed" and "Identity Provider" and "Authentication Service" as refined ABBs, and saves
- **THEN** the form closes, and "Enterprise IAM" appears under "Organization" with "Refines Authentication Service, Identity Provider"

#### Scenario: Create a pattern from the library

- **WHEN** Kurt selects "Pattern", enters "CQRS" with a problem, chooses "Event Sourcing" as related pattern and saves
- **THEN** the form closes, and the card of "CQRS" shows "Related Event Sourcing"

#### Scenario: Problem missing in the form

- **WHEN** Kurt saves a pattern without a problem
- **THEN** the form stays open with the input, and "Problem" shows the error "Pattern Problem is a mandatory field."

#### Scenario: Create a reference architecture from the library

- **WHEN** Kurt selects "Reference architecture", enters "Cloud-Native Platform", chooses the ABB "API Gateway" and the pattern "Sidecar" under "Composed of" and saves
- **THEN** the form closes, and the card shows "Composed of" with "API Gateway" and "Sidecar"

#### Scenario: SBB without ABB in the form

- **WHEN** Kurt selects SBB and chooses no implemented ABB
- **THEN** the form shows "SBB without ABB reference is only a product catalog entry", saving is possible, and the warning disappears when he chooses an ABB

#### Scenario: Empty reference architecture in the form

- **WHEN** Kurt selects "Reference architecture" and chooses no ABB and no pattern
- **THEN** the form shows "Reference architecture without ABBs and patterns is an empty blueprint", saving is possible, and the warning disappears when he chooses a pattern

#### Scenario: Error at the field

- **WHEN** Kurt saves an ABB with the level "Industry" and without "Industry"
- **THEN** the form stays open with the input, and "Industry" shows the error

#### Scenario: Refined ABB deleted meanwhile

- **GIVEN** Kurt chose "Identity Provider" as refined ABB
- **WHEN** another person deletes "Identity Provider" and Kurt saves
- **THEN** the form stays open, and the refined ABB "Identity Provider" shows the error

#### Scenario: Input limits in the form

- **WHEN** Kurt types a name of 255 characters and then a 256th, and chooses 50 refined, implemented or related building blocks and then a 51st, and 100 composed building blocks and then a 101st
- **THEN** the 255 characters, the 50 and the 100 are taken, and the 256th character, each 51st and the 101st are refused with a message

### Requirement: Continuum model on the metamodel configuration

The metamodel configuration SHALL show the section "Continuum model" with every part of the setting to everyone who reads the metamodel, and let holders of `metamodel:write` change it with the version read; a value part SHALL offer only the values of its chosen property.

Trace: US-107, US-108, ADR-052

#### Scenario: Change a part

- **WHEN** Kurt chooses the own element type "Product" as SBB in the section "Continuum model" and saves
- **THEN** the section names "Product" as SBB

#### Scenario: Value follows its property

- **WHEN** Kurt changes the continuum level to another enum property
- **THEN** the industry level is cleared and offers the values of that property

#### Scenario: Reader

- **WHEN** a person without `metamodel:write` opens the metamodel configuration
- **THEN** the section shows the parts without a save action

#### Scenario: Changed meanwhile

- **WHEN** Kurt saves the section after another administrator changed it
- **THEN** the notice "Changed by someone else meanwhile" with "Reload" is shown, and nothing changes
