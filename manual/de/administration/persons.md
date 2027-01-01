---
title: Personen und Personendaten
covers:
  screens: [SCR-075]
  stories: [US-185]
---

# Personen und Personendaten

Die Seite **Personen** (Link im Menü *Administration*) listet die Konten der Personen, die mit OEA arbeiten, mit Name, E-Mail-Adresse und Status. Du brauchst die Berechtigung `person:manage`. Eine Person anlegen und Status oder Rollen ändern kannst du über die [API](./identity-providers).

Das Feld über der Liste filtert nach Name oder E-Mail-Adresse. Die Liste zeigt höchstens 100 Konten auf einmal; grenze den Filter ein, um die anderen zu finden.

| Status | Bedeutung |
|---|---|
| *Eingeladen* | die Person hat sich noch nie angemeldet |
| *Aktiv* | die Person kann sich anmelden |
| *Inaktiv* | die Anmeldung ist vorübergehend gesperrt |
| *Ausgetreten* | der Zugriff wurde beendet (`offboarded`) |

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
