# Droidspaces als weitere Linux-Umgebung für AntiGem

Stand 16.12.2026 · [Übersicht](antigem-integration.md) · [Teststand](antigem-teststand.md) · [Schnellbefehle](antigem-befehle-und-ssh.md)

Im Zweig `antigem-canary` kann AntiGem ein **Droidspaces-Terminal als eigenen Tab** öffnen. Das ist der erste Schritt für eine zusätzliche Linux-Umgebung. Die IDE, die Agenten, bestehende Terminals und das bisherige Ubuntu-Chroot behalten ihre Einstellungen. Die Distribution und die Containerkonfiguration verwaltest du in Droidspaces.

## Einen Container im Terminal öffnen

1. Im vollständigen Terminal oben rechts das **Sitzungsmenü** oder links die Seitenleiste öffnen. **Droidspaces-Terminal** antippen. Erst dann fragt AntiGem für diesen Zugriff Android-Root an. Der Android-Zugang wird für die installierte CLI benötigt. Du brauchst weder eine SSH-Verbindung noch eine eigene IP-Adresse.
2. Einen Container auswählen. Bei **Gestoppt** erst die Hinweise prüfen. **Container starten** verwendet die gespeicherte Konfiguration einschließlich Netzwerk und Freigaben. Dienste des Gasts können dabei starten. **Droidspaces öffnen** führt zur Verwaltung. Anschließend die Liste mit dem Pfeilkreis aktualisieren.
3. Bei laufendem Container das angezeigte System, PID-1-Programm, Netzwerk, den gemeldeten Containertyp und etwaige Warnungen prüfen. Den gewünschten Linux-Benutzer auswählen und **Tab öffnen** antippen. Der Tab heißt etwa `DS · entwicklung@Mein Ubuntu`.
4. Im Tab mit `id`, `pwd`, `tty` und `cat /proc/1/comm` Benutzer, Arbeitsordner, Terminal und Init-Prozess prüfen. Bei systemd zeigt `systemctl --failed` fehlgeschlagene Dienste. Nach `exit` läuft der Container weiter. Bei Bedarf in Droidspaces stoppen.
5. In Bash öffnen `/git push` und `/q Speicherplatz` die Suche. Auch ein Alias mit aktiviertem Direktstart öffnet im Gast die Vorschau. **Einfügen** überträgt die geprüfte Zeile, Enter startet sie. Der Blitz funktioniert zusätzlich in anderen Shells.

**Wenn die Benutzerliste leer ist**, fehlt möglicherweise noch ein normales Konto im Gast. Das war beim früheren Gerätetest mit `ubuntu26` der Fall. AntiGem legt keines an. Es berücksichtigt lokale Konten aus `/etc/passwd` mit einer UID von 1000 bis 65533, einfachem Benutzernamen und gängiger interaktiver Shell. Es braucht ein nutzbares Home-Verzeichnis und `su` im Gast. Ein normales Konto mit Bash lässt sich bei Bedarf in der Verwaltung der Distribution einrichten. Danach auf **Aktualisieren** tippen.

### Was AntiGem überprüft

- Die [Auswahl](../app/src/main/java/ai/antigem/ui/components/DroidspacesDialog.kt) startet beim Öffnen keinen Gast. Der [CLI-Zugriff](../app/src/main/java/ai/antigem/data/local/droidspaces/Droidspaces.kt) liest den Status und für gestoppte Container die Zeile `name=` aus der gespeicherten Konfiguration. Konfigurationsdateien werden nie als Shell-Code eingelesen.
- Bei der Auswahl eines laufenden Gasts liest eine Diagnose mit den Standardrechten der Container-CLI den Namen von PID 1 sowie Kontonamen, UIDs und Shells. Die Anmeldung verwendet `--user=… run -- …`. Bei `enter` wäre bei fehlendem `su` ein Rückfall auf eine andere Shell möglich. AntiGem prüft die Container-PID erneut und kontrolliert im Gast Terminal, UID, Benutzername und Home-Verzeichnis. Scheitert die Prüfung, endet der Login. Eine Anmeldung als root bietet der Tab nicht an.
- Der Gast bekommt beim Bash-Start die globalen Kürzelnamen. Befehlsinhalte, gespeicherte Variablenwerte, Projektkürzel und Berechtigungen zum Direktstart bleiben in AntiGem. Für Kürzelnamen sind 1024 Zeichen einschließlich Trennzeichen reserviert, damit der Aufruf in die 4096 Byte von `su -c` bei Droidspaces passt. Weitere Befehle bleiben über den Blitz und die Suche verfügbar. Ein neuer Tab übernimmt geänderte Kürzel.
- Für diesen Tab fragt AntiGem keine Git-Vorschläge aus dem aktuellen IDE-Projekt ab. Die Terminal-Bridge benötigt eine ausdrücklich angegebene Sitzung, wenn gerade ein Gast aktiv ist. Das ist keine zusätzliche Sicherheitsgrenze gegenüber einem vertrauenswürdigen Terminalwerkzeug mit explizitem Sitzungszugriff.

## Quellstand und installierte Version

Die Referenz für die Entwicklung ist `../Droidspaces-OSS` auf **`dev`**. Am 16.12.2026 wurden `main` von `7a4822dc` um 70 und `dev` von `69db2c66` um 27 Commits vorgezogen. Beide zeigten danach auf [863eed3c, Version 7.6.0](https://github.com/kriz84/Droidspaces-OSS/tree/863eed3ccdefc265566d8d11c3dcd48bad86b9d0). Ein Git-Update ändert die auf Android installierte App und das Backend nicht. Auf diesem Gerät meldete die CLI weiterhin 7.5.0.

Ab 7.6.0 meldet [`info`](https://github.com/kriz84/Droidspaces-OSS/blob/863eed3ccdefc265566d8d11c3dcd48bad86b9d0/src/container/info.c) das Feld `unprivileged`. Fehlt das Feld, erscheint **Containertyp nicht gemeldet**. Bei einem [unprivilegierten Container](https://github.com/kriz84/Droidspaces-OSS/blob/863eed3ccdefc265566d8d11c3dcd48bad86b9d0/Documentation/Features.md#unprivileged-container) ordnet ein Benutzer-Namensraum die UIDs des Gasts einem getrennten Bereich auf dem Gerät zu. Der Containertyp und die Wahl eines normalen Login-Kontos sind zwei getrennte Entscheidungen. Der neue Tab ändert weder Dateibesitz noch Containertyp.

### Beide Droidspaces-Branches lokal aktualisieren

Dieses Beispiel gilt in der Arbeitskopie `../Droidspaces-OSS` mit einem bereits synchronisierten GitHub-Fork als `origin`. Vorher mit `git status -sb` die Arbeitskopie prüfen. Bei eigenen noch offenen Änderungen zuerst die Arbeit sichern. `--ff-only` bricht bei auseinandergegangener Historie ab. Die Befehle enden wieder auf `dev`.

```bash
(
  set -e
  git fetch --no-tags origin refs/heads/main:refs/remotes/origin/main refs/heads/dev:refs/remotes/origin/dev
  git switch main
  git merge --ff-only origin/main
  git switch dev
  git merge --ff-only origin/dev
  git branch -vv
)
```

Der Ablauf holt beide Branches aus deinem Fork. Wie man [zusätzliche Branches des Originalprojekts betrachtet](antigem-ide.md#neue-branches-des-originalprojekts-ansehen), zeigt das Beispiel für AntiGem.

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

- Der frühere Starttest fand mit App und Backend 7.5.0 statt. Die erneute Bestandsabfrage mit dem Code aus Canary fand auf dem Gerät einen gestoppten Container. Für diese Abfrage wurde kein Gast gestartet.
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

`systemctl` setzt systemd voraus. `run` ohne Benutzerauswahl führt die Diagnose standardmäßig als root im Gast aus. Für die Kontrolle eines bereits vorhandenen Benutzerkontos dessen Namen einsetzen.

```sh
account='entwicklung'
"$ds" --name="$name" --user="$account" run -- id -u
```

## Welches Netzwerk passt?

Die Auswahl erfolgt in Droidspaces. AntiGem zeigt den gemeldeten Modus an und setzt beim Start keine eigenen Netzwerkoptionen.

| Modus | Bedeutung für AntiGem |
| --- | --- |
| **Host** | Android und Gast teilen den Netzwerkstack. Einfachster direkter Weg zur Bridge auf `127.0.0.1`. Zwei freie Ports für Bridge und Hub sowie die Authentifizierung prüfen. Auch andere Gastdienste verwenden Androids Schnittstellen. |
| **NAT** | Eigener Netzwerkstack. Terminal und Diagnose über die CLI funktionieren unabhängig von SSH. Für die IDE beide Loopback-Ports etwa über AntiGems vorhandenen SSH-Tunnel verbinden. Gastadresse nach jedem Start neu ermitteln. |
| **Gateway** | Ein weiterer Gast wie OpenWrt übernimmt Routing und DNS. Erreichbarkeit getrennt prüfen. Zum Einstieg kein zweiter Gast nötig. |
| **None** | Offline. Ein lokales Terminal bleibt sinnvoll. Netzwerkabhängige Funktionen offen als nicht verfügbar kennzeichnen. |
| **Macvlan** | Auf dieser Gerätekonfiguration nicht verfügbar. Auch bei Unterstützung braucht die Verbindung vom Telefon eine eigene Prüfung. |

**Vor einem Wechsel auf Host** die laufenden Dienste im Gast prüfen. Im getesteten NAT-Gast lauschte SSH auf allen Gastadressen. Bei gemeinsamem Netzwerk kann ein Dienst so auch an den Telefonschnittstellen lauschen. Ein Netzwerkmanager im Gast könnte die Android-Verbindung verändern. Für den ersten Terminaltest den bestehenden Modus beibehalten. Für getrennte Entwicklungsumgebungen ist NAT eine gute Ausgangslage. Den Host-Weg separat mit einem dafür eingerichteten Gast prüfen.

## Nächste Schritte nach dem Terminaltest

1. **Bedienprobe auf dem Gerät.** Auf dem Zielgerät die Anmeldung in einem echten Gast, Arbeitsordner, HOME, PATH, UTF-8, Strg+C, Größenänderungen, Tabwechsel und das Beenden prüfen. Der [Teststand](antigem-teststand.md) trennt diese Prüfung von den automatisierten Tests.
2. **Laufzeitauswahl.** Nach der Bedienprobe unter „Wo Agenten laufen“ einen zusätzlichen Eintrag für Droidspaces mit Status, Version, Containerwahl, Benutzer und Verbindungstest planen. Neue Einstellungszeilen über `SearchableSetting` erfassen.
3. **IDE und Dateien.** Die zur APK passende statische Linux-Bridge im Gast als normaler Benutzer einrichten. Eine eigene, versionierte Datei für AntiGem Dev verhindert Konflikte mit anderen Installationen. Über `--stdin` lässt sich eine Datei zunächst in ein temporäres Ziel im Gast übertragen. Länge, Prüfsumme und Version prüfen und erst dann umschalten. Keine laufende Bridge überschreiben. Zugriff über die beiden lokalen Ports oder über einen geprüften Tunnel. Dateioperationen über die Bridge als Gastbenutzer testen.
4. **Agenten und Werkzeuge.** Erst nach erfolgreichem Verbindungstest das Ziel aktivierbar machen. Codex, Git-Identität, SSH-Agent, Projektpfade, SDK, NDK, CMake und Umgebungsvariablen im Gast prüfen. Ein Gast erbt keine Chroot-Anmeldedaten. Die Codex-Sandbox separat als normaler Benutzer testen. Das Menü für Schnellbefehle kann dieselbe Bibliothek verwenden. Projektgebundene Befehle brauchen eine eigene Zielkennung pro Container und Benutzer. Die Übergabe der Bash-Kürzel im Terminal ist bereits verfügbar.
5. **Desktop und Installation.** X11, XKB, Audio und Grafik erst nach den Terminal- und Bridge-Tests integrieren. Die offizielle Droidspaces-Anbindung erwartet `com.termux` und `com.termux.x11`. Der Ubuntu-Zweig von AntiGem betreibt einen eigenen X-Server mit Socket-Freigabe. Das muss mit Gast-UID, Socket-Rechten und XKB getestet werden. Den Installationsassistenten und die Abbildverwaltung zunächst bei Droidspaces belassen.

**Sitzungsregeln.** Das Schließen eines Tabs beendet nur dessen Prozess. Ein vom Benutzer gestarteter Container bleibt beim Schließen von AntiGem an. Änderungen der aktiven Umgebung benötigen einen klaren Wechsel mit Rückweg. Ein verschwundener Gast darf nicht zu einer Ausführung desselben Befehls im Chroot, auf Android oder als root führen. Bei einem Neustart alte Ports, Prozesse und aktive Projekte erneut zuordnen.

## Einstiegspunkte im Quellcode

| Bereich | Relevante Stellen |
| --- | --- |
| Auswahl und Laufzeit | [AuthPreferences](../app/src/main/java/ai/antigem/data/preferences/AuthPreferences.kt), [LocalEnvironmentManager](../app/src/main/java/ai/antigem/data/local/LocalEnvironmentManager.kt) und [RunConfigManager](../app/src/main/java/ai/antigem/data/ide/RunConfigManager.kt). Aktuell unterscheidet der lokale Modus Termux und Ubuntu-Chroot. Zusätzlich gibt es Serverziele. |
| Chroot und Terminal | [ChrootManager](../app/src/main/java/ai/antigem/data/local/chroot/ChrootManager.kt), [chrootctl.sh](../app/src/main/assets/chroot/chrootctl.sh) und [LocalTerminalManager](../app/src/main/java/ai/antigem/data/local/LocalTerminalManager.kt). Ein Droidspaces-Abbild niemals als vorhandenes Chroot übernehmen oder parallel mounten. |
| Bridge und Ports | [LocalServerManager](../app/src/main/java/ai/antigem/data/local/LocalServerManager.kt), [RemoteServerManager](../app/src/main/java/ai/antigem/data/remote/RemoteServerManager.kt) mit `syncLocalForwards` und [Go-Bridge](../agy_ide_bridge/main.go). Die SSH-Weiterleitung ist wiederverwendbar. Die Serverlogik für Start, Stopp und tmux muss separat geprüft werden. |
| Dateien und Build-Werkzeuge | [AntiGemDocumentsProvider](../app/src/main/java/ai/antigem/data/files/AntiGemDocumentsProvider.kt), [ChrootSetup](../app/src/main/java/ai/antigem/data/local/chroot/ChrootSetup.kt) und [AndroidDevManager](../app/src/main/java/ai/antigem/data/androiddev/AndroidDevManager.kt). Die bisherigen Installationspfade und Root-Aufrufe gelten für das Chroot. |
| Desktop | [X11DesktopManager](../app/src/main/java/ai/antigem/data/x11/X11DesktopManager.kt), [Droidspaces X11](https://github.com/kriz84/Droidspaces-OSS/blob/863eed3ccdefc265566d8d11c3dcd48bad86b9d0/src/android/x11.c) und [Grafik und Audio](https://github.com/kriz84/Droidspaces-OSS/blob/dev/Documentation/Graphics-and-Audio.md). |

Bei Droidspaces sind [Monitor](https://github.com/kriz84/Droidspaces-OSS/blob/863eed3ccdefc265566d8d11c3dcd48bad86b9d0/src/monitor/monitor.c), [Gaststart](https://github.com/kriz84/Droidspaces-OSS/blob/863eed3ccdefc265566d8d11c3dcd48bad86b9d0/src/boot/init.c) und [Befehlsausführung](https://github.com/kriz84/Droidspaces-OSS/blob/863eed3ccdefc265566d8d11c3dcd48bad86b9d0/src/container/exec.c) entscheidend. Im Verzeichnis `Android/app/src/main/java/com/droidspaces/app/util/` liegen `ContainerManager.kt`, `ContainerCommandBuilder.kt`, `ContainerInitManager.kt`, `ContainerInstaller.kt` und `RootfsRepository.kt`.

- `--json check` liefert auch bei fehlenden Voraussetzungen Exitcode 0. Das Feld `requirements_met` auswerten.
- `--json show` nennt die Gesamtzahl und die laufenden Container. Bei einem gestoppten Gast war `total` gleich 1 und `running` leer. Für die Auswahl auch gestoppter Container liest die Droidspaces-App die Verzeichnisse unter `/data/local/Droidspaces/Containers/`. Nur die benötigten Metadaten aus der Host-Konfiguration lesen. Niemals eine Konfiguration als Shell-Skript laden.
- `--json info` liefert Laufzeitdaten zu einem aktiven Gast. Nutzereingaben und Gastdaten bleiben Daten. Alle dynamischen Argumente begrenzen, validieren und getrennt quoten. Weder vollständige Konfigurationen noch Zugangsdaten protokollieren.
- Den laufenden Droidspaces-Daemon und die installierte CLI gemeinsam verwenden. Dafür braucht AntiGem weder ein eigenes Kernelprojekt noch eine Kopie des C-Backends. Ein eigener Droidspaces-Build benötigt später das in `.gitmodules` festgelegte [BusyBox-Submodul](https://github.com/Droidspaces/busybox-droidspaces). Für diese Untersuchung wurde es nicht ausgecheckt.

## Wenn die Distributionsliste nicht lädt

Die Android-App zeigte wiederholt `CertPathValidatorException: Trust anchor for certification path not found`. Sie lädt den [offiziellen Katalog](https://github.com/Droidspaces/Droidspaces-rootfs-builder/blob/main/rootfs.json) über HTTPS. Die Anfrage geht von `github.com` per Weiterleitung an `raw.githubusercontent.com`. Android-`curl` und Ubuntu-`curl` erhielten mit Zertifikatsprüfung denselben gültigen Katalog. Dessen Git-Blob stimmte mit der GitHub-Abfrage überein. Alle 18 ARM64-Einträge stimmten bei URL, Größe und deklarierter Prüfsumme mit den [Release-Metadaten](https://github.com/Droidspaces/Droidspaces-rootfs-builder/releases/tag/v20261214-211154) überein.

**Auf dem Testgerät funktionierte die Liste wieder, sobald der Network Interceptor von AntiGem ausgeschaltet war.** Bei erneutem Auftreten zuerst prüfen, ob der Interceptor für Droidspaces aktiv ist. Die Zertifikatsprüfung eingeschaltet lassen. Bleibt der Fehler bestehen, die VPN- und HTTPS-Filter für die App sowie beide Zielhosts vergleichen. [Android beschreibt mögliche Ursachen der Zertifikatsmeldung](https://developer.android.com/privacy-and-security/security-ssl).

**Ausweichweg.** Im Browser ein passendes ARM64-Archiv auswählen, die SHA-256-Prüfsumme der heruntergeladenen Datei kontrollieren und in Droidspaces unter **Container → + → Install from file** die gepackte Datei auswählen. Die Datei muss ein startbares Init-System enthalten. Für einen Versuch einen neuen Namen vergeben. Das vorhandene Chroot und das bestehende Abbild bleiben erhalten.

Die für das Telefon erzeugte HTML-Übersicht vom 16.12.2026 enthält zusätzlich 50 ARM64-Einträge aus dem [Linux-Containers-Spiegel](https://github.com/Droidspaces/linuxcontainers-mirror). [Ubuntu 26.04 heißt Resolute](https://releases.ubuntu.com/resolute/). Dieses zusätzliche Image wurde nur auf Erreichbarkeit und gemeldete Größe geprüft. Abbilddateien wurden weder heruntergeladen noch installiert. Die Spiegel-Links können ablaufen. Prüfsummen gelten nur für den jeweils angegebenen Build.

## Weiterführende Dokumentation

- [Installation auf Android](https://github.com/kriz84/Droidspaces-OSS/blob/dev/Documentation/Installation-Android.md) und [Oberfläche mit Bildern](https://github.com/kriz84/Droidspaces-OSS/blob/dev/Documentation/Usage-Android-App.md)
- [CLI und JSON](https://github.com/kriz84/Droidspaces-OSS/blob/dev/Documentation/Linux-CLI.md), [Einstellungen und Rechte](https://github.com/kriz84/Droidspaces-OSS/blob/dev/Documentation/Features.md) und [Netzwerkmodi](https://github.com/kriz84/Droidspaces-OSS/blob/dev/Documentation/Networking-From-Zero.md)
- [Kernelvoraussetzungen](https://github.com/kriz84/Droidspaces-OSS/blob/dev/Documentation/Kernel-Configuration.md), [Samsung-Buildaktion](https://github.com/Andromodgod/Samsung_KernelSU_SUSFS/blob/main/.github/actions/droidspaces/action.yml) und [Fehlersuche](https://github.com/kriz84/Droidspaces-OSS/blob/dev/Documentation/Troubleshooting.md). Die Buildaktion zeigt vorgesehene Optionen. Für die tatsächlich laufende Konfiguration zählen die Geräteprüfungen.
