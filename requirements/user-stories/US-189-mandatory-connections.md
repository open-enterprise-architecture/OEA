# US-189: Define Mandatory Connections in the Metamodel

**ID**: US-189
**Story Points**: 8
**Status**: accepted
**Sprint**: S30

## Story

As Kurt – lead enterprise architect, I want to define in the metamodel which connections an entity must have, so that, for example, no application exists without a domain.

## Reference

**Use Case**: [UC-04: Configure Metamodel](../use-cases/UC-04-configure-metamodel.md)
**Persona**: [SH-03: Kurt – Lead Enterprise Architect](../../business-analysis/stakeholders/SH-03-kurt-lead-enterprise-architect.md)
**Requirements**: [REQ-243: Mandatory connections](../req/REQ-243-mandatory-connections.md)

## Acceptance Criteria

**AC1** (Define):

- Given: a connection type allows "Application Component" as source and "Domain" as target
- When: Kurt marks it as mandatory for "Application Component" with `metamodel:write`
- Then: the rule is saved, shown with the type, and audited; it applies to the subtypes too

**AC2** (Existing entities):

- When: a connection becomes mandatory
- Then: entities without it stay and are marked as incomplete

**AC3** (Change of an incomplete entity):

- When: somebody changes an entity without its mandatory connection
- Then: the change is rejected naming the connection, unless it is added with the change

**AC4** (Import):

- When: a batch writes an entity without its mandatory connection
- Then: the item is an error `MANDATORY_CONNECTION_MISSING`; a connection in the same batch counts

**AC5** (Last connection):

- When: somebody deletes the last connection that fulfils the rule
- Then: the deletion is rejected naming the rule; while another one exists, it is accepted

**AC6** (Export and import of the metamodel):

- When: the metamodel is exported and imported
- Then: the rules are part of it

## Owner Decisions

- 2027-01-02: mandatory connections behave like mandatory properties: existing entities stay and are marked, a change requires the connection, the import reports an error, and the last mandatory connection cannot be deleted
