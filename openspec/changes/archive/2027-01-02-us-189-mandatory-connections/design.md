# Design: US-189 Mandatory connections in the metamodel

## Context

Mandatory properties are checked by `EntityValidator` before the write, from the values of the one entity. A connection is an entity of its own and is written after its ends, so the rule can only be checked when the connections of the same step are written. Mandatory properties already have two degrees: writes by a person or a batch require them, while the creation on the canvas, a content package, a restore and a go-live leave the entity incomplete and marked.

## Decisions

### D1: The rule

Table `metatype_mandatory_connections`: entity type, connection type, direction (`outgoing`, `incoming`, seen from the entity), optional type at the other end. A rule applies to the subtypes of its entity type; subtypes of the connection type and of the other end fulfil it. A rule is created and deleted, not changed. It counts as part of the entity type: `If-Match` names the version of the type, which grows.

A rule is defined on element types of the instance metamodel, also on built-in and imported ones, as an organization mapping is. Types of solution extensions have no entities before the go-live and get no rules. Limit: 20 rules per type, its own ones.

Only the degree "mandatory" exists. The modeled `validationMode`, `name` and `message` of the business object are dropped: nobody asked for a recommended connection, and the message follows from the types.

### D2: A rule that can be fulfilled

The connection type must allow the entity type at its end and, if named, the other type at the other end. Otherwise no entity of the type could be changed again. The check runs when a rule is created and after every other change of the metamodel (type edited, package or file imported); a change that breaks a rule is rejected naming it. A type that a rule names as connection type or other end cannot be deleted (409 `in-use`); the rules of a deleted entity type go with it.

### D3: Where the connection is required

| Write | Missing connection |
|---|---|
| Batch, `PATCH /entities/{id}`, entity updates of a diagram save, creation in the building block library and of TRM categories | rejected |
| New entity on the canvas, content package, restore of a version, go-live, resolution of an open issue | accepted, marked |

This is the line mandatory properties follow today. The check looks at the state after the step, so a connection drawn and a property changed in one save pass together. Writing a connection never requires anything of its ends: that is how an incomplete entity is completed.

### D4: Batch without `atomic`

Every item has its own transaction, and connections come after the entities. An entity that lacks a connection and has a possible one in the same batch is therefore put aside. After the other entities, the entities put aside and their possible connections are written in one transaction, and the rules are checked. Entities that still lack one get the error, and the group is written again without them. So a faulty connection leaves no incomplete entity behind, and two entities that need each other can be created. The external IDs are locked in order first.

Alternative: write the entity and check at the end. Rejected: the entity would stay although its item is an error.

### D5: Deleting

A deletion is refused when an entity that stays would lose its last fulfilling connection, whether the connection is deleted itself or with the entity at its other end. The preview answers the same, so the dialog says it first. Clearing a parent is treated alike when the automatic composition connection fulfils a rule. Entities that were incomplete before do not block anything. In a diagram save and the edit of a TRM category the check runs at the end, so that a connection can be replaced in one step.

A go-live is not refused: it deletes what the solution retires, and the entities left without a connection are marked. An undo that deletes a connection follows the rule as every deletion.

The deletion answers 422 with the code `MANDATORY_CONNECTION_MISSING`, as an imported entity does with its code.

### D6: Marking

Incompleteness is computed, not stored. `missingMandatory` of the details and of the shapes also lists the missing connections, as "Belongs To → Domain" for outgoing and "Belongs To ← Domain" for incoming, after the properties. The names are those of the corporate language, as for the properties. The message log gets the kind `mandatory-connection-missing`; the field is the ID of the rule. An entity that a solution only proposes is not listed: a solution holds no connections, so nobody could fix it before the go-live.

### D7: Metamodel file

A list of its own, `mandatoryConnections`, next to the types: a rule of the organization on an imported type needs no special place. Rules are compared by their content, not by an ID. The import adds rules and deletes none, as for the other own content.

### D8: Access and audit

`metamodel:write`, and the lock mode blocks both operations. Audit events `metamodel.mandatory-connection-created` and `-deleted` with the rule; the creation names the number of entities that became incomplete.

## Assumptions

- A package re-import keeps the rules of the organization on its types, whatever the re-import setting says: that setting is about mappings.

## Risks

- A strict rule can block routine edits until US-069 lets people add the connection in the panel. Until then the connection is drawn on a diagram or imported.
- Two rules that need each other can only be fulfilled by a batch or a diagram.
