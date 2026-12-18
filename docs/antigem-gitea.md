# APKs mit Gitea Actions bauen

Im privaten Repository **kriz/antigem → Actions → AntiGem Dev APKs → Workflow starten** wählen. Für den Entwicklungsstand `standalone-dev` wählen, für den freigegebenen Stand `standalone`. Der [Workflow](../.gitea/workflows/android.yml) startet ausschließlich von Hand. Ein Push, ein Tag oder ein Update von `standalone` löst ihn nicht aus.

| Auswahl | Was auf dem Runner passiert | Freigabe |
| --- | --- | --- |
| `check` | Checkout mit Git-Historie, Architektur, Paketnamen, Changelog und Tests der Veröffentlichung prüfen | Keine |
| `verify` | Debug und Release nacheinander bauen. Pro Variante einen eigenen kurzlebigen Schlüssel erzeugen und die APKs prüfen. | Keine. Die Testdateien werden entfernt. |
| `debug` | Debug mit dem vorhandenen Dev-Schlüssel bauen | Ein Gitea-Vorabrelease |
| `release` | Release mit eigenem Release-Schlüssel bauen | Ein Gitea-Vorabrelease |
| `both` | Erst Debug, dann Release bauen und prüfen | Ein gemeinsames Gitea-Vorabrelease |

`check` und `verify` brauchen keine hinterlegten Signierschlüssel. Für den ersten Versuch `check` auswählen. `verify` benötigt mehrere GB für Android SDK, zwei NDKs, Go, Gradle und die Quellen. Nur auf einem vertrauenswürdigen Runner starten. Der Job verwendet das Label `ubuntu-latest` und benötigt Linux x86_64, Internetzugang und Zugriff auf die interne Gitea-Adresse. Die Pakete werden im kurzlebigen Job-Container installiert.

Der Android-Build auf dem Runner erlaubt dem Gradle-Prozess bis zu 10 GiB Java-Heap und vier logische Prozessoren. Kotlin läuft in diesem Prozess. Ein vollständiger Neubau hat die früheren 4 GiB beim Kompilieren überschritten. Der Container braucht zusätzlich Platz für native Bibliotheken und andere Prozesse. Der lokale Build auf dem Telefon behält seine eigenen Speichergrenzen.

Die vier Bauvarianten erstellen die ARM64-Engine einmal pro Auftrag und prüfen sie in jeder Haupt-APK. Die deutsche Übersetzung kommt aus dem in `scripts/gitea/prepare.sh` festgelegten Sprach-Commit. `check` prüft die Shell-Skripte und die Tests der Containerverwaltung ohne APK-Bau. Debug und Release teilen den Android-Root-Pfad der Engine und die Container. Nur eine App zur Verwaltung derselben Gäste verwenden.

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

**Einmal einrichten.** Gitea behält die Secrets für spätere Builds. Beim Bearbeiten bleibt das Wertfeld [absichtlich leer](https://github.com/go-gitea/gitea/blob/main/templates/shared/secrets/add_list.tmpl). Zum Prüfen des Namens genügt die Liste. Wer keinen neuen Wert setzen möchte, schließt den Dialog mit **Abbrechen**. Die Beschreibung dient nur der Orientierung.

| Secret | Inhalt |
| --- | --- |
| `DEBUG_KEYSTORE_BASE64` | Base64 des bisherigen Debug-Keystores, Alias `androiddebugkey` und die üblichen Android-Debug-Passwörter `android` |
| `RELEASE_KEYSTORE_BASE64` | Base64 eines separaten eigenen Release-Keystores |
| `RELEASE_STORE_PASSWORD` | Passwort dieses Keystores |
| `RELEASE_KEY_ALIAS` | Name des Schlüssels im Release-Keystore |
| `RELEASE_KEY_PASSWORD` | Passwort des Schlüssels. Bei PKCS12 üblicherweise dasselbe wie das Store-Passwort. |

### Debug und Release unterscheiden

Für Updates der Dev-App den Keystore der bisher installierten Dev-APK verwenden. Auch ein neu erzeugter Schlüssel mit demselben Alias und Passwort hat ein anderes Zertifikat. Den bisherigen Keystore aus einer temporären Build-Umgebung vor dem Aufräumen gesondert sichern. Die Quellcode-Sicherung enthält keine privaten Schlüssel.

Die passende X11-App erhält automatisch die Kennung der Haupt-App mit angehängtem `.x11` und wird mit demselben Schlüssel signiert. Für sie sind keine weiteren Secrets oder Variablen nötig.

### Einen Release-Schlüssel einmalig anlegen

Wer bereits einen Release-Keystore hat, überspringt die Erzeugung und prüft unten den Alias. Für einen neuen Keystore unter Ubuntu ein privates Verzeichnis außerhalb des Projekts verwenden. Der folgende Aufruf lässt eine vorhandene Datei bestehen.

```bash
umask 077
key_dir="$HOME/.local/share/antigem-keys"
mkdir -p -m 700 "$key_dir"
release_store="$key_dir/antigem-release.p12"
test ! -e "$release_store" && keytool -genkeypair -storetype PKCS12 \
  -keystore "$release_store" -alias antigem-release \
  -keyalg RSA -keysize 3072 -validity 10000
```

**Alias und Zertifikatsname** haben zwei Funktionen. `-alias antigem-release` legt fest, unter welchem [Eintragsnamen](https://docs.oracle.com/en/java/javase/21/docs/specs/man/keytool.html) Gradle den privaten Schlüssel findet. Genau diesen Namen als `RELEASE_KEY_ALIAS` eintragen. Der bei der Erstellung abgefragte Personenname steht im Zertifikat unter `CN=…` und ist für Empfänger der APK einsehbar. Das Java-Werkzeug kann den Alias eines PKCS12-Eintrags in Kleinbuchstaben anzeigen.

Mit dem folgenden Aufruf den Alias selbst prüfen. Bei einem vorhandenen Keystore zuerst `release_store` auf dessen Pfad setzen. Das Passwort am Prompt eingeben. Beim Eintrag `PrivateKeyEntry` steht der Alias. Das Passwort dieses PKCS12-Keystores für beide Passwort-Secrets verwenden, sofern der Schlüssel dasselbe Passwort hat.

```bash
keytool -list -v -keystore "$release_store" -storetype PKCS12
```

### Den Base64-Wert übertragen

Den Keystore und seine Zugangsdaten gesichert aufbewahren. Für das Secret `RELEASE_KEYSTORE_BASE64` eine vorübergehende Textkopie erzeugen. Das Beispiel prüft die Kopie vor dem Öffnen und zeigt sie in einem lokalen Editor im Lesemodus an. Auf einem privaten Bildschirm arbeiten.

```bash
umask 077
key_file="$HOME/.local/share/antigem-keys/antigem-release.p12"
secret_file=$(mktemp) &&
  base64 -w 0 "$key_file" > "$secret_file" &&
  base64 -d "$secret_file" | cmp -s "$key_file" - &&
  nano --view --softwrap "$secret_file"
```

Den **vollständigen Inhalt** der Textkopie als Wert des [Gitea-Secrets](https://docs.gitea.com/usage/actions/secrets) einsetzen. Ein Pfad wie `/tmp/tmp.abc123` bezeichnet nur die lokale Datei. Der Runner kann diesen Pfad auf dem Handy nicht lesen. Die Terminalausgabe von `cat` würde den privaten Schlüssel im Scrollverlauf hinterlassen. Base64 lässt sich vollständig zurückwandeln.

Nach dem Speichern den Editor schließen, die temporäre Textkopie mit `rm -- "$secret_file"` löschen und die Zwischenablage leeren. Die ursprüngliche Keystore-Datei behalten. Für `DEBUG_KEYSTORE_BASE64` den Vorgang mit dem bisherigen Debug-Keystore als `key_file` wiederholen. Keine Schlüsseldateien, Passwörter oder Base64-Inhalte in Git, Chat, Logs oder Screenshots übertragen.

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
