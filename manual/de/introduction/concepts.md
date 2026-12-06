---
title: Begriffe
covers:
  screens: []
  stories: []
---

# Begriffe

Diese Seite erklärt die Begriffe, auf denen der Rest des Handbuchs aufbaut, und wie sie zusammenhängen. Jeder Abschnitt verweist auf die Seite mit den Einzelheiten.

## Das Repository

Das **Repository** ist der aktuelle Stand deiner Architektur: jede Entität, jede Verbindung und ihre Werte, wie sie heute im Betrieb sind, mit der Historie jeder Änderung. Alles andere in OEA ist eine Sicht auf das Repository oder eine geplante Änderung daran.

- Kataloge, Diagramme, Dashboards und das Portal zeigen das Repository.
- Lösungen und Plateaus planen Änderungen; das Repository ändert sich erst, wenn eine Lösung live geht.
- Manche Masken sagen noch *Katalog*, wo sie das Repository meinen, zum Beispiel die Basis *Aktueller Katalog* eines Plateaus oder *Im Katalog seit dem Erfassen geändert* im Vergleich einer Lösung.

## Das Metamodell

Das **Metamodell** legt fest, was das Repository enthalten darf. Eine neue Instanz startet ohne Entitätstypen: Du importierst ein [Metamodell-Paket](../administration/metamodel-packages), zum Beispiel das TOGAF-Starterpaket, oder legst eigene Typen auf der Seite [Metamodell](../administration/metamodel-editing) an.

**Entitätstyp** (auch *Metatyp*)
: Eine Art von Ding in deiner Architektur, zum Beispiel *Application Component*, *Data Object* oder *Business Process*. Ein Entitätstyp hat Eigenschaften und optional einen Basistyp und eine Schicht.

**Verbindungstyp**
: Ein Entitätstyp, dessen Entitäten zwei andere verbinden, zum Beispiel *Data Flow* oder *Composition*. Er nennt die Entitätstypen, an denen eine Verbindung beginnen (*Erlaubte Quellen*) und enden darf (*Erlaubte Ziele*). Ob ein Typ ein Verbindungstyp ist, steht beim Anlegen fest. Siehe [Verbindungstypen](../administration/metamodel-editing#connection-types).

**Eigenschaft**
: Ein Feld eines Entitätstyps mit einem Datentyp: kurzer oder langer Text, ganze Zahl, Ja/Nein, Datum, URL oder Auswahlliste, mit Grenzen wie einer Höchstlänge. Eigenschaften lassen sich in Kategorien gruppieren, ab einem Stichtag zur Pflicht machen und einschränken, sodass nur manche Rollen ihre Werte sehen oder schreiben ([Sichtbarkeit von Eigenschaften](../administration/property-visibility)).

**Basistyp**
: Ein Entitätstyp kann alle Eigenschaften eines anderen erben, seines Basistyps. Ein Verbindungstyp erbt nur von einem Verbindungstyp.

**Schicht**
: Ordnet Entitätstypen nach der Art ihres Inhalts, zum Beispiel *Business*, *Data*, *Application* und *Technology*. Diagramme auf Dashboards gruppieren nach Schicht.

## Entitäten: Komponenten und Verbindungen

Eine **Entität** ist ein Element deiner Architektur im Repository, zum Beispiel die Anwendung *CRM System*. Sie gehört zu genau einem Entitätstyp, hat einen Namen, eine Beschreibung und die Werte ihrer Eigenschaften, und jede Änderung erzeugt eine neue Version ([Änderungshistorie](../usage/change-history)). Es gibt zwei Arten:

| | Komponente | Verbindung |
|---|---|---|
| Was sie ist | ein Ding: eine Anwendung, ein Datenobjekt, ein Server, ein Prozess | eine gerichtete Beziehung zwischen zwei Entitäten: ein Datenfluss, „läuft auf“, „enthält“ |
| Entitätstyp | ein gewöhnlicher Entitätstyp | ein Verbindungstyp |
| Enden | keine | genau eine Quelle und ein Ziel, fest für ihre ganze Lebensdauer |
| Werte | Name, Beschreibung, Eigenschaften | dieselben: Eine Verbindung ist ein eigenes Objekt, zum Beispiel ein Datenfluss mit seinem Protokoll |
| Im Diagramm | eine Form | eine Kante zwischen zwei Formen |

Der Browser in der Seitenleiste listet die beiden Arten getrennt unter *Komponenten* und *Verbindungen* ([Browser](../usage/navigation#browser)). Manche Seiten nennen eine Komponente *Element*.

Wie sie zusammenhängen:

- Eine Verbindung verbindet immer zwei Entitäten, und ihr Verbindungstyp bestimmt, welche Entitätstypen ihre Enden sein dürfen. Kardinalitäten gibt es nicht.
- Eine Verbindung kann an einer anderen Verbindung beginnen oder enden, wenn ihr Typ es erlaubt, zum Beispiel ein *Carries Data* von einem Datenfluss zu dem Datenobjekt, das er trägt. Das geht eine Ebene tief ([Datenherkunft](../usage/data-lineage)).
- Wird eine Entität gelöscht, werden ihre Verbindungen mit gelöscht und mit ihr wiederhergestellt ([Gelöschte Entitäten](../usage/deleted-entities)).
- Komponenten lassen sich im Browser auch in einer **Hierarchie** anordnen, Eltern mit Kindern. Ist ein Verbindungstyp als [Komposition](../administration/metamodel-editing#composition) gekennzeichnet, erzeugt das Unterordnen einer Komponente unter eine andere auch eine solche Verbindung.

## Sichten auf das Repository

**Katalog**
: Eine Tabelle der Entitäten eines Entitätstyps, mit den Spalten, Filtern und der Sortierung, die du wählst. Ein Katalog ist persönlich oder geteilt ([Kataloge](../usage/catalogs)).

**Viewpoint**
: Legt fest, welche Entitätstypen und Verbindungstypen zu einer Art von Sicht gehören, in welcher **Notation** sie gezeichnet wird (*Generic*, *ArchiMate 3*, *UML* oder *BPMN 2.0*) und wie jeder Typ aussieht ([Viewpoints](../administration/metamodel-editing#viewpoints)).

**Diagramm**
: Eine Zeichnung auf einer Zeichenfläche, immer mit einem Viewpoint. Eine Form ist eine Sicht auf eine Entität, eine Kante eine Sicht auf eine Verbindung: Eine neue Form legt eine Entität an und eine neue Kante eine Verbindung, ein geänderter Name oder Wert ändert die Entität, und *Aus Diagramm entfernen* lässt die Entität im Repository. Eine Entität kann in vielen Diagrammen vorkommen ([Diagramme](../usage/diagrams)).

**Dashboard**
: Ein Raster aus Text-, Tabellen-, KPI- und Diagramm-Widgets für Lesende ([Dashboards](../usage/dashboards)).

**Portal**
: Die schreibgeschützte Sicht auf die geteilten Kataloge und Dashboards für Personen, die die Architektur nur lesen ([Portal](../usage/portal)).

**Navigationsbaum**
: Ordner, die Kataloge, Entitäten, Lösungen und Diagramme so anordnen, dass man sie findet ([Navigationsbaum](../usage/navigation)).

### Wie ein Typ sein Aussehen bekommt: das Notation Mapping

Wie Entitäten in einem Diagramm aussehen, ist keine Eigenschaft der Entität oder ihres Typs, sondern des Viewpoints. Dieselbe *Application Component* kann in einem Viewpoint eine ArchiMate-Form sein und in einem anderen ein generischer Kasten.

1. Der Viewpoint wählt seine **Notation**.
2. Sein **Notation Mapping** wählt für jeden seiner Typen ein **Element** dieser Notation und optional eine **Farbe**: eine Form für einen Entitätstyp, zum Beispiel *Application Component* von ArchiMate, und eine Beziehung für einen Verbindungstyp. Angeboten werden nur Elemente der gewählten Notation, die zur Art des Typs passen.
3. Ein Typ ohne Element wird als generischer Kasten gezeichnet, ein Verbindungstyp als generischer Pfeil.
4. **Standardgrößen** pro Typ sind optional und unabhängig vom Mapping: Breite und Höhe einer Form, Länge einer Verbindung.

Viewpoints eines Metamodell-Pakets bringen ihr Mapping mit und sind schreibgeschützt; die Viewpoints deiner Organisation änderst du mit `viewpoint:manage`.

## Veränderung planen: Lösungen und Plateaus

**Lösung** (Solution)
: Der Container eines Veränderungsvorhabens, zum Beispiel einer Plattformmigration. Sie hat eine Architekturvision und enthält ihre geplanten Änderungen, die **Deltas**: Entitäten, die sie anlegt (*neu*), ändert (*geändert*) und ablöst (*auslaufend*), und die Dokumentation, die sie überarbeitet. Nichts erreicht das Repository, bevor die Lösung **live geht** ([Lösungen](../usage/solutions)).

**Plateau**
: Ein benannter, stabiler Zustand der ganzen Architektur. Die **Baseline** ist der Stand, der heute im Betrieb ist; **Ziel-** und **Übergangsplateaus** sind geplante Stände, jeder folgt einem **Vorgänger**. Geht ein Plateau live, wird es die neue Baseline, und die alte wird **realisiert** ([Plateaus](../usage/plateaus)).

Wie sie zusammenhängen:

```text
 Repository ── Baseline ──► Übergang 2027 ──► Ziel 2028
 (heute)        (Plateau)     │                 │
                              ├ Lösung A        └ Lösung C
                              └ Lösung B
```

- Eine Lösung arbeitet entweder ohne Plateau, im **Projektmodus**, oder auf ein Zielplateau hin, im **Plateaumodus**. Das wird beim Anlegen der Lösung gewählt und lässt sich nicht ändern.
- Im Projektmodus geht die Lösung vom Repository aus und geht allein live.
- Im Plateaumodus geht die Lösung von dem aus, was die **Basis** ihres Plateaus sagt: vom Repository, wie es ist (*Aktueller Katalog*), oder vom Vorgängerplateau mit den Änderungen seiner aktiven Lösungen (*Inhalt des Vorgängers*), entlang der Kette der Vorgänger.
- Eine Lösung im Plateaumodus hat kein eigenes Go-live: Alle aktiven Lösungen eines Plateaus gehen gemeinsam live, wenn das Plateau live geht, in einer festen Reihenfolge. Nur das Plateau, das direkt auf die Baseline folgt, kann live gehen.
- Wurde ein Feld oder ein Dokumentationskapitel inzwischen geändert, im Repository oder von einer früheren Lösung, hält das Go-live mit einem **Konflikt** an, der aufgelöst wird, bevor sich etwas ändert.

## Dokumentation und Diagrammsprachen

Entitäten lassen sich in **Dokumenten** beschreiben: eines pro Entität und **Dokumentensammlung**, zum Beispiel *Arc42 Architecture*, aus verschachtelten **Kapiteln** mit Versionen. Ein Administrator legt die Sammlungen mit ihren Kapitelvorlagen an und ordnet sie Entitätstypen zu ([Entitäten dokumentieren](../usage/entity-documentation)). Lösungen überarbeiten die Dokumentation in ihrer eigenen Kopie, bis sie live gehen.

OEA kennt zwei Arten von Diagrammen:

| | OEA-Diagramm | Diagramm in einem Kapitel (Mermaid, PlantUML, Draw.io) |
|---|---|---|
| Wo | ein eigenes Objekt, geöffnet aus dem Browser, dem Navigationsbaum oder *Diagramme* | ein Codeblock in einem Kapitel eines Dokuments |
| Inhalt | Formen und Kanten, die Entitäten und Verbindungen des Repositorys sind | freie Zeichnung, nicht mit dem Repository verbunden |
| Änderungen | legen Entitäten und Verbindungen des Repositorys an und ändern sie | ändern nur das Kapitel |
| Notation | der Viewpoint mit seinem Notation Mapping | die Sprache des Blocks |

Wo welche Art verwendet werden kann:

| Art | In einem Kapitel | Anderswo | Braucht |
|---|---|---|---|
| **OEA-Diagramm** | ja, schreibgeschützt eingebettet über *Diagramm einfügen* (Block `oea-diagram`) | der Diagrammeditor | einen Viewpoint |
| **Mermaid** | ja, Block `mermaid` | – | nichts; wird im Browser gezeichnet |
| **PlantUML** | ja, Block `plantuml` | – | den PlantUML-Server, von einem Administrator eingeschaltet |
| **Draw.io** | ja, Block `drawio`, bearbeitet im Draw.io-Editor | – | den Draw.io-Editor, von einem Administrator eingeschaltet |

Text-Widgets von Dashboards und die Architekturvision einer Lösung zeichnen keine Diagramme. Die Dienste beschreibt [Diagramm-Rendering](../administration/diagram-rendering).

## Was sich konfigurieren lässt

| Bereich | Was | Wer | Wo |
|---|---|---|---|
| Metamodell | Entitätstypen, Verbindungstypen, die Komposition, Basistypen, Eigenschaften und Kategorien, Schichten, Übersetzungen | `metamodel:write` | [Metamodell bearbeiten](../administration/metamodel-editing) |
| Metamodell | Import von Paketen, Sperrmodus (Änderungen nur per Import) | Administratoren | [Metamodell-Pakete](../administration/metamodel-packages), [Sperren](../administration/metamodel-editing#lock-mode) |
| Metamodell | Organisationsmodell und Lineage-Modell: welche Typen die Rollen von Zuordnungen und Datenherkunft spielen | `metamodel:write` | [Organisationsmodell](../administration/metamodel-editing#organization-model), [Lineage-Modell](../administration/metamodel-editing#lineage-model) |
| Dokumentation | Dokumentensammlungen mit Kapitelvorlagen und den Entitätstypen, für die sie angeboten werden | `metamodel:write` | [Dokumentensammlungen](../administration/metamodel-editing#document-collections) |
| Sichten | Viewpoints mit Notation, Notation Mapping, Standardgrößen; die Diagrammeinstellung *„Neue Eltern?“ fragen* | `viewpoint:manage` | [Viewpoints](../administration/metamodel-editing#viewpoints) |
| Sichten | geteilte Kataloge, geteilte Dashboards, der Navigationsbaum | `catalog:manage`, `dashboard:manage`, `viewpoint:manage` | [Kataloge](../usage/catalogs), [Dashboards](../usage/dashboards), [Navigationsbaum](../usage/navigation) |
| Zugriff | Identity-Provider, eigene Rollen, Rollen über IdP-Gruppen | Administratoren | [Identity-Provider](../administration/identity-providers), [Rollen und Berechtigungen](../administration/roles-and-permissions) |
| Zugriff | wer die Werte jeder Eigenschaft sieht und schreibt | Sicherheitsadministration | [Sichtbarkeit von Eigenschaften](../administration/property-visibility) |
| Zugriff | Service-Accounts für externe Systeme | Administratoren | [Service-Accounts](../administration/service-accounts) |
| System | PlantUML- und Draw.io-Dienste | Administratoren | [Diagramm-Rendering](../administration/diagram-rendering) |
| System | Datenbankrollen, Anfragegrenzen, Schlüsselrotation | Betrieb | [Betrieb](../administration/operations) |
