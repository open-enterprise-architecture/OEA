---
title: Rechtschreibprüfung
covers:
  screens: [SCR-038]
  stories: [US-082]
---

# Rechtschreibprüfung

Der Kapitel-Editor der [Dokumentation einer Entität](../usage/entity-documentation), die Beschreibung und die Freitext-Eigenschaften einer Entität im Detailfenster eines Diagramms und die Dialoge *Neue Entität* und *Entität ändern* einer Lösung prüfen die Rechtschreibung mit **dem Browser**, ohne Einrichtung. Eine Administratorin oder ein Administrator kann **LanguageTool** ergänzen, einen Server, der auch Grammatik und Stil prüft. Er ist optional und **nicht vorkonfiguriert**: Solange keine URL eingetragen ist, verlässt nichts die Instanz, und nur der Browser prüft.

Du brauchst die Berechtigung `settings:manage`, die die Rolle `system-admin` hat. Die Seite **Systemeinstellungen** (Link im Menü *Administration*, Route `/admin/settings`) enthält den Abschnitt **Rechtschreibprüfung** unter **Diagramm-Rendering**.

::: warning Die Lizenz des Dienstes
LanguageTool steht unter der LGPL-2.1-or-later. LanguageTool veröffentlicht kein eigenes Container-Image, deshalb verweist `compose.yaml` auf das Community-Image `erikvl87/languagetool` (sein Dockerfile ist öffentlich; es läuft als Nicht-Root-Benutzer und lädt beim Start nichts nach). OEA verteilt es nicht: Du ziehst und betreibst es selbst und bist für die Einhaltung seiner Lizenz verantwortlich. [THIRD-PARTY-LICENSES.md](https://github.com/open-enterprise-architecture/OEA/blob/main/THIRD-PARTY-LICENSES.md) führt es zur Information auf.
:::

## Den Dienst starten

Der Dienst `languagetool` gehört zu `compose.yaml` unter dem Compose-Profil `spellcheck`, `docker compose up -d` startet ihn deshalb **nicht**. Starte ihn mit dem Profil:

```bash
docker compose --profile spellcheck up -d
```

| Einstellung | Wert |
|---|---|
| Image | `erikvl87/languagetool`, per Digest festgelegt |
| Port im Container | `8010` |
| Veröffentlichte Adresse (Standard) | `127.0.0.1:8083` (zur Diagnose) |
| Erreicht von | dem OEA-Backend, im Compose-Netz als `http://languagetool:8010` |
| Speicher | LanguageTool braucht etwa **1 bis 2 GB**; `compose.yaml` gibt dem Java-Heap 512 MB bis 1,5 GB (`OEA_LANGUAGETOOL_HEAP_MIN`, `OEA_LANGUAGETOOL_HEAP_MAX` in `.env`) |

Ändere die veröffentlichte Adresse mit `OEA_LANGUAGETOOL_BIND` und `OEA_LANGUAGETOOL_PORT` in `.env`. Das Image aktualisierst du, indem du den Digest in `compose.yaml` anhebst; das Backend braucht dafür keine Variable. Der Dienst arbeitet ohne Internetzugang: Er lädt beim Start kein Modell und keine N-Gramm-Daten, er passt also zu einer Installation ohne Internet.

## Die URL eintragen

1. Öffne die **Systemeinstellungen**.
2. Trage im Abschnitt **Rechtschreibprüfung** die **URL des LanguageTool-Servers** ein: `http://languagetool:8010` für den Dienst aus `compose.yaml`. Sie ist eine absolute `https`-URL oder eine `http`-URL, deren Host ein erlaubter Host ist; sie hat keine Benutzerangabe, keine Query und kein Fragment und höchstens 2000 Zeichen. Leer gelassen prüft nur der Browser.
3. Füge unter **Erlaubte interne Hosts** `languagetool` hinzu. Die Adresse des Dienstes ist privat, und OEA lehnt einen Server im internen Netz ab, wenn sein Host nicht erlaubt ist. Höchstens 20 Hosts, jeder ein Hostname oder eine IP-Adresse ohne Schema, Port und Pfad.
4. Wähle **Verbindung testen**. Der Test prüft einen kurzen festen Text an der URL im Feld, auch wenn du sie nicht gespeichert hast, und zeigt nie die Antwort des Servers.
5. Wähle **Speichern**.

Jede Änderung steht im Audit-Log als `settings.spell-checking-changed`, mit den alten und den neuen Werten. Hat eine andere Administratorin zuerst gespeichert, wirst du gebeten, neu zu laden.

::: danger Kapiteltext geht an den Server
Ist eine URL eingetragen, wird der Text der Kapitel, die Personen bearbeiten, zur Prüfung an diesen Server gesendet, blockweise und nach einer kurzen Tipppause. Der Abschnitt zeigt das als Hinweis. Nutze den Dienst aus `compose.yaml` oder einen anderen Server, den du selbst betreibst, und trage einen externen `https`-Server nur ein, wenn du ihm deine Inhalte anvertraust. OEA sendet keinen API-Schlüssel, ein öffentlicher Dienst mit Schlüssel wird deshalb nicht unterstützt.
:::

## Testergebnisse

| Ergebnis | Bedeutung |
|---|---|
| Die Verbindung funktioniert | der Server hat eine Prüfung beantwortet, wie ein LanguageTool-Server es tut |
| Die Adresse des Servers ist nicht erlaubt | der Host löst auf eine private, Loopback- oder Metadaten-Adresse auf und ist kein erlaubter Host |
| Der Server ist nicht erreichbar | keine Verbindung |
| Der Server hat nicht rechtzeitig geantwortet | keine Antwort innerhalb von 10 Sekunden (Verbindungsaufbau: 5 Sekunden) |
| Der Server hat geantwortet, aber nicht wie ein LanguageTool-Server | ein anderer Status als 200, eine Weiterleitung, eine Antwort, die kein JSON mit einer Trefferliste ist, oder eine über 2 MB |
| Der Server konnte nicht sicher erreicht werden | der TLS-Handshake oder das Zertifikat des Hosts ist fehlgeschlagen |

## Regeln für die Anfragen von OEA

Der Browser spricht nie mit LanguageTool: Das Backend tut es, unter denselben Kontrollen für ausgehende Anfragen wie bei PlantUML. Der Hostname wird einmal aufgelöst, wenn die Anfrage gestellt wird, und die Verbindung geht nur zu den geprüften Adressen; ein Host, der auf eine Loopback-, Link-Local-, private, Unique-Local-, CGNAT- (`100.64.0.0/10`) oder Cloud-Metadaten-Adresse auflöst, wird abgelehnt, außer er ist ein erlaubter Host; Weiterleitungen werden nicht verfolgt; die Antwort muss JSON von höchstens 2 MB innerhalb von 10 Sekunden sein. **Was gesendet wird:** der Text des Kapitels und der Text einer Entitätsbeschreibung oder einer Freitext-Eigenschaft, sobald die bearbeitende Person aufhört zu tippen, und sonst nichts. Der Text und die Antwort werden nie protokolliert und nicht auditiert. Ohne URL wird nirgendwohin etwas gesendet.

## Über die API

Die Einstellungen sind `GET` und `PUT /admin/spell-checking` (das `PUT` braucht `If-Match` mit der Version des `ETag`), der Test ist `POST /admin/spell-checking/test`. Wer Kapitel schreiben darf (`entity:write` oder `solution:write`), prüft einen Text mit `POST /documentation/spell-check`; `GET /rendering/capabilities` meldet `spellChecking`. Siehe die [API-Referenz](../api/).
