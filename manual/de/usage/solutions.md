---
title: Lösungen
covers:
  screens: [SCR-060, SCR-061, SCR-062, SCR-063, SCR-064]
  stories: [US-038, US-039, US-040, US-041, US-042, US-043, US-044, US-152, US-153, US-155, US-157, US-158, US-168, US-169, US-177]
---

# Lösungen

Eine Lösung (Solution) ist der Container eines Veränderungsvorhabens, etwa eines neuen Moduls, einer ersetzten Schnittstelle oder einer Plattformmigration. Ihre **Architekturvision** hält fest, was das Vorhaben erreichen will und was es umfasst, damit alle Beteiligten dasselbe Bild haben. Die Lösung enthält auch die geplanten Änderungen an der Landschaft: die Entitäten, die das Vorhaben einführt, die es ändert und die es ausser Betrieb nimmt.

Um Lösungen zu sehen, brauchst du die Berechtigung `entity:read` (zum Beispiel die Rolle `viewer`). Zum Anlegen brauchst du `solution:write`: Die Rollen `solution-architect` und `enterprise-architect` haben sie (siehe [Rollen und Berechtigungen](../administration/roles-and-permissions)).

## Eine Lösung anlegen

1. Wähle im Menü *Lösungen* *Lösungen* und dann *Neue Lösung*.
2. Fülle den Dialog *Neue Lösung* aus:

   | Feld | Bedeutung |
   |---|---|
   | Name | Pflicht, bis 255 Zeichen; eindeutig in der Instanz, unabhängig von Gross- und Kleinschreibung und von Leerzeichen am Anfang und Ende |
   | Architekturvision | optional, bis 2000 Zeichen: Ziel, Umfang und Begründung des Vorhabens. Zeilenumbrüche bleiben erhalten |

<Screenshot name="solution-create" alt="Dialog Neue Lösung mit Name und Architekturvision" />

3. Wähle *Lösung anlegen*. Die Seite der neuen Lösung öffnet sich.

Ist der Name schon vergeben, sagt der Dialog das, zum Beispiel „Der Name 'ERP Extension Logistics' ist bereits vergeben“; wähle einen anderen Namen. Ohne `solution:write` siehst du die Lösungen, aber nicht *Neue Lösung*.

Gibt es [Plateaus](./plateaus), bietet der Dialog auch ein **Zielplateau** an. Ohne Zielplateau entsteht die Lösung im **Projektmodus** und geht vom aktuellen Repository aus. Mit Zielplateau arbeitet sie auf dieses Plateau hin und startet von seinem Vorgänger, den der Dialog zeigt; ihre Ausgangslage ist dann die [Basis](./plateaus#basis) des Plateaus. Die Plateaus einer Lösung lassen sich später nicht ändern.

Eine neue Lösung hat den Status *Entwurf*, und du bist verantwortlich für sie. Ihre Seite nennt ihren Modus und im Plateaumodus ihr Start- und Zielplateau.

## Lösungen ansehen

Die Seite *Lösungen* listet jede Lösung mit Status, verantwortlicher Person und Anlagedatum, nach Name sortiert:

<Screenshot name="solutions" alt="Liste der Lösungen" />

Öffne eine Lösung, um ihre Architekturvision, ihre Änderungen und ihre Ausgangslage zu sehen:

<Screenshot name="solution" alt="Seite einer Lösung mit verantwortlicher Person, Anlagezeit, Architekturvision, Änderungen und Ausgangslage" />

Name, Vision und Status einer Lösung lassen sich noch nicht ändern.

## Ausgangslage

Der Bereich *Ausgangslage* (Baseline) einer Lösung zeigt die aktuelle IT-Landschaft, auf der das Vorhaben aufbaut: jede Entität, die heute im Repository steht und nicht gelöscht ist, mit Name und Metatyp, nach Name sortiert. Verbindungen wie Datenflüsse erscheinen nicht. Die Ausgangslage wird beim Öffnen der Lösung gelesen und zeigt deshalb immer das Repository, wie es jetzt ist.

- **Suche:** Gib einen Teil des Namens ein, bis 255 Zeichen; Gross- und Kleinschreibung spielen keine Rolle.
- **Filter:** Wähle einen Metatyp, um nur seine Entitäten zu sehen.
- **Seiten:** Die Ausgangslage zeigt 50 Entitäten pro Seite.

Enthält das Repository noch keine Entitäten, steht im Bereich „Keine Entitäten in der aktuellen Landschaft – du kannst nur neue Entitäten anlegen“. Findet nur deine Suche oder dein Filter nichts, steht stattdessen das.

Bei einer Lösung, die auf ein Plateau hinarbeitet, nennt der Bereich die Basis des Plateaus. Mit der Basis „Inhalt des Vorgängers“ markiert er Entitäten, die eine Lösung des Vorgängers ausser Betrieb nimmt (*Wird abgelöst durch …*) oder vorschlägt (*Vorgeschlagen von …*); eine vorgeschlagene Entität bietet keine Aktion. Der Vergleich und das Go-live einer einzelnen Lösung vergleichen weiter mit dem Repository; bis der Vorgänger live geht, erscheinen seine Änderungen dort deshalb als Änderungen nach der Erfassung.

## Änderungen

Der Bereich *Änderungen* listet, was das Vorhaben an der Landschaft ändert: zuerst die neuen Entitäten, dann die geänderten Entitäten mit der Zahl ihrer Änderungen, dann die Entitäten, die es ausser Betrieb nimmt, jeweils nach Name. Er zeigt 50 Änderungen und die Gesamtzahl; *Weitere laden* fügt die nächsten 50 hinzu. Mit `solution:write` fügst du Änderungen in jeder Lösung hinzu und entfernst sie, nicht nur in deinen eigenen.

- **Entität ändern:** Wähle *Ändern* in ihrer Zeile der Ausgangslage. Der Dialog *Entität ändern* zeigt jedes Feld mit seinem aktuellen Wert und einem Eingabefeld für den neuen: den Namen, die Beschreibung und die Eigenschaften. Gib nur ein, was sich ändert; leerst du eine Eigenschaft, wird ihr Wert entfernt. Beim Speichern werden die aktuellen Werte als Werte vor der Änderung festgehalten, und sie bleiben so, auch wenn sich der Katalog später ändert. Ein Feld mit seinem aktuellen Wert ist keine Änderung, und eine Änderung braucht mindestens ein geändertes Feld. Die Entität erscheint unter *Änderungen* als *Geändert*, und ihre Zeile in der Ausgangslage zeigt *Geändert*.
- **Vorgeschlagene Entität bearbeiten:** Wähle *Bearbeiten* in der Zeile einer *Neu*-Änderung. Der Dialog *Vorgeschlagene Entität bearbeiten* beginnt mit dem Vorschlag: Der Metatyp wird angezeigt und lässt sich nicht ändern, Name, Beschreibung und Eigenschaften schon. Was du speicherst, ersetzt den ganzen Vorschlag; eine geleerte Eigenschaft oder Beschreibung wird also entfernt. Eine Eigenschaft, die du nicht lesen darfst, zeigt *Eingeschränkt* ohne Eingabe und bleibt, wie sie ist. Ein Wert, den du lesen, aber nicht schreiben darfst, bleibt ebenfalls und lässt sich nicht ändern. Speichern ohne Unterschied ändert nichts. Die Historienseite der vorgeschlagenen Entität nennt, wer sie vorgeschlagen und wer sie zuletzt geändert hat; das Audit-Log hält jedes Speichern mit altem und neuem Wert je Feld fest. Hat jemand den Vorschlag inzwischen gespeichert oder entfernt, verhält sich der Dialog wie unter *Gemeinsam bearbeiten* beschrieben. Ein Vorschlag, der inzwischen live gegangen ist, lässt sich nicht mehr bearbeiten.
- **Änderung bearbeiten:** Wähle *Bearbeiten* in ihrer Zeile unter *Änderungen*. Der Dialog beginnt mit den neuen Werten; was du speicherst, ersetzt sie. Ein Feld, das schon Teil der Änderung war, behält seinen festgehaltenen Wert vor der Änderung. Die Änderung einer eingeschränkten Eigenschaft, die du nicht lesen darfst, bleibt, wie sie ist. Hat jemand dieselbe Änderung inzwischen gespeichert, führt der Dialog beides zusammen, siehe *Gemeinsam bearbeiten*.

- **Gemeinsam bearbeiten:** Bearbeiten mehrere Personen dieselbe Entität in einer Lösung, zeigt der Dialog ihre Avatare in der Kopfzeile und markiert das Feld, in dem eine andere Person schreibt, mit Name und Farbe; was sie tippt, siehst du nie vor dem Speichern. Speichert eine andere Person, liest der Dialog die Änderung und führt sie zusammen: Ein Feld, das du nicht angefasst hast, zeigt ihren Wert, und ein Feld, das du geändert hast, bleibt deins. Habt ihr dasselbe Feld geändert, bleibt deine Eingabe stehen, und ein Hinweis am Feld nennt die Person und ihren Wert, mit *Übernehmen* und *Meinen behalten*; Speichern legt deinen Wert ab, der letzte Speichervorgang gewinnt. Trifft der andere Wert erst beim Speichern ein, wird noch nichts gespeichert: Zuerst erscheint der Hinweis, dann speicherst du erneut. Hat eine andere Person zuerst eine Änderung derselben Entität angelegt, fügt dein Speichern deine Änderungen dieser Änderung hinzu, statt zu scheitern. Hat die andere Person die Entität in der Lösung ausser Betrieb genommen, sagt der Dialog, dass schon eine Änderung besteht. Wurde die Änderung inzwischen entfernt, sagt der Dialog das, und Speichern legt sie neu an. Der Hinweis nennt die Person, die dieses Attribut zuletzt geändert hat; kann er das nicht sagen, nennt er nur, dass das Attribut geändert wurde. Der Dialog verwirft nie, was du getippt hast. Speichern andere die Änderung während deines Speicherns dreimal hintereinander, zeigt der Dialog *Zwischenzeitlich von jemand anderem geändert*; speichere erneut, oder verwirf deine Eingabe mit *Neu laden*. Das Audit-Log enthält jedes Speichern mit Person, Zeit und je Attribut altem und neuem Wert; eingeschränkte Werte liegen verschlüsselt. Die Seite der Lösung liest Änderungen anderer innerhalb von etwa 2 Sekunden und wartet, solange ein Dialog offen ist.
- **Entität ausser Betrieb nehmen:** Wähle *Ausser Betrieb nehmen* in ihrer Zeile der Ausgangslage. Die Entität erscheint unter *Änderungen* als *Ausser Betrieb*, und ihre Zeile in der Ausgangslage zeigt *Ausser Betrieb* statt der Aktion.
- **Neue Entität anlegen:** Wähle *Neue Entität* und fülle den Dialog aus: den Metatyp, einen Namen mit bis zu 255 Zeichen, optional eine Beschreibung mit bis zu 2000 Zeichen und die Eigenschaften des Metatyps. Als Pflicht markierte Eigenschaften brauchen einen Wert. Die neue Entität wird noch nicht ins Repository geschrieben: Sie kommt mit dem Go-live der Lösung ins Repository und ist bis dahin nicht Teil der Ausgangslage.
- **Rechtschreibprüfung:** In den Dialogen *Neue Entität*, *Vorgeschlagene Entität bearbeiten* und *Entität ändern* werden die Beschreibung und jede Eigenschaft vom Datentyp *Text* wie in den Details einer Entität geprüft: Der Browser markiert falsch geschriebene Wörter, und mit einem eingerichteten LanguageTool-Server (siehe [Rechtschreibprüfung](./entity-documentation#rechtschreibpruefung)) werden die Funde unterstrichen, und ein Klick zeigt die Vorschläge im Feld. Escape schließt nur die Vorschläge; der Dialog bleibt offen.
- **Änderung entfernen:** Wähle *Entfernen* in ihrer Zeile und bestätige. Eine Entität kann danach erneut ausser Betrieb genommen werden, etwa nach einem Versehen.

Die Regeln:

- Eine Lösung enthält eine Änderung pro Entität: Dieselbe Entität kann nicht zweimal ausser Betrieb genommen oder zugleich geändert und ausser Betrieb genommen werden, und zwei neue Entitäten desselben Metatyps können nicht gleich heissen (Gross- und Kleinschreibung spielen keine Rolle). Eine andere Lösung kann dieselbe Entität ändern; beide zeigen dann eine Warnung (siehe [Parallele Änderungen](#parallel-changes)).
- Ein Wert muss zu seiner Eigenschaft passen, zum Beispiel eine ganze Zahl bei einer Ganzzahl-Eigenschaft, und der Wert einer Pflicht-Eigenschaft lässt sich nicht entfernen. Wird ein Wert abgelehnt, zeigt der Dialog beim Feld, warum.
- Eine eingeschränkte Eigenschaft kannst du nur setzen, wenn eine deiner Rollen sie schreiben darf (siehe [Sichtbarkeit von Eigenschaften](../administration/property-visibility)). Eine verbindungsbasierte Eigenschaft lässt sich bei einer neuen Entität nicht setzen, weil ihre Verbindungen noch nicht existieren; bei einer bestehenden Entität muss diese in deinem Bereich liegen. Werte, die du nicht lesen darfst, erscheinen verborgen.
- Eine Lösung kann beliebig viele Änderungen enthalten.
- Eine umgesetzte oder archivierte Lösung ist abgeschlossen: Sie lässt sich nicht mehr ändern, und ihre Änderungen bleiben, wie sie sind.

## Änderungen ohne Verbindung {#offline}

Geht die Verbindung oder deine Sitzung verloren, während du eine Lösung änderst, behält OEA die Änderung auf deinem Gerät und sendet sie, sobald die Verbindung zurück ist. Das gilt für Personen mit `solution:write`, in den Dialogen *Neue Entität*, *Vorgeschlagene Entität bearbeiten* und *Entität ändern*, im Eigenschaftenbereich einer Lösung und für *Ausser Betrieb nehmen* und *Entfernen*. Nichts wird gehalten, wenn der Server antwortet, etwa weil er eine Eingabe als ungültig ablehnt, und nichts im Stand des Repositorys: Dort zeigt das Speichern ohne Verbindung, dass der Server nicht erreichbar ist, und deine Eingabe bleibt im Bereich stehen.

- **Was du öffnen kannst:** nur, was dieses Fenster vorher gelesen hat: die Entitäten, die du angesehen hast, die Metatypen und die Entitäten der Seiten der Basislinie, die du geöffnet hast. Referenz-Eigenschaften bieten dann nur die auf der Seite bekannten Entitäten an, mit einem Hinweis. Eine Entität, die du nie geöffnet hast, meldet, dass sie eine Verbindung braucht.
- **Was angezeigt wird:** Eine gehaltene Änderung ist in *Änderungen* und in der Basislinie mit *Nicht übertragen* markiert (*Ausserbetriebnahme nicht übertragen*, *Entfernen nicht übertragen*), und der Eigenschaftenbereich zeigt dasselbe Zeichen. Jede Markierung nennt einen Text, nie nur eine Farbe. Die Statuszeile unter der Menüleiste sagt *Offline – N Änderungen auf diesem Gerät gehalten* mit einem Link zur Lösung und, nachdem deine Sitzung endete, *Sitzung beendet – N Änderungen auf diesem Gerät gehalten* mit *Erneut anmelden*. *Live schalten* ist gesperrt, solange Änderungen gehalten werden, und der Vergleich nennt sie.
- **Dieselbe Entität nochmals ändern** öffnet sie mit deinen gehaltenen Werten und ändert die gehaltene Änderung, statt eine weitere anzulegen; *Bearbeiten* in ihrer Zeile bewirkt dasselbe. *Verwerfen* in ihrer Zeile entfernt eine gehaltene Änderung nach einer Rückfrage, und es wird nichts gesendet. *Entfernen* bei einem Eintrag mit gehaltener Bearbeitung ersetzt die Bearbeitung.
- **Prüfungen vor dem Halten:** Der Name ist erforderlich und hat bis zu 255 Zeichen, die Beschreibung bis zu 2000, erforderliche Eigenschaften brauchen einen Wert, ein Speichern braucht mindestens einen Unterschied, und ein vorgeschlagener Name darf in der Lösung für denselben Metatyp noch nicht vorkommen (Groß- und Kleinschreibung zählt nicht). Pro Lösung werden höchstens 5000 Änderungen gehalten; weitere werden mit einem Hinweis abgelehnt.
- **Speicherung:** Die Änderungen sind auf deinem Gerät mit einem Schlüssel deines Kontos verschlüsselt, und nur du kannst sie lesen, auch nach einer neuen Anmeldung; eine andere Person, die sich im selben Browser anmeldet, sieht sie nie. Eine Änderung, die nicht gelesen werden kann, wird mit einem Hinweis gelöscht. Kann OEA den Schlüssel nicht bereitstellen, sagt die Statuszeile, dass die Änderungen nur in diesem Fenster bestehen. Hat der Browser keinen Platz mehr, wird die Änderung mit einem Hinweis abgelehnt, und deine Eingabe bleibt stehen.

**Zusammenführen:** Ist die Verbindung zurück, auch wenn du die Lösung nicht geöffnet hast, werden die Änderungen im Hintergrund nacheinander in der Reihenfolge gesendet, in der du sie gemacht hast. Die Statuszeile zeigt *Zusammenführen…* und dann *N Änderungen gespeichert, M nicht angewendet*. Hat jemand anderes ein anderes Attribut derselben Entität gespeichert, bleiben beide erhalten. Haben beide dasselbe Attribut auf verschiedene Werte geändert, bleibt, was die andere Person gespeichert hat, und deine Änderung erscheint in der Liste *Nicht angewendete Änderungen*. Eine Änderung, die nicht passt, geht nie still verloren.

**Nicht angewendete Änderungen:** Die Liste über *Änderungen* nennt je Entität den Grund (zum Beispiel *Kurt Keller hat inzwischen einen anderen Wert gespeichert.*, *Die Änderung wurde von jemand anderem entfernt.*, *Die Lösung ist abgeschlossen.*), deinen Wert und den aktuellen Wert je Attribut (ein Wert, den du nicht lesen darfst, wird nicht gezeigt). Je Eintrag kannst du:

| Aktion | Wirkung |
|---|---|
| *Anwenden* | sendet deinen Wert nochmals über dem aktuellen Stand |
| *Bearbeiten* | öffnet den Dialog mit deinen Werten |
| *Verwerfen* | löscht den Eintrag; es wird nichts gesendet |

Ist die Lösung inzwischen live gegangen, wird nur *Verwerfen* angeboten. Wird dir der Zugriff auf die Lösung oder die Berechtigung `solution:write` entzogen, werden die gehaltenen Änderungen gelöscht, und die Statuszeile sagt, wie viele es waren.

## Details im Stand einer Lösung {#entity-details}

Klicke mit der rechten Maustaste auf eine Entität in der Ausgangslage, den Änderungen oder dem Vergleich und wähle *Details anzeigen*. Das Fenster zeigt die Entität so, wie die Lösung sie sieht, gekennzeichnet mit *Lösung: Name* und *Stand der Lösung*: mit den angewendeten Änderungen der Lösung oder, bei einer neuen Entität, mit den Werten, die die Lösung vorschlägt. *Stand des Repositorys anzeigen* verlässt die Lösung; die Reiter *Diagramme*, *Herkunft* und *Verlauf* zeigen das Repository, mit einem Hinweis (siehe [Entitätsdetails](./entity-details#solution-state)).

## Dokumentation {#documentation}

Der Bereich *Dokumentation* auf der Seite einer Lösung listet die Dokumente der Entitäten, die die Lösung überarbeitet (siehe [In einer Lösung](./entity-documentation#in-einer-losung)). Jeder Eintrag zeigt die Entität oder die vorgeschlagene Entität, die Dokumentensammlung, die Zahl der geänderten Kapitel, die Zahl der Dokumentationskonflikte und eine Warnung für jede andere aktive Lösung, die dieselbe Dokumentation überarbeitet. *Öffnen* öffnet das Dokument im Stand der Lösung; mit `solution:write` löscht *Änderungen verwerfen* das Dokument nach einer Bestätigung, solange die Lösung nicht abgeschlossen ist, und die Dokumentation im Repository bleibt, wie sie ist. In einer Lösung, die auf ein Plateau hinarbeitet, zeigt ein Eintrag außerdem, wie viele Kapitel die Lösung, aus der er kopiert wurde, seither geändert hat, und ein Eintrag, der *Nicht mehr in der Baseline* ist, bietet *Einer anderen Entität zuordnen* und *Änderungen verwerfen* (siehe [In einer Plateau-Lösung](./entity-documentation#in-einer-plateau-losung)). Die Liste zeigt 50 Einträge und lädt mit *Mehr laden* weitere.

## Live schalten {#go-live}

Ist die Initiative umgesetzt, übernimmt *Live schalten* die Lösung ins Repository. Das braucht `solution:write` und wird angeboten, bis die Lösung umgesetzt oder archiviert ist. Eine Lösung, die auf ein [Plateau](./plateaus) hinarbeitet, hat kein eigenes *Live schalten*: Sie geht mit ihrem Plateau live, und ihre Seite verlinkt es.

1. OEA prüft, ob ein Feld, das die Lösung ändert, nach dem Erfassen im Repository geändert wurde. Nur ein solches Feld ist ein Konflikt; eine Änderung eines anderen Felds der Entität bleibt erhalten. Für jeden Konflikt zeigt der Dialog *Konflikte auflösen* den Wert beim Erfassen und lässt dich den aktuellen Wert behalten, den Wert der Lösung übernehmen oder einen eigenen Wert eingeben. *Übernehmen* speichert deine Wahl in der Änderung.
2. Eine Bestätigung zeigt, wie viele Entitäten angelegt, geändert und stillgelegt werden, wie viele Verbindungen stillgelegter Entitäten mit stillgelegt werden und wie viele Dokumente in die Dokumentation im Repository übernommen werden. Steht ein Dokument der Lösung im Konflikt mit einer Änderung des Repository, nennt die Bestätigung jeden [Dokumentationskonflikt](./entity-documentation#in-einer-losung) mit *Auflösen*, das das Merge-Fenster öffnet; *Live schalten* ist möglich, sobald keiner mehr übrig ist. Das Live-Schalten kann nicht rückgängig gemacht werden.
3. Nach *Live schalten* stehen neue Entitäten im Repository, geänderte Entitäten haben die neuen Werte, und stillgelegte Entitäten samt ihren Verbindungen sind aus dem Repository gelöscht; ihre Historie bleibt. Die Lösung ist *Umgesetzt* und kann nicht mehr geändert werden.

Wurde eine Entität einer Änderung aus dem Repository gelöscht, ist die Änderung mit *Entität gelöscht* markiert, die Bestätigung nennt sie, und das Live-Schalten ist nicht möglich: Entferne die Änderung oder stelle die Entität wieder her (siehe [Aus Repository löschen](./diagrams#the-canvas)). Das gilt für Änderungen, die eine Entität ändern, und für solche, die sie ausser Betrieb nehmen.

Werte, die nicht mehr zum Metamodell passen, zum Beispiel eine Pflichteigenschaft, die nach dem Erfassen hinzukam, halten das Live-Schalten nicht auf. Sie werden übernommen und auf der Seite der Lösung unter *Offene Punkte* geführt.

Hat die Lösung nach einer [Metamodell-Änderung](../administration/metamodel-editing#removing-a-property) eine Eigenschaft als Snapshot behalten, listet der Dialog *Konflikte auflösen* auch jeden Wert davon, mit *Wert verwerfen* oder *Später als offenen Punkt lösen*. Auch diese Werte halten das Live-Schalten nicht auf.

## Offene Punkte {#open-issues}

Ein offener Punkt sperrt seine Entität, bis er aufgelöst ist: Niemand kann die Entität im Repository ändern, eine frühere Version wiederherstellen oder in einer Lösung eine Änderung oder Stilllegung davon erfassen, und keine andere Lösung, die sie ändert, kann live gehen. Der Katalog markiert die Entität, und ihre [Änderungshistorie](./change-history) nennt den Punkt mit einem Link zur Lösung.

Die Liste *Offene Punkte* zeigt jeden Punkt mit seinem Status. Mit `solution:write` oder mit `entity:write` und den Schreibrollen der Werte wählst du *Auflösen*:

- Gib für jeden Punkt einen gültigen Wert ein. Ein fehlender Pflichtwert braucht einen Wert.
- Bei einem ungültigen Wert einer optionalen Eigenschaft löst auch *Wert entfernen* den Punkt.
- Bei einem Wert, der nicht mehr im Metamodell ist, löst *Behaltenen Wert verwerfen* den Punkt. Willst du ihn behalten, ordne die Eigenschaft wieder zu (oder nimm den Wert wieder in die Auswahlliste auf) und gib dann den Wert ein.

*Übernehmen* schreibt die Werte als neue Version jeder Entität. Ein Punkt gilt auch als aufgelöst, wenn das Metamodell seinen Wert gültig macht, zum Beispiel wenn eine Pflichteigenschaft optional wird; die Liste zeigt dann *Durch das Metamodell aufgelöst*.

## Vergleichen

*Vergleichen* im Bereich *Änderungen* öffnet den Vergleich der Lösung. Für jede Änderung zeigt er die Entität, wie sie jetzt im Repository steht, den *Ist-Stand*, neben ihrem Zustand nach der Lösung, dem *Soll-Stand*. Entitäten ohne Änderung erscheinen nicht. Auf einem schmalen Bildschirm stehen die beiden Stände untereinander.

<Screenshot name="solution-diff" alt="Vergleich einer Lösung mit neuen, geänderten und auslaufenden Entitäten" />

- **Neu:** Der Ist-Stand sagt "Existiert noch nicht"; der Soll-Stand zeigt die neue Entität mit ihren Werten.
- **Geändert:** Beide Stände zeigen jedes Feld mit einem Wert. Die Felder, die die Lösung ändert, sind hervorgehoben und als geändert markiert; die übrigen Felder erscheinen gedämpft und bleiben, wie sie sind.
- **Ausser Betrieb:** Der Soll-Stand sagt "Ausser Betrieb" und zeigt die Entität durchgestrichen.
- **Im Repository seit dem Erfassen geändert:** Eine Änderung hält beim Speichern die Werte vor der Änderung fest. Steht heute ein anderer Wert im Repository, zeigt der Ist-Stand den heutigen Wert mit diesem Hinweis. Prüfe, ob die Änderung noch passt.
- **Nicht mehr im Repository:** Die Entität wurde gelöscht, nachdem die Änderung erfasst wurde; der Ist-Stand ist leer.

Werte, die du nicht lesen darfst, erscheinen als verborgen. Der Vergleich wird bei jedem Öffnen neu berechnet; *Aktualisieren* lädt ihn erneut, etwa wenn jemand anderes eine Änderung erfasst hat. Er zeigt jeweils 50 Änderungen; *Weitere laden* fügt die nächsten 50 hinzu.

## Parallele Änderungen {#parallel-changes}

Oft laufen mehrere Vorhaben gleichzeitig. Ändert eine andere aktive Lösung eine Entität oder nimmt sie ausser Betrieb, die auch deine Lösung ändert oder ausser Betrieb nimmt, warnt dich OEA, damit du dich vor dem Go-live mit ihrer verantwortlichen Person abstimmen kannst. Eine Lösung ist aktiv, bis sie umgesetzt oder archiviert ist. Neue Entitäten kollidieren nie, weil sie noch nicht im Repository stehen.

- **An der Änderung:** Ihre Zeile unter *Änderungen* sagt für jede andere Lösung "Wird auch in '…' geändert (verantwortlich: …)"; der Name öffnet diese Lösung. Der Vergleich zeigt denselben Hinweis auf der Karte der Entität.
- **Oben auf der Lösung:** Ein Hinweis zählt die Änderungen, die auch andere aktive Lösungen betreffen.
- **Beim Speichern:** Nimmst du eine Entität ausser Betrieb oder änderst sie, und eine andere Lösung ändert sie auch, zeigt ein Hinweis die Namen der anderen Lösungen. Schliesse ihn, wenn du ihn gelesen hast; die Warnung an der Änderung bleibt.
- **In der Ausgangslage:** Eine Entität, die eine andere aktive Lösung ändert, ist mit "In … anderen Lösungen geändert" und deren Namen markiert, schon bevor du etwas erfasst. Diese Markierung erscheint nur für die Entitätstypen, für die deine Metamodell-Administration sie eingeschaltet hat (siehe [Parallele Änderungen in der Ausgangslage](../administration/metamodel-editing#parallel-changes)).

Die Warnung blockiert nie eine Änderung. Sie wird bei jedem Öffnen der Lösung neu berechnet und verschwindet daher, sobald die andere Lösung umgesetzt oder archiviert ist oder ihre Änderung entfernt.

## Über die API

```bash
curl "${auth[@]}" -d '{"name": "ERP Extension Logistics", "description": "Goal: warehouse logistics in the ERP."}' \
  "$OEA/solutions"
curl "${auth[@]}" "$OEA/solutions"
# $SOLUTION ist die "id" einer Lösung aus der Liste
curl "${auth[@]}" "$OEA/solutions/$SOLUTION/landscape?q=erp&pageSize=50"
# Entität 42 der Ausgangslage ausser Betrieb nehmen, dann die Änderungen auflisten und entfernen
curl "${auth[@]}" -d '{"deltaType": "retiring", "entityId": 42}' "$OEA/solutions/$SOLUTION/deltas"
curl "${auth[@]}" "$OEA/solutions/$SOLUTION/deltas?pageSize=50"
# die Version der Änderung steht in der Liste; eine Änderung braucht sie als If-Match
VERSION=$(curl "${auth[@]}" "$OEA/solutions/$SOLUTION/deltas?pageSize=50" | jq --arg id "$DELTA" '.items[] | select(.id == $id) | .version')
curl "${auth[@]}" -X DELETE -H "If-Match: \"$VERSION\"" "$OEA/solutions/$SOLUTION/deltas/$DELTA"
# Entität 43 ändern: ihre aktuellen Werte, dann der neue Wert einer Eigenschaft
curl "${auth[@]}" "$OEA/solutions/$SOLUTION/landscape/43"
curl "${auth[@]}" -d '{"deltaType": "modified", "entityId": 43, "properties": [{"propertyDefId": "'"$RELEASE"'", "value": "v5"}]}' \
  "$OEA/solutions/$SOLUTION/deltas"
# der Vergleich von Ist- und Soll-Stand
curl "${auth[@]}" "$OEA/solutions/$SOLUTION/diff?pageSize=50"
```

`GET /solutions/{id}/go-live` zeigt, was das Live-Schalten tun würde: die Zahlen, die Feldkonflikte in `conflicts` und die `violations`, die zu offenen Punkten werden. Jede Änderung hat eine `version` (auch das `ETag` der Antworten von `PUT` und der Auflösung); `PUT` und `DELETE /solutions/{id}/deltas/{deltaId}` und die Auflösung brauchen sie als `If-Match` (siehe [der Versions-Roundtrip](../api/#versions)), und die Konflikte der Vorschau tragen sie als `deltaVersion`. `POST /solutions/{id}/deltas/{deltaId}/resolution` mit `{"fields": [{"field": "…", "choice": "current" | "delta" | "value", "value": "…"}]}` löst Konflikte auf; ein Feld ohne Konflikt wird mit 422 und seinem Namen beantwortet. `POST /solutions/{id}/go-live` schaltet die Lösung live; solange ein Konflikt offen ist, lautet die Antwort 409 `merge-required` mit den `conflicts`, für eine umgesetzte oder archivierte Lösung 409 `solution-completed`. `GET /solutions/{id}/open-issues` listet die offenen Punkte mit `status` und `resolution`. `POST /solutions/{id}/open-issues/resolution` mit `{"resolutions": [{"issueId": "…", "value": "…"}, {"issueId": "…", "remove": true}]}` löst bis zu 200 Punkte auf einmal; abgelehnte Punkte nennt die Antwort 422, und dann ändert sich nichts. Ein Schreibzugriff auf eine gesperrte Entität wird mit 409 `entity-blocked` und den Entitäten samt Punkten beantwortet.

`POST /solutions` antwortet mit 201 und der Lösung, mit 422 und `name` bei einem leeren oder vergebenen Namen und mit 403 ohne `solution:write`. Jedes Anlegen wird im Audit-Log als `solution.created` festgehalten.

`GET /solutions/{id}/landscape` liefert eine Seite der Ausgangslage mit der Gesamtzahl und, falls es eine weitere Seite gibt, einem `nextCursor`; schicke ihn als `cursor` zusammen mit `page` + 1, um die nächste Seite zu laden. `metatypeId` filtert nach Metatyp.

`POST /solutions/{id}/deltas` erfasst eine Änderung: `{"deltaType": "retiring", "entityId": …}` oder `{"deltaType": "new", "metatypeId": …, "name": …, "description": …, "properties": [{"propertyDefId": …, "value": "…"}]}` mit den Werten als Text, wie beim Schreiben einer Entität. Die Antwort ist 201 mit der Änderung, 422 mit `invalidFields` und einer Meldung pro Feld in `errors`, 403 bei einem eingeschränkten Wert, den du nicht schreiben darfst, und 409 bei einer abgeschlossenen Lösung. Hinzufügen und Entfernen werden im Audit-Log als `solution.delta-added` und `solution.delta-removed` festgehalten, ohne die Eigenschaftswerte.

Eine Änderung einer bestehenden Entität ist `{"deltaType": "modified", "entityId": …, "name": …, "description": …, "properties": […]}` mit nur den neuen Werten; die Antwort enthält `changes` mit dem festgehaltenen Wert `before` und dem neuen Wert `after` jedes Felds. `PUT /solutions/{id}/deltas/{deltaId}` mit `name`, `description` und `properties` ersetzt die Änderungen und wird als `solution.delta-updated` festgehalten. Bei einer neuen Entität ersetzt derselbe Aufruf ihren ganzen Inhalt: `name` ist Pflicht, eine nicht gesendete `description` oder Eigenschaft wird entfernt, und `metatypeId` lässt sich nicht ändern. Die Änderung nennt dann `createdBy` und je Feld in `fieldEditors` die Person, die es zuletzt geändert hat; ein Aufruf ohne Unterschied ändert nichts und schreibt kein Ereignis. `GET /solutions/{id}/landscape/{entityId}` liefert eine Entität der Ausgangslage mit ihren aktuellen Werten.

`GET /solutions/{id}/deltas` und `GET /solutions/{id}/diff` liefern eine Seite, mit `page` und `pageSize` (1 bis 200, Standard 50), der Zahl der Änderungen pro Typ in `counts` und, falls es eine weitere Seite gibt, einem `nextCursor`, den du als `cursor` zusammen mit `page` + 1 schickst. Jeder Eintrag des Vergleichs enthält die `fields` der Entität mit ihrem Wert `current` und `target`, `changed` für ein Feld, das die Lösung ändert, und `catalogChanged` für ein Feld, dessen festgehaltener Wert vom Repository abweicht; `inCatalog` ist falsch für eine neue Entität und für eine inzwischen gelöschte.

Jede Änderung und jeder Eintrag des Vergleichs enthält `conflicts`: die anderen aktiven Lösungen, die dieselbe Entität ändern, jeweils mit `solutionId`, `solutionName`, `status`, `ownerId`, `ownerName` und dem `deltaType` ihrer Änderung, nach Name sortiert; für eine neue Entität ist die Liste leer. Auch die Antworten von `POST` und `PUT` enthalten sie. `conflicted` in der Liste der Änderungen zählt die Änderungen mit mindestens einem Konflikt, über alle Seiten. In der Ausgangslage listet `parallelChanges` sie für die Entitätstypen, die parallele Änderungen zeigen, und ist sonst leer.
