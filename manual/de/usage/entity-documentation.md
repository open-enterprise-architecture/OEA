---
title: Entitäten dokumentieren
covers:
  screens: [SCR-069, SCR-070, SCR-073]
  stories: [US-071, US-072, US-073, US-077, US-082, US-129, US-130, US-131, US-158, US-159, US-178, US-179, US-180]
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

Dein Text wird gespeichert, **während du schreibst**: etwa eine Sekunde nach einer Pause und spätestens alle zwei Sekunden. Einen Button *Speichern* gibt es nicht; die Anzeige unter dem Editor sagt *Wird gespeichert…*, *Gespeichert* oder *Live* (verbunden, von dir nichts geändert). Titel und Alias werden genauso gespeichert. Öffnest du ein anderes Kapitel oder schließt du das Register, speichert OEA zuerst und fragt nur, wenn das länger als fünf Sekunden dauert oder die Verbindung fehlt. Über 100.000 Zeichen sagt die Anzeige *Kapitel zu lang – nicht gespeichert*, und der Editor nimmt nur noch Änderungen an, die den Text nicht verlängern.

### Gemeinsam schreiben {#write-together}

Mehrere Personen können gleichzeitig im selben Dokument schreiben, auch im selben Absatz. Alle sehen den Text der anderen, während er entsteht, und niemand muss warten oder neu laden.

- **Wer ist wo.** Die Kopfzeile zeigt, wer das Dokument offen hat, und der Kapitelbaum markiert, in welchem Kapitel jede Person ist. In deinem Kapitel siehst du den Textcursor und die Auswahl der anderen Schreibenden und den Mauszeiger von allen, jeweils mit Name und Farbe. Wer nur liest, folgt dem Text etwa zwei Sekunden später und sieht die Mauszeiger, nicht die Textcursor.
- **Rückgängig** (`Ctrl+Z`, auf dem Mac `Cmd+Z`) nimmt nur deine eigenen Änderungen zurück.
- **Struktur.** Fügt jemand ein Kapitel hinzu, verschiebt, benennt oder löscht es, folgt dein Kapitelbaum. Wird das Kapitel gelöscht, in dem du schreibst, nennt ein Hinweis die Person, und *Text kopieren* kopiert deinen Text.
- **Wiederhergestellte Version.** Stellt jemand eine Version des Kapitels wieder her oder ändert es über die API, während du schreibst, werden die Änderungen beider Seiten im Text zusammengeführt. Haben beide dieselben Wörter geändert, bleiben beide Fassungen im Text; lies den Absatz und lösche, was es nicht braucht.
- **Verbindung verloren.** Schreib weiter. Die Anzeige sagt *Offline – auf diesem Gerät gesichert*, wenn OEA deinen Text verschlüsselt auf deinem Gerät sichert. Er bleibt dort, wenn du die Seite neu lädst, den Tab schließt oder dich neu anmelden musst, und du kannst den Tab ohne Rückfrage schließen. Kommt die Verbindung zurück, wird dein Text mit dem der anderen zusammengeführt, auch wenn du das Dokument nicht öffnest. Siehe [Ohne Verbindung geschrieben](#ohne-verbindung-geschrieben).
- **Ende deines Zugriffs.** Verlierst du das Recht zu schreiben oder wird die Lösung des Dokuments live geschaltet, ist der Text innerhalb von fünf Sekunden schreibgeschützt. Noch nicht gespeicherte Wörter bleiben auf der Seite, und *Text kopieren* kopiert sie.

Bis zu 50 Personen können ein Dokument offen haben. Erscheint *Die Live-Zusammenarbeit ist nicht verfügbar.*, konnte die Verbindung nicht geöffnet werden; die Seite versucht es weiter.

**Mit *Speichern*.** Wer OEA betreibt, kann die Live-Zusammenarbeit abschalten. Dann speicherst du ein Kapitel mit *Speichern*; *Ungespeicherte Änderungen* erscheint, solange der Editor vom gespeicherten Text abweicht, und du wirst gefragt, bevor du ein anderes Kapitel öffnest oder die Seite verlässt. Hat inzwischen jemand anderes das Kapitel gespeichert, erfährst du es und wählst *Neu laden*; dein ungespeicherter Text wird dann verworfen.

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

**Entitäten in Formbeschriftungen.** Hat eine Administratorin oder ein Administrator die *Entitätensuche in Draw.io-Beschriftungen* eingeschaltet und ist der Editor der mit OEA gelieferte Draw.io-Container, kannst du Entitäten in der Beschriftung einer Form nennen: Bearbeite die Beschriftung (Doppelklick auf die Form) und tippe `[[`. Unter der Beschriftung öffnet sich eine Liste mit bis zu 10 aktiven Entitäten samt Typ; beim Tippen wird sie enger, in der Dokumentation einer Lösung bietet sie die Entitäten im Stand der Lösung an. Die erste Entität ist ausgewählt; die Pfeiltasten bewegen die Auswahl, Enter, Tab oder ein Klick ersetzt `[[` samt dem danach Getippten durch den **Namen**, und Escape schliesst die Liste und lässt deinen Text stehen. Folgt nach dem `[[` ein `]`, schließt sich die Liste, sodass eine Beschriftung wie `A[[x]]` wie gewohnt getippt werden kann. OEA merkt sich, welche Entität du gewählt hast: Der Name folgt Umbenennungen, siehe *Namen in Beschriftungen folgen Umbenennungen* weiter unten. Mit einem anderen Draw.io-Server oder bei ausgeschaltetem Schalter gibt es keine Suche in Beschriftungen, und du tippst die Namen von Hand. Meldet der Editor beim Öffnen *Die Entitätensuche in Beschriftungen ist nicht verfügbar*, hat sich der Draw.io-Container möglicherweise geändert, und die Administratorin oder der Administrator sollte den Verbindungstest ausführen (siehe [Diagramm-Rendering](../administration/diagram-rendering)); das Bearbeiten funktioniert wie bisher.

**Namen in Beschriftungen folgen Umbenennungen.** Ein Name, den du mit `[[` in einer Beschriftung gewählt hast, wird mit der Form als Verweis auf die Entität gespeichert, im selben Rückgängig-Schritt wie die Beschriftung (ein *Rückgängig* nimmt beides zurück). Die Vorschau des Diagramms zeigt dann den **aktuellen Namen** der Entität, wie eine Erwähnung im Text: Wird «CRM-System» in «Salesforce CRM» umbenannt, zeigt die Beschriftung «CRM-System (Test)» beim nächsten Ansehen des Kapitels «Salesforce CRM (Test)», und das Dokument hat keine neue Version. Das gilt überall, wo ein Kapitel angezeigt wird: in der Leseansicht, in der Vorschau des Editors, in früheren Versionen, im Web-Portal und im Dokument einer Lösung, wo das Diagramm die in der Lösung geplanten Namen zeigt. Ein Name mit Sonderzeichen wird so gezeigt, wie er getippt wurde.

- **Gelöschte Entität:** Ihr letzter Name bleibt in der Beschriftung stehen, **rot und durchgestrichen**, und wird unter der Vorschau für Screenreader genannt. Nach einer Wiederherstellung wird er normal gezeigt. Im Draw.io-Editor erscheint er ohne Markierung, und der Verweis bleibt erhalten.
- **In Draw.io öffnen:** Der Editor öffnet sich mit den aktuellen Namen. **Save & Exit** speichert sie in der Beschriftung, **Exit** ändert nichts.
- **Den Namen selbst ändern:** Änderst du den Namen in der Beschriftung, zum Beispiel «CRM-System» zu «CRM», behält die Beschriftung deinen Text und folgt beim Speichern keinen Umbenennungen mehr. Text vor oder nach dem Namen spielt keine Rolle: «alt CRM-System (Test)» folgt weiterhin. Ein Name zählt nur als ganzes Wort, «CRM-Systeme» oder «CRM-System2» sind also dein eigener Text. Wähle die Entität erneut mit `[[`, um sie zu verknüpfen.
- **Nicht verfolgt:** Namen, die du vor Einführung dieses Verhaltens getippt oder gewählt hast, bleiben Text, bis du die Entität erneut wählst. Ein Name, den Draw.io teilweise formatiert, zum Beispiel «**CRM**-System», wird nicht gefunden. Ein Klick auf eine Form in der Vorschau bewirkt nichts.
- **Go-live:** Geht eine Lösung live, wird eine Beschriftung, die eine von der Lösung vorgeschlagene Entität nennt, mit der neuen Entität verknüpft und folgt ihren Umbenennungen.

### Ohne Verbindung geschrieben {#ohne-verbindung-geschrieben}

OEA sichert, was du in einem Kapitel ohne Verbindung tippst, verschlüsselt auf deinem Gerät, mit einem Schlüssel, den nur dein Login abrufen kann. Dafür brauchst du `entity:write` oder `solution:write`.

- **Nicht gesichert.** Kann das Gerät den Text nicht sichern, etwa weil kein Schlüssel abrufbar ist oder schon 200 Kapitel gesichert sind, sagt die Anzeige *Offline – nicht gespeichert*, und das Schließen des Tabs fragt vorher nach.
- **Kapitel öffnen.** Die Seite zeigt den gesicherten Text mit den Änderungen der anderen, und du schreibst weiter. Ein Kapitel, das in einem anderen Tab desselben Browsers offen ist, wird nicht übernommen: Die Seite wartet zwei Sekunden und zeigt dann den Text des Servers.
- **Zusammenführen.** Mit Verbindung führt OEA die gesicherten Kapitel im Hintergrund zusammen, auch die, die du nicht öffnest. Die Statuszeile unter der Menüleiste sagt *Offline – N Kapitel auf diesem Gerät gesichert*, *Gesicherte Kapitel werden zusammengeführt…* und *N Kapitel zusammengeführt*. Ist deine Sitzung inzwischen beendet, steht dort *Sitzung beendet* mit *Erneut anmelden*; meldest du dich als dieselbe Person an, wird der Text zusammengeführt. Eine andere Person, die sich auf dem Gerät anmeldet, sieht ihn nie und überträgt ihn nicht.
- **Titel und Alias.** Ein umbenanntes Kapitel wird bei der Rückkehr der Verbindung wieder umbenannt. Hat es inzwischen jemand anderes umbenannt, bleibt dieser Name, und deiner kommt in die Liste der [nicht übernommenen Texte](#nicht-ubernommene-texte).
- **Nicht mehr erlaubt.** Darfst du diese Art von Dokument nicht mehr ändern, wird nichts geschrieben, der Text wird vom Gerät gelöscht, und die Statuszeile nennt, wie viele Kapitel betroffen sind.
- **Abmelden.** Mit gesicherten Kapiteln fragt das Abmelden vorher nach; *Abmelden* löscht den Text vom Gerät.

### Nicht übernommene Texte {#nicht-ubernommene-texte}

Ein gesicherter Text, der sich nicht übernehmen lässt, geht nicht verloren. Die Statuszeile sagt dann *N Texte nicht übernommen* mit einem Link, und die Seite **Nicht übernommene Texte** (ein eigener Tab) listet sie auf: links Kapitel, Dokument und Grund, rechts der gewählte Text.

| Grund | Was du tun kannst |
|---|---|
| Das Kapitel oder sein Dokument wurde gelöscht | *Text kopieren*, *Verwerfen* |
| Das Dokument ist schreibgeschützt | *Text kopieren*, *Verwerfen* |
| Jemand hat Titel oder Alias inzwischen geändert | *Auflösen*, *Verwerfen* |
| Der Text hat nach dem Zusammenführen mehr als 100 000 Zeichen | *Auflösen*, *Text kopieren*, *Verwerfen* |
| Der Text lässt sich nicht zusammenführen | *Auflösen*, *Text kopieren*, *Verwerfen* |

*Verwerfen* fragt vorher nach; danach springt der Fokus zum nächsten Text. Die Seite funktioniert ohne Verbindung, nur *Auflösen* braucht eine und sagt das.

**Auflösen** führt den aktuellen Text des Kapitels zeilenweise mit deinem zusammen, wie der Konflikteditor von GitHub. Teile, die nur eine Seite geändert hat, werden übernommen. Wo beide dieselben Zeilen geändert haben, zeigt der Text beide zwischen Markierungen, und jeder Konflikt bietet *Meinen Text übernehmen*, *Aktuellen Text übernehmen* und *Beide übernehmen*; du kannst den Text auch von Hand bearbeiten. Titel und Alias zeigen beide Werte mit *Meinen Wert verwenden* und *Aktuellen Wert verwenden*. Nur hier wird die Länge geprüft: Die Seite zeigt die Zeichenzahl und um wie viele ein Text 100 000 überschreitet. *Speichern* ist möglich, wenn keine Markierung mehr übrig ist und Titel, Alias und Länge gültig sind. Hat sich das Kapitel inzwischen geändert, wird es neu gelesen, und deine vorherige Zusammenführung bleibt unter der neuen sichtbar. Wurde das Kapitel gelöscht oder das Dokument schreibgeschützt, bleibt der Text mit dem neuen Grund in der Liste. Bis du speicherst, zählt der Tab die Zusammenführung als ungespeicherte Eingabe und fragt vor dem Schließen nach.

### Auf ein anderes Kapitel verweisen

::: v-pre

Tippe `{{` in einem Kapitel, um auf ein anderes Kapitel desselben Dokuments zu verweisen. Unter dem Cursor öffnet sich eine Liste mit bis zu 20 Kapiteln, durchsuchbar nach Titel und Alias (das erste ist ausgewählt); die Pfeiltasten bewegen die Auswahl, Enter oder ein Klick fügt den Verweis ein, Escape schließt die Liste und lässt das Getippte stehen. Im Editor wird der Verweis mit dem aktuellen Titel des Kapitels gezeigt, und der Text speichert `{{Kapitelname#chapter:<ID>}}`; der Name im Text ist nur ein Ersatz für das rohe Markdown.

:::

Leserinnen und Leser sehen den Verweis als Link mit dem **aktuellen** Titel des Kapitels. Benennst du das Kapitel um, zeigt jeder Verweis den neuen Titel, ohne dass sich der Text ändert. Der Link wählt das Kapitel aus. Ein Verweis auf ein gelöschtes Kapitel oder auf eine ID, die zu einem anderen Dokument gehört, zeigt *[gelöschtes Kapitel]* in Rot ohne Link. Ein Verweis funktioniert in Text, Listen und Tabellenzellen, auch im Versionen-Panel und in der Vorschau. In einem Codeblock (zum Beispiel einem Mermaid-Diagramm) oder in Inline-Code fügt die Auswahl eines Kapitels nur seinen Titel als einfachen Text ein, ohne Link.

Verweise funktionieren auch in Lösungen: Die Kopie eines Dokuments in einer Lösung verweist auf ihre eigenen Kapitel, auf ein Kapitel, das du in einer Lösung hinzufügst, kann verwiesen werden, und beim Go-live zeigt der Verweis auf das Kapitel im Repository. Ein Verweis allein verursacht nie einen Dokumentationskonflikt.

### Eine andere Entität erwähnen {#eine-andere-entitat-erwahnen}

Tippe `[[` in einem Kapitel, um eine andere Entität des Repositorys zu nennen, zum Beispiel ein System. Unter dem Cursor öffnet sich eine Liste mit bis zu 10 aktiven Entitäten, nach Namen sortiert, mit Typ und ID; beim Tippen wird sie enger (die Suche wartet eine kurze Pause ab und vergleicht den Namen ohne Beachtung der Groß- und Kleinschreibung). Die erste Entität ist ausgewählt; die Pfeiltasten bewegen die Auswahl, Enter, Tab oder ein Klick fügt die Erwähnung ein, Escape schließt die Liste und lässt das Getippte stehen. Der Text speichert `[[Entitätsname#entity:<ID>]]`; der Name im Text ist nur ein Ersatz für das rohe Markdown. Verbindungen werden nicht angeboten.

Leserinnen und Leser sehen die Erwähnung als Button mit dem **aktuellen** Namen der Entität. Wird die Entität umbenannt, zeigt jede Erwähnung den neuen Namen, ohne dass sich der Text ändert. Der Button öffnet die Details der Entität über der Seite (siehe [Entitätsdetails](./entity-details)). Eine Erwähnung einer gelöschten oder unbekannten Entität zeigt *[gelöscht]* in Rot ohne Button; wird die Entität wiederhergestellt, zeigt sie wieder ihren Namen. Eine Erwähnung funktioniert in Text, Listen und Tabellenzellen, auch im Versionen-Panel und in der Vorschau. Die Namen werden für das ganze Kapitel auf einmal gelesen; schlägt das fehl, zeigen die Erwähnungen den im Text gespeicherten Namen ohne Aktion, und das Kapitel bleibt lesbar.

In einem Codeblock (zum Beispiel einem Mermaid- oder PlantUML-Diagramm) oder in Inline-Code fügt die Auswahl einer Entität nur ihren einfachen Namen ein, ohne Erwähnung. Im XML eines `drawio`- oder `oea-diagram`-Blocks gibt es keine Suche (die Beschriftungen im Draw.io-Editor haben eine eigene, siehe *Draw.io* oben). Die Liste schließt sich, sobald nach dem `[[` ein `]` folgt, sodass Syntax wie der Mermaid-Unterprozess `A[[Bestellung prüfen]]` oder der PlantUML-Link `[[https://example.org]]` wie gewohnt getippt werden kann. Enthält ein Entitätsname Zeichen, die die Diagrammsprache reserviert, setze ihn selbst in Anführungszeichen.

### Rechtschreibprüfung {#rechtschreibpruefung}

Der Browser markiert falsch geschriebene Wörter im Editor wie in jedem Textfeld: Klicke ein Wort mit der rechten Maustaste an, um seine Vorschläge zu sehen. Die Sprache der Prüfung zeigt das Menü der Symbolleiste; ohne Auswahl folgt sie der Sprache der Benutzeroberfläche (Englisch wird als US-Englisch geprüft, Deutsch als Deutsch in Deutschland; Französisch und Italienisch in der eigenen Sprache).

Hat eine Administratorin oder ein Administrator einen LanguageTool-Server eingerichtet (siehe [Rechtschreibprüfung](../administration/spell-checking)), findet der Editor auch Grammatik- und Stilprobleme. Etwa eine halbe Sekunde nachdem du aufgehört hast zu tippen, werden die geänderten Textblöcke geprüft, und die Funde werden unterstrichen: **Rechtschreibung** rot, **Grammatik** blau und **Stil** grau, jeweils wellenförmig. Klicke eine Unterstreichung an, oder drücke `Strg+.` (`Cmd+.` auf dem Mac), wenn der Cursor darin steht, um die Kategorie, die Meldung und bis zu 5 Vorschläge zu sehen. Wähle einen Vorschlag, um den Text zu ersetzen (ein Schritt, den *Rückgängig* zurücknimmt), *Ignorieren*, um den Fund auszublenden, bis sich der Block ändert, oder schließe das Popover mit Escape. Erwähnungen, Kapitelverweise, Inline-Code, Linkadressen und Code-Blöcke (Mermaid, PlantUML, Draw.io, einfacher Code) werden nicht geprüft; ein schreibgeschütztes Dokument und die Vorschau ebenfalls nicht.

Die Symbolleiste hat eine Schaltfläche **Rechtschreibprüfung**, die die Prüfung aus- und einschaltet, und daneben ein Menü mit der **Prüfsprache** (*Automatisch* oder Englisch (USA oder UK), Deutsch (Deutschland, Österreich oder Schweiz), Französisch, Italienisch) und **Stilhinweise anzeigen**. Beides wird für dich gespeichert und gilt deshalb auf jeder Seite und jedem Gerät; wer die Prüfung ausschaltet, schaltet auch die Prüfung des Browsers im Editor aus. Dieselbe Prüfung mit denselben Unterstreichungen, Vorschlägen und Einstellungen gilt für die Beschreibung und die Freitext-Eigenschaften einer Entität im [Detailfenster eines Diagramms](./diagrams#details-of-an-entity) und in den Dialogen *Neue Entität* und *Entität ändern* einer [Lösung](./solutions); dort öffnen sich die Vorschläge im Feld, das Warnsymbol erscheint in der Ecke des Feldes, und die Einstellungen stehen auch in deinem [Profil](./login#your-profile). Antwortet der LanguageTool-Server nicht, siehst du keine Meldung, der Browser prüft weiter, und ein kleines Warnsymbol in der Symbolleiste sagt *Die erweiterte Rechtschreibprüfung ist nicht verfügbar*; der Editor versucht es nach 30 Sekunden Pause erneut.

Beschreibungen von Entitäten und Freitext-Eigenschaften prüft in dieser Version nur der Browser.

### Versionen

Die Änderungen einer Person an Titel, Alias und Inhalt eines Kapitels bilden eine **Version** mit Zeit und Person: Sie bleibt offen, solange die Pausen unter 2 Minuten bleiben, höchstens 15 Minuten, und schließt, wenn die Person das Kapitel verlässt. Schreiben mehrere, hat jede Person ihre eigene Version. Beide Zeiten stellt eine Administratorin oder ein Administrator ein (siehe [Diagrammverlauf](./diagrams#history)). Versionsnummern können Lücken haben. Mit *Speichern* schreibt jedes Speichern eine Version. *Versionen* öffnet ein Panel mit den Versionen, neueste zuerst. Ein Klick zeigt eine Version, wie sie war; *Diese Version wiederherstellen* schreibt eine neue Version mit ihrem Titel, Alias und Inhalt (ist der Alias inzwischen vergeben, wird die Wiederherstellung abgelehnt). Eine Verschiebung schreibt keine Version.

### Schreibgeschützte Dokumente

Die Dokumentation einer **archivierten** Sammlung und einer Sammlung, die dem Typ der Entität **nicht mehr zugeordnet** ist, bleibt lesbar, lässt sich aber nicht ändern; die Kopfzeile nennt den Grund. Wird die Sammlung wieder aus dem Archiv geholt oder zugeordnet, kannst du wieder schreiben. Ohne `entity:write` siehst du Inhalt und Versionen ohne jede Aktion.

## In einer Lösung {#in-einer-losung}

Eine Lösung kann die Dokumentation ihrer Entitäten überarbeiten, bevor die Änderung live geht, damit der geplante Stand dort dokumentiert wird, wo die Änderung geplant ist. Die Dokumentation im Repository bleibt bis zum Live-Schalten unverändert. Zum Lesen brauchst du `entity:read`, zum Schreiben `solution:write`.

**Öffnen.** Öffne die Details einer Entität aus einer Lösung (siehe [Details im Stand einer Lösung](./solutions#entity-details)) und wähle den Reiter **Dokumentation**: Er listet die Dokumente im Stand der Lösung, auch für eine Entität, die die Lösung vorschlägt, und *Öffnen* führt zur Seite, die mit **Lösung: &lt;Name&gt;** gekennzeichnet ist. Der Bereich *Dokumentation* auf der Seite der Lösung listet alle Dokumente der Lösung (siehe [Lösungen](./solutions#documentation)).

**In dieser Lösung bearbeiten.** Ohne Dokument der Lösung zeigt die Seite das Repository-Dokument schreibgeschützt. *In dieser Lösung bearbeiten* fragt nach und kopiert dann das Dokument mit allen Kapiteln, ihrem Text, ihrer Reihenfolge und Verschachtelung in die Lösung; für eine Entität ohne Repository-Dokument beginnt es mit den Kapiteln der Vorlagen der Sammlung. Danach schreibst, verschachtelst, verschiebst, löschst und stellst du Kapitel wieder her wie im Repository, mit denselben Grenzen, und die Änderungen bleiben in der Lösung. Der Baum markiert jedes Kapitel, das vom kopierten Text abweicht, mit *In der Lösung geändert*, und die Kopfzeile zählt sie. *Repository-Stand anzeigen* zeigt das Repository-Dokument schreibgeschützt, *Stand der Lösung anzeigen* führt zurück.

**Erwähnungen in einer Lösung.** `[[` bietet die Entitäten des Zustands der Lösung mit den Namen an, die die Lösung für sie plant, und die Entitäten, die die Lösung vorschlägt und deren Entitätstyp *Vor dem Go-live erwähnbar* ist (das stellt eine Administratorin oder ein Administrator pro Elementtyp ein, siehe [Das Metamodell bearbeiten](../administration/metamodel-editing); es ist standardmäßig aus). Eine vorgeschlagene Entität wird als `[[Name#delta:<ID>]]` gespeichert. Die Erwähnungen des Dokuments zeigen die Namen im Zustand der Lösung, und ein Klick öffnet die Details in diesem Zustand, auch für eine vorgeschlagene Entität. *Repository-Zustand anzeigen* zeigt die Namen des Repositorys. Ein Vorschlag, der aus der Lösung entfernt wird, zeigt *[gelöscht]*. Beim Go-live wird eine Erwähnung einer vorgeschlagenen Entität im Text, der ins Repository geschrieben wird, zur Erwähnung der Entität, die angelegt wurde; eine Kopie des Dokuments in einer späteren Lösung eines Plateaus behält die Erwähnung des Vorschlags und zeigt in beiden Zuständen den Namen. Das Umschreiben verursacht nie einen Dokumentationskonflikt.

**Änderungen verwerfen.** *Änderungen verwerfen* löscht das Dokument der Lösung nach einer Bestätigung. Das Repository-Dokument bleibt, wie es ist, und die Seite zeigt es wieder.

**Schreibgeschützt.** Die Dokumentation einer Entität, die die Lösung stilllegt, ist schreibgeschützt, ebenso die Dokumentation einer umgesetzten oder archivierten Lösung. Ebenso die Dokumentation eines Eintrags, der nicht mehr in der Baseline der Lösung ist (siehe [In einer Plateau-Lösung](#in-einer-plateau-losung)). Die Kopfzeile nennt immer den Grund.

**Wer sonst überarbeitet.** Die Seite des Dokuments im Repository zeigt *Wird überarbeitet in der Lösung* mit einem Link auf jede aktive Lösung, die ein Dokument dieser Entität in dieser Sammlung hat. Überarbeiten zwei aktive Lösungen dieselbe Dokumentation, zeigt jede eine Warnung, die die andere nennt, auf der Seite und im Bereich *Dokumentation*. Eine Warnung blockiert nie ein Speichern oder ein Live-Schalten.

**Beim Live-Schalten.** Die Änderungen jedes Dokuments werden auf das Repository-Dokument angewendet: Ein Kapitel, das die Lösung geändert hat, ersetzt das Repository-Kapitel, wenn dieses sich seit der Kopie nicht geändert hat; ein Kapitel, das inzwischen das Repository und nicht die Lösung geändert hat, bleibt; Kapitel, die nach der Kopie im Repository hinzukamen, bleiben; Kapitel, die die Lösung hinzugefügt, verschoben oder gelöscht hat, werden übernommen. Ein Dokument für eine Entität ohne Repository-Dokument legt es an, auch für eine neue Entität. Jedes übernommene Kapitel erhält eine neue Version, die die Lösung nennt, mit dem letzten Autor des Kapitels der Lösung als Autor. Der Text wird so übernommen, wie er zuletzt gespeichert war: Bitte vor dem Live-Schalten alle, die in den Dokumenten der Lösung schreiben, um eine Pause. Wörter der letzten Sekunden gehen nicht verloren, werden der schreibenden Person aber nur zum Kopieren angeboten.

**Dokumentationskonflikte.** Das Live-Schalten hält an, und nichts ändert sich, wenn

- ein Kapitel in der Lösung geändert und nach der Kopie auch im Repository geändert oder gelöscht wurde,
- die Lösung ein Kapitel gelöscht hat, das das Repository seither geändert hat,
- der Alias eines Kapitels von einem anderen Kapitel des zusammengeführten Dokuments verwendet wird oder
- das zusammengeführte Dokument mehr als 500 Kapitel oder fünf Ebenen hätte (bearbeite das Dokument der Lösung).

Die Bestätigung des Live-Schaltens nennt die Konflikte, jeweils mit *Auflösen*, das das **Merge-Fenster** (*Dokumentationskonflikte auflösen*) öffnet. Für ein in beiden geändertes Kapitel zeigt es den Text mit den zusammengeführten Änderungen beider Seiten: Getrennte Änderungen brauchen keine Entscheidung, eine überlappende Änderung erscheint zwischen den Markierungen `<<<<<<< Solution`, `=======` und `>>>>>>> Repository`. *Lösung übernehmen*, *Repository übernehmen* und *Beide übernehmen* lösen je einen Konflikt, und du kannst den Text frei bearbeiten. *Als aufgelöst markieren* ist möglich, sobald keine Markierung übrig ist; es hält die Version des Repository fest, gegen die du zusammengeführt hast. Hat das Repository das Kapitel inzwischen erneut geändert, wirst du informiert, und der Konflikt erscheint mit seinem aktuellen Stand; deine bisherige Zusammenführung bleibt in einem Feld. Für ein Kapitel, das das Repository gelöscht hat, wähle *Behalten* oder *Verwerfen*; für ein Kapitel, das die Lösung gelöscht und das Repository geändert hat, wähle *Löschung beibehalten* oder *Änderungen des Repository übernehmen*; für einen vergebenen Alias gib einen anderen ein. Das Live-Schalten geht weiter, sobald kein Konflikt mehr übrig ist. Jede Auflösung wird im Audit festgehalten.

## In einer Plateau-Lösung {#in-einer-plateau-losung}

Eine Lösung, die auf ein Plateau hinarbeitet, dokumentiert wie eine Projekt-Lösung, mit denselben Operationen, Grenzen und Berechtigungen. Sie baut auf dem Stand auf, den das Plateau davor hinterlässt; Kopie und Go-live unterscheiden sich deshalb in den folgenden Punkten.

**Woher die Kopie kommt.** *In dieser Lösung bearbeiten* kopiert in dieser Reihenfolge:

1. das Dokument einer aktiven Lösung des nächsten Vorgänger-Plateaus, das eines hat, auch weiter zurück entlang einer Kette von Plateaus mit der Basis *Vorgänger*; umgesetzte oder archivierte Lösungen zählen nicht;
2. sonst das Repository-Dokument;
3. sonst, für eine Entität, die eine Vorgänger-Lösung vorschlägt und die niemand dokumentiert hat, die Vorlagen der Sammlung.

Bei mehreren Kandidaten listet ein Dialog sie mit der Lösung, dem Zeitpunkt der letzten Änderung und der Zahl der geänderten Kapitel, und du wählst eines; ohne Auswahl wird der Start abgelehnt. Bei einem Kandidaten nennt die Bestätigung ihn (*Von &lt;Lösung&gt; kopieren*). Das gewählte Dokument wird nicht geändert.

**Entitäten, die ein Vorgänger vorschlägt.** Eine Entität, die eine Lösung des Vorgänger-Plateaus vorschlägt, kannst du in deiner Lösung über den Vorschlag dokumentieren. Geht dieses Plateau live und wird die Entität angelegt, gehört dein Dokument zur neuen Entität. Eine Entität, die eine Vorgänger-Lösung stilllegt, ist schreibgeschützt (*die Lösung legt diese Entität still*), wie bei deiner eigenen Lösung.

**Nicht mehr in der Baseline.** Verlässt der Eintrag die Baseline, weil die Vorgänger-Lösung archiviert wird oder ihren Vorschlag entfernt, bleibt dein Dokument erhalten. Es zeigt *Nicht mehr in der Baseline* mit dem Namen, den es hatte, ist schreibgeschützt und wird beim Go-live nicht angewendet. Du kannst *Änderungen verwerfen* oder *Einer anderen Entität zuordnen*: Ein Dialog durchsucht die Einträge deiner Lösung und bietet nur die an, für die die Sammlung verwendet werden kann; das Dokument behält seine Kapitel und fügt sie beim Go-live dem Repository-Dokument dieser Entität hinzu. Einen Vorschlag zu entfernen, den andere Lösungen dokumentiert haben, wird nicht blockiert; die Bestätigung nennt, wie viele Dokumente als *Nicht mehr in der Baseline* erhalten bleiben.

**Hinweis.** Ändert die Lösung, aus der du kopiert hast, das Dokument nachträglich, zeigen deine Seite und der Bereich *Dokumentation* *Seit der Kopie geändert in &lt;Lösung&gt;* und nennen die Kapitel, die sie geändert, hinzugefügt oder gelöscht hat. Der Hinweis blockiert nichts; die Unterschiede werden beim Go-live zusammengeführt.

**Beim Go-live des Plateaus.** Die Dokumente aller Lösungen des Plateaus werden in der Reihenfolge des Go-live angewendet, jedes gegen den Stand, den die früheren hinterlassen haben. Ein Kapitel, das du geändert hast, steht im Konflikt, wenn sein Stand vom kopierten Text abweicht: durch eine Änderung im Repository, in einer früheren Lösung des Plateaus oder in der Lösung, aus der du kopiert hast; auch eine Löschung auf der einen und eine Änderung auf der anderen Seite stehen im Konflikt. Kapitel, die du nicht geändert hast, behalten den Stand; Kapitel, die nur die Lösung geändert hat, aus der du kopiert hast, werden übernommen. Geht diese Lösung nie live, etwa weil sie archiviert ist, wird alles übernommen, was sie in der Kopie geändert hat, und nur eine Änderung des Repository seit ihrer Kopie steht im Konflikt.

**Einen Konflikt gegen eine andere Lösung auflösen.** Der Dialog *Plateau live schalten* listet die Dokumentationskonflikte je Lösung mit *Auflösen*, das das Merge-Fenster für diese Lösung öffnet. Es arbeitet wie oben beschrieben, die andere Seite ist aber der Stand an der Reihe deiner Lösung, und die Markierung und die Schaltflächen nennen ihn: `>>>>>>> CRM Replacement` und *CRM Replacement übernehmen* statt *Repository*. Speichert diese Lösung oder das Repository das Kapitel erneut, während du zusammenführst, wird die Auflösung abgelehnt, der Konflikt erscheint mit seinem neuen Stand, und deine bisherige Zusammenführung bleibt in einem Feld. Löse die Lösungen in der Reihenfolge des Go-live auf, um das zu vermeiden.

## Über die API

Die Operationen liegen unter `/entities/{id}/documentation`; jede Schreiboperation braucht `If-Match` mit der Version, die du gelesen hast (die Version des Kapitels für Speichern und Wiederherstellen, die Version des Dokuments für ein neues Kapitel, Verschieben und Löschen), und jede Änderung wird als `documentation.*` ohne den Text im Audit festgehalten. Die Dokumentation in einer Lösung liegt unter `/solutions/{id}/documents`, `/solutions/{id}/entity-documentation` und `/solutions/{id}/documentation-conflicts`, mit denselben Regeln; die Audit-Ereignisse nennen die Lösung. In einer Plateau-Lösung nimmt der Start das optionale `sourceDocumentId`, eine Auflösung nennt das `stateToken` des Konflikts statt der Version des Repository, und `POST /solutions/{id}/documents/{documentId}/subject` ordnet ein Dokument zu, das nicht mehr in der Baseline ist. Die Namen hinter den Erwähnungen werden mit `POST /views/entities/names` gelesen (bis zu 200 Entitäts- und Delta-IDs, optional mit einer `solutionId`), und die Suche in einer Lösung ist `GET /solutions/{id}/mention-targets`; beide brauchen `entity:read`. Siehe die [API-Referenz](../api/).
