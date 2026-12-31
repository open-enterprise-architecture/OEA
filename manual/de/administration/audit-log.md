---
title: Audit-Log lesen
covers:
  screens: [SCR-074]
  stories: [US-182]
---

# Audit-Log lesen

OEA zeichnet auf, wer wann was getan hat: Anmeldungen, Änderungen an Entitäten, Rollenzuweisungen, Importe und mehr. Diese **Audit-Ereignisse** lassen sich weder ändern noch löschen. Auf der Seite **Audit-Log** liest und filterst du sie, ohne Zugriff auf die Datenbank.

Du brauchst die Berechtigung `audit:read`, die die Rolle `auditor` hat. Öffne die Seite im Menü *Administration*. Die Seite gibt es im Client und im Web-Portal; wer nur die Rolle `auditor` hat, erreicht sie von der Startseite aus.

## Die Liste

Die Liste zeigt die neuesten Ereignisse zuerst, mit Zeit, Akteur, Ereignis, Objekt, Schweregrad und Ergebnis. Der Akteur erscheint mit dem aktuellen Namen der Person oder des Service-Accounts. Mit **Mehr laden** holst du ältere Ereignisse, mit **Aktualisieren** liest du die erste Seite neu. Ereignisse, die andere während deines Lesens schreiben, verschieben die bereits geladenen Seiten nicht.

## Filter

Über der Liste grenzt du die Ereignisse ein; alle Filter lassen sich kombinieren und stehen in der Adresse der Seite, ein Link oder ein Neuladen zeigt also dieselbe Liste.

- **Von** und **Bis**: ein Zeitraum aus ganzen Tagen in deiner Zeitzone. Beide Tage gehören dazu, derselbe Tag für beide ist gültig. Ein Zeitraum, der vor seinem Beginn endet, wird abgelehnt.
- **Art des Akteurs** und **Akteur**: wähle eine Person, einen Service-Account oder einen lokalen Administrator und suche nach dem Namen (ab 2 Zeichen); wähle *System* oder *Nicht angemeldet* für Ereignisse ohne Person.
- **Ereignisarten**: bis zu 20 Arten von Ereignissen, zum Beispiel *Rolle zugewiesen* oder *Zugriff verweigert*.
- **Kategorie**, **Schweregrad** und **Ergebnis**.

**Filter zurücksetzen** entfernt alle Filter. Passt nichts, sagt die Seite das. Dauert eine Abfrage zu lange, grenze den Zeitraum oder die Filter ein und versuche es erneut.

## Details eines Ereignisses

Wähle eine Zeile oder bewege dich mit den Pfeiltasten und drücke die Eingabetaste, um die Details neben der Liste zu öffnen.

- **Geänderte Eigenschaften** mit altem und neuem Wert. Die Rolle `auditor` allein genügt, um sie zu lesen, auch die Werte einer Entität, die du nicht öffnen darfst.
- Der Wert einer Eigenschaft, die für dich eingeschränkt ist, erscheint als **Eingeschränkt**: Deine Rollen erlauben nicht, ihn zu lesen. Eine Rolle, die die Eigenschaft lesen darf, oder eine Rolle, die die Sichtbarkeit übersteuert, zeigt die Werte.
- **Nicht mehr lesbar** heißt, dass der Wert verschlüsselt gespeichert wurde und sich nicht mehr entschlüsseln lässt.
- **Nicht aufgezeichnet** heißt, dass die Änderung ohne Werte aufgezeichnet ist. Das gilt für den Namen einer Person im Modell: OEA hält keine Namen modellierter Personen im Audit-Log fest, zeigt aber, dass der Name sich geändert hat. Der Name bleibt in der Änderungshistorie der Entität.
- Unter **Technische Details** findest du die IP-Adresse der Anfrage, die Request-ID, den Agenten, der die Anfrage gestellt hat, die Position und den Hash in der Audit-Kette und die Details des Ereignisses. Die IP-Adresse erscheint nur hier, nicht in der Liste.

Mit der Berechtigung `entity:read` verlinken die Details auf die Änderungshistorie der Entität.

Nichts auf der Seite ändert oder löscht ein Ereignis.

## Lesen wird aufgezeichnet

Auch das Lesen des Audit-Logs wird aufgezeichnet: Das erste Lesen einer Sitzung schreibt das Ereignis `audit.read` mit deinem Namen und der Zeit. Weitere Lesezugriffe derselben Sitzung schreiben nichts mehr. Eine abgelehnte Anfrage, etwa wegen fehlender Berechtigung, zählt nicht als Lesen; der abgelehnte Versuch wird als verweigerter Zugriff aufgezeichnet.

## Über die API

Die Operationen `listAuditEvents`, `getAuditEventChanges` und `searchAuditActors` lesen dieselben Daten. Ein Service-Account mit der Rolle `auditor` wird einmal pro Access-Token aufgezeichnet.
