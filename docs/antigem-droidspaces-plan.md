# Ubuntu mit systemd in AntiGem

Zweig `antigem-canary` · [Gerätetest und Build](antigem-droidspaces.md) · [Teststand](antigem-teststand.md)

Die App verwaltet die Engine selbst. Terminal, IDE, Dateiansicht, Agenten und Builds sollen dieselbe ausgewählte Linux-Umgebung verwenden. Termux, Ubuntu-Chroot und bestehende Remote-Verbindungen bleiben erhalten. Die erste Gastdistribution ist Ubuntu 24.04 ARM64 mit systemd, eigenem Benutzer und NAT.

## 1. Engine und Boot-Dienst

**Implementiert, Android-Root-Test offen.** [Build](../scripts/droidspaces/build.sh), [Änderungen an Droidspaces](../scripts/droidspaces/antigem.patch), [Android-Controller](../app/src/main/assets/droidspaces/control.sh), [Statusauswertung](../app/src/main/java/ai/antigem/data/local/droidspaces/Engine.kt) und [Terminaldialog](../app/src/main/java/ai/antigem/ui/components/DroidspacesDialog.kt) gehören zusammen. Canary enthält die statische Engine aus `Droidspaces-OSS/dev`, die passende BusyBox und Installationsskripte. Die App prüft die Dateien vor der Freigabe und bei jeder Statusabfrage. Das optionale Root-Modul `antigem_droidspaces` startet nach Bestätigung und manuellem Neustart ausschließlich den eigenen Dienst. Ein direkter Aufruf ist ohne Modul möglich.

**Prüfung.** Mit deinstallierter Droidspaces-App im Terminal den Status öffnen und die Engine einrichten. Versionsanzeige, Kernelmerkmale und den erkannten Quellpfad kontrollieren. Die Liste darf leer sein. Ubuntu-Chroot, laufende Tabs und Root-Module müssen unverändert bleiben.

## 2. Gemeinsames Laufzeitziel

**Teilweise umgesetzt.** [LinuxRuntime](../app/src/main/java/ai/antigem/data/local/LinuxRuntime.kt) liefert die vorhandenen Kennungen für Termux, Ubuntu-Chroot, Remote-Verbindungen und Gast-Tabs. Die Auswahl der bisherigen Backends bleibt bestehen. Ein Gast-Tab ändert das Ziel der IDE oder des Agenten nicht. Die globale Aktivierung benötigt noch den Transport aus Schritt 5 und Prüfungen von UID, PID, Projektfreigabe und Bridge.

**Nächste Änderung.** In `AuthPreferences.kt`, `LocalEnvironmentManager.kt`, `LocalServerManager.kt`, `LocalTerminalManager.kt`, `RunManager.kt` und `ServersSettingsScreen.kt` die bisherige Unterscheidung zwischen Termux und Chroot durch ein gemeinsames Ziel mit Backend, Installationskennung, Benutzer und Verbindung ersetzen. Bestehende Werte unverändert lesen. Neue Einstellungszeilen mit `SearchableSetting` erfassen. Offene Tabs behalten ihre Zielkennung. Eine neue Auswahl wird erst nach erfolgreicher Prüfung aktiv. Bei einem Fehler bleiben bisherige Einstellungen und laufende Prozesse erhalten.

**Prüfung.** Frische Installation und bestehende Profile laden. Ziel wechseln, App erneut öffnen, während eines Wechsels einen Start abbrechen und die Kennungen bereits offener Tabs kontrollieren. Ein fehlender Gast darf keinen Befehl im falschen System auslösen.

## 3. Ubuntu einrichten und Projekte freigeben

**Erste Installation implementiert.** [UbuntuGuest.kt](../app/src/main/java/ai/antigem/data/local/droidspaces/UbuntuGuest.kt) lädt ein festgelegtes Ubuntu 24.04 Minimal mit Größen- und SHA-256-Prüfung. [ubuntu.sh](../app/src/main/assets/droidspaces/ubuntu.sh) richtet das System und die Freigabe ein. [Anleitung für den Gerätetest](antigem-droidspaces.md#ubuntu-einrichten-und-den-ganzen-projektordner-teilen). Verzeichnis und ext4-Abbild sind wählbar. Das Archiv und der Ablauf mit nachgebildeten Root-Aufrufen wurden geprüft. Der echte Mount, die UID-Zuordnung und SELinux bleiben auf dem Telefon zu testen.

**Weitere Quellen.** Als Nächstes sollen die [offizielle Distributionsliste](https://github.com/Droidspaces/Droidspaces-rootfs-builder/blob/main/rootfs.json) und das Format aus `RootfsRepository.kt` zusätzliche geprüfte Versionen, HTTPS-Spiegel und lokale Archive ermöglichen. Die Option zur Wiederaufnahme abgebrochener Downloads fehlt noch. Vor dem Entpacken muss die erwartete SHA-256-Summe feststehen.

**Schreibbarer Arbeitsbereich.** Das gesamte bisherige `~/projects` einbinden. Auf dem aktuellen Gerät ist die Quelle `/data/local/antigem/ubuntu-26.04/home/ubuntu/projects`. Die App ermittelt das ausgewählte Ubuntu, dessen Benutzernamen und die UID aus `ChrootManager.activeInstall`. Im Beispiel für Gastbenutzer `ubuntu` mit UID 1000 ergibt sich

```text
--bind=/data/local/antigem/ubuntu-26.04/home/ubuntu/projects:/home/ubuntu/projects:rw:owner=1000
```

Der Besitzer des Quellordners kann eine ganz andere UID haben. Die Besitzerzuordnung betrifft den Mount. Kein rekursives `chown`, kein pauschales `chmod` und keine Kopie des Projekts. Das übrige Home einschließlich `~/.ssh` bleibt privat. Gastprozesse können alle eingebundenen Projekte ändern und löschen. Eine Datensicherung muss den Arbeitsbereich getrennt vom Gastabbild erfassen. Eine Deinstallation des Gasts muss den Bind-Mount zuerst lösen.

**Prüfung.** Der Pfad muss kanonisch sein und dem bisherigen Benutzer gehören. Erst ein echter Test als normaler Gastbenutzer belegt den Schreibzugriff. Eine eindeutig benannte temporäre Datei unter `~/projects` anlegen, aus beiden Umgebungen lesen, den Eigentümer in Ubuntu prüfen, im Gast umbenennen und entfernen. Einen vorhandenen Unterordner außerhalb von `Android` ebenfalls prüfen. Bei fehlender Besitzerzuordnung kann Droidspaces auf einen einfachen Bind-Mount zurückfallen. Diesen Fall erkennen und bei fehlendem Schreibzugriff anhalten. Den privilegierten Modus niemals automatisch wählen.

## 4. Start, Stopp und Terminal

**Manuelle Steuerung implementiert.** [Droidspaces.kt](../app/src/main/java/ai/antigem/data/local/droidspaces/Droidspaces.kt) prüft den Arbeitsbereich, startet und stoppt auf ausdrückliche Anforderung und führt den Schreibtest als ubuntu aus. Der Gast startet mit NAT. Die Installationsauswahl für privilegierten Betrieb ist standardmäßig ausgeschaltet. Ein Tab behält seine eigene Sitzung. Start bei globaler Aktivierung und automatischer Wiederaufbau der Verbindung bleiben offen.

**Weitere Integration.** `Droidspaces.kt`, `LocalTerminalManager.kt` und die Containerverwaltung mit der Auswahl der aktiven Umgebung verbinden. Neustart und Fehlerbehandlung mit mehreren laufenden Sitzungen prüfen. Bereits gestartete Dienste überdauern das Schließen eines Tabs.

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

**Erste Diagnose implementiert.** Die App wertet den Rückgabewert von `requirements_met` und die einzelnen Merkmale der Engine aus. Eine vorhandene cgroup-v2-Hierarchie wird gesondert geprüft. Der tatsächliche Schreibzugriff wird nach dem Start separat getestet.

Die Einzelprüfungen der Engine um eine verständliche Übersicht für Root, Kernel, Namespaces, cgroups, Netzwerk, Speicher, Schreibzugriff und Dienstzustand ergänzen. Die UI unterscheidet fehlende Voraussetzungen, nicht geprüfte Funktionen und echte Betriebsergebnisse.

**Prüfung.** Auf Hardware mit und ohne passende Voraussetzungen prüfen. Die komplette Arbeitsfolge von der Gastinstallation bis zum Projektbuild testen. Termux und Ubuntu-Chroot anschließend erneut testen. Ergebnisse mit Revision und APK-Prüfsumme im [Teststand](antigem-teststand.md) festhalten.
