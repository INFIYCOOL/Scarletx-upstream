# Droidspaces als weitere Linux-Umgebung für AntiGem

Stand 16.12.2026 · [Übersicht](antigem-integration.md) · [Teststand](antigem-teststand.md) · [Schnellbefehle](antigem-befehle-und-ssh.md)

**Ergebnis der Untersuchung**
Ein installiertes Droidspaces kann für AntiGem eine vollständige Ubuntu-Sitzung mit eigenem systemd bereitstellen. Auf dem Testgerät hat Ubuntu gebootet, Befehle beantwortet und sich wieder herunterfahren lassen. Die Dev-APK enthält bislang die Änderung an den Schnellbefehlen. Die Anbindung von Droidspaces ist hier als Entwurf beschrieben.

## Was bedeutet „ein eigenes Linux“?

Ein *rootfs* ist der Dateibaum einer Distribution mit Programmen, Bibliotheken und Konfiguration. Beide Varianten benötigen ihn. Der Unterschied liegt im Start.

| Eigenschaft | Bestehendes Ubuntu-Chroot | Droidspaces im Gerätetest |
| --- | --- | --- |
| Distribution | Ubuntu 26.04.1 LTS | Ubuntu 22.04.5 LTS im ext4-Abbild |
| Kernel | Android auf ARM64 | Derselbe Android-Kernel 6.1.162 |
| PID 1 | Android `init` | Ubuntu `systemd` 249 |
| Prozesse | Prozessraum von Android | Eigener PID-Namensraum |
| Netzwerk | Gemeinsames `localhost` | NAT mit eigener Adresse und eigenem `localhost` |
| Mounts | AntiGem bereitet die Einbindungen vor | Droidspaces übernimmt das Einhängen und den Lebenszyklus |
| Dienste | AntiGem startet die benötigten Prozesse | systemd führt Dienste und Timer im Gast aus |

Droidspaces ähnelt einem LXC-Systemcontainer. Der Monitor richtet unter anderem den PID-Namensraum ein, startet das Gast-Init und wartet auf dessen Ende. Dadurch können etwa ein Webserver, ein SSH-Dienst oder ein Timer unabhängig vom Terminal laufen. Das kann im selben Linux-Kernel wie Android geschehen. Der Kernel wird durch ein anderes Ubuntu-Image nicht ausgetauscht. Ein OpenWrt-Gast hat wiederum seine eigene Dienstverwaltung, typischerweise procd.

**Die Trennung hat Grenzen.** Im Test waren die PID-, Netz- und Mount-Namensräume verschieden, der Benutzer-Namensraum von Android und Gast war derselbe. Ein privilegierter Container mit vollem Hardwarezugriff und Android-Speicher ist kein sicherer Ort für fremden Code. Für die Entwicklung einen eigenen normalen Benutzer vorsehen. Freigaben, Geräte und zusätzliche Rechte nur für den konkreten Bedarf aktivieren. `Allow Sandboxing` ist eine gesonderte Option für Werkzeuge wie Bubblewrap. Weder diese Option noch ein positiver Kerneltest garantieren, dass die Codex-Sandbox für einen bestimmten Benutzer funktioniert.

## Was auf dem Telefon verifiziert wurde

- Die installierte App und das Backend melden 7.5.0. Der lokale Fork `../Droidspaces-OSS` steht auf [7a4822dc](https://github.com/kriz84/Droidspaces-OSS/tree/7a4822dc5996bec1d01eb2627960c41b1ed482a1). Für die Untersuchung blieb er unverändert.
- `check` meldete alle Pflichtprüfungen und alle Empfehlungen als erfüllt. PID, IPC, Mounts, Netzwerk- und User-Namespaces sowie cgroup v2 sind vorhanden. Speicherlimit und CPU-Zuordnung sind verfügbar. CPU-Quoten, Prozesslimit und Macvlan meldete diese Kombination als nicht verfügbar. Der Kernel musste für diesen Test nicht verändert werden.
- Ein vorhandener, zunächst gestoppter Container wurde über die installierte App auf dem virtuellen Bildschirm gestartet. Der frei gewählte Containername ist keine Versionsangabe. Das System meldete Ubuntu 22.04.5 LTS, `/usr/lib/systemd/systemd` als PID 1 und `running`. Zehn Dienste liefen, kein Dienst war fehlgeschlagen.
- Die CLI übergab ein Argument mit Leerzeichen korrekt. `run` reichte den Exitcode 13 eines Testprozesses weiter. Über `--stdin` kamen sieben Testbytes bei `wc -c` an. Die direkte Route zum Gast bestand über die Droidspaces-Bridge.
- Der SSH-Dienst war aktiv. Es gab keinen normalen lokalen Login-Benutzer. Bash und `su` waren vorhanden. Weder `tmux` noch die AntiGem-Bridge wurden im Suchpfad gefunden. Es erfolgten kein SSH-Login und keine Installation.
- Nach dem Test meldete Droidspaces erfolgreiches Aushängen des Abbilds. `show` listete wieder einen installierten und keinen laufenden Container. Das AntiGem-Chroot blieb in Betrieb. Netzwerkmodus, Freigaben, Kernel, Benutzer und Zertifikate blieben unverändert.

### Nachprüfen auf Android

Die folgenden Beispiele gelten in einer Android-Root-Shell. Aus dem AntiGem-Chroot lässt sich eine einzelne Zeile wie `android-su -c '/data/local/Droidspaces/bin/droidspaces --json show'` verwenden. Eine eventuell fehlende ADB-Verbindung ist für den Zugriff über AntiGems Android-Automatisierung unerheblich. Bei der Entwicklung eines eigenen Droidspaces-Builds die Testvorgaben in dessen `AGENTS.md` beachten.

```sh
ds=/data/local/Droidspaces/bin/droidspaces
"$ds" --version
"$ds" --json check
"$ds" --json show
```

Für einen **bereits laufenden** Container den Beispielnamen ersetzen. Die folgenden Diagnosebefehle benötigen kein SSH und verändern keine Gastkonfiguration.

```sh
name='Mein Ubuntu'
"$ds" --name="$name" --json info
"$ds" --name="$name" run -- cat /etc/os-release
"$ds" --name="$name" run -- cat /proc/1/comm
"$ds" --name="$name" run -- systemctl is-system-running
"$ds" --name="$name" run -- systemctl --no-pager --failed
```

`systemctl` passt nur bei systemd. `run` ohne Benutzer läuft standardmäßig als root. Das ist für die spätere Arbeitsumgebung die falsche Voreinstellung. Für eine interaktive Sitzung mit einem zuvor geprüften Benutzer und für einen separaten Prozess sind unterschiedliche Aufrufe vorgesehen.

```sh
account='entwicklung'
"$ds" --name="$name" enter "$account"
# Nach dem Verlassen der Sitzung
"$ds" --name="$name" --user="$account" run -- id -u
```

## Welches Netzwerk passt?

Der Benutzer entscheidet in Droidspaces. AntiGem soll den Modus beim Verbinden erkennen und anzeigen. Ein Start darf die gespeicherte Konfiguration nicht durch zusätzliche Netzwerkoptionen überschreiben.

| Modus | Bedeutung für AntiGem |
| --- | --- |
| **Host** | Android und Gast teilen den Netzwerkstack. Einfachster direkter Weg zur Bridge auf `127.0.0.1`. Zwei freie Ports für Bridge und Hub sowie die Authentifizierung prüfen. Auch andere Gastdienste verwenden Androids Schnittstellen. |
| **NAT** | Eigener Netzwerkstack. Terminal und Diagnose über die CLI funktionieren unabhängig von SSH. Für die IDE beide Loopback-Ports etwa über AntiGems vorhandenen SSH-Tunnel verbinden. Gastadresse nach jedem Start neu ermitteln. |
| **Gateway** | Ein weiterer Gast wie OpenWrt übernimmt Routing und DNS. Erreichbarkeit getrennt prüfen. Zum Einstieg kein zweiter Gast nötig. |
| **None** | Offline. Ein lokales Terminal bleibt sinnvoll. Netzwerkabhängige Funktionen offen als nicht verfügbar kennzeichnen. |
| **Macvlan** | Auf dieser Gerätekonfiguration nicht verfügbar. Auch bei Unterstützung braucht die Verbindung vom Telefon eine eigene Prüfung. |

**Vor einem Wechsel auf Host** die laufenden Dienste im Gast prüfen. Im getesteten NAT-Gast lauschte SSH auf allen Gastadressen. Bei gemeinsamem Netzwerk kann ein Dienst so auch an den Telefonschnittstellen lauschen. Ein Netzwerkmanager im Gast könnte die Android-Verbindung verändern. Für den ersten Terminaltest den bestehenden Modus beibehalten. Für getrennte Entwicklungsumgebungen ist NAT eine gute Ausgangslage. Den Host-Weg separat mit einem dafür eingerichteten Gast prüfen.

## Vorgeschlagene Umsetzung in AntiGem

1. **Bestehende Installation erkennen.** Unter „Wo Agenten laufen“ einen zusätzlichen Eintrag „Droidspaces“ mit Status, Version, Containerwahl, Benutzer und „Terminal testen“ anbieten. Zuerst eine unabhängige Testsitzung öffnen. Das aktive Chroot, die laufende Bridge und die Sitzungen bleiben ausgewählt. Neue Einstellungszeilen über `SearchableSetting` erfassen.
2. **Terminal vor Agenten.** Nur die installierte CLI über den vorhandenen Android-Root-Zugang ansprechen. `enter USER` braucht ein echtes Terminal. Für automatisierte Aufgaben `--user=USER run -- …` verwenden. Benutzer und Ziel vorab validieren, die UID im Gast prüfen und bei fehlendem normalen Konto abbrechen. Im gestarteten Prozess Arbeitsordner, HOME, PATH, UTF-8, Strg+C, Fenstergröße, Beenden und mehrere Tabs prüfen. Befehle mit Parametern als Argumente übertragen. Ein einzelnes Argument mit Leerzeichen kann von `run` als Shell-Programm behandelt werden.
3. **IDE und Dateien.** Die zur APK passende statische Linux-Bridge im Gast als normaler Benutzer einrichten. Eine eigene, versionierte Datei für AntiGem Dev verhindert Konflikte mit anderen Installationen. Über `--stdin` lässt sich eine Datei zunächst in ein temporäres Ziel im Gast übertragen. Länge, Prüfsumme und Version prüfen und erst dann umschalten. Keine laufende Bridge überschreiben. Zugriff über die beiden lokalen Ports oder über einen geprüften Tunnel. Dateioperationen über die Bridge als Gastbenutzer testen.
4. **Agenten und Werkzeuge.** Erst nach erfolgreichem Verbindungstest das Ziel aktivierbar machen. Codex, Git-Identität, SSH-Agent, Projektpfade, SDK, NDK, CMake und Umgebungsvariablen im Gast prüfen. Ein Gast erbt keine Chroot-Anmeldedaten. Die Codex-Sandbox separat als normaler Benutzer testen. Das Menü für Schnellbefehle kann dieselbe Bibliothek verwenden. Projektgebundene Befehle brauchen eine eigene Zielkennung pro Container und Benutzer. Die Bash-Initialisierung benötigt einen eigenen Übergabeweg.
5. **Desktop und Installation.** X11, XKB, Audio und Grafik erst nach den Terminal- und Bridge-Tests integrieren. Die offizielle Droidspaces-Anbindung erwartet `com.termux` und `com.termux.x11`. Der Ubuntu-Zweig von AntiGem betreibt einen eigenen X-Server mit Socket-Freigabe. Das muss mit Gast-UID, Socket-Rechten und XKB getestet werden. Den Installationsassistenten und die Abbildverwaltung zunächst bei Droidspaces belassen.

**Sitzungsregeln.** Das Schließen eines Tabs beendet nur dessen Prozess. Ein vom Benutzer gestarteter Container bleibt beim Schließen von AntiGem an. Änderungen der aktiven Umgebung benötigen einen klaren Wechsel mit Rückweg. Ein verschwundener Gast darf nicht zu einer Ausführung desselben Befehls im Chroot, auf Android oder als root führen. Bei einem Neustart alte Ports, Prozesse und aktive Projekte erneut zuordnen.

## Einstiegspunkte im Quellcode

| Bereich | Relevante Stellen |
| --- | --- |
| Auswahl und Laufzeit | [AuthPreferences](../app/src/main/java/ai/antigem/data/preferences/AuthPreferences.kt), [LocalEnvironmentManager](../app/src/main/java/ai/antigem/data/local/LocalEnvironmentManager.kt) und [RunConfigManager](../app/src/main/java/ai/antigem/data/ide/RunConfigManager.kt). Aktuell unterscheidet der lokale Modus Termux und Ubuntu-Chroot. Zusätzlich gibt es Serverziele. |
| Chroot und Terminal | [ChrootManager](../app/src/main/java/ai/antigem/data/local/chroot/ChrootManager.kt), [chrootctl.sh](../app/src/main/assets/chroot/chrootctl.sh) und [LocalTerminalManager](../app/src/main/java/ai/antigem/data/local/LocalTerminalManager.kt). Ein Droidspaces-Abbild niemals als vorhandenes Chroot übernehmen oder parallel mounten. |
| Bridge und Ports | [LocalServerManager](../app/src/main/java/ai/antigem/data/local/LocalServerManager.kt), [RemoteServerManager](../app/src/main/java/ai/antigem/data/remote/RemoteServerManager.kt) mit `syncLocalForwards` und [Go-Bridge](../agy_ide_bridge/main.go). Die SSH-Weiterleitung ist wiederverwendbar. Die Serverlogik für Start, Stopp und tmux muss separat geprüft werden. |
| Dateien und Build-Werkzeuge | [AntiGemDocumentsProvider](../app/src/main/java/ai/antigem/data/files/AntiGemDocumentsProvider.kt), [ChrootSetup](../app/src/main/java/ai/antigem/data/local/chroot/ChrootSetup.kt) und [AndroidDevManager](../app/src/main/java/ai/antigem/data/androiddev/AndroidDevManager.kt). Die bisherigen Installationspfade und Root-Aufrufe gelten für das Chroot. |
| Desktop | [X11DesktopManager](../app/src/main/java/ai/antigem/data/x11/X11DesktopManager.kt), [Droidspaces X11](https://github.com/ravindu644/Droidspaces-OSS/blob/7a4822dc5996bec1d01eb2627960c41b1ed482a1/src/android/x11.c) und [Grafik und Audio](https://github.com/ravindu644/Droidspaces-OSS/blob/main/Documentation/Graphics-and-Audio.md). |

Bei Droidspaces sind [Monitor](https://github.com/ravindu644/Droidspaces-OSS/blob/7a4822dc5996bec1d01eb2627960c41b1ed482a1/src/monitor/monitor.c), [Gaststart](https://github.com/ravindu644/Droidspaces-OSS/blob/7a4822dc5996bec1d01eb2627960c41b1ed482a1/src/boot/init.c) und [Befehlsausführung](https://github.com/ravindu644/Droidspaces-OSS/blob/7a4822dc5996bec1d01eb2627960c41b1ed482a1/src/container/exec.c) entscheidend. Im Verzeichnis `Android/app/src/main/java/com/droidspaces/app/util/` liegen `ContainerManager.kt`, `ContainerCommandBuilder.kt`, `ContainerInitManager.kt`, `ContainerInstaller.kt` und `RootfsRepository.kt`.

- `--json check` liefert auch bei fehlenden Voraussetzungen Exitcode 0. Das Feld `requirements_met` auswerten.
- `--json show` nennt die Gesamtzahl und die laufenden Container. Bei einem gestoppten Gast war `total` gleich 1 und `running` leer. Für die Auswahl auch gestoppter Container liest die Droidspaces-App die Verzeichnisse unter `/data/local/Droidspaces/Containers/`. Nur die benötigten Metadaten aus der Host-Konfiguration lesen. Niemals eine Konfiguration als Shell-Skript laden.
- `--json info` liefert Laufzeitdaten zu einem aktiven Gast. Nutzereingaben und Gastdaten bleiben Daten. Alle dynamischen Argumente begrenzen, validieren und getrennt quoten. Weder vollständige Konfigurationen noch Zugangsdaten protokollieren.
- Den laufenden Droidspaces-Daemon und die installierte CLI gemeinsam verwenden. Dafür braucht AntiGem weder ein eigenes Kernelprojekt noch eine Kopie des C-Backends. Ein eigener Droidspaces-Build benötigt später das in `.gitmodules` festgelegte [BusyBox-Submodul](https://github.com/Droidspaces/busybox-droidspaces). Für diese Untersuchung wurde es nicht ausgecheckt.

## Wenn die Distributionsliste nicht lädt

Die Android-App zeigte wiederholt `CertPathValidatorException: Trust anchor for certification path not found`. Sie lädt den [offiziellen Katalog](https://github.com/Droidspaces/Droidspaces-rootfs-builder/blob/main/rootfs.json) über HTTPS. Die Anfrage geht von `github.com` per Weiterleitung an `raw.githubusercontent.com`. Android-`curl` und Ubuntu-`curl` erhielten mit Zertifikatsprüfung denselben gültigen Katalog. Dessen Git-Blob stimmte mit der GitHub-Abfrage überein. Alle 18 ARM64-Einträge stimmten bei URL, Größe und deklarierter Prüfsumme mit den [Release-Metadaten](https://github.com/Droidspaces/Droidspaces-rootfs-builder/releases/tag/v20261214-211154) überein.

Die fehlende vertrauenswürdige Zertifikatskette betrifft den Verbindungsweg der App. Die Ursache ist offen. Der Befund allein beweist weder einen Fehler im Kernel noch eine Sperre im DNS-Server. Zuerst pro App wirksame VPNs, HTTPS-Filter und die beiden Zielhosts vergleichen. Einen Vergleich mit einem anderen Netz nur bei Bedarf durchführen. Keine TLS-Prüfung abschalten. [Android beschreibt mögliche Ursachen der Zertifikatsmeldung](https://developer.android.com/privacy-and-security/security-ssl).

**Ausweichweg.** Im Browser ein passendes ARM64-Archiv auswählen, die SHA-256-Prüfsumme der heruntergeladenen Datei kontrollieren und in Droidspaces unter **Container → + → Install from file** die gepackte Datei auswählen. Die Datei muss ein startbares Init-System enthalten. Für einen Versuch einen neuen Namen vergeben. Das vorhandene Chroot und das bestehende Abbild bleiben erhalten.

Die für das Telefon erzeugte HTML-Übersicht vom 16.12.2026 enthält zusätzlich 50 ARM64-Einträge aus dem [Linux-Containers-Spiegel](https://github.com/Droidspaces/linuxcontainers-mirror). [Ubuntu 26.04 heißt Resolute](https://releases.ubuntu.com/resolute/). Dieses zusätzliche Image wurde nur auf Erreichbarkeit und gemeldete Größe geprüft. Abbilddateien wurden weder heruntergeladen noch installiert. Die Spiegel-Links können ablaufen. Prüfsummen gelten nur für den jeweils angegebenen Build.

## Weiterführende Dokumentation

- [Installation auf Android](https://github.com/ravindu644/Droidspaces-OSS/blob/main/Documentation/Installation-Android.md) und [Oberfläche mit Bildern](https://github.com/ravindu644/Droidspaces-OSS/blob/main/Documentation/Usage-Android-App.md)
- [CLI und JSON](https://github.com/ravindu644/Droidspaces-OSS/blob/main/Documentation/Linux-CLI.md), [Einstellungen und Rechte](https://github.com/ravindu644/Droidspaces-OSS/blob/main/Documentation/Features.md) und [Netzwerkmodi](https://github.com/ravindu644/Droidspaces-OSS/blob/main/Documentation/Networking-From-Zero.md)
- [Kernelvoraussetzungen](https://github.com/ravindu644/Droidspaces-OSS/blob/main/Documentation/Kernel-Configuration.md), [Samsung-Buildaktion](https://github.com/Andromodgod/Samsung_KernelSU_SUSFS/blob/main/.github/actions/droidspaces/action.yml) und [Fehlersuche](https://github.com/ravindu644/Droidspaces-OSS/blob/main/Documentation/Troubleshooting.md). Die Buildaktion zeigt vorgesehene Optionen. Für die tatsächlich laufende Konfiguration zählen die Geräteprüfungen.
