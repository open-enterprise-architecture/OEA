# Requirements (atomic, all types)

Atomic, verifiable requirements derived from the use cases. One file per requirement following the schema `REQ-NNN-shortname.md`.

## Requirement Types

| Type | Example |
|---|---|
| `functional` | "The system must be able to create an Application Component" |
| `non-functional` | "Creation must complete in <200ms" |
| `constraint` | "Only repository owners may change the schema" |
| `business-rule` | "Personal data requires a legal basis (GDPR Art. 6)" |
| `data` | "Application Component has mandatory field: name, max 255 characters" |
| `interface` | "REST endpoint POST /api/v1/applications must be OpenAPI-compliant" |
| `compliance` | "Audit trail records all write operations (DORA)" |

## Responsible

The requirements engineer (`.opencode/agents/requirements-engineer.md`) derives requirements from use cases. Mandatory: every requirement has a use case reference.

## Anti-Patterns

- **Compound Requirement**: one REQ mixing several requirements → split
- **Vague Requirement**: "should be user-friendly" without measurability
- **Solution in Requirement**: "MUST use Redis" – that is a solution, not a requirement
- **NFR without a number**: not accepted without a target value and verification method

## Overview

The generated [traceability matrix](../traceability.md) lists all requirements per use case; the status is kept in each file.

## Slash Command

`/new-requirement` creates a new requirement from the template.
