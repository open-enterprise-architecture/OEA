---
title: Kataloge
covers:
  screens: [SCR-020, SCR-028]
  stories: [US-046, US-047, US-048, US-049, US-050, US-051, US-052, US-053, US-069, US-080, US-167, US-168, US-181, US-184, US-190]
---

# Kataloge

Ein Katalog ist eine wiederverwendbare Tabellenansicht des Repositorys. Er zeigt die Entitäten eines Entitätstyps als Zeilen. Du brauchst die Berechtigung `entity:read` (zum Beispiel die Rolle `viewer`), um Kataloge zu sehen und persönliche anzulegen; geteilte Kataloge brauchen `catalog:manage` (Rolle `enterprise-architect`).

Der Explorer ordnet Kataloge in Ordnern; *In Navigation einordnen* auf einem Katalog fügt ihn dort ein (siehe [Navigationsbaum](./navigation)).

## Katalog anlegen

1. Wähle *Kataloge* im Menü *Repository*, dann *Neuer Katalog*.
2. Fülle den Dialog *Neuer Katalog* aus:

   | Feld | Bedeutung |
   |---|---|
   | Name | Pflicht; eindeutig in der Instanz, unabhängig von Groß- und Kleinschreibung |
   | Beschreibung | optional, bis zu 1000 Zeichen |
   | Primärer Entitätstyp | Pflicht; seine Entitäten werden die Zeilen der Tabelle |
   | Sichtbarkeit | *Geteilt*: für alle Benutzer der Instanz sichtbar (braucht die Berechtigung, Kataloge zu verwalten); *Persönlich*: nur für dich sichtbar |
   | Standard-Verknüpfungsmodus | *Zusammengefasst*: eine Zeile pro Entität, verknüpfte Entitäten in einer Zelle; *Zeilen*: eine Zeile pro verknüpfter Entität. Gilt für später hinzugefügte Joins |

<Screenshot name="catalog-create" alt="Dialog Neuer Katalog mit Name, Beschreibung, Entitätstyp und Sichtbarkeit" />

3. Wähle *Katalog anlegen*. Der neue Katalog öffnet sich.

Ist der Name schon vergeben, sagt dir das der Dialog; wähle einen anderen Namen. Ohne die Berechtigung, Kataloge zu verwalten, ist *Geteilt* nicht wählbar.

## Katalog durchsehen {#browse}

Die Liste *Kataloge* zeigt jeden Katalog, den du sehen darfst, markiert mit *Geteilt* oder *Persönlich*. Öffne einen, um seine Tabelle zu sehen:

<Screenshot name="catalogs" alt="Liste der Kataloge" />

<Screenshot name="catalog-table" alt="Tabelle eines Katalogs mit Anwendungskomponenten" />

*Historie* in einer Zeile öffnet die [Änderungshistorie](./change-history) der Entität. Es ist ein Link: Mit gedrückter Strg-, Umschalt- oder Alt-Taste oder mit der mittleren Maustaste öffnet dein Browser ihn so, wie er jeden Link öffnet, zum Beispiel in einem neuen Tab.

Ein Warnzeichen neben *Historie* markiert eine Entität mit [offenen Punkten](./solutions#open-issues) einer Lösung. Sie kann erst geändert werden, wenn sie aufgelöst sind; ihre Änderungshistorie nennt sie.

Ein Verbotszeichen neben *Historie* markiert eine Entität, die ein verbotenes Produkt einsetzt: *Eingesetztes Produkt ist verboten – Migration erforderlich*. Die Markierung erscheint nur, wo du den Governance-Status des Produkts ohne Override-Rolle lesen darfst; siehe [Governance-Hinweise](./continuum#governance).

- Namen von Entitätstypen, Spaltenköpfe und Werte von Enum-Eigenschaften erscheinen in deiner Sprache, wo deine Organisation sie übersetzt hat (siehe [Dein Profil](./login#your-profile)).
- Solange keine Spalten konfiguriert sind (siehe [Spalten konfigurieren](#configure-columns)), zeigt die Tabelle die Spalten *Name* und – wenn der Entitätstyp die Eigenschaft *Status* hat – *Status*.
- Werte einer Aufzählungs-Eigenschaft wie *Status* werden in der Reihenfolge der Werte sortiert, nicht alphabetisch; Einträge ohne Wert kommen zuletzt.
- Klicke auf einen Spaltenkopf, um zu sortieren: aufsteigend, absteigend und zurück zur Standardreihenfolge.
- Die Tabelle zeigt 50 Einträge pro Seite; mit der Seitennavigation unter der Tabelle wechselst du zwischen den Seiten. Daneben sagt eine Zeile wie *Seite 2 von 5 · 237 Einträge*, wo du bist und wie viele Einträge die Filter passieren.
- Sortierung und Seite sind Teil der Adresse der Seite. Zurücknavigation, Neuladen oder ein geteilter Link stellen dieselbe Ansicht wieder her; ungültige Werte in der Adresse werden ignoriert, und die erste Seite wird in der Standardreihenfolge gezeigt.
- Hat der Entitätstyp noch keine Entitäten, zeigt die Tabelle *Keine Einträge gefunden*.
- Eine Spalte zu einer Eigenschaft, deren Werte du nicht sehen darfst, zeigt ein Schloss im Spaltenkopf und leere Zellen; du kannst nicht nach ihr sortieren oder filtern (siehe [Sichtbarkeit von Eigenschaften](../administration/property-visibility)). Mit einer [Override-Rolle](../administration/property-visibility#override-roles) siehst du alle Werte, und die Abfrage wird im Audit-Log festgehalten.
- Eine Spalte zu einer verbindungsbasierten Eigenschaft zeigt den Wert nur in den Zeilen von Entitäten, die mit deinem Element verbunden sind, und in den anderen eine leere Zelle. Beim Sortieren stehen die leeren Zellen zuletzt, und ein Filter auf einen Wert findet nur Zeilen, in denen du ihn siehst.
- Eine Abfrage, die länger dauert als die Zeitgrenze deiner Installation (standardmäßig 10 Sekunden), wird abgebrochen, und die Tabelle zeigt *Die Abfrage hat zu lange gedauert*. Schränke die Filter ein oder schalte Joins auf kompakt und versuche es erneut.
- Den persönlichen Katalog einer anderen Person kannst du nicht öffnen; er verhält sich wie ein Katalog, den es nicht gibt (*Katalog nicht gefunden*).

Über die API liefert `GET /catalogs/{id}/query` dieselben Zeilen mit den Parametern `page` (ab 0), `pageSize` (1–200, Standard 50) und `sort` (`{field}:{asc|desc}`).

- Eine Seite mit einer Folgeseite trägt `nextCursor`. Sende ihn als `cursor` zusammen mit `page` + 1, um die nächste Seite schneller zu lesen; Zeilen und Gesamtzahl sind dieselben wie mit `page` allein.
- Ein Cursor gilt nur für dieselbe Abfrage (Spalten oder Ansicht, Sortierung, Join-Modi, Filter, Seitengröße) und bis sich der Katalog ändert oder das Backend neu startet. Sonst antwortet die Abfrage mit 400 und `cursor` in `invalidFields`; wiederhole sie ohne Cursor.
- Eine Spalte, deren Eigenschaft du nicht lesen darfst, hat `readable: false` und `null` als Werte; Sortieren oder Filtern nach ihr antwortet mit 400. Eine verbindungsbasierte Spalte ist `readable: true`, wenn dein Konto mit einem Element verknüpft ist, mit `null` in den Zeilen außerhalb deines Bereichs.
- Eine Abfrage über der Zeitgrenze antwortet mit 503 und dem Problemtyp `urn:oea:problem:query-timeout` (*Query took too long*).

### Details anzeigen {#show-details}

Klicke mit der rechten Maustaste auf den Namen einer Entität in einer Zeile, oder fokussiere ihn und drücke Umschalt+F10, und wähle *Details anzeigen*, um ihre Werte, Verbindungen, Diagramme, Herkunft und Historie in einem Fenster zu lesen, ohne den Katalog zu verlassen (siehe [Entitätsdetails](./entity-details)). Auch die Namen verbundener Entitäten bieten es. Die Zeilen eines Verbindungskatalogs sind Verbindungen, die keine Herkunft haben. Das [Portal](./portal) zeigt schlichte Namen.

## Entität hinzufügen {#add-entity}

Mit `entity:write` legst du Entitäten direkt in der Tabelle an.

<Screenshot name="catalog-new-row" alt="Katalog mit einer neuen Zeile oben und derselben neuen Entität im Eigenschaftenbereich" />

1. Wähle das Plus oben im Katalog. Eine neue Zeile öffnet sich mit dem Fokus im Namen, und der Eigenschaftenbereich zeigt dieselbe neue Entität.
2. Fülle die Zeile aus. Mit Tab und Umschalt+Tab wechselst du zwischen den Spalten; eine Spalte, die du hier nicht ausfüllen kannst, etwa *Externe ID*, zeigt einen Strich und wird übersprungen.
3. Fülle im Bereich rechts aus, was keine Spalte hat. Pflichtfelder und Pflichtverbindungen tragen einen Stern. Bei einer Pflichtverbindung suchst du die Entität am anderen Ende, zum Beispiel die Domäne einer Anwendung.
4. Drücke in der Zeile Enter, um zu speichern und mit der nächsten leeren Zeile weiterzumachen, oder wähle *Speichern*, um zu speichern und die Zeile zu schließen.

- **Solange etwas fehlt, wird nichts gespeichert.** Die Zeile zählt es unter *Es fehlt noch* auf; ein Eintrag führt zu seinem Feld. Die Entität und ihre Verbindungen werden zusammen gespeichert oder gar nicht.
- **Den Namen gibt es schon:** Die Zeile nennt die Entitäten des Typs mit demselben Namen. Nimm einen anderen Namen, oder wähle *Trotzdem anlegen*.
- **Verwerfen:** Esc in der Zeile oder *Verwerfen* entfernt sie. Schließt du das Register, verlässt du die Seite oder meldest du dich mit einer ausgefüllten Zeile ab, kommt zuerst eine Frage.
- Verbirgt ein Filter oder die Seite die neue Entität, sagt ein Hinweis, dass sie gespeichert ist.
- Eine neue Entität bekommt den Entitätstyp des Katalogs. Ein [Verbindungskatalog](#connection-catalogs) hat kein Plus; Verbindungen zeichnest du in einem [Diagramm](./diagrams).

Über die API legt `POST /entities` eine Entität mit ihren `properties` und bis zu 20 `connections` (`connectionMetatypeId`, `direction`, `entityId`) an. Die Antwort ist 201 mit der ID oder 422 mit `errors`; dann ist nichts geschrieben. Für viele Entitäten oder solche mit externer ID nimmst du [den Batch](./entities-batch).

## In der Tabelle bearbeiten {#edit-cells}

Mit `entity:write` änderst du Name, Beschreibung und Werte bestehender Entitäten direkt in der Tabelle.

<Screenshot name="catalog-edit-cell" alt="Katalog mit dem zum Bearbeiten geöffneten Namen einer Entität in der Tabelle" />

1. Klicke eine Zelle an, oder gehe von einem Namen mit den Pfeiltasten zu ihr.
2. Drücke F2 oder Enter. Die Zelle wird zum Eingabefeld, und der Eigenschaftenbereich zeigt die Entität.
3. Ändere den Wert und drücke Enter, oder Tab, um mit der nächsten Zelle weiterzumachen. Auch ein Klick daneben speichert.

| Taste | Wirkung |
|---|---|
| F2 oder Enter auf einer Zelle | bearbeitet sie |
| Enter beim Bearbeiten | speichert; bei einer Auswahlliste öffnet es die Liste |
| Umschalt+Enter | neue Zeile in einem Text |
| Tab, Umschalt+Tab | speichert und bearbeitet die nächste oder vorherige Zelle, die du ändern darfst, auch in der nächsten Zeile |
| Esc | stellt den alten Wert wieder her |
| Pfeiltasten auf einer Zelle | gehen zur nächsten Zelle |

Jeder geänderte Wert ist eine neue Version der Entität, wie im [Eigenschaftenbereich](./interface#edit-in-panel). Ein Doppelklick öffnet weiterhin die Änderungshistorie.

- **Eine Zelle öffnet sich nicht:** Sie sagt, warum. Einen Wert einer [verbundenen](#joins) Entität änderst du dort, Felder wie *Externe ID* setzt das System, und ein Paket sperrt Name und Beschreibung einer importierten Entität.
- **Ein Wert wird nicht angenommen:** Nichts wird gespeichert, und die Zelle bleibt mit der Begründung offen. Das passiert auch, wenn der Entität ein anderer Pflichtwert oder eine Pflichtverbindung fehlt; ergänze sie im Eigenschaftenbereich. Bis die Zelle gespeichert ist oder du Esc drückst, kannst du nicht sortieren, filtern oder blättern.
- **Jemand anderes hat denselben Wert geändert:** Die Zelle zeigt den anderen Wert mit *Übernehmen* und *Meinen behalten*. Dein nächstes Speichern schreibt deinen Wert.
- Solange eine Zelle offen ist, bleiben die Zeilen an ihrem Platz. Eine geänderte Zeile wandert erst an ihren Platz in der Sortierung oder aus dem Filter, wenn du die Zelle schließt.

## Änderungen anderer erscheinen live {#live}

Ein geöffneter Katalog folgt den Änderungen anderer Personen ohne Neuladen. Legt jemand eine Entität an, ändert oder löscht sie und führt der Katalog diese Entität auf oder verbindet sie per Join, liest die Tabelle die aktuelle Seite innerhalb von etwa 2 Sekunden neu. Neue und geänderte Zeilen werden 3 Sekunden lang eingefärbt, eine entfernte Zeile verschwindet; eine Statusmeldung wie *Aktualisiert: eine Änderung* wird für Screenreader angesagt, höchstens alle 10 Sekunden. Deine Filter, die Sortierung, die Seite, die Scrollposition und der Fokus bleiben erhalten. Ändert jemand die Spalten oder den Namen des Katalogs, zeigt die Seite auch das; wird der Katalog gelöscht oder darfst du ihn nicht mehr lesen, steht dort *Katalog nicht gefunden*.

Die Seite liest nicht, solange ein Dialog oder die [Entitätsdetails](./entity-details) offen sind oder ein Speichern läuft; sie liest einmal, wenn das endet. Ein Tab im Hintergrund liest, sobald du zu ihm zurückkehrst. Ist die Verbindung für Live-Aktualisierungen länger als 10 Sekunden unterbrochen, zeigt die Seite *Live-Aktualisierungen sind unterbrochen*; du kannst weiterarbeiten, und die Tabelle aktualisiert sich wieder, sobald die Verbindung zurück ist. Das erneute Lesen folgt deinen Berechtigungen und der [Sichtbarkeit von Eigenschaften](../administration/property-visibility) wie jedes andere Lesen. Deine Administration findet die Live-Verbindung in der [Installationsanleitung](../setup/installation#live-updates).

Wer den Katalog sonst noch geöffnet hat, erscheint als Avatare mit Initialen in der Kopfzeile neben dem Status der Live-Aktualisierung; der Name steht im Tooltip bei Hover oder Fokus. Bis zu fünf Avatare werden gezeigt, danach öffnet *+N* die vollständige Liste. Solange du allein bist, ist die Liste leer und nimmt keinen Platz ein. Wer den Katalog in zwei Tabs offen hat, erscheint einmal. Du siehst die Namen aller, die den Katalog lesen dürfen; dein eigener persönlicher Katalog ist nur dir geöffnet.

## Gelöschte Zeilen anzeigen {#show-deleted}

Mit der Berechtigung `entity:restore` (Rolle `enterprise-architect`) fügt der Schalter *Gelöschte anzeigen* über der Tabelle die gelöschten Entitäten des Entitätstyps des Katalogs als Zeilen hinzu. Eine gelöschte Zeile ist ausgegraut und mit *Gelöscht* und dem Zeitpunkt des Löschens markiert; sie hat statt *Historie* die Aktion *Wiederherstellen*. Wähle *Wiederherstellen*, bestätige, und die Zeile wird zu einer aktiven; ein Hinweis nennt, was sonst noch zurückkam und was gelöscht blieb (siehe [Gelöschte Entitäten](./deleted-entities#restore-an-entity)). Wurde die Entität inzwischen wiederhergestellt oder geändert, meldet die Seite das und aktualisiert die Zeilen.

- Die Spalten, ihre Sichtbarkeit, die Filter, die Sortierung und das Blättern funktionieren wie bei den anderen Zeilen, und die gezählten Einträge enthalten die gelöschten Zeilen.
- Der Schalter ist Teil der Adresse der Seite (`deleted=1`), wie Sortierung und Seite; ohne die Berechtigung wird der Wert ignoriert. Er wird nicht in einer [Ansicht](#views) gespeichert: Eine Ansicht zu öffnen zeigt nur aktive Zeilen.
- Joins zeigen nur aktive Verbindungen und aktive verknüpfte Entitäten, eine gelöschte Zeile hat daher keine Join-Ergebnisse; im Modus *Zeilen* behält sie eine Zeile ohne Ergebnisse, und ein Filter auf eine Spalte eines Joins findet sie nicht.
- In einem [Verbindungskatalog](#connection-catalogs) zeigt eine gelöschte Verbindung die Quelle und das Ziel, die sie hatte, auch wenn diese gelöscht sind. Eine solche Verbindung kann nicht vor ihren Endpunkten wiederhergestellt werden; die Seite meldet das.
- Portale, Dashboards und jeder Katalog ohne den Schalter zeigen nur aktive Zeilen.

Über die API liefert `GET /catalogs/{id}/query?includeDeleted=true` die gelöschten Zeilen mit; sie braucht `entity:restore` und antwortet ohne diese Berechtigung mit 403. Eine gelöschte Zeile trägt `deleted: true`, `deletedAt` und ihre `version`, die das `If-Match` von `POST /entities/{id}/undelete` ist; aktive Zeilen tragen keines der drei. Ein Cursor einer Abfrage mit anderem `includeDeleted` wird mit 400 abgelehnt, der `cursor` nennt.

## Als CSV exportieren {#export}

Die Schaltfläche *Als CSV exportieren* über der Tabelle lädt das, was die Seite zeigt, als CSV-Datei herunter, für Menschen ohne Zugang zu OEA. Du brauchst `entity:read`, wie für den Katalog selbst.

- **Inhalt der Datei:** die angezeigten Spalten in ihrer Reihenfolge, ohne Spalte für die ID, und die Zeilen **aller** Seiten, mit der gespeicherten Ansicht, den Filtern, den Join-Modi und der Sortierung der Seite. Ohne passende Zeile enthält die Datei nur die Kopfzeile. Ist *Gelöschte anzeigen* eingeschaltet, enthält die Datei auch die gelöschten Zeilen, ohne Kennzeichnung, denn sie hat nur die angezeigten Spalten; das braucht `entity:restore`.
- **Joins:** Eine Spalte eines Joins heißt *Join-Name: Spalte*. Im Modus *Zusammengefasst* stehen die verknüpften Werte in einer Zelle, getrennt durch ein Semikolon und ein Leerzeichen (`;`); im Modus *Zeilen* hat jede verknüpfte Entität eine Zeile, wie auf der Seite.
- **Sprache:** Überschriften und Werte von Aufzählungen stehen in der Sprache der Oberfläche, wie die Seite sie zeigt (Französisch und Italienisch fallen bei den festen Überschriften wie *Name* und *Beschreibung* auf Englisch zurück); eine Überschrift, die du für die Spalte festgelegt hast, steht so in der Datei, wie du sie festgelegt hast.
- **Format:** UTF-8 mit Byte Order Mark, durch Kommas getrennt, ein Zeilenumbruch (CRLF) je Zeile; Zellen mit einem Komma, einem Anführungszeichen oder einem Zeilenumbruch stehen in Anführungszeichen. Ein Text, der mit `=`, `+`, `-`, `@`, einem Tabulator oder einem Wagenrücklauf beginnt, erhält ein Apostroph davor, damit eine Tabellenkalkulation ihn nicht als Formel ausführt; eine Spalte mit Zahlen bleibt unverändert. Die Datei heißt nach dem Katalog und dem Datum, zum Beispiel `application-inventory-2026-12-30.csv`.
- **Eingeschränkte Werte:** Die Datei folgt wie die Seite der [Sichtbarkeit von Eigenschaften](../administration/property-visibility): Eine Spalte zu einer Eigenschaft, die du nicht lesen darfst, steht mit ihrer Überschrift und leeren Zellen in der Datei. Mit einer [Override-Rolle](../administration/property-visibility#override-roles) enthält die Datei die Werte, und der Export wird wie eine Abfrage im Audit-Log festgehalten.
- **Grenzen:** Eine Datei enthält höchstens 50.000 Zeilen und 50 MB. Ein längeres Ergebnis wird abgeschnitten; die letzte Zeile lautet *Abgeschnitten nach N Zeilen*, und eine Meldung nennt den Schnitt. Ein Export, der insgesamt länger als 50 Sekunden dauert, wird mit einer Meldung abgebrochen; schränke die Filter ein oder schalte die Joins auf *Zusammengefasst*. Vier Exporte können gleichzeitig auf einer Instanz laufen, der fünfte wird mit der Meldung *Zu viele Exporte* abgewiesen, und eine Person darf 10 Mal pro Minute exportieren (eine [Betreiberin oder ein Betreiber kann das ändern](../administration/operations#rate-limits)).
- **Audit:** Jeder Export wird als `catalog.exported` mit dem Katalog, der Zahl der Zeilen und der Sprache festgehalten, ohne die Werte. Lässt sich das Ereignis nicht schreiben, wird keine Datei gesendet.

Über die API nimmt `GET /catalogs/{id}/export` die Parameter der Abfrage (`sort`, `filter`, `filterMode`, `joinMode`, `view`, `includeDeleted`) und `locale` (`de`, `en`, `fr` oder `it`; ohne Angabe Englisch), aber kein Blättern. Der Header `X-OEA-Truncated: true` kennzeichnet eine abgeschnittene Datei.

## Filter {#filters}

Filter grenzen die Tabelle auf die Einträge ein, die du brauchst, zum Beispiel nur die aktiven Anwendungen. Jede Leserin und jeder Leser eines Katalogs kann Filter setzen; sie ändern nur deine Ansicht, nicht den Katalog.

1. Wähle über der Tabelle *Filter hinzufügen*.
2. Wähle die *Spalte*: jede Spalte der Tabelle, auch die Spalten der Joins (angezeigt als *Join · Spalte*) und in einem [Verbindungskatalog](#connection-catalogs) die Spalten von Quelle und Ziel.
3. Wähle den *Operator*. Angeboten werden nur die Operatoren, die zu den Werten der Spalte passen:

   | Werte der Spalte | Operatoren |
   |---|---|
   | Text (Name, Beschreibung, Text-Eigenschaften) | *ist gleich*, *ist ungleich*, *enthält*, *beginnt mit*, *ist einer von*, *ist keiner von*, *ist leer*, *ist nicht leer* |
   | Aufzählungswerte wie *Status* | *ist gleich*, *ist ungleich*, *ist einer von*, *ist keiner von*, *ist leer*, *ist nicht leer* |
   | Ja oder nein | *ist gleich*, *ist ungleich*, *ist leer*, *ist nicht leer* |
   | Zahlen und Daten (auch *Angelegt*, *Geändert* und *Version*) | *ist gleich*, *ist ungleich*, *grösser als*, *kleiner als*, *mindestens*, *höchstens*, *ist leer*, *ist nicht leer* |

4. Gib den *Wert* ein oder wähle ihn aus und wähle *Anwenden*. Bei *ist einer von* und *ist keiner von* wählst du mehrere Aufzählungswerte oder trennst mehrere Textwerte mit Kommas.

Jeder Filter erscheint als Chip über der Tabelle, zum Beispiel *Status ist gleich aktiv*; das *×* eines Chips entfernt ihn. Die Gesamtzahl unter der Tabelle zählt nur die Einträge, die durchkommen, und die Tabelle beginnt wieder auf der ersten Seite.

- Textvergleiche unterscheiden nicht zwischen Gross- und Kleinschreibung. *ist ungleich* und *ist keiner von* behalten auch Einträge ohne Wert.
- Daten werden tageweise verglichen; *Angelegt* und *Geändert* verwenden den Tag in UTC.
- **Join-Spalten:** Ein Filter auf eine Spalte eines Joins behält nur die Einträge mit mindestens einer passenden verknüpften Entität, und der Join zeigt nur die passenden. Ein Join ohne Filter bleibt vollständig.
- **UND oder ODER:** Ab zwei Filtern wählst du *Alle Filter (UND)* oder *Ein Filter (ODER)*. Mit ODER kommt ein Eintrag durch, wenn irgendein Filter zutrifft.
- Eine Tabelle hat höchstens 20 Filter.
- **Die Adresse:** Filter gehören wie Sortierung und Seite zur Adresse der Seite. Zurück-Navigation, Neuladen oder ein geteilter Link zeigen dieselbe gefilterte Ansicht. Einen Filter, den der Katalog nicht anwenden kann, zum Beispiel auf eine entfernte Spalte, lässt die Seite weg und zeigt alle Einträge.

### Gespeicherte Filter

Ein Katalog behält benannte Filter für die Schnellauswahl, zum Beispiel *Nur aktive Systeme*:

- **Speichern:** Wähle mit den gesetzten Filtern *Filter speichern*, gib einen Namen und optional eine Beschreibung ein und wähle *Speichern*. Der Name muss im Katalog eindeutig sein, unabhängig von Gross- und Kleinschreibung. Ein Katalog hat höchstens 50 gespeicherte Filter.
- **Verwenden:** *Gespeicherte Filter* neben den Chips listet sie für alle, die den Katalog lesen. Wählst du einen, ersetzt er die Filter der Tabelle durch seine Bedingungen und sein UND oder ODER.
- **Nicht verfügbar:** Ein gespeicherter Filter auf eine Spalte, die der Katalog nicht mehr zeigt, ist als *nicht verfügbar* markiert und lässt sich nicht wählen. Entfernst du einen Join, entfallen auch die Bedingungen gespeicherter Filter auf seine Spalten, und ein gespeicherter Filter ohne Bedingungen wird entfernt.

Für das Speichern gelten die Regeln für das Konfigurieren eines Katalogs. Ein geteilter Katalog braucht die Berechtigung, Kataloge zu verwalten (`catalog:manage`); in deinem eigenen persönlichen Katalog speicherst du sie selbst. Ohne dieses Recht wird *Filter speichern* nicht angeboten; lege einen persönlichen Katalog an, um eigene Filter zu behalten. Gespeicherte Filter werden im Audit-Trail festgehalten.

Über die API nimmt `GET /catalogs/{id}/query` pro Filter ein `filter={key}:{operator}[:{value}]` entgegen, zum Beispiel `filter=status:eq:active`, `filter=source.name:contains:CRM` oder `filter={joinId}.protocol:in:REST,SOAP`, sowie `filterMode=or`. Der Schlüssel ist der Spaltenschlüssel des Ergebnisses, der Operator einer von `eq`, `neq`, `contains`, `startsWith`, `in`, `notIn`, `isNull`, `isNotNull`, `gt`, `lt`, `gte` und `lte`; ein ungültiger Filter wird mit 400 beantwortet. `POST /catalogs/{id}/filters` speichert einen Filter mit `name`, `description`, `logicalOperator` und `expressions` (`attributePath`, `operator`, `value`), und `DELETE /catalogs/{id}/filters/{filterId}` entfernt ihn. Die Spalten, Joins, gespeicherten Filter und gespeicherten Ansichten eines Katalogs haben zusammen eine `version` (auch das `ETag` von `GET /catalogs/{id}`), und jede Änderung daran braucht sie als `If-Match` (siehe [der Versions-Roundtrip](../api/#versions)); das Speichern einer Ansicht in einem Tab macht daher die Version eines zweiten Tabs ungültig. Hat jemand den Katalog inzwischen geändert, sagt der Dialog oder die Leiste „Changed by someone else meanwhile“ und bietet *Reload* an; deine Eingabe bleibt stehen, bis du neu lädst.

## Ansichten {#views}

Eine Ansicht zeigt einen Katalog so, wie er für eine Aufgabe gebraucht wird, zum Beispiel *Kompaktansicht* mit nur Name und Status der aktiven Anwendungen. Sie behält die Spalten und ihre Reihenfolge, die Filter mit *Alle Filter (UND)* oder *Ein Filter (ODER)*, den Modus jedes Joins und die Sortierung.

- **Ansicht wählen:** *Ansichten* neben den Filtern listet die Ansichten des Katalogs für alle, die ihn lesen. Wählst du eine, zeigt die Tabelle ihre Spalten und übernimmt ihre Filter, Join-Modi und Sortierung. *Alle Spalten* verlässt die Ansicht und behält die Filter.
- **Ansicht anpassen:** Du kannst weiterhin filtern, sortieren und Joins umschalten. Die Tabelle behält die Spalten der Ansicht, und *(geändert)* neben der Auswahl zeigt, dass die Tabelle von der gespeicherten Ansicht abweicht.
- **Die Standardansicht:** Ein Katalog kann eine Ansicht als Standard markieren. Öffnest du den Katalog, zeigt er die Standardansicht, ausser die Adresse enthält schon eine Ansicht, Sortierung, Seite, einen Join-Modus oder Filter. Ein geteilter Link zeigt deshalb immer das, womit er geteilt wurde.
- **Die Adresse:** Die Ansicht gehört wie die Filter und die Sortierung zur Adresse der Seite.

### Ansichten speichern und verwalten

Für Ansichten gelten die Regeln für das Konfigurieren eines Katalogs: Ein geteilter Katalog braucht die Berechtigung, Kataloge zu verwalten (`catalog:manage`); in deinem eigenen persönlichen Katalog speicherst du sie selbst. Ohne dieses Recht werden *Ansicht speichern* und der Dialog *Ansichten* nicht angeboten.

1. Richte die Tabelle ein: Filter, Sortierung und Join-Modi.
2. Wähle *Ansicht speichern*. Gib einen Namen und optional eine Beschreibung ein.
3. Wähle unter *Spalten der Ansicht* die Spalten und mit den Pfeiltasten ihre Reihenfolge. Um Spalten aufzunehmen, die die aktuelle Ansicht ausblendet, wähle zuerst *Alle Spalten*.
4. Wähle *Diese Ansicht beim Öffnen des Katalogs zeigen*, um sie zum Standard zu machen, und dann *Speichern*.

Der Name muss im Katalog eindeutig sein, unabhängig von Gross- und Kleinschreibung. Ein Katalog hat höchstens 20 Ansichten. Filter und eine Sortierung auf Spalten, die du weglässt, werden nicht gespeichert.

Im Dialog *Ansichten* macht *Als Standard* eine andere Ansicht zum Standard; die bisherige verliert die Markierung. Die Papierkorb-Taste entfernt eine Ansicht; war sie der Standard, hat der Katalog danach keinen.

Eine Ansicht, die eine Spalte, einen Join oder eine Sortierspalte nennt, die der Katalog nicht mehr hat, ist als *nicht verfügbar* markiert und lässt sich nicht wählen. Entfernst du einen Join, entfallen auch seine Join-Modi, Filter und Sortierung in den Ansichten. Jede Änderung einer Ansicht wird im Audit-Trail festgehalten.

Über die API speichert `POST /catalogs/{id}/views` eine Ansicht mit `name`, `description`, `columnOrder` (Spaltenschlüssel), `filters` und `filterMode` (wie bei gespeicherten Filtern), `joinModeOverrides`, `sort` und `isDefault`. `PUT` und `DELETE /catalogs/{id}/views/{viewId}` ersetzen und entfernen sie. `GET /catalogs/{id}/query?view={viewId}` zeigt die Spalten der Ansicht; ihre Filter, Modi und Sortierung werden als die üblichen Parameter übergeben.

## Spalten konfigurieren {#configure-columns}

Du bestimmst, welche Attribute ein Katalog zeigt, in welcher Reihenfolge und unter welcher Überschrift. Ein geteilter Katalog verlangt die Berechtigung, Kataloge zu verwalten (`catalog:manage`, Rolle `enterprise-architect`); deinen eigenen persönlichen Katalog konfigurierst du selbst.

1. Öffne den Katalog und wähle *Spalten konfigurieren*.
2. Der Dialog listet alle Attribute des Entitätstyps: die Felder *Name*, *Beschreibung*, *Externe ID*, *Angelegt*, *Geändert* und *Version* sowie alle Eigenschaften, die dem Entitätstyp zugeordnet sind, auch die geerbten.
3. Pro Zeile:
   - *Sichtbar* blendet die Spalte ein oder aus. Eine ausgeblendete Spalte bleibt in der Liste, so kannst du sie später wieder einblenden.
   - *Überschrift* ersetzt den Namen des Attributs in der Tabelle, zum Beispiel *Betriebsstatus* für *Status*.
   - *Sortierbar* bestimmt, ob Lesende nach der Spalte sortieren dürfen.
4. Ändere die Reihenfolge, indem du eine Zeile ziehst, oder mit den Pfeil-Buttons einer Zeile.
5. Wähle unter *Standardsortierung* die Spalte und Richtung, nach der die Tabelle sortiert ist, solange niemand eine Sortierung gewählt hat, oder *Name aufsteigend (keine Vorgabe)*, um nach dem Namen zu sortieren.
6. Wähle *Speichern*. Mindestens eine Spalte muss sichtbar sein.

Eine Eigenschaft, die dem Entitätstyp nicht mehr zugeordnet ist, erscheint als *Nicht verfügbar* und wird beim Speichern entfernt. Jede Änderung wird im Audit-Trail festgehalten.

Über die API ersetzt `PUT /catalogs/{id}/columns` die Liste. Jede Spalte nennt ein Feld (`"field": "name"`, `description`, `externalId`, `createdAt`, `updatedAt`, `entityVersion`) oder eine Eigenschaft (`"propertyDefId": "…"`), mit `displayLabel`, `visible`, `sortable` und höchstens einer `defaultSortDirection` (`asc` oder `desc`). Eine leere Liste stellt die Standardspalten wieder her.

## Katalog teilen oder löschen {#share-or-delete}

Im Kopf eines Katalogs, den du konfigurieren darfst, findest du zwei weitere Aktionen.

**Mit allen teilen** macht aus deinem persönlichen Katalog einen geteilten. Du brauchst die Berechtigung `catalog:manage`. Ein geteilter Katalog lässt sich nicht wieder persönlich machen.

**Löschen** entfernt den Katalog mit Spalten, Joins, Filtern und Ansichten, nach einer Rückfrage. Das lässt sich nicht rückgängig machen. Die Entitäten bleiben. Für einen geteilten Katalog brauchst du `catalog:manage`; deinen eigenen persönlichen Katalog löschst du selbst.

Ein Katalog, den ein [Dashboard](./dashboards) zeigt, wird zunächst nicht gelöscht. Der Dialog nennt die Dashboards:

- Darfst du sie alle löschen, löscht *Katalog und … Dashboards löschen* sie zusammen mit dem Katalog.
- Darfst du eines davon nicht löschen, entferne den Katalog zuerst aus diesem Dashboard oder frage jemanden, der es darf.
- Auch persönliche Dashboards anderer Personen halten den Katalog. Du siehst nur, wie viele es sind, nicht wem sie gehören.

Wer den Katalog gerade offen hat, sieht nach dem Löschen *Katalog nicht gefunden*.

Über die API braucht `DELETE /catalogs/{id}` den Header `If-Match` mit der `version` des Katalogs. Solange ein Dashboard ihn zeigt, ist die Antwort 409 `catalog-in-use` mit den Dashboards in `shownBy`; wiederhole die Anfrage mit `deleteDashboard={id}` für jedes davon, höchstens 100. `PUT /catalogs/{id}` mit `name`, `description` und `"scope": "instance"` teilt einen persönlichen Katalog.

## Joins {#joins}

Ein Join zeigt verbundene Entitäten neben jedem Eintrag des Katalogs, zum Beispiel alle Schnittstellen einer Anwendung. Er folgt einem Verbindungstyp des Metamodells, etwa *Data Flow*. Joins konfigurierst du wie Spalten: Ein geteilter Katalog verlangt die Berechtigung, Kataloge zu verwalten; deinen eigenen persönlichen Katalog konfigurierst du selbst.

1. Öffne den Katalog und wähle *Joins*. Der Dialog listet die Joins des Katalogs.
2. Wähle *Join hinzufügen* und gehe durch die vier Schritte:
   1. *Verbindungstyp*: Angeboten werden nur Verbindungstypen, die den Entitätstyp des Katalogs verbinden.
   2. *Richtung*: *Ausgehend* folgt Verbindungen, die beim Eintrag beginnen, *Eingehend* solchen, die bei ihm enden, *Beide Richtungen* beiden; eine Entität, die in beiden Richtungen erreicht wird, erscheint einmal.
   3. *Zieltyp*: nur Entitätstypen, die der Verbindungstyp an seinem anderen Ende erlaubt.
   4. *Name*, *Standardmodus* und die Spalten des Zieltyps, gewählt wie unter [Spalten konfigurieren](#configure-columns). Der Name wird zur Überschrift über den Spalten des Joins.
3. Wähle *Speichern*. Die Tabelle zeigt den Join als Gruppe von Spalten.

*Bearbeiten* ändert einen Join, *Entfernen* entfernt ihn. Ein Join, dessen Verbindungstyp oder Zieltyp nicht mehr existiert oder die Entitätstypen nicht mehr verbindet, erscheint als *Nicht verfügbar* und fehlt in der Tabelle. Ein Katalog hat höchstens 10 Joins. Jede Änderung wird im Audit-Trail festgehalten.

### Kompakt oder Zeilen

Jeder Join hat in seiner Überschrift den Umschalter *Kompakt / Zeilen*:

- *Kompakt* zeigt eine Zeile pro Eintrag; eine Zelle listet alle verbundenen Entitäten, eine pro Zeile. Ein Eintrag ohne verbundene Entitäten behält seine Zeile mit einer leeren Zelle.
- *Zeilen* zeigt eine Zeile pro verbundener Entität; der Eintrag wiederholt sich. In diesem Modus kannst du auch nach einer Spalte des Joins sortieren, und die Seite zählt Zeilen.

Der Umschalter ändert nur deine Ansicht, nicht den Katalog. Er ist Teil der Adresse der Seite, wie Sortierung und Seite. Stehen mehrere Joins auf *Zeilen*, bekommt jede Kombination ihrer verbundenen Entitäten eine eigene Zeile. Beim Öffnen des Katalogs gilt der *Standardmodus* des Joins, sonst der Standard-Join-Modus des Katalogs.

Über die API fügt `POST /catalogs/{id}/joins` einen Join hinzu, mit `name`, `connectionMetatypeId`, `joinDirection` (`outbound`, `inbound`, `both`), `targetMetatypeId`, `targetColumns` (wie die Spalten, ohne Standardsortierung) und `defaultJoinMode` (`rows`, `aggregate` oder `null`). `PUT` und `DELETE /catalogs/{id}/joins/{joinId}` ändern und entfernen ihn. Die Abfrage liefert die Ergebnisse jedes Joins in `joinResults` unter der ID des Joins; `joinMode[{joinId}]=rows` schaltet einen Join für eine Abfrage um, und `sort={joinId}.{key}:asc` sortiert im Zeilenmodus nach einer Spalte des Joins.

## Verbindungskataloge {#connection-catalogs}

Ein Katalog kann auch Verbindungen auflisten, zum Beispiel alle Datenflüsse zwischen Anwendungen. Wähle beim Erstellen des Katalogs einen Verbindungstyp als *Primärer Entitätstyp*; der Dialog listet die Entitätstypen unter *Elemente* und die Verbindungstypen unter *Verbindungen*.

- Jede Verbindung wird zu einer Zeile. Solange keine Spalten konfiguriert sind, zeigt die Tabelle *Quelle*, *Name* und *Ziel*: die Entität, bei der die Verbindung beginnt, die Verbindung selbst und die Entität, bei der sie endet.
- *Spalten konfigurieren* listet auch die Attribute der Quelle und des Ziels, zum Beispiel *Quelle: Vendor*. Angeboten werden die Felder und die Eigenschaften der Entitätstypen, die der Verbindungstyp an diesem Ende erlaubt, samt ihren Untertypen; ein Verbindungstyp ohne solche Einschränkung bietet jede Eigenschaft an. Hat die Entität an diesem Ende die Eigenschaft nicht, bleibt die Zelle leer.
- Diese Spalten sortierst du wie jede andere Spalte. Ist die Quelle oder das Ziel gelöscht, bleiben ihre Zellen leer.
- Ein Join beginnt bei der Verbindung selbst, zum Beispiel von einem Datenfluss zu den Datenobjekten, die er transportiert. Beginnt oder endet kein Verbindungstyp beim Verbindungstyp des Katalogs, sagt der Dialog *Joins* das.

Über die API trägt eine Spalte der Quelle oder des Ziels `"endpoint": "source"` oder `"target"`, und ihr Schlüssel in der Abfrage ist `source.{key}` oder `target.{key}`, zum Beispiel `sort=source.name:asc`.
