## MODIFIED Requirements

### Requirement: Page for persons

The page "Persons" SHALL list the human accounts with name, e-mail address and status to a holder of `person:manage`, with a text filter, and search persons without an account. Every name SHALL lead to the page of the person. It SHALL offer the export with `audit:read` and otherwise say what is missing.

Trace: US-185 AC1 AC6 AC8, US-191, owner decision 2027-01-01

#### Scenario: Export on the page

- **GIVEN** Max holds both permissions
- **WHEN** he filters by "eri" and chooses "Export data" at Erika
- **THEN** the file is downloaded and a message names it

#### Scenario: Without the audit permission

- **GIVEN** Kurt holds `person:manage` only
- **WHEN** he opens the page
- **THEN** he sees the accounts, no export and the hint that `audit:read` is missing
