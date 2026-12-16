# Ubuntu mit systemd in AntiGem

Zweig `antigem-canary` · [Gerätetest und Build](antigem-droidspaces.md) · [Teststand](antigem-teststand.md)

Die App verwaltet die Engine selbst. Terminal, IDE, Dateiansicht, Agenten und Builds sollen dieselbe ausgewählte Linux-Umgebung verwenden. Termux, Ubuntu-Chroot und bestehende Remote-Verbindungen bleiben erhalten. Die erste Gastdistribution ist Ubuntu 24.04 ARM64 mit systemd, eigenem Benutzer und NAT.

## 1. Engine und Boot-Dienst

**Implementiert, Android-Root-Test offen.** [Build](../scripts/droidspaces/build.sh), [Änderungen an Droidspaces](../scripts/droidspaces/antigem.patch), [Android-Controller](../app/src/main/assets/droidspaces/control.sh), [Statusauswertung](../app/src/main/java/ai/antigem/data/local/droidspaces/Engine.kt) und [Terminaldialog](../app/src/main/java/ai/antigem/ui/components/DroidspacesDialog.kt) gehören zusammen. Canary enthält die statische Engine aus `Droidspaces-OSS/dev`, die passende BusyBox und Installationsskripte. Die App prüft die Dateien vor der Freigabe und bei jeder Statusabfrage. Das optionale Root-Modul `antigem_droidspaces` startet nach Bestätigung und manuellem Neustart ausschließlich den eigenen Dienst. Ein direkter Aufruf ist ohne Modul möglich.

**Prüfung.** Mit deinstallierter Droidspaces-App im Terminal den Status öffnen und die Engine einrichten. Versionsanzeige, Kernelmerkmale und den erkannten Quellpfad kontrollieren. Die Liste darf leer sein. Ubuntu-Chroot, laufende Tabs und Root-Module müssen unverändert bleiben.

## 2. Gemeinsames Laufzeitziel

In `AuthPreferences.kt`, `LocalEnvironmentManager.kt`, `LocalServerManager.kt`, `LocalTerminalManager.kt`, `RunManager.kt` und `ServersSettingsScreen.kt` die bisherige Unterscheidung zwischen Termux und Chroot durch ein gemeinsames Ziel mit Backend, Installationskennung, Benutzer und Verbindung ersetzen. Bestehende Werte unverändert lesen. Neue Einstellungszeilen mit `SearchableSetting` erfassen. Offene Tabs behalten ihre Zielkennung. Eine neue Auswahl wird erst nach erfolgreicher Prüfung aktiv. Bei einem Fehler bleiben bisherige Einstellungen und laufende Prozesse erhalten.

**Prüfung.** Frische Installation und bestehende Profile laden. Ziel wechseln, App erneut öffnen, während eines Wechsels einen Start abbrechen und die Kennungen bereits offener Tabs kontrollieren. Ein fehlender Gast darf keinen Befehl im falschen System auslösen.

## 3. Ubuntu einrichten und Projekte freigeben

Die [offizielle Distributionsliste](https://github.com/Droidspaces/Droidspaces-rootfs-builder/blob/main/rootfs.json) sowie vorhandene Repository-Formate aus `RootfsRepository.kt` verwenden. Zuerst Ubuntu 24.04 mit systemd und passender Architektur anbieten. Für einen selbst gewählten HTTPS-Spiegel oder ein lokales Archiv die erwartete SHA-256-Summe prüfen. Download, freien Platz, Entpacken, Abbruch und Wiederaufnahme getrennt behandeln. Ein eigenes dünn belegtes ext4-Abbild mit einstellbarer Maximalgröße und alternativ ein Verzeichnis vorsehen. Für das Abbild zunächst 64 GiB vorschlagen. Die mitgelieferten Skripte `validate_rootfs.sh`, `rootfs_jail.sh`, `post_extract_fixes.sh`, `sparsemgr.sh` und das BusyBox-Applet `idshift` nur auf die neue Gastinstallation anwenden.

**Schreibbarer Arbeitsbereich.** Das gesamte bisherige `~/projects` einbinden. Auf dem aktuellen Gerät ist die Quelle `/data/local/antigem/ubuntu-26.04/home/ubuntu/projects`. Die App ermittelt das ausgewählte Ubuntu, dessen Benutzernamen und die UID aus `ChrootManager.activeInstall`. Im Beispiel für Gastbenutzer `ubuntu` mit UID 1000 ergibt sich

```text
--bind=/data/local/antigem/ubuntu-26.04/home/ubuntu/projects:/home/ubuntu/projects:rw:owner=1000
```

Der Besitzer des Quellordners kann eine ganz andere UID haben. Die Besitzerzuordnung betrifft den Mount. Kein rekursives `chown`, kein pauschales `chmod` und keine Kopie des Projekts. Das übrige Home einschließlich `~/.ssh` bleibt privat. Gastprozesse können alle eingebundenen Projekte ändern und löschen. Eine Datensicherung muss den Arbeitsbereich getrennt vom Gastabbild erfassen. Eine Deinstallation des Gasts muss den Bind-Mount zuerst lösen.

**Prüfung.** Der Pfad muss kanonisch sein und dem bisherigen Benutzer gehören. Erst ein echter Test als normaler Gastbenutzer belegt den Schreibzugriff. Eine eindeutig benannte temporäre Datei unter `~/projects` anlegen, aus beiden Umgebungen lesen, den Eigentümer in Ubuntu prüfen, im Gast umbenennen und entfernen. Einen vorhandenen Unterordner außerhalb von `Android` ebenfalls prüfen. Bei fehlender Besitzerzuordnung kann Droidspaces auf einen einfachen Bind-Mount zurückfallen. Diesen Fall erkennen und bei fehlendem Schreibzugriff anhalten. Den privilegierten Modus niemals automatisch wählen.

## 4. Start, Stopp und Terminal

`Droidspaces.kt`, `LocalTerminalManager.kt` und die Containerverwaltung um einen kontrollierten Start bei Aktivierung, Stoppen, Neustart und Fehlerbehandlung erweitern. Standardmäßig unprivilegiert mit NAT starten. Privilegierten Betrieb nur als ausdrücklich gewählte Option mit Hinweis auf den erweiterten Zugriff zulassen. PID 1, den normalen Benutzer, Home und PTY vor dem Öffnen prüfen. Steuerbefehle und interaktive Sitzungen trennen. Bereits gestartete Dienste überdauern das Schließen eines Tabs.

**Prüfung.** `cat /proc/1/comm`, `systemctl --failed`, `id`, `tty`, DNS, HTTPS, Strg+C, Größenänderung und mehrere Tabs prüfen. Veraltete PID und fehlende Benutzer müssen den Login stoppen.

## 5. IDE, Agenten und Bridge

Die zur App passende Linux-Binary aus `agy_ide_bridge/` im Gast versioniert ablegen und als normaler Benutzer starten. In `LocalServerManager.kt` die Bereitschaft mit Version und Authentifizierung prüfen. Bei NAT ist das Loopback des Gasts eigenständig. Einen privaten bidirektionalen Transport über `--stdin run` für die benötigten Dienste und Rückverbindungen vorsehen. Zugriff auf Host-Ports, Hub, MCP und ADB gezielt begrenzen. Keine ungeprüfte Freigabe im LAN und keine automatische Übernahme von Schlüsseln.

**Prüfung.** Dasselbe Projekt im Terminal und im Editor öffnen. Datei ändern, Git-Status lesen und einen Agenten den Pfad und seine UID ausgeben lassen. Dienstabbruch, Wiederverbindung und Rückwechsel prüfen.

## 6. Build-Werkzeuge

`AndroidDevManager`, `AndroidProjectInspector`, `BuildProfileWriter`, `ChrootSetup` und die Skripte im Plugin `android-dev` auf die ausgewählte Linux-Umgebung ausrichten. SDK, NDK, CMake, JDK, Gradle und `adev` im Gast unter `/opt/antigem` einrichten. Installationsrechte von den normalen Projektprozessen trennen. Die Werkzeuge des Chroots bleiben unabhängig. Die Versionsauswahl und das Umgebungsmenü sollen im Gast dieselben Werte wie eine neue Shell liefern.

**Prüfung.** `command -v adev`, `ANDROID_HOME`, `PATH`, Java und Gradle in Shell und IDE vergleichen. Kleine vorhandene Android-, Flutter- und React-Native-Projekte aus dem gemeinsamen Verzeichnis bauen.

## 7. Dateien und Android-Dienste

`AntiGemDocumentsProvider`, Dateizugriff der Bridge, `DeviceAccess`, REA und `X11DesktopManager` an die Zielkennung binden. Android-Ordner wie `/sdcard` standardmäßig über getrennte Freigaben zugänglich machen, soweit Android und die gewählte Isolation es erlauben. Die bisher beobachtete schreibgeschützte FUSE-Sicht klar anzeigen. Bei fehlendem Direktzugriff einen durch AntiGem vermittelten Dateitransfer anbieten. Projekte und Toolchains bleiben auf dem Linux-Dateisystem.

**Prüfung.** Lesen und Schreiben als normaler Benutzer einzeln testen. Für X11 den Socket, XKB, XFCE und LXQt mit den tatsächlichen Gastrechten prüfen.

## 8. Lebenszyklus und Sicherung

Beim Beenden aktive Sitzungen, Builds und Dienste anzeigen. Gastzustand, App-Neustart und verwaiste Prozesse abgleichen. Abbildgröße, Ressourcenlimits und freien Speicher nachvollziehbar darstellen. Export, Sicherung und Wiederherstellung nur mit konsistentem Gastzustand durchführen. Beim Löschen die konkrete Installation bestätigen und fremde Mounts ausschließen.

**Prüfung.** Einen entbehrlichen Testgast stoppen, sichern und wiederherstellen. Der ursprüngliche Projektordner muss auch nach dem Entfernen dieses Gasts unverändert bestehen.

## 9. Diagnose und Abnahme

Die Einzelprüfungen der Engine um eine verständliche Übersicht für Root, Kernel, Namespaces, cgroups, Netzwerk, Speicher, Schreibzugriff und Dienstzustand ergänzen. Die UI unterscheidet fehlende Voraussetzungen, nicht geprüfte Funktionen und echte Betriebsergebnisse.

**Prüfung.** Auf Hardware mit und ohne passende Voraussetzungen prüfen. Die komplette Arbeitsfolge von der Gastinstallation bis zum Projektbuild testen. Termux und Ubuntu-Chroot anschließend erneut testen. Ergebnisse mit Revision und APK-Prüfsumme im [Teststand](antigem-teststand.md) festhalten.
