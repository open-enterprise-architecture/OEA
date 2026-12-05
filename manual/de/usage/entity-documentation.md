---
title: Entitäten dokumentieren
covers:
  screens: [SCR-069, SCR-070]
  stories: [US-071, US-072, US-077, US-129, US-130, US-158]
---

# Entitäten dokumentieren

Du dokumentierst eine Entität, zum Beispiel ein System, strukturiert direkt dort, wo sie in OEA lebt: ein **Dokument** je Entität und je **Dokumentensammlung** wie *Arc42 Architecture*, aufgebaut aus **Kapiteln**. Die Kapitel lassen sich verschachteln, sie enthalten Text mit Tabellen, Mermaid-, PlantUML- und Draw.io-Diagrammen und eingebetteten OEA-Diagrammen, und jede Änderung bleibt als Version erhalten. Die Dokumentation liegt getrennt von den Architekturentitäten: Sie gehört weder zu Katalogen noch zur Herkunft.

Du brauchst `entity:read`, um die Dokumentation zu lesen, und `entity:write`, um ein Dokument zu starten und zu schreiben. Eine Administratorin oder ein Administrator legt die Sammlungen fest und ordnet sie Entitätstypen zu; siehe [Metamodell bearbeiten](../administration/metamodel-editing).

## Ein Dokument starten

Öffne die Details der Entität (siehe [Entitätsdetails](./entity-details)) und wähle den Reiter **Dokumentation**. Der Reiter zeigt

- die **Dokumente** der Entität, jedes mit seinem Fortschritt, zum Beispiel *3 / 12 geschrieben*, und *Öffnen*;
- die **angebotenen Sammlungen** für die Entität, also die aktiven Sammlungen, die ihrem Typ oder einem Basistyp zugeordnet sind, mit *Starten*, wenn du `entity:write` hast.

Der Reiter fehlt bei einer Verbindung, bei einer gelöschten Entität und wenn die Entität kein Dokument hat und keine Sammlung angeboten wird. Aus einer Lösung geöffnet, listet er die Dokumente im Stand der Lösung (siehe [In einer Lösung](#in-einer-losung)), auch für eine vorgeschlagene Entität.

*Starten* kopiert die Kapitelvorlagen der Sammlung als Kapitel, mit Titeln in deiner Sprache, und öffnet die Seite des Dokuments. Die Vorlagen füllen die Dokumentation nur an: Danach kannst du jedes Kapitel umbenennen, verschieben und löschen.

## Die Seite eines Dokuments

Die Seite zeigt links den **Baum** der Kapitel und rechts das gewählte Kapitel. Die Kopfzeile zeigt die Entität (*Details anzeigen* öffnet ihre Details), den Fortschritt und, wenn das Dokument schreibgeschützt ist, den Grund.

### Kapitel und Verschachtelung

- **Neues Kapitel** fügt ein leeres Kapitel am Ende hinzu, oder ein Kapitel aus einer Vorlage der Sammlung, zu der das Dokument noch kein Kapitel hat, mit dem Titel und der Leitfrage der Vorlage.
- **Neues Unterkapitel** fügt ein Kapitel unter dem gewählten hinzu. Ein Dokument verschachtelt bis zu fünf Ebenen; auf Ebene 5 ist die Schaltfläche deaktiviert (*Maximale Tiefe (5) erreicht*). Ein Dokument hat höchstens 500 Kapitel.
- **Umbenennen** setzt den Cursor in den Titel des gewählten Kapitels. Ein Titel hat 1 bis 200 Zeichen. Ein optionaler **Alias** (Kleinbuchstaben mit Bindestrichen, bis zu 60 Zeichen) muss im Dokument eindeutig sein.
- **Löschen** fragt nach und nennt, wie viele Unterkapitel mit dem Kapitel gelöscht werden. Die Versionen aller dieser Kapitel werden mitgelöscht. Ein Kapitel, das aus einer Vorlage stammte, wird in *Neues Kapitel* wieder angeboten.
- **Zwischen Kapiteln wechseln:** Springe mit Tab in den Baum; dann wählen die Tasten Hoch und Runter das Kapitel darüber oder darunter, Enter wählt das fokussierte Kapitel.
- **Umordnen** durch Ziehen eines Kapitels auf ein anderes (hinein, darüber oder darunter) oder mit den Tasten Alt+Hoch und Alt+Runter (unter den Geschwistern), Alt+Links (eine Ebene höher, hinter das Elternkapitel) und Alt+Rechts (in das Geschwister darüber). Eine Verschiebung, die einen Zyklus oder mehr als fünf Ebenen ergäbe, wird abgelehnt.

Ein Kapitel ohne Inhalt ist als offen markiert, ein Kapitel mit Inhalt als geschrieben; die Kopfzeile zählt sie.

### Leitfrage

Ein Kapitel, das aus einer Vorlage stammt, zeigt die Frage der Vorlage über dem Editor, in deiner Sprache, als Hinweis, was zu schreiben ist. Entfernt eine Administratorin die Vorlage später, bleibt das Kapitel mit Titel und Inhalt bestehen und zeigt keine Frage mehr.

### Ein Kapitel schreiben

Der Editor bearbeitet das Kapitel als Rich Text und speichert Markdown. Seine Werkzeugleiste bietet Überschriften 1 bis 4, fett, kursiv, Code im Text, Codeblöcke (mit einer Sprache), Listen, Tabellen und Links. *Link* öffnet ein Feld *Adresse des Links (https, http oder mailto)*: Gib die Adresse ein und wähle *Übernehmen* (oder drücke Enter) oder *Abbrechen*. Links sind nur für `https`, `http` und `mailto` aktiv; andere Adressen werden nicht angenommen. Ein Button mit Zustand, etwa *Fett*, ist gedrückt, solange der Cursor in einem solchen Text steht. HTML, das du tippst oder einfügst, bleibt Text. Ein Kapitel hat höchstens 100.000 Zeichen.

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

## In einer Lösung {#in-einer-losung}

Eine Lösung kann die Dokumentation ihrer Entitäten überarbeiten, bevor die Änderung live geht, damit der geplante Stand dort dokumentiert wird, wo die Änderung geplant ist. Die Dokumentation im Repository bleibt bis zum Live-Schalten unverändert. Zum Lesen brauchst du `entity:read`, zum Schreiben `solution:write`.

**Öffnen.** Öffne die Details einer Entität aus einer Lösung (siehe [Details im Stand einer Lösung](./solutions#entity-details)) und wähle den Reiter **Dokumentation**: Er listet die Dokumente im Stand der Lösung, auch für eine Entität, die die Lösung vorschlägt, und *Öffnen* führt zur Seite, die mit **Lösung: &lt;Name&gt;** gekennzeichnet ist. Der Bereich *Dokumentation* auf der Seite der Lösung listet alle Dokumente der Lösung (siehe [Lösungen](./solutions#documentation)).

**In dieser Lösung bearbeiten.** Ohne Dokument der Lösung zeigt die Seite das Repository-Dokument schreibgeschützt. *In dieser Lösung bearbeiten* fragt nach und kopiert dann das Dokument mit allen Kapiteln, ihrem Text, ihrer Reihenfolge und Verschachtelung in die Lösung; für eine Entität ohne Repository-Dokument beginnt es mit den Kapiteln der Vorlagen der Sammlung. Danach schreibst, verschachtelst, verschiebst, löschst und stellst du Kapitel wieder her wie im Repository, mit denselben Grenzen, und die Änderungen bleiben in der Lösung. Der Baum markiert jedes Kapitel, das vom kopierten Text abweicht, mit *In der Lösung geändert*, und die Kopfzeile zählt sie. *Repository-Stand anzeigen* zeigt das Repository-Dokument schreibgeschützt, *Stand der Lösung anzeigen* führt zurück.

**Änderungen verwerfen.** *Änderungen verwerfen* löscht das Dokument der Lösung nach einer Bestätigung. Das Repository-Dokument bleibt, wie es ist, und die Seite zeigt es wieder.

**Schreibgeschützt.** Die Dokumentation einer Entität, die die Lösung stilllegt, ist schreibgeschützt, ebenso die Dokumentation einer umgesetzten oder archivierten Lösung. Eine Lösung im Plateau-Modus kann noch nicht dokumentieren: Ihre Seite zeigt das Repository-Dokument schreibgeschützt mit dem Grund *Plateau-Modus*. Die Kopfzeile nennt immer den Grund.

**Wer sonst überarbeitet.** Die Seite des Dokuments im Repository zeigt *Wird überarbeitet in der Lösung* mit einem Link auf jede aktive Lösung, die ein Dokument dieser Entität in dieser Sammlung hat. Überarbeiten zwei aktive Lösungen dieselbe Dokumentation, zeigt jede eine Warnung, die die andere nennt, auf der Seite und im Bereich *Dokumentation*. Eine Warnung blockiert nie ein Speichern oder ein Live-Schalten.

**Beim Live-Schalten.** Die Änderungen jedes Dokuments werden auf das Repository-Dokument angewendet: Ein Kapitel, das die Lösung geändert hat, ersetzt das Repository-Kapitel, wenn dieses sich seit der Kopie nicht geändert hat; ein Kapitel, das inzwischen das Repository und nicht die Lösung geändert hat, bleibt; Kapitel, die nach der Kopie im Repository hinzukamen, bleiben; Kapitel, die die Lösung hinzugefügt, verschoben oder gelöscht hat, werden übernommen. Ein Dokument für eine Entität ohne Repository-Dokument legt es an, auch für eine neue Entität. Jedes übernommene Kapitel erhält eine neue Version, die die Lösung nennt, mit dem letzten Autor des Kapitels der Lösung als Autor.

**Dokumentationskonflikte.** Das Live-Schalten hält an, und nichts ändert sich, wenn

- ein Kapitel in der Lösung geändert und nach der Kopie auch im Repository geändert oder gelöscht wurde,
- die Lösung ein Kapitel gelöscht hat, das das Repository seither geändert hat,
- der Alias eines Kapitels von einem anderen Kapitel des zusammengeführten Dokuments verwendet wird oder
- das zusammengeführte Dokument mehr als 500 Kapitel oder fünf Ebenen hätte (bearbeite das Dokument der Lösung).

Die Bestätigung des Live-Schaltens nennt die Konflikte, jeweils mit *Auflösen*, das das **Merge-Fenster** (*Dokumentationskonflikte auflösen*) öffnet. Für ein in beiden geändertes Kapitel zeigt es den Text mit den zusammengeführten Änderungen beider Seiten: Getrennte Änderungen brauchen keine Entscheidung, eine überlappende Änderung erscheint zwischen den Markierungen `<<<<<<< Solution`, `=======` und `>>>>>>> Repository`. *Lösung übernehmen*, *Repository übernehmen* und *Beide übernehmen* lösen je einen Konflikt, und du kannst den Text frei bearbeiten. *Als aufgelöst markieren* ist möglich, sobald keine Markierung übrig ist; es hält die Version des Repository fest, gegen die du zusammengeführt hast. Hat das Repository das Kapitel inzwischen erneut geändert, wirst du informiert, und der Konflikt erscheint mit seinem aktuellen Stand; deine bisherige Zusammenführung bleibt in einem Feld. Für ein Kapitel, das das Repository gelöscht hat, wähle *Behalten* oder *Verwerfen*; für ein Kapitel, das die Lösung gelöscht und das Repository geändert hat, wähle *Löschung beibehalten* oder *Änderungen des Repository übernehmen*; für einen vergebenen Alias gib einen anderen ein. Das Live-Schalten geht weiter, sobald kein Konflikt mehr übrig ist. Jede Auflösung wird im Audit festgehalten.

## Über die API

Die Operationen liegen unter `/entities/{id}/documentation`; jede Schreiboperation braucht `If-Match` mit der Version, die du gelesen hast (die Version des Kapitels für Speichern und Wiederherstellen, die Version des Dokuments für ein neues Kapitel, Verschieben und Löschen), und jede Änderung wird als `documentation.*` ohne den Text im Audit festgehalten. Die Dokumentation in einer Lösung liegt unter `/solutions/{id}/documents`, `/solutions/{id}/entity-documentation` und `/solutions/{id}/documentation-conflicts`, mit denselben Regeln; die Audit-Ereignisse nennen die Lösung. Siehe die [API-Referenz](../api/).
