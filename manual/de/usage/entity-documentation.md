---
title: Entitäten dokumentieren
covers:
  screens: [SCR-069]
  stories: [US-071, US-072, US-077, US-129, US-130]
---

# Entitäten dokumentieren

Du dokumentierst eine Entität, zum Beispiel ein System, strukturiert direkt dort, wo sie in OEA lebt: ein **Dokument** je Entität und je **Dokumentensammlung** wie *Arc42 Architecture*, aufgebaut aus **Kapiteln**. Die Kapitel lassen sich verschachteln, sie enthalten Text mit Tabellen, Mermaid-, PlantUML- und Draw.io-Diagrammen und eingebetteten OEA-Diagrammen, und jede Änderung bleibt als Version erhalten. Die Dokumentation liegt getrennt von den Architekturentitäten: Sie gehört weder zu Katalogen noch zur Herkunft.

Du brauchst `entity:read`, um die Dokumentation zu lesen, und `entity:write`, um ein Dokument zu starten und zu schreiben. Eine Administratorin oder ein Administrator legt die Sammlungen fest und ordnet sie Entitätstypen zu; siehe [Metamodell bearbeiten](../administration/metamodel-editing).

## Ein Dokument starten

Öffne die Details der Entität (siehe [Entitätsdetails](./entity-details)) und wähle den Reiter **Dokumentation**. Der Reiter zeigt

- die **Dokumente** der Entität, jedes mit seinem Fortschritt, zum Beispiel *3 / 12 geschrieben*, und *Öffnen*;
- die **angebotenen Sammlungen** für die Entität, also die aktiven Sammlungen, die ihrem Typ oder einem Basistyp zugeordnet sind, mit *Starten*, wenn du `entity:write` hast.

Der Reiter fehlt bei einer Verbindung, bei einer gelöschten oder vorgeschlagenen Entität, im Stand einer Lösung und wenn die Entität kein Dokument hat und keine Sammlung angeboten wird.

*Starten* kopiert die Kapitelvorlagen der Sammlung als Kapitel, mit Titeln in deiner Sprache, und öffnet die Seite des Dokuments. Die Vorlagen füllen die Dokumentation nur an: Danach kannst du jedes Kapitel umbenennen, verschieben und löschen.

## Die Seite eines Dokuments

Die Seite zeigt links den **Baum** der Kapitel und rechts das gewählte Kapitel. Die Kopfzeile zeigt die Entität (*Details anzeigen* öffnet ihre Details), den Fortschritt und, wenn das Dokument schreibgeschützt ist, den Grund.

### Kapitel und Verschachtelung

- **Neues Kapitel** fügt ein leeres Kapitel am Ende hinzu, oder ein Kapitel aus einer Vorlage der Sammlung, zu der das Dokument noch kein Kapitel hat, mit dem Titel und der Leitfrage der Vorlage.
- **Neues Unterkapitel** fügt ein Kapitel unter dem gewählten hinzu. Ein Dokument verschachtelt bis zu fünf Ebenen; auf Ebene 5 ist die Schaltfläche deaktiviert (*Maximale Tiefe (5) erreicht*). Ein Dokument hat höchstens 500 Kapitel.
- **Umbenennen** setzt den Cursor in den Titel des gewählten Kapitels. Ein Titel hat 1 bis 200 Zeichen. Ein optionaler **Alias** (Kleinbuchstaben mit Bindestrichen, bis zu 60 Zeichen) muss im Dokument eindeutig sein.
- **Löschen** fragt nach und nennt, wie viele Unterkapitel mit dem Kapitel gelöscht werden. Die Versionen aller dieser Kapitel werden mitgelöscht. Ein Kapitel, das aus einer Vorlage stammte, wird in *Neues Kapitel* wieder angeboten.
- **Umordnen** durch Ziehen eines Kapitels auf ein anderes (hinein, darüber oder darunter) oder mit den Tasten Alt+Hoch und Alt+Runter (unter den Geschwistern), Alt+Links (eine Ebene höher, hinter das Elternkapitel) und Alt+Rechts (in das Geschwister darüber). Eine Verschiebung, die einen Zyklus oder mehr als fünf Ebenen ergäbe, wird abgelehnt.

Ein Kapitel ohne Inhalt ist als offen markiert, ein Kapitel mit Inhalt als geschrieben; die Kopfzeile zählt sie.

### Leitfrage

Ein Kapitel, das aus einer Vorlage stammt, zeigt die Frage der Vorlage über dem Editor, in deiner Sprache, als Hinweis, was zu schreiben ist. Entfernt eine Administratorin die Vorlage später, bleibt das Kapitel mit Titel und Inhalt bestehen und zeigt keine Frage mehr.

### Ein Kapitel schreiben

Der Editor bearbeitet das Kapitel als Rich Text und speichert Markdown. Seine Werkzeugleiste bietet Überschriften 1 bis 4, fett, kursiv, Code im Text, Codeblöcke (mit einer Sprache), Listen, Tabellen und Links. Links sind nur für `https`, `http` und `mailto` aktiv; andere Adressen werden nicht angenommen. HTML, das du tippst oder einfügst, bleibt Text. Ein Kapitel hat höchstens 100.000 Zeichen.

*Speichern* schreibt das Kapitel; *Ungespeicherte Änderungen* erscheint, solange der Editor vom gespeicherten Text abweicht. Öffnest du ein anderes Kapitel oder verlässt du die Seite mit ungespeicherten Änderungen, wirst du vorher gefragt. Hat jemand anderes das Kapitel gespeichert oder die Struktur geändert, während du gearbeitet hast, erfährst du, dass es sich geändert hat, und wählst *Neu laden*; dein ungespeicherter Text wird dann verworfen.

**Mermaid.** Ein Codeblock mit der Sprache `mermaid` wird als Diagramm gezeichnet, zum Beispiel:

````text
graph LR
  CRM --> ERP
````

Die Schaltfläche *Mermaid* fügt einen solchen Block ein. *Vorschau* zeigt das Kapitel so, wie Leserinnen und Leser es sehen, mit gezeichneten Diagrammen; *Bearbeiten* geht zurück. Ein Block, den Mermaid nicht lesen kann, zeigt seinen Code mit einer Fehlermeldung. Mermaid läuft in deinem Browser: Nichts verlässt OEA. Init-Direktiven (`%%{init: …}%%`) werden ignoriert.

**OEA-Diagramme.** *Diagramm einfügen* sucht Diagramme nach dem Namen und fügt einen Block mit der Sprache `oea-diagram` ein, der die ID des Diagramms enthält. Das Kapitel zeigt dieses Diagramm dann schreibgeschützt, mit seinem Namen und dem Link *Diagramm öffnen*. Wurde das Diagramm gelöscht, zeigt das Kapitel an seiner Stelle *Diagramm nicht verfügbar*.

**PlantUML.** Ein Codeblock mit der Sprache `plantuml` wird von dem PlantUML-Server als Diagramm gezeichnet, den eine Administratorin oder ein Administrator eingerichtet hat (siehe [Diagramm-Rendering](../administration/diagram-rendering)). Der Quelltext wird an diesen Server gesendet; ein Quelltext mit einer `!include`- oder `!import`-Anweisung wird zurückgewiesen. In der Vorschau folgt das Diagramm deiner Eingabe nach einer kurzen Pause. Ohne Server, oder wenn er nicht rendern kann, zeigt der Block seinen Code mit einem Warnsymbol und dem Grund, zum Beispiel *PlantUML-Rendering ist nicht konfiguriert*; dann wird nichts irgendwohin gesendet.

**Draw.io.** Ein Codeblock mit der Sprache `drawio` enthält das XML eines Draw.io-Diagramms (`<mxGraphModel>`) und wird als Vorschau gezeigt, die OEA selbst zeichnet, auch ohne jeden Dienst. Formen aus den Draw.io-Bibliotheken werden in der Vorschau als einfache Rechtecke gezeichnet. Ein Block mit ungültigem XML zeigt seinen Code mit einer Fehlermarke; ein leerer Block zeigt *Draw.io-Diagramm hinzufügen*. Hat eine Administratorin oder ein Administrator den Draw.io-Editor eingerichtet, kannst du ein Diagramm bearbeiten:

- Wähle in der Vorschau unter dem Diagramm **In Draw.io öffnen**. Der Editor öffnet sich in einem eigenen Fenster mit dem Diagramm; **Speichern & Beenden** (im Menü des Editors) schreibt das Diagramm in den Block, **Beenden** schließt das Fenster ohne Änderung.
- Wähle in der Werkzeugleiste **Draw.io-Diagramm einfügen**, um am Cursor einen leeren Block einzufügen und den Editor mit leerer Zeichenfläche zu öffnen.

Du brauchst für beides `entity:write` und ein schreibbares Dokument; ohne Editor-URL zeigt ein Draw.io-Block nur seine Vorschau. Draw.io kann eine Datei mit komprimiertem Diagramm speichern; OEA kann das nicht verwenden und bittet dich, die Komprimierung in den Dateieigenschaften von Draw.io auszuschalten. Würde das Diagramm das Kapitel über 100.000 Zeichen verlängern, bleibt der Editor mit einer Meldung offen.

### Versionen

Jedes Speichern, das Titel, Alias oder Inhalt eines Kapitels ändert, schreibt eine **Version** mit Zeit und Person. *Versionen* öffnet ein Panel mit den Versionen, neueste zuerst. Ein Klick zeigt eine Version, wie sie war; *Diese Version wiederherstellen* schreibt eine neue Version mit ihrem Titel, Alias und Inhalt (ist der Alias inzwischen vergeben, wird die Wiederherstellung abgelehnt). Eine Verschiebung schreibt keine Version.

### Schreibgeschützte Dokumente

Die Dokumentation einer **archivierten** Sammlung und einer Sammlung, die dem Typ der Entität **nicht mehr zugeordnet** ist, bleibt lesbar, lässt sich aber nicht ändern; die Kopfzeile nennt den Grund. Wird die Sammlung wieder aus dem Archiv geholt oder zugeordnet, kannst du wieder schreiben. Ohne `entity:write` siehst du Inhalt und Versionen ohne jede Aktion.

## Über die API

Die Operationen liegen unter `/entities/{id}/documentation`; jede Schreiboperation braucht `If-Match` mit der Version, die du gelesen hast (die Version des Kapitels für Speichern und Wiederherstellen, die Version des Dokuments für ein neues Kapitel, Verschieben und Löschen), und jede Änderung wird als `documentation.*` ohne den Text im Audit festgehalten. Siehe die [API-Referenz](../api/).
