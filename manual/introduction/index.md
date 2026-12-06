---
title: What OEA is
covers:
  screens: []
  stories: []
---

# What OEA is

OEA – Open Enterprise Architecture – is an open-source tool for enterprise architecture management. You use it to capture the components of your organization's architecture (applications, data, technology), describe them with the properties your organization needs, and look at them in tables and, later, in diagrams and dashboards.

## Editions

- **Community Edition**: open source under the GNU Affero General Public License 3.0 (AGPL-3.0)
- **Enterprise Edition**: the same core with additional functions under a proprietary license

This manual describes the Community Edition.

## Concepts

OEA keeps the current state of your architecture in the **repository**: **entities** of the types your **metamodel** defines, either components such as applications or **connections** between them. **Catalogs**, **diagrams**, **dashboards** and the **portal** show the repository. **Solutions** plan changes, alone or toward a **plateau**, and take them into the repository when they go live. [Concepts](./concepts) explains these terms and how they relate.

## What the current version offers

This manual describes the development state of OEA. It contains the functions that are implemented:

- installing an instance, setting up its first administrator, connecting an identity provider and granting roles through its groups
- importing metamodel packages and editing the metamodel: entity types, connection types, properties, layers, viewpoints and document collections
- catalogs, the navigation tree, dashboards and the read-only portal
- diagrams with the notations of their viewpoints, the details and the change history of entities, deleted entities and data lineage
- the documentation of entities in chapters, with Mermaid, PlantUML, Draw.io and OEA diagrams
- solutions and plateaus: planning changes, comparing them, resolving conflicts and taking them live
- writing entities in batch and every other function through the API

::: info Web interface
In this development state, the web interface runs in the development environment of the repository (`scripts/dev.sh`, see the [development guide](https://github.com/open-enterprise-architecture/OEA/blob/main/docs/development.md)). The operator setup of [Installation](../setup/installation) provides the API; all functions of this manual are also available through the [API](../api/).

The screenshots of this manual are taken automatically from that environment with its sample data (instance `acme`, users of the development realm).
:::
