---
title: Inhaltspakete
covers:
  screens: [SCR-035]
  stories: [US-112, US-113, US-114]
---

# Inhaltspakete

Ein **Inhaltspaket** bringt Bausteine und Kategorien des [Technical Reference Model](../usage/continuum#trm) in das Enterprise Continuum: Architecture Building Blocks (ABB), Solution Building Blocks (SBB), Muster, Referenzarchitekturen, TRM-Kategorien und die Verbindungen dazwischen. Es unterscheidet sich vom [Metamodell-Paket](./metamodel-packages), das Entitätstypen definiert; das Inhaltspaket füllt sie. Das [Continuum-Starterpaket](./metamodel-packages#continuum-package) und das [Continuum-Modell](./metamodel-editing#continuum-model) müssen vorher eingerichtet sein: Der Import lehnt ein Paket ab, solange ein Teil, den es braucht, nicht gesetzt ist.

Der Import verlangt die Berechtigung `metamodel:write` (Rolle `metamodel-admin`). Die Aktion **Paket importieren** auf der Seite *Enterprise Continuum* öffnet die Seite mit den drei Schritten *Auswählen*, *Vorschau* und *Ergebnis*.

## Das mit OEA gelieferte Paket {#shipped}

OEA liefert das Paket **OEA Technical Reference Model** (`oea-trm`): etwa 40 Kategorien von Plattformdiensten in bis zu drei Ebenen (zum Beispiel *Data Management*, *Security*, *Network Services*) und etwa 40 generische ABBs, die darin klassifiziert sind, etwa *Authentication Service* oder *Relational Database Service*. Namen, Beschreibungen und Bewertungskriterien sind für OEA geschrieben; die Struktur folgt dem Technical Reference Model des TOGAF-Standards. TOGAF ist eine eingetragene Marke von The Open Group; das Paket nennt dies als Quelle.

Die ABBs haben die Continuum-Ebene *foundation*, die Reife *established* und den Governance-Status **proposed**; kein ABB zählt also als genehmigt, bis deine Organisation ihn genehmigt. Die importierten TRM-Kategorien beginnen als **nie geprüft**; sie erscheinen im Prüffilter, bis jemand sie prüft.

Wähle *Vorschau* auf der Karte des Pakets. Die Karte zeigt die Anzahlen, die Hauptkategorien, die Version, den Herausgeber, die Quelle und *Bereits importiert – Version X*, sobald das Paket importiert wurde.

## Eine Datei hochladen {#upload}

Wähle *Datei auswählen* und eine `.json`-, `.yaml`- oder `.yml`-Datei im folgenden Format. Andere Dateitypen werden abgelehnt. Die Größe begrenzt `oea.metamodel.import.max-size` (Standard 10 MB, siehe [Betrieb](./operations)); eine größere Datei wird mit `413` abgelehnt.

YAML-Dateien dürfen keine Anker, Aliase, Tags oder Merge-Schlüssel verwenden, und ein Schlüssel darf nicht doppelt vorkommen. Die Verschachtelung ist auf 20 Ebenen begrenzt.

### Das Format {#format}

```json
{
  "formatVersion": "1",
  "kind": "continuum-content",
  "packageId": "acme-building-blocks",
  "packageVersion": "1.0.0",
  "name": "ACME building blocks",
  "publisher": "ACME",
  "description": "Building blocks of our platform team",
  "source": "Own work of the platform team",
  "elements": [
    {
      "id": "6f1c8c42-6b0a-4d56-9d2b-5f5e0a4f1a01",
      "part": "abb",
      "name": "Messaging Service",
      "description": "Delivers messages between components.",
      "values": {
        "continuumLevel": "foundation",
        "architectureGovernanceStatus": "proposed",
        "89cb9355-6ca8-570a-81d7-0a16009f1d9b": "established"
      }
    }
  ],
  "connections": []
}
```

- `packageId` hat 2 bis 63 Zeichen (Kleinbuchstaben, Ziffern, Bindestrich; es beginnt mit einem Buchstaben oder einer Ziffer), `packageVersion` 1 bis 32, `name` und `publisher` höchstens 200.
- Ein Element hat eine stabile UUID als `id`, einen `part` (`abb`, `sbb`, `pattern`, `referenceArchitecture` oder `trmCategory`), einen `name` mit höchstens 255 und eine `description` mit höchstens 2000 Zeichen. Eine TRM-Kategorie kann ihre `parentId` nennen; der Baum hat höchstens fünf Ebenen.
- `values` ordnet dem Namen einer Eigenschaft (oder der ID ihrer Definition) einen Wert mit höchstens 10000 Zeichen zu; ein Element hat höchstens 100.
- Eine Verbindung hat eine `id`, einen `part` (`refines`, `implements`, `composedOf`, `relatedTo`, `classifiedIn`, `preferredStandard`, `acceptedAlternative` oder `deprecatedOption`), eine `sourceId` und eine `targetId` von Elementen des Pakets.
- Ein Paket hat höchstens 5000 Elemente und 20000 Verbindungen.

Die `id` wird als **externe ID** der Entität gespeichert. Ein erneuter Import erkennt die Entität daran.

## Abgelehnte Pakete {#errors}

Der Import prüft das ganze Paket, bevor er etwas speichert. Für ein fehlerhaftes Paket zeigt die Seite eine Tabelle mit **Zeile**, **Feld**, **Code** und **Meldung** jedes Fehlers, zum Beispiel ein zu langer Name, eine unbekannte `parentId`, eine Verbindung zwischen Elementen, die nicht passen, zwei bevorzugte Standards einer Kategorie oder ein Verfeinerungszyklus (*Cycle detected: A → B → C → A*). Es werden höchstens 100 Fehler aufgeführt; die Seite weist darauf hin, wenn es mehr gibt. Wähle nach dem Beheben der Datei *Andere Datei wählen*. Für ein abgelehntes Paket wird nichts gespeichert.

Ein fehlender Wert einer Eigenschaft, die das Paket als Pflicht kennzeichnet, ist ein Fehler; eine, die nur deine Organisation als Pflicht kennzeichnet, ist eine Warnung und stoppt den Import nicht.

## Vorschau und Konflikte {#conflicts}

Die Vorschau speichert nichts. Sie zeigt die Anzahlen je Art und die **Konflikte**: Elemente, deren externe ID bereits existiert.

| Grund | Bedeutung | Aktualisierbar |
|---|---|---|
| *Eine eigene Entität hat diese ID* | eine Entität, die kein Paket gebracht hat | nein |
| *Aus einem anderen Paket importiert* | die Entität gehört zu einem anderen Paket | nein |
| *Gelöscht* | die Entität wurde gelöscht | nein |
| *Anderer Typ* | die Entität hat einen anderen Typ als das Element | nein |
| *Andere Verbindungsenden* | die Verbindung verbindet andere Entitäten | nein |
| *Gesperrt* | der Paketinhalt kann nicht ersetzt werden | nein |
| (keiner) | die Entität stammt aus einer früheren Version desselben Pakets | ja |

Jeder Konflikt wird standardmäßig **übersprungen** und bleibt, wie er ist. Wähle *Aktualisieren* für ein Element, das aktualisiert werden kann: Der Paketinhalt (Name, Beschreibung und die Werte des Pakets) wird ersetzt, und die Herkunft wechselt auf die neue Version. Eigene Werte, die Dokumentation, eigene Verbindungen und ein geändertes Prüfdatum bleiben. *Alle aktualisierbaren aktualisieren* und *Alle überspringen* setzen die Auswahl für alle Zeilen.

Ein übersprungenes Element hat Folgen: Eine Verbindung zu einem übersprungenen fremden Element wird übersprungen, und ein Kind einer übersprungenen fremden Kategorie kommt auf die oberste Ebene. Das Importprotokoll nennt jede davon.

Elemente, die eine frühere Version des Pakets importiert hat und die die neue Version nicht mehr enthält, bleiben **unverändert**; die Vorschau nennt sie (bis zu 100 Namen, dann die Anzahl).

## Ergebnis und Protokoll {#result}

Der Import läuft ganz oder gar nicht. Das Ergebnis führt je Art auf, wie viele Elemente angelegt, aktualisiert, unverändert gelassen, übersprungen, unvollständig gelassen und nicht mehr im Paket sind, sowie die übersprungenen Elemente mit ihrem Grund. Zwei Importe desselben Pakets zur gleichen Zeit laufen nacheinander; ein eigener Schreibzugriff, der während des Imports einen Teil des Pakets belegt, antwortet mit `409` und speichert nichts, und du importierst erneut.

Jeder erfolgreiche Import schreibt das Audit-Ereignis `continuum.package-imported` mit einer Batch-ID, die alle Entitätsereignisse des Imports tragen, ein abgelehnter Import `continuum.package-rejected`.

## Importierte Inhalte {#imported-content}

Importierte Entitäten tragen das Badge *Importiert – Paketname*; ihr Paketinhalt ist überall schreibgeschützt, außer in einem späteren Import desselben Pakets (siehe [Importierte Bausteine](../usage/continuum#imported)).

## Über die API {#api}

| Operation | Zweck |
|---|---|
| `GET /continuum/packages` | die gelieferten Pakete mit der Version ihres letzten Imports |
| `GET /continuum/packages/{packageId}/preview` | Vorschau eines gelieferten Pakets |
| `POST /continuum/packages/{packageId}/import` | Import eines gelieferten Pakets; Body `{"update": [ ... ]}` |
| `POST /continuum/packages/preview` | Vorschau einer hochgeladenen Datei (`multipart/form-data`, Teil `file`) |
| `POST /continuum/packages/import` | Import einer hochgeladenen Datei; Teile `file` und optional `update` (ein JSON-Array mit höchstens 25000 IDs) |

Antworten: `404` für ein unbekanntes geliefertes Paket, `413` `package-too-large`, `422` `invalid-package` mit `errors` (`line`, `field`, `code`, `message`) und `truncated`, `409` `conflict`.
