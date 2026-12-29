---
title: Metamodell exportieren
covers:
  screens: []
  stories: [US-078]
---

# Metamodell exportieren

Der Export schreibt das Metamodell der Instanz in eine Datei. Du bewahrst sie als Sicherung außerhalb der Datenbank auf, versionierst sie in Git, vergleichst zwei Instanzen oder nimmst sie als Ausgangspunkt für eine andere Instanz. Der Export verlangt die Berechtigung `metamodel:write`, wie der Import (siehe [Metamodell-Pakete](./metamodel-packages)). Er ändert nichts, daher geht er auch, solange das Metamodell [gesperrt](./metamodel-editing#lock-mode) ist.

## Export in der Anwendung

Wähle *Metamodell* im Menü *Metamodell* und den Abschnitt *Export*. Wähle, was die Datei enthält:

- *Alles* (vorausgewählt): das ganze Metamodell mit der Herkunft jedes Elements, also deine eigenen Inhalte, die Inhalte importierter Pakete und die eingebauten Typen.
- *Nur eigene Inhalte*: was deine Organisation angelegt hat, ihre Ergänzungen zu den Typen von Paketen (zum Beispiel eine Eigenschaft, die du an einem importierten Entitätstyp ergänzt hast), die Zuordnungen des Organisations-, Lineage- und Continuum-Modells, die Dokumentsammlungen und deine eigenen Beschriftungen. Die Datei führt die Pakete auf, auf die sich deine Inhalte beziehen, so siehst du, welche Pakete eine andere Instanz braucht.

Wähle dann das Format, *YAML* (vorausgewählt, gut lesbar und in Git gut vergleichbar) oder *JSON* (dieselben Daten, für Programme), und wähle *Metamodell exportieren*. Der Browser lädt die Datei herunter, und die Seite nennt ihren Namen. Der Dateiname lautet `oea-metamodel-<instanz>-<datum>.yaml` (oder `.json`) mit dem Namen der Instanz und dem Datum in UTC. Wenn du in kurzer Zeit zu oft exportierst, bittet die Seite dich, es später noch einmal zu versuchen.

## Was die Datei enthält

Die Datei hat ein eigenes Format, `oea-metamodel-export` in Version 1.0. Es unterscheidet sich von einem Metamodell-Paket: Es nennt die Herkunft jedes Elements, damit ein Import deine eigenen Inhalte als bearbeitbar und die Inhalte von Paketen als schreibgeschützt behandeln kann. Sie enthält:

- die Schichten, Kategorien, Eigenschaften mit ihren Werten, Entitätstypen und Verbindungstypen mit ihren Eigenschaften, vergangenen und künftigen Einträgen und Standardwerten sowie die erlaubten Verbindungen;
- die Viewpoints mit Notation, Entitätstypen, Verbindungstypen, Zuordnungen und Standardgrößen;
- die Dokumentensammlungen mit Kapitelvorlagen und Übersetzungen;
- die Beschriftungen (Übersetzungen) der Elemente.

Nicht in der Datei steht, was zur Instanz und nicht zum Metamodell gehört: der Sperrmodus, die Einstellungen zum erneuten Import, die Einstellungen für Diagramme und Rechtschreibprüfung, die Sichtbarkeit von Eigenschaften, Personen und die Inhalte von Solutions. Stillgelegte Eigenschaften werden ebenfalls nicht exportiert.

Die Reihenfolge ist fest: Zwei Exporte eines unveränderten Metamodells unterscheiden sich nur in der Exportzeit, ein Diff in Git zeigt also echte Änderungen. In einer YAML-Datei ist die erste Zeile ein Kommentar mit Instanz, Zeit und OEA-Version; alle Texte stehen in Anführungszeichen, damit Werte wie `No` oder `1.0` Texte bleiben.

## Export über die API

```bash
curl "${auth[@]}" -OJ "$OEA/metamodel/export?format=yaml&content=all"
curl "${auth[@]}" -OJ "$OEA/metamodel/export?format=json&content=organization"
```

`format` ist `yaml` oder `json` (Standard `yaml`), `content` ist `all` oder `organization` (Standard `all`). Jeder andere Wert ergibt `400`; ohne die Berechtigung lautet die Antwort `403`. Jeder Export schreibt das Audit-Ereignis `metamodel.exported` mit Format, Inhalt und der Anzahl der exportierten Elemente. Kann das Ereignis nicht geschrieben werden, wird keine Datei gesendet.

Eine andere Instanz liest die Datei mit dem Import ein, siehe [Metamodell-Datei importieren](./metamodel-import). Der Rundlauf ist getestet: Ein Export, der wieder importiert wird, ergibt denselben Export.
