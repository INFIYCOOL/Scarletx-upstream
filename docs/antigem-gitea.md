# APKs mit Gitea Actions bauen

Im privaten Repository **kriz/antigem → Actions → AntiGem Dev APKs → Workflow starten** wählen. Als Branch `standalone-dev` einstellen. Der [Workflow](../.gitea/workflows/android.yml) startet ausschließlich von Hand. Ein Push, ein Tag oder ein Update von `standalone` löst ihn nicht aus.

| Auswahl | Was auf dem Runner passiert | Freigabe |
| --- | --- | --- |
| `check` | Checkout mit Git-Historie, Architektur, Paketnamen, Changelog und Tests der Veröffentlichung prüfen | Keine |
| `verify` | Debug und Release nacheinander bauen. Pro Variante einen eigenen kurzlebigen Schlüssel erzeugen und die APKs prüfen. | Keine. Die Testdateien werden entfernt. |
| `debug` | Debug mit dem vorhandenen Dev-Schlüssel bauen | Ein Gitea-Vorabrelease |
| `release` | Release mit eigenem Release-Schlüssel bauen | Ein Gitea-Vorabrelease |
| `both` | Erst Debug, dann Release bauen und prüfen | Ein gemeinsames Gitea-Vorabrelease |

`check` und `verify` brauchen keine hinterlegten Signierschlüssel. Für den ersten Versuch `check` auswählen. `verify` benötigt mehrere GB für Android SDK, zwei NDKs, Go, Gradle und die Quellen. Nur auf einem vertrauenswürdigen Runner starten. Der Job verwendet das Label `ubuntu-latest` und benötigt Linux x86_64, Internetzugang und Zugriff auf die interne Gitea-Adresse. Die Pakete werden im kurzlebigen Job-Container installiert.

Der Android-Build auf dem Runner erlaubt dem Gradle-Prozess bis zu 10 GiB Java-Heap und vier logische Prozessoren. Kotlin läuft in diesem Prozess. Ein vollständiger Neubau hat die früheren 4 GiB beim Kompilieren überschritten. Der Container braucht zusätzlich Platz für native Bibliotheken und andere Prozesse. Der lokale Build auf dem Telefon behält seine eigenen Speichergrenzen.

## Paketnamen

Unter **Einstellungen → Actions → Variablen** sind zwei optionale Einträge möglich. Ein separates Environment ist unnötig.

| Variable | Standard | X11-Paket |
| --- | --- | --- |
| `DEBUG_APPLICATION_ID` | `ai.antidev` | `ai.antidev.x11` |
| `RELEASE_APPLICATION_ID` | `ai.antirel` | `ai.antirel.x11` |

Beide IDs müssen verschieden sein und je genau zehn ASCII-Zeichen enthalten. AntiGem ersetzt `com.termux` in bestehenden Binärdateien byteweise. Die Bestandteile beginnen mit einem Kleinbuchstaben, danach sind Kleinbuchstaben, Ziffern und Unterstriche zulässig. Mindestens ein Punkt trennt die Bestandteile. `ai.antigem` und `com.termux` sind reserviert. `ai.antidev` bleibt Debug vorbehalten.

Ein anderer Paketname legt eine getrennte App mit eigenen Daten an. Für ein Update der vorhandenen Dev-App die Debug-ID beibehalten. Die passende X11-App verwendet dieselbe Signatur und gemeinsame Android-UID. [Android beschreibt die Anforderungen an die Signatur](https://developer.android.com/studio/publish/app-signing).

Die Paketwahl ändert die Standardports der lokalen Dienste nicht. Debug und Release verwenden verschiedene Ports. Bei gleichzeitigem Betrieb von zwei Release-Apps, etwa dem Original und dem Fork, können sich die lokalen Dienste in die Quere kommen. Vor dem Wechsel aktive Arbeit sichern und den anderen lokalen Server beenden.

## Einmalig die Schlüssel hinterlegen

Im **privaten** Repo unter **Einstellungen → Actions → Secrets** nur die benötigten Einträge über eine geschützte Verbindung anlegen. Zugriff auf den Runner und auf Änderungen an den Workflows begrenzen. Ein Workflow mit Zugriff auf Secrets kann sie auslesen. Ein im Screenshot sichtbares Runner-Registrierungstoken in Gitea ersetzen und die Konfiguration in Portainer aktualisieren.

| Secret | Inhalt |
| --- | --- |
| `DEBUG_KEYSTORE_BASE64` | Base64 des bisherigen Debug-Keystores, Alias `androiddebugkey` und die üblichen Android-Debug-Passwörter `android` |
| `RELEASE_KEYSTORE_BASE64` | Base64 eines separaten eigenen Release-Keystores |
| `RELEASE_STORE_PASSWORD` | Passwort dieses Keystores |
| `RELEASE_KEY_ALIAS` | Name des Schlüssels im Release-Keystore |
| `RELEASE_KEY_PASSWORD` | Passwort des Schlüssels. Bei PKCS12 üblicherweise dasselbe wie das Store-Passwort. |

Für Debug den Keystore der zuletzt installierten Dev-APK verwenden. Die Build-Umgebung unter `/tmp` ist keine dauerhafte Sicherung. Vor dem Aufräumen das Original an einem geschützten Ort sichern. Für einen neuen Release-Schlüssel eignet sich beispielsweise der folgende Aufruf in einem privaten Verzeichnis. Ein vorhandener Keystore bleibt erhalten.

```bash
umask 077
test ! -e antigem-release.p12 && keytool -genkeypair -storetype PKCS12 \
  -keystore antigem-release.p12 -alias antigem-release \
  -keyalg RSA -keysize 3072 -validity 10000
```

Passwörter am Prompt eingeben und zusammen mit dem Keystore geschützt sichern. Für den Secret-Wert den jeweiligen Keystore lokal mit `base64 -w 0` in eine temporäre Datei umwandeln. Beispiel für den neuen Release-Schlüssel unter Ubuntu in einer privaten Shell.

```bash
umask 077
secret_file=$(mktemp)
base64 -w 0 antigem-release.p12 > "$secret_file"
printf '%s\n' "$secret_file"
```

Nur den Dateiinhalt in das entsprechende [Gitea-Secret](https://docs.gitea.com/usage/actions/secrets) übertragen. Anschließend die temporäre Datei mit `rm -- "$secret_file"` löschen und die Zwischenablage leeren. Base64 lässt sich vollständig zurückwandeln. Schlüsseldateien, Passwörter und Base64-Inhalte dürfen weder in Git noch in Chat, Logs oder Screenshots gelangen.

## Was ins Release gelangt

Unter **Releases** das Vorabrelease mit dem passenden Commit öffnen. Die Hauptdatei heißt `AntiGem-<Version>-<Variante>-arm64.apk`. Sie enthält Ubuntu-Unterstützung, das deutsche Sprachpaket, die Android-Setup-Skripte, den X11-Server und den zugehörigen lokalen Terminalbefehl. Die X11-APK und das `.deb` liegen auch separat bei. Zur Installation zuerst die Haupt-APK öffnen und den X11-Server über die zugehörige App einrichten. Eine laufende Sitzung vor einem Update sichern und beenden.

Die Prüfung kontrolliert Paketnamen, gemeinsame UID, Prozess, Berechtigungen, Signaturen, 16-KiB-Ausrichtung, ZIP-Inhalt und das im Loader gespeicherte Zertifikat. Release-APKs müssen ohne Debug-Flag gebaut sein. `SHA256SUMS` enthält Prüfsummen aller Downloads. Zum Nachprüfen alle Dateien in einen leeren Ordner legen und `sha256sum -c SHA256SUMS` ausführen.

Ein neuer Tag enthält Version, Kurz-Commit und Laufnummer. Der Job prüft Namen und Größe aller hochgeladenen Dateien, bevor er den Entwurf freigibt. Bei einem Abbruch nach dem Anlegen des Entwurfs den unvollständigen Entwurf prüfen und einen neuen Lauf starten. Ein älteres Release bleibt unverändert. Die Release-Beschreibung übernimmt die Einträge der passenden Beta aus [CHANGELOG_DEV.md](../CHANGELOG_DEV.md).

## Fehler eingrenzen

- **Checkout scheitert** – Der Job-Container muss Gitea über die konfigurierte Server-URL auflösen und erreichen können. Runner-Label und Container-Netz prüfen.
- **Fehlendes Secret** – Schreibweise und Geltungsbereich prüfen. Bei `both` sind alle fünf Einträge erforderlich.
- **HTTP 403 beim Veröffentlichen** – Der Job verwendet `GITEA_TOKEN` mit `contents: write`. Die maximalen Rechte der Instanz, des Besitzers und des Repos können diese Anforderung begrenzen. [Gitea-Dokumentation zu Job-Token](https://docs.gitea.com/usage/actions/token-permissions/)
- **HTTP 413 beim Upload** – Größenlimit für Anhänge in Gitea und im vorgeschalteten Proxy prüfen. Die Haupt-APK ist wesentlich größer als die X11-APK.
- **Neue Abhängigkeiten übernehmen** – [prepare.sh](../scripts/gitea/prepare.sh) bindet `kriz84/antigem_languages`, `kriz84/antigem_plugins` und `kriz84/termux-x11` über feste Git-Commits ein. Nach einer Änderung der Pins den X11-Patch und beide Varianten mit `verify` prüfen. Der Patch wird nur in der Arbeitskopie des Runners angewendet.
