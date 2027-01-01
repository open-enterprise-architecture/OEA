---
title: Vier-Augen-Genehmigung
covers:
  screens: [SCR-038, SCR-039, SCR-071]
  stories: [US-150, US-183]
---

# Vier-Augen-Genehmigung

Ist die Vier-Augen-Genehmigung eingeschaltet, wirkt eine **privilegierte Änderung** erst, nachdem ein **zweiter Administrator** sie genehmigt hat. Sie betrifft drei Arten von Änderungen:

- **Rollenzuweisung**: eine privilegierte Rolle (mit einer administrativen Berechtigung, zum Beispiel `system-admin`) einer Person zuweisen.
- **IdP-Gruppenzuordnung**: eine neue Zuordnung zu einer privilegierten Rolle oder eine Änderung, die eine bestehende Zuordnung auf eine solche Rolle richtet.
- **Rollenberechtigungen**: die administrativen Berechtigungen einer neuen eigenen Rolle oder solche, die du einer bestehenden hinzufügst. Alles andere an der Rolle gilt sofort; nur diese Berechtigungen warten auf die Genehmigung.

Die Vier-Augen-Genehmigung ist **standardmäßig aus**. Zum Ein- und Ausschalten brauchst du die Berechtigung `settings:manage`.

## Einschalten

1. Öffne die **Systemeinstellungen** (Route `/admin/settings`).
2. Schalte im Abschnitt **Vier-Augen-Genehmigung** den Schalter **Genehmigung durch eine zweite Administratorin oder einen zweiten Administrator verlangen** ein.
3. Lege die **Frist der Genehmigung (Tage)** fest: 1 bis 30, Standard 7.
4. Wähle **Speichern**.

Zum Einschalten braucht es **mindestens zwei aktive Administratoren** (Personen mit einer administrativen Rolle). Sonst meldet die Seite „Die Vier-Augen-Genehmigung braucht mindestens zwei Administratoren.“ und nichts ändert sich. Die Frist gilt für neue Anfragen; eine offene Anfrage behält ihr eigenes Ablaufdatum.

**Das Ausschalten bricht alle offenen Anfragen ab.** Die Seite fragt vorher nach und nennt die Zahl der offenen Anfragen. Die abgebrochenen Änderungen wirken nicht, die Antragsteller werden benachrichtigt. Jede Änderung der Einstellung wird als `settings.privileged-change-approval-changed` aufgezeichnet.

## Eine Änderung beantragen

Du gehst nicht anders vor: Weise die Rolle zu, speichere die Zuordnung, lege die Rolle an oder ändere sie wie bisher. Bei eingeschalteter Vier-Augen-Genehmigung ist die Antwort eine **Anfrage** statt der Änderung. Eine neue oder geänderte eigene Rolle erscheint sofort, ihre administrativen Berechtigungen tragen das Kennzeichen **Wartet auf Genehmigung**, und ein Hinweis nennt, dass sie auf einen zweiten Administrator warten. Alle anderen Administratoren mit `role:assign` erhalten eine Benachrichtigung.

Eine Rolle, deren administrative Berechtigungen auf Genehmigung warten, **kann nicht zugewiesen, zugeordnet, geändert oder gelöscht werden** (die API antwortet 409 `role-approval-pending`), bis über die Anfrage entschieden ist. Wer die Rolle schon hat, behält, was sie vorher gab.

Eine eigene Anfrage kannst du jederzeit auf der Seite *Genehmigungsanfragen* **zurückziehen**.

## Über Anfragen entscheiden

Administratoren mit `role:assign` öffnen **Genehmigungsanfragen** im Menü *Administration* (Route `/admin/approval-requests`). Die Seite listet die offenen Anfragen; die Filter zeigen genehmigte, abgelehnte, abgelaufene und abgebrochene, nach Art.

- **Genehmigen** wendet die Änderung an und nimmt einen optionalen Kommentar an (höchstens 500 Zeichen).
- **Ablehnen** braucht eine Begründung (1 bis 500 Zeichen); die Änderung wirkt nicht.

Über eine Anfrage kannst du **nicht entscheiden**, wenn

- du sie selbst gestellt hast (die Schaltfläche heißt **Zurückziehen**),
- sie dich betrifft (du bist der Zugewiesene, Mitglied der zugeordneten Gruppe oder Inhaber der Rolle).

Das lokale **Systemadministrator-Konto** kann Anfragen stellen und zurückziehen, gibt aber nie die Anfrage eines anderen frei oder lehnt sie ab; ein zweiter Administrator muss eine Person sein. Eine Anfrage mit einem Funktionstrennungskonflikt (SoD-3) zeigt eine Warnung; der Genehmigende entscheidet in Kenntnis davon.

Hat sich die Lage inzwischen geändert (die Rolle oder die Person gibt es nicht mehr, der letzte Administrationspfad ginge verloren), wird die Genehmigung mit einer Meldung abgelehnt, und die Anfrage bleibt offen, bis sie abläuft oder abgelehnt wird.

## Ablauf

Eine Anfrage, über die vor ihrem Ablaufdatum nicht entschieden wurde, setzt ein Job, der jede Minute läuft, auf **Abgelaufen**; die Änderung wirkt nicht, der Antragsteller wird benachrichtigt. Eine Entscheidung nach dem Ablauf wird mit der Meldung abgelehnt, dass die Anfrage abgelaufen ist.

## Benachrichtigungen

Die Glocke in der Menüleiste zeigt Personen die Zahl der ungelesenen Benachrichtigungen (nicht dem lokalen Systemadministrator-Konto). Sie öffnet die neuesten: eine Anfrage wartet auf deine Entscheidung, deine Anfrage wurde genehmigt, abgelehnt, ist abgelaufen oder wurde abgebrochen, oder eine privilegierte Änderung wurde angewendet. Jede verweist auf die Seite *Genehmigungsanfragen*. **Alle als gelesen markieren** setzt die Zahl zurück. Benachrichtigungen bleiben 90 Tage erhalten. In dieser Version gibt es keine E-Mail.

## Audit

Anfragen und Entscheidungen werden als `approval.requested`, `approval.approved`, `approval.rejected`, `approval.expired` und `approval.cancelled` aufgezeichnet; die Wirkung einer Genehmigung trägt die Anfrage-ID und den Genehmigenden (`role.assigned`, `idp-mapping.created`, `idp-mapping.changed`, `role.permissions-approved`). Eine abgelehnte Entscheidung des Antragstellers wird als `authz.denied` mit dem Grund `self-approval` aufgezeichnet.
