---
title: Personen und ihr Zugriff
covers:
  screens: [SCR-075, SCR-076]
  stories: [US-185, US-191]
---

# Personen und ihr Zugriff

Die Seite **Personen** (Link im Menü *Administration*) listet die Konten der Personen, die mit OEA arbeiten, mit Name, E-Mail-Adresse und Status. Du brauchst die Berechtigung `person:manage`. Wähle einen Namen, um die Seite der Person in einem eigenen Register zu öffnen. Rollen weist du über die [API](./roles-and-permissions#assign-roles-to-a-single-person) zu.

<Screenshot name="persons" alt="Seite Personen mit der Liste der Konten, dem Filter und der Schaltfläche Neue Person" />

Das Feld über der Liste filtert nach Name oder E-Mail-Adresse. Die Liste zeigt höchstens 100 Konten auf einmal; grenze den Filter ein, um die anderen zu finden.

| Status | Bedeutung |
|---|---|
| *Eingeladen* | die Person hat sich noch nie angemeldet |
| *Aktiv* | die Person kann sich anmelden |
| *Inaktiv* | die Anmeldung ist vorübergehend gesperrt |
| *Ausgetreten* | der Zugriff wurde beendet (`offboarded`) |

## Eine Person anlegen {#create}

1. Wähle **Neue Person**, gib Name und E-Mail-Adresse ein und wähle **Anlegen**. Eine E-Mail-Adresse gehört nur zu einer Person. Name und Adresse lassen sich danach nicht mehr ändern.
2. Die Seite der Person öffnet sich mit dem Status *Eingeladen*. Gib der Person einen Weg, sich anzumelden: [binde eine Identität](#identities) oder [setze ein Initialpasswort](#password).
3. Weise die Rollen zu.

## Die Seite einer Person {#person}

<Screenshot name="person" alt="Seite einer Person mit den Abschnitten Konto, Identitäten, Passwort und zweite Faktoren sowie Element in der Architektur" />

Die Seite bietet nur an, was für diese Person möglich ist, und sagt, warum etwas fehlt. Dein eigenes Konto ist eine Ausnahme, an der du nicht vorbeikommst: Status, Passwort, zweite Faktoren und Element muss eine andere administrierende Person ändern.

Hat jemand anders die Person geändert, während du die Seite offen hattest, sagt OEA das und ändert nichts. Wähle **Neu laden** und entscheide noch einmal.

### Status ändern oder Zugriff beenden {#status}

| Aktion | Wirkung |
|---|---|
| **Inaktiv setzen** | die Person kann sich nicht mehr anmelden, und offene Sitzungen enden sofort; die Rollen bleiben erhalten |
| **Aktivieren** | die Person kann sich wieder anmelden, mit denselben Rollen |
| **Austritt** | offene Sitzungen und alle zugewiesenen Rollen enden sofort; das lässt sich nicht rückgängig machen |

Bevor du bestätigst, nennt der Dialog, wie viele Sitzungen und Rollen enden. Du kannst einen Grund eingeben, den das [Audit-Log](./audit-log) festhält. Der letzten Person, die die Instanz administrieren kann, nimmt OEA den Zugriff nicht.

### Identitäten {#identities}

Eine Identität verbindet die Person mit einem Konto bei einem [Identity-Provider](./identity-providers). Wähle **Identität binden** und den Provider, und gib das *Subject* ein: die unveränderliche ID beim Provider (`sub`, in Entra ID die Objekt-ID `oid`), nicht die E-Mail-Adresse. **Identität entfernen** beendet diesen Weg der Anmeldung; offene Sitzungen laufen weiter, bis du den [Status änderst](#status).

Die erste Identität einer neuen Instanz beendet die [Setup-Phase](../setup/first-administrator#setup-phase) und braucht einen zweiten Faktor für dein eigenes Konto.

### Passwort und zweite Faktoren {#password}

Ein Passwort bietet dieser Abschnitt nur an, solange der [Passwort-Login von Personen](./operations#password-login-of-persons) eingeschaltet ist.

- **Initialpasswort setzen**: OEA erzeugt ein Passwort, oder du gibst eines ein, das die [Passwort-Richtlinie](./identity-providers#password-policy) erfüllt. Die Person meldet sich mit der E-Mail-Adresse an und muss zuerst ein eigenes Passwort wählen.
- **Passwort zurücksetzen**: für eine Person, die es vergessen hat. Das alte Passwort gilt nicht mehr, die offenen Sitzungen enden, und du bekommst ein neues temporäres.
- **Zweite Faktoren zurücksetzen**: für eine Person, die das Gerät verloren hat. Die Person meldet sich mit dem Passwort allein an und richtet einen neuen zweiten Faktor ein.

Ein erzeugtes Passwort wird nur einmal angezeigt. Kopiere es und gib es über einen getrennten Kanal weiter. Der Dialog sagt, bis wann es benutzt werden muss.

Hat eine Person eine administrative Rolle, kann nur das lokale System-Admin-Konto Passwort und zweite Faktoren zurücksetzen.

### Element in der Architektur {#element}

Das Element steht im Modell für die Person; die [Sichtbarkeit von Eigenschaften über Verbindungen](./property-visibility#person-metatype) geht davon aus. Wähle **Element verknüpfen** und suche nach dem Namen. Du findest aktive Elemente des Entitätstyps für Personen, mit denen noch kein Konto verknüpft ist. Eine Verknüpfung aus der [Konto-Zuordnung](./property-visibility#account-mapping) ist gekennzeichnet; eine selbst gesetzte geht vor.

## Ein Auskunftsbegehren beantworten

Jemand kann fragen, welche Daten du über sie oder ihn speicherst, zum Beispiel nach der DSGVO oder dem Schweizer Datenschutzgesetz. OEA gibt dir die Antwort als eine Datei.

Neben `person:manage` brauchst du die Berechtigung `audit:read`, weil die Datei die Audit-Ereignisse der Person enthält. Die Rollen `security-admin` und `auditor` haben zusammen beide. Fehlt `audit:read`, sagt dir die Seite das.

1. Suche die Person in der Liste. Der Status spielt keine Rolle: Auch die Daten einer ausgetretenen Person sind vollständig.
2. Wähle **Daten exportieren**. OEA erstellt die Datei, und dein Browser lädt sie als `personal-data-<id>-<datum>.json` herunter.
3. Lies die Datei, bevor du sie weitergibst, vor allem die freien Texte (siehe [unten](#others)).

### Eine Person ohne Konto {#without-account}

Manche Personen kommen nur in der Architektur vor, zum Beispiel als Verantwortliche einer Applikation, und melden sich nie an. Suche sie unter **Personen ohne Konto** mit mindestens 2 Zeichen des Namens und wähle **Daten exportieren**. Auch gelöschte Personen werden gefunden und sind markiert. Höchstens 50 Personen werden angezeigt; gib mehr vom Namen ein, wenn deine fehlt.

Eine neue Person, die erst in einer Lösung vorgeschlagen ist, wird gefunden, sobald die Lösung live ist.

### Die eigenen Daten

Jede Person exportiert die eigenen Daten im [Profil](../usage/login#your-profile), ohne Berechtigung und ohne dich zu fragen.

## Inhalt der Datei {#content}

Die Datei ist vollständig: Nichts wird gekürzt, und alle Teile zeigen denselben Zeitpunkt.

| Teil | Inhalt |
|---|---|
| `account` | Name, E-Mail-Adresse, Status, Einstellungen |
| `identities`, `credentials` | Identity-Provider sowie Art und Zeiten von Passwörtern, Authenticator-Apps und Passkeys |
| `roleAssignments`, `approvalRequests` | Rollen mit Zeitraum und Grund und Anfragen zur Person |
| `sessions` | Zeiten, IP-Adresse und Browser |
| `notifications` | Art und Zeiten |
| `architecture` | das Element, das für die Person steht, mit Werten, Historie, Verbindungen, Dokumentation und geplanten Änderungen |
| `texts` | eigene Notizen und Kommentare mit Text; wo andere die Person erwähnt haben, ohne den Text |
| `references` | alles andere, was die Person erstellt, geändert oder entschieden hat: Art, Name, was sie getan hat und wann |
| `auditEvents`, `auditEventsAboutPerson` | die Aktivität der Person und was andere am Konto getan haben |

Für eine Person ohne Konto enthält die Datei nur `architecture`.

### Was die Datei weglässt {#others}

- **Passwörter, Secrets, Schlüssel und Tokens** sind nicht Teil der Datei, auch nicht verschlüsselt.
- **Andere Personen** erscheinen als `person-<id>` oder `person-element-<id>`, das lokale Systemadmin-Konto als `system-admin`. In freien Texten wie Kommentaren und Begründungen bleiben Namen so stehen, wie sie geschrieben wurden. Prüfe diese Texte, bevor du die Datei weitergibst.
- **Werte, die du nicht lesen darfst**, sind mit `"restricted": true` gekennzeichnet. Soll die Person sie erhalten, lass die Datei von jemandem exportieren, dessen Rollen die Eigenschaft lesen dürfen (siehe [Sichtbarkeit von Eigenschaften](./property-visibility)).

Die Datei enthält Personendaten. Bewahre sie nur so lange auf, wie du sie brauchst, und verschicke sie auf einem sicheren Weg.

## Limits und Audit-Log

Jeder Export steht im [Audit-Log](./audit-log) mit deinem Namen und der Person, ohne den Inhalt. Du kannst 10 Dateien pro Minute exportieren, und OEA erstellt 2 gleichzeitig; sagt die Seite, dass es zu viele Exporte sind, versuche es nach der genannten Zeit noch einmal. Das Limit pro Minute ist eine [Einstellung](./operations#rate-limits).

## Über die API

Mit einer [Sitzung der API](./index#api-login):

```bash
# die Daten eines Kontos
curl "${auth[@]}" -OJ "$OEA/admin/persons/$PERSON/personal-data"

# eine Person ohne Konto suchen und dann exportieren
curl "${auth[@]}" "$OEA/admin/person-elements?q=muster" | jq '.items[] | {entityId, name}'
curl "${auth[@]}" -OJ "$OEA/admin/person-elements/$ENTITY/personal-data"
```
