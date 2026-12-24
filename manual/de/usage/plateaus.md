---
title: Plateaus
covers:
  screens: [SCR-065, SCR-066]
  stories: [US-084, US-085, US-086, US-087, US-088, US-089, US-110, US-118, US-155, US-157]
---

# Plateaus

Ein Plateau ist ein benannter, stabiler Zustand deiner Architektur. Die **Baseline** ist die Architektur, die heute im Betrieb ist. **Ziel-** und **Übergangsplateaus** beschreiben geplante Zustände: einen Zielzustand und Zwischenstände auf dem Weg dorthin. [Lösungen](./solutions) können auf ein Plateau hinarbeiten.

Für den Plateaumodus gibt es keinen Schalter: Er beginnt, wenn du die erste Baseline anlegst. Lösungen ohne Plateau arbeiten weiter wie bisher.

Zum Anlegen und Bearbeiten von Plateaus brauchst du die Berechtigung `plateau:write` (zum Beispiel die Rolle `enterprise-architect`). Um sie zu sehen, reicht `plateau:write`, `plateau:go-live` oder `solution:write` (siehe [Rollen und Berechtigungen](../administration/roles-and-permissions)).

## Die Seite Plateaus

Wähle im Menü *Lösungen* *Plateaus*. Die Seite zeigt:

- die **Baseline**, hervorgehoben, mit dem Datum, seit dem sie gilt;
- die **Ziel- und Übergangsplateaus**, nach geplantem Datum, jeweils mit Vorgänger, Basis und der Zahl der Lösungen, die darauf hinarbeiten. Gibt es keines, steht dort „Noch kein Zielplateau geplant“;
- die **realisierten Plateaus**, eingeklappt, das neueste zuerst. Ein Plateau wird realisiert, wenn sein Nachfolger live geht.

## Die initiale Baseline anlegen

Ohne Baseline steht auf der Seite „Es gibt noch kein Baseline-Plateau“. Wähle *Initiale Baseline anlegen*, gib einen Namen wie „Baseline 2026-Q2“ und optional eine Beschreibung und das Datum des Stands ein und wähle *Plateau anlegen*. Es gibt immer nur eine Baseline.

## Ein Ziel- oder Übergangsplateau anlegen

1. Wähle *Neues Plateau*.
2. Fülle den Dialog aus:

   | Feld | Bedeutung |
   |---|---|
   | Name | Pflicht, bis 255 Zeichen, eindeutig unabhängig von Gross- und Kleinschreibung |
   | Art | *Ziel* oder *Übergang* |
   | Beschreibung | optional, bis 2000 Zeichen |
   | Gültig ab | optional: das geplante Go-live-Datum |
   | Vorgänger | das Plateau, auf das dieses folgt; die Baseline ist vorausgewählt. Ein realisiertes Plateau kann kein Vorgänger sein |
   | Basis | wovon die Lösungen dieses Plateaus ausgehen (siehe unten) |
   | Vorlage | optional: eine freigegebene Referenzarchitektur (siehe [unten](#blueprint)) |

3. Wähle *Plateau anlegen*.

### Die Basis {#basis}

Die Basis bestimmt, was eine Lösung, die auf das Plateau hinarbeitet, als ihre Ausgangslage sieht:

- **Aktuelles Repository:** das Repository, wie es jetzt ist.
- **Inhalt des Vorgängers:** das Vorgängerplateau mit den Änderungen seiner aktiven Lösungen. Eine Entität, die eine Lösung des Vorgängers ausser Betrieb nimmt, ist mit *Wird abgelöst durch …* markiert, eine neue Entität, die sie vorschlägt, mit *Vorgeschlagen von …*, und geänderte Namen und Werte zeigen ihren geplanten Wert. Eine vorgeschlagene Entität kann noch nicht geändert oder ausser Betrieb genommen werden, weil sie vor ihrem Go-live nicht existiert. Hat der Vorgänger selbst die Basis „Inhalt des Vorgängers“, zählt auch dessen Vorgänger.

Ändern zwei Lösungen desselben Plateaus dasselbe Feld, zählt die zuletzt gemachte Änderung.

## Die Vorlage {#blueprint}

Ein Plateau kann auf eine freigegebene [Referenzarchitektur](./continuum#reference-architectures) als seine **Vorlage** verweisen, bei einem Ziel-, einem Übergangs- und einem Baseline-Plateau, auch in *Initiale Baseline anlegen*. Suche im Dialog das Feld *Vorlage* nach Namen; angeboten werden nur Referenzarchitekturen mit dem Status *approved*, und *Entfernen* nimmt die Wahl zurück. Es wird nur die Verknüpfung gespeichert: Keine Entität, Verbindung oder Änderung entsteht. Du kannst die Vorlage setzen, ändern und entfernen, bis das Plateau realisiert ist; ein Plateau behält sie durch sein Go-live.

Die Seite zeigt *Vorlage: Name* an jedem Plateau. Ändert sich die Referenzarchitektur später, bleibt die Verknüpfung, und das Plateau zeigt ein Abzeichen: *Nicht mehr freigegeben*, wenn ihr Status nicht mehr *approved* ist, *Vorlage gelöscht* (ohne Namen), wenn sie gelöscht ist; eine Wiederherstellung bringt den Namen zurück. Der Aufklapper *Ziel-Bausteine* lädt die ABB und Muster der Vorlage (je Liste die ersten 200 nach Namen, danach *+N weitere* mit *Details anzeigen* der Referenzarchitektur) und zeigt sie als Ziel des Plateaus. Wer Plateaus lesen darf, sieht diese Namen auch ohne `entity:read`; Eigenschaftswerte bleiben geschützt. Kann der Dialog nicht suchen – die Person hat kein `entity:read`, oder dem [Continuum-Modell](../administration/metamodel-editing#continuum-model) fehlt die Referenzarchitektur, der Architektur-Governance-Status oder sein freigegebener Wert –, zeigt er die aktuelle Vorlage schreibgeschützt und behält sie. Eine Vorlage, die beim Speichern keine freigegebene Referenzarchitektur ist, wird mit `422` an *Vorlage* abgelehnt; eine unveränderte Vorlage wird nicht erneut geprüft, sodass du ein Plateau umbenennen kannst, dessen Vorlage inzwischen veraltet ist. Neben jedem ABB zeigt die Einblendung das Abzeichen *Abgedeckt* oder *Lücke*, und ihre Überschrift *ABBs (3) – 2 abgedeckt* zählt die abgedeckten aller ABB der Vorlage (auch jenseits der 200 gelisteten): Ein ABB ist abgedeckt, wenn eine aktive Entität des Plateaus ihm entspricht oder Instanz eines SBB ist, der ihn implementiert, gleich welchen Status der ABB hat. Die Entitäten des Plateaus sind sein Inhalt: Eine [Lösung](./solutions) des Plateaus, die eine Entität stilllegt, nimmt sie heraus, sodass ein ABB im Plateau eine Lücke und im Repository abgedeckt sein kann. Ein realisiertes Plateau zeigt keine Abzeichen, weil sein Inhalt nicht mehr gespeichert ist. Die Abzeichen brauchen kein `entity:read`; mit ihm öffnet *In der Konformitätsanalyse öffnen* die [Konformitätsanalyse](./continuum#conformance-analysis) mit dem Plateau als Bereich.

## Ein Plateau bearbeiten

Wähle *Bearbeiten* neben einem Plateau, um Name, Beschreibung, Datum, Vorgänger, Basis oder Vorlage zu ändern. Die Art ändert sich nur durch das Go-live. Der Vorgänger ist fest, sobald eine Lösung auf das Plateau hinarbeitet.

Ein realisiertes Plateau ist schreibgeschützt: Es hat kein *Bearbeiten*, und die API antwortet „Realized plateau is read-only“.

Hat jemand das Plateau gespeichert, nachdem du den Dialog geöffnet hast, oder inzwischen ein anderes Plateau live geschaltet, sagt der Dialog „Changed by someone else meanwhile“ und bietet *Reload* an. Deine Eingabe bleibt stehen, bis du neu lädst; dann zeigt der Dialog die aktuellen Werte, und du speicherst erneut. Der Dialog *Take plateau live* verhält sich genauso: *Reload* liest das Plateau und die Zusammenfassung neu, der eingetippte Name bleibt.

## Ein Plateau live schalten {#go-live}

Ist der geplante Zustand erreicht, geht das Plateau live: Es wird die neue Baseline, die alte Baseline wird realisiert, und die Änderungen seiner Lösungen kommen ins Repository. Du brauchst die Berechtigung `plateau:go-live` (zum Beispiel die Rolle `enterprise-architect`).

Nur das Plateau, das direkt auf die Baseline folgt, kann live gehen; es zeigt *Live schalten*. Der Dialog *Plateau live schalten* zeigt:

- welches Plateau die Baseline wird und welches realisiert wird;
- wie viele Entitäten angelegt, geändert und abgelöst werden;
- die Lösungen, die mit dem Plateau live gehen;
- Warnungen, die das Go-live nicht stoppen: noch nicht genehmigte Lösungen und die offenen Punkte, die das Go-live hinterlässt.

Gib den genauen Namen des Plateaus ein und wähle *Go-live bestätigen*. Das Go-live kann nicht rückgängig gemacht werden.

Alle aktiven Lösungen des Plateaus gehen in einem Schritt live, in der Reihenfolge, in der ihre Änderungen zuletzt bearbeitet wurden, jede so, wie eine einzelne [Lösung live geht](./solutions#go-live). Wurde ein Feld, das eine Lösung ändert, inzwischen geändert, im Repository oder durch eine Lösung, die vor ihr live geht, listet der Dialog den Konflikt bei dieser Lösung; *Auflösen* öffnet *Konflikte auflösen*. Solange nicht jeder Konflikt aufgelöst ist, geht nichts live. Auch eine Änderung einer Entität, die aus dem Repository gelöscht wurde, hält das Go-live auf: Der Dialog listet sie bei ihrer Lösung, und die Lösung muss die Änderung entfernen oder die Entität muss zuerst wiederhergestellt werden. Die Dokumentation der Lösungen wird in derselben Reihenfolge angewendet, jedes Dokument gegen den Stand, den die früheren Lösungen hinterlassen haben. Ein Kapitel, das zwei Lösungen des Plateaus geändert haben oder das eine Lösung geändert hat und das Repository inzwischen auch, ist ein Dokumentationskonflikt: Der Dialog listet ihn bei seiner Lösung mit seiner Herkunft und *Auflösen*, das das Merge-Fenster gegen die andere Seite öffnet (siehe [In einer Plateau-Lösung](./entity-documentation#in-einer-plateau-losung)). Schlägt beim Go-live etwas fehl, ändert sich nichts.

Nach dem Go-live:

- ist das Plateau ab heute die Baseline, und die alte Baseline ist bis heute realisiert und schreibgeschützt;
- sind die Lösungen des Plateaus *Umgesetzt*, und abgelöste Entitäten sind aus dem Repository gelöscht;
- folgen Plateaus, die auf die alte Baseline folgten, nun der neuen, und ihre Lösungen starten von ihr.

## Über die API

`GET /api/v1/plateaus` listet die Plateaus, `POST /api/v1/plateaus` legt eines an, und `GET` und `PUT /api/v1/plateaus/{id}` lesen und bearbeiten eines; `blueprintId` setzt die Vorlage (`null` entfernt sie), jedes Plateau trägt `blueprint` mit Entitäts-ID, Namen und Zustand (`approved`, `not-approved`, `unknown` oder `deleted`), und `GET /api/v1/plateaus/{id}/blueprint` listet ihre ABB und Muster. Jedes Plateau hat eine `version` (auch das `ETag`); `PUT` und das Go-live brauchen sie als `If-Match` (siehe [der Versions-Roundtrip](../api/#versions)). Ein Plateau ändert seine Version, wenn es bearbeitet oder realisiert wird, zur Baseline wird oder nach einem Go-live einem anderen Plateau folgt. `GET /api/v1/plateaus/{id}/go-live` zeigt, was das Go-live tun würde, und `POST` mit dem Namen des Plateaus schaltet es live. Anlegen, Bearbeiten und Go-live werden als `plateau.created` (mit `blueprintId`, wenn eine gesetzt ist), `plateau.updated` (mit `blueprint`, wenn sie sich ändert) und `plateau.went-live` protokolliert.
