# Ubuntu mit systemd in AntiGem

Entwicklung `standalone-dev` · Freigabe `standalone` · [Gerätetest und Build](antigem-droidspaces.md) · [Teststand](antigem-teststand.md)

Die App verwaltet die Engine selbst. Terminal, IDE, Dateiansicht, Agenten und Builds sollen dieselbe ausgewählte Linux-Umgebung verwenden. Termux, Ubuntu-Chroot und bestehende Remote-Verbindungen bleiben erhalten. Die erste Gastdistribution ist Ubuntu 24.04 ARM64 mit systemd, eigenem Benutzer und NAT.

## Gemeinsame Verwaltung aus dem Terminal

**Umgesetzt auf `standalone-dev` am 17.12.2026.** [Bedienung und Bedeutung von „Use this“](antigem-container-und-pakete.md#use-this-und-manage-workspace-verstehen) · [gemeinsamer Dialog](../app/src/main/java/ai/antigem/ui/settings/WorkspaceManagerDialog.kt) · [Prüfung der Auswahl](../app/src/main/java/ai/antigem/data/local/WorkspaceSelection.kt) · [Teststand](antigem-teststand.md).

1. **Zuständigkeiten.** Das Sitzungsmenü öffnet einzelne Fenster. „Arbeitsumgebung verwalten“ soll dagegen die lokalen Installationen und die Container gemeinsam zeigen. Die vorhandenen Karten, der Chroot-Manager, der Installationsdialog und die Gastverwaltung bleiben die Stellen für Details, Sicherung und Pakete. Beim Anzeigen nur den Bestand abfragen. Die Chroot-Liste bleibt auch bei einem Engine-Fehler benutzbar.
2. **Lokaler Standard und aktive Arbeitsumgebung.** Die registrierten Chroots über ihren Pfad unterscheiden. Für den Gast den Namen und die Prozesskennung prüfen. Beim Trennen den bestehenden Dialog für offene Änderungen nutzen. Das Gastkonto, der lokale Standard und der Zustand „läuft“ haben unterschiedliche Bedeutungen.
3. **Wechsel.** Im Terminal neue oder gefundene Systeme zunächst registrieren. Die eigentliche Wahl eines anderen lokalen Standards braucht eine Bestätigung mit Pfad, Konto, Projektfreigabe und Folgen für laufende Sitzungen. Bei aktiver Gast- oder Remote-Verbindung keine lokale Umschaltung im Hintergrund. Vor dem Wechsel das Ziel erneut prüfen. Eine alte lokale Bridge kann dieselben Ports belegen. Ausschließlich nach bestätigtem Wechsel die bisherige Chroot-Bridge beenden und AntiGem mit der neuen Auswahl wieder öffnen.
4. **Prüfung.** Mehrere Installationen, gleiche Namen, Gastverbindung, veraltete Ziele und Abbruch mit Beispieldaten testen. Den produktiven Workspace, laufende Bridges und den Projektordner des Benutzers beim Test unverändert lassen. Anschließend wieder Schritt 6 verfolgen.

## Sitzungsmenü und nächster Ausbau

**Umgesetzt auf `standalone-dev` am 17.12.2026.** Die Punkte 1 bis 3 sind im [Sitzungsmenü](antigem-container-und-pakete.md#ein-fenster-im-anderen-ubuntu-öffnen) enthalten. Beide Einstiege verwenden [dieselbe Ansicht](../app/src/main/java/ai/antigem/ui/components/SessionDestinations.kt) und [dieselbe Zielauswahl](../app/src/main/java/ai/antigem/data/local/SessionTargets.kt). Die [Prüfergebnisse](antigem-teststand.md) unterscheiden Tests mit Beispielzielen von echten Shell-Starts auf dem Gerät.

1. **Ein einzelnes Fenster auswählen.** Das Menü neben dem Blitz und die Seitenleiste bieten dieselben Ziele an. Das aktuelle Arbeitsziel ist markiert. Der Benutzer kann ein neues Fenster im AntiGem-Chroot, im Gast oder im eingerichteten Termux öffnen. Ein eingerichteter SSH-Zugang bleibt erreichbar. Die Liste verwendet bekannte Ziele und benötigt beim Öffnen keinen Root-Aufruf.
2. **Start und Zuordnung.** Die gewählte Installation und das Konto an die neue PTY binden. Bestehende Tabs, die IDE, Run, Dateien, Chats und die Voreinstellungen bleiben beim Öffnen eines Tabs unverändert. Schnellbefehle müssen die Kennung des aufrufenden Fensters verwenden. Ein verschwundenes Ziel darf keinen Start in einem anderen System auslösen.
3. **Arbeitsumgebung verwalten.** Aus dem Terminal die Containerverwaltung öffnen. Die aktive Verbindung dort trennen oder erneut herstellen können. Beim Trennen aus jedem Einstieg vor ungespeicherten IDE-Änderungen warnen.
4. **Prüfung und Auslieferung.** Beide Richtungen zwischen Gast und Chroot, Termux, SSH, veraltete Ziele und die Zuordnung der Schnellbefehle prüfen. Englische und deutsche Texte, APK, Signatur und Sicherung kontrollieren. Die laufende App bleibt beim Test unangetastet.
5. **Weitere Reihenfolge.** Nach der Sitzungswahl folgen die Gastinstallation der Build-Tools in Schritt 6, der separate Dienst für den grafischen Agenten-Chat und die übrigen Verwaltungsoptionen. Ein in einem Chroot-Tab gestarteter Codex-Prozess arbeitet bis zum Beenden dort, auch bei aktivem Gast-Workspace.

## Gemeinsame Arbeitsumgebung nach der Gast-IDE

1. **Auswahl und Lebensdauer.** Die geprüfte Sitzung aus Schritt 5 ist das gemeinsame Ziel für die Arbeitsansichten. Ein Klick in der Gastverwaltung aktiviert sie. Anzeige mit Benutzer und Name, expliziter Rückwechsel, bei Verbindungsverlust keine Ausweichbefehle. Die Wahl gilt für diesen App-Prozess. Bereits geöffnete Shells, laufende Chats und explizite Systemaufträge bleiben ihrem Ursprungsziel zugeordnet.
2. **Dateien.** Den vorhandenen Dateimanager an dieselben Datei-, Projekt- und Editor-Clients binden. Merkliste, Verlauf, Dateiauswahl und Zwischenablage je Gast trennen. Die Freigabe des gesamten `~/projects` ist weiterhin schreibbar. Auch Änderungen im gemeinsamen `.git` sind von beiden Systemen aus sichtbar.
3. **Run und Builds.** Profile und Projektmerkmale im gewählten System lesen. Vorschläge, Arbeitsordner, Prüfdialog und Wiederholung müssen dasselbe Ziel verwenden. Gastaufträge über die private Verbindung vorbereiten und mit normaler UID, geprüfter PID und Freigabe in einer eigenen PTY starten. Kein Befehlstext und keine Variablenwerte in Android-Root-Argumenten. Das Chroot behält seinen eigenen SDK-Installer.
4. **Terminal und Agenten.** Das normale Plus folgt der Auswahl. Agentenzugriffe getrennt freigeben. Vorhandene Chats, Anmeldedaten, SSH-Schlüssel, Agenten-Hub und MCP-Server werden durch einen Wechsel nicht übertragen.
5. **Prüfung.** Gleichnamige Pfade, Dateiaustausch, Profilkonflikte, Abbruch, Neuverbindung, Rückwechsel und CLI-Exitcodes prüfen. Für schreibende Gerätetests ausschließlich einen separaten Ubuntu-Gast mit eigener Projektfreigabe verwenden und anschließend entfernen. ARM64-APK, Übersetzungen, Sicherung und Wiederherstellung kontrollieren. Weitere Änderungen auf `standalone-dev`.

## Vorgehen für die dauerhafte IDE-Verbindung und den Zweigwechsel

1. **Transport** · Die vorhandenen Datei-, Such- und Git-Routen in der Go-Bridge gemeinsam registrieren. Die Gastvariante nutzt HTTP/2 direkt über Ein- und Ausgabe von `droidspaces --stdin run` als normales Gastkonto. Keine TCP-Freigabe, keine Übernahme von SSH- oder MCP-Schlüsseln und kein Start des Hubs. Pro Verbindung einen neuen Schlüssel im privaten Datenstrom übermitteln.
2. **Zuordnung** · Vor dem Start Engine, Projektfreigabe, Konto und PID vergleichen. Die zur App gehörige Linux-Binary im Gast prüfen. Vor Freigabe der Oberfläche Version, UID, Arbeitsverzeichnis und eine zufällige Anfragekennung über die authentifizierte Verbindung prüfen. Nur die geprüfte Verbindung für die zugehörigen Clients zulassen.
3. **IDE** · Den vorhandenen Editor, Projektbaum, die Suche und die Git-Ansicht an die jeweilige Sitzung binden. Die Gastansicht hält eigene Tabs und Projekte. Keine Agenten-, Build- oder Dateiaufträge in der bisherigen Umgebung auslösen. Abbruch sichtbar machen, offene Änderungen beim Wiederverbinden erhalten und den Wechsel zurück bewusst auslösen.
4. **Prüfung** · Parallele Lesevorgänge, Bearbeiten und Speichern, Konflikte, Git-Status, falsche Zugangsdaten, Abbruch, Neuverbindung und Rückwechsel prüfen. Erst nach der IDE folgen die globale Umschaltung und die getrennten Berechtigungen für Agenten, Hub und Android-Dienste.
5. **Veröffentlichung** · Engine-Build, Sprachstand und Sicherung an die aktiven Zweige anpassen. Nur vollständig enthaltene Stände per Fast-forward nach `standalone` und `standalone-dev` übernehmen, beide Server prüfen, dann den abgesicherten App-Zweig `antigem-canary` entfernen. Die v3-Alpha und die Sprachzweige bleiben eigenständig.

## Stand der Gast-IDE

Das [Verbinden und Trennen](antigem-container-und-pakete.md#die-ide-mit-einem-gast-verbinden) ist pro laufendem AntiGem-Gast verfügbar. Die Einrichtung prüft die Freigabe, die Container-PID, das normale Gastkonto und systemd. Das Verbindungsziel bleibt für die ganze Lebensdauer der Sitzung fest. Das eigene Sprach-Repository behält seinen Zweig `antigem-canary`.

| Baustein | Zuständigkeit |
| --- | --- |
| [Go-Bridge](../agy_ide_bridge/main.go) | `--guest-ide` registriert die gemeinsamen IDE-Routen und prüft das Sitzungstoken. Die Verbindung endet mit dem Datenstrom. |
| [GuestBridge](../app/src/main/java/ai/antigem/data/local/droidspaces/GuestBridge.kt) und [GuestPipe](../app/src/main/java/ai/antigem/data/local/droidspaces/GuestPipe.kt) | Geprüfte Linux-Binary übertragen, UID und Version abgleichen, HTTP/2 über die Prozessleitungen führen und fremde Ziele ablehnen. |
| [GuestIde](../app/src/main/java/ai/antigem/data/local/droidspaces/GuestIde.kt) und [IdeWorkspace](../app/src/main/java/ai/antigem/data/daemon/IdeDaemonManager.kt) | Genau eine Gastverbindung, eigene Projektliste und Tabs. Eine neue Verbindung zum selben Prozessziel ersetzt den geschlossenen Kanal. |
| [IDE-Oberfläche](../app/src/main/java/ai/antigem/ui/ide/GuestIdeUi.kt) | Ziel und Verbindungsstatus anzeigen, Gastverzeichnisse öffnen und das Verwerfen ungespeicherter Änderungen bestätigen lassen. |

**Umgesetzt auf `standalone-dev`.** [Dateien, Run, neue Terminals und CLI-Agenten](antigem-container-und-pakete.md#die-gemeinsame-arbeitsumgebung-testen) folgen der ausdrücklich gewählten Gastverbindung. `WorkspaceSurface` trennt die Ansichten. `GuestRun` bereitet ein auf 256 KiB begrenztes Skript über die authentifizierte Verbindung vor. Das Gastkonto prüft die SHA-256-Summe vor Ausführung. Die Shell entfernt das Skript beim Start. Unbenutzte Dateien verfallen nach einer Minute oder beim Schließen der Bridge. Die Wiederholung prüft die ursprüngliche Sitzung.

**Schritt 6** hat jetzt eine [eigene Gastverwaltung für Build-Werkzeuge](antigem-container-und-pakete.md#build-werkzeuge). Der vollständige Test an einem Android-Projekt steht aus. Für eigene Gast-Chats bleiben Berechtigungen und Lebenszyklus des Agenten-Diensts getrennt zu planen. Hub, App-Anmeldung und bestehende Chats bleiben beim bisherigen System.

## Voriger Stand der Canary-Version Containers

- **Schritte 1 bis 4** · Eigener Daemon und zwei parallele Ubuntu-Gäste auf dem Gerät bestätigt. [Kataloge und Gastverwaltung](antigem-container-und-pakete.md) sind eingebaut. Die [beiden Boot-Module](antigem-droidspaces.md#optionaler-root-dienst) wurden nur verglichen. Die globale Umschaltung und ein Boot-Test ohne das Originalmodul bleiben offen.
- **Schritt 5** · Die Linux-Bridge hat im zweiten Gast als normaler Benutzer über eine private Standardeingabe geantwortet. Nächster Schritt ist der authentifizierte Dauerbetrieb samt Wiederverbindung und Rückkanälen vor der gemeinsamen Aktivierung.
- **Schritt 6** · Linux-Pakete, Entwicklung, Android und Docker sind in der Verwaltung je Installation gruppiert. Gast-APT mit Passwort wurde auf dem Gerät getestet. SDK, NDK, Flutter und React Native folgen im Gast nach der Verbindung aus Schritt 5.
- **Schritte 7 bis 9** · Weitere Freigaben, Datensicherung, Netzwerk, Ressourcen und Desktop pro Gast bleiben eigene Arbeitsschritte. Bestehende Chroot-Aktionen weiter an ihre Installation binden.

## Reihenfolge nach 2.0.9 Final

Die Containerkarte ist auf dem Gerät bestätigt. Das Abschlussziel bleibt eine gemeinsame aktive Umgebung für Terminal, IDE, Dateien, Agenten und Builds. Eine manuelle Diagnose und die Auswahl im Installationsdialog dürfen dieses Ziel nie ändern.

1. **Schritte 2 und 5 zuerst absichern.** Ein Ziel besteht aus Containername, aktueller PID und Gastkonto. Bei einer erneuten Auswahl Identität und Arbeitsbereich prüfen. Die Linux-Bridge der APK als normaler Benutzer über `--stdin run` im ausgewählten Gast prüfen. Der erste Test muss ohne Listener, Schlüsselübernahme oder Änderung der laufenden IDE funktionieren. Vor der globalen Umschaltung bleiben authentifizierte Dauerverbindung, Rückkanäle und Wiederanlauf zu testen.
2. **Schritte 3 und 4 auf mehrere Installationen erweitern.** Den [offiziellen Katalog](https://raw.githubusercontent.com/Droidspaces/Droidspaces-rootfs-builder/refs/heads/main/rootfs.json), den [Linux-Containers-Spiegel](https://raw.githubusercontent.com/Droidspaces/linuxcontainers-mirror/refs/heads/main/rootfs.json) und eigene benannte HTTPS-Quellen laden. Die [Anleitung im dev-Branch](https://github.com/ravindu644/Droidspaces-OSS/blob/236271139743997141a1cf079a6b6eff5b879152/Documentation/Usage-Android-App.md) beschreibt beide Quellen. Architektur, Größe, SHA-256 und das System im Archiv prüfen. Eindeutige Namen verwenden, bestehende Container unangetastet lassen und auch bei mehreren laufenden Systemen keine Ersatzumgebung wählen.
3. **Schritt 6 pro Installation bündeln.** [Pakete und Werkzeuge](antigem-container-und-pakete.md#pakete-und-werkzeuge) erhält einen gemeinsamen Einstieg mit expliziter Systemwahl. Die Verwaltung behält Mounts, Speicher, Sicherung, Benutzer, Prozesse und Reparatur.

| Gruppe | Geplante Inhalte |
| --- | --- |
| Linux | Grundlagen, Archive, Editoren, Git und SSH, Netzwerk, Diagnose, Paketlisten, verfügbare Aktualisierungen |
| Sprachen und Build | Python mit venv, Node.js, Go, Rust, Compiler, Make, Ninja und pkg-config |
| Android | SDK-Plattformen, Build-Tools, NDK, CMake, JDK, Gradle, adb, fastboot, Flutter und React Native mit vorhandener Versionsauswahl |
| Container | Docker-Client, Compose, optional Docker Engine oder Podman. Verfügbare Pakete, cgroups, Speicher- und Netzwerkunterstützung je Gast prüfen. Keinen Dienst automatisch starten und keine Rechte erweitern. |
| Desktop | X11, Tastaturdateien, XFCE, LXQt und Audio |

Die Paketliste, Diagnose und Ausführung verwenden dieselbe Installationskennung. Zuerst eine Vorschau mit Ziel und Paketnamen. Im Gast bleibt die Rechtevergabe an das normale Konto gebunden. Ein interaktives Terminal übernimmt bei Bedarf die Passwortabfrage von `sudo`. Kein Passwort im Formular, Log oder Befehlsargument und kein Wechsel in einen privilegierten Container bei Fehlern. Die Option „privilegiert“ betrifft die Isolation der Engine, nicht das Benutzerpasswort.

4. **Schritte 7 bis 9 mit der Verwaltung verbinden.** Mounts, Sicherung und Wiederherstellung, Netzwerk, Dienste und Ressourcen je Gast auf separaten Seiten prüfen. Keine Verwaltung eines anderen Gasts durch den Wechsel eines Tabs. Für Wiederherstellung und Löschtests nur entbehrliche Installationen verwenden.

## Bisheriger Ablauf nach dem Gerätetest der Canary Environments

Auf dem Telefon sind die beiden Build-Umgebungen jetzt getrennt sichtbar. Der Gast startet, aber die bisherige Installation sperrt das Passwort von `ubuntu` und erteilt keine sudo-Rechte. Die neue Verwaltung ergänzt die Schritte 2 und 4. Die übrigen Schritte behalten ihre Reihenfolge.

1. **Terminal und Verwaltung getrennt.** Das Sitzungsmenü öffnet eine weitere Shell im laufenden Gast. Bei einem fehlenden oder gestoppten Gast sowie unklarer Zuordnung öffnet sich die Verwaltung. Kein unbemerkter Start. Unter **Where agents run** zeigt die eigene Containerkarte den Laufstatus getrennt vom Agentenziel. [Schnellstart](../app/src/main/java/ai/antigem/data/local/droidspaces/GuestShortcut.kt) und [Containerkarte](../app/src/main/java/ai/antigem/ui/settings/DroidspacesRuntimeCard.kt) sind implementiert. Die Bedienprobe der neuen Oberfläche ist noch offen.
2. **Paketverwaltung vorbereitet.** Die [Passworteinrichtung](antigem-droidspaces.md#sudo-mit-eigenem-passwort-einrichten) öffnet auf ausdrückliche Auswahl ein separates Terminal. Erst bei erfolgreicher Eingabe nimmt der Gast das normale Konto in die Gruppe `sudo` auf. Das Root-Konto bleibt gesperrt. Die ursprüngliche Installation bleibt bis zur Einrichtung unverändert. Die echte Passwortvergabe und `sudo apt update` stehen als persönliche Bedienprobe aus.
3. **Gemeinsames Ziel.** Den Transport aus Schritt 5 vor der globalen Umschaltung aus Schritt 2 prüfen. Erst dann Agenten, Dateien und Werkzeuge auf den Gast umstellen.
4. **Freigaben und Sicherung.** Die Containerkarte wird auch der Einstieg zu den Schritten 7 und 8. Weitere Bind-Mounts mit Quelle, Gastziel und Lesemodus einzeln verwalten. Für ein Backup erst Dienste und offene Sitzungen prüfen. Gastabbild und Konfiguration getrennt von extern eingebundenen Daten wie `~/projects` sichern und die Wiederherstellung in einem Testgast prüfen.

## 1. Engine und Boot-Dienst

**Eigene Engine und laufender Dienst auf Android geprüft. Ein isolierter Boot-Test steht aus.** [Build](../scripts/droidspaces/build.sh), [Änderungen an Droidspaces](../scripts/droidspaces/antigem.patch), [Android-Controller](../app/src/main/assets/droidspaces/control.sh), [Statusauswertung](../app/src/main/java/ai/antigem/data/local/droidspaces/Engine.kt) und [Terminaldialog](../app/src/main/java/ai/antigem/ui/components/DroidspacesDialog.kt) gehören zusammen. Canary enthält die statische Engine aus `Droidspaces-OSS/dev`, die passende BusyBox und Installationsskripte. Die App prüft die Dateien vor der Freigabe und bei jeder Statusabfrage. Das optionale Root-Modul `antigem_droidspaces` startet nach Bestätigung und manuellem Neustart ausschließlich den eigenen Dienst. Ein direkter Aufruf ist ohne Modul möglich.

**Prüfung.** Mit deinstallierter Droidspaces-App im Terminal den Status öffnen und die Engine einrichten. Versionsanzeige, Kernelmerkmale und den erkannten Quellpfad kontrollieren. Die Liste darf leer sein. Ubuntu-Chroot, laufende Tabs und Root-Module müssen unverändert bleiben.

## 2. Gemeinsames Laufzeitziel

**Gemeinsame Arbeitsansichten umgesetzt.** [LinuxRuntime](../app/src/main/java/ai/antigem/data/local/LinuxRuntime.kt) liefert die Kennungen für Termux, Ubuntu-Chroot, Remote-Verbindungen und Gast-Tabs. Die Aktivierung in der Containerverwaltung prüft UID, PID, Freigabe und Bridge. Das Öffnen eines einzelnen Gast-Tabs bleibt unabhängig davon möglich.

**Sitzungsanzeige.** Die Sitzungsansicht behält die Herkunft des Tabs neben einem dynamischen Titel. Der Eintrag für eine neue Sitzung nennt das Standardziel. In den Codex-Einstellungen ist das Ziel für Installation und Aktualisierung separat angegeben.

**Offen.** Eigene Gast-Chats mit expliziter Anmeldung, eigenem Verlauf und gesondertem Dienstzugriff. Bestehende Einstellungen und laufende Prozesse müssen beim Wechsel erhalten bleiben.

**Prüfung.** Frische Installation und bestehende Profile laden. Ziel wechseln, App erneut öffnen, während eines Wechsels einen Start abbrechen und die Kennungen bereits offener Tabs kontrollieren. Ein fehlender Gast darf keinen Befehl im falschen System auslösen.

## 3. Ubuntu einrichten und Projekte freigeben

**Mehrere Installationen auf Android geprüft.** [RootfsCatalog.kt](../app/src/main/java/ai/antigem/data/local/droidspaces/RootfsCatalog.kt) filtert nach ARM64 und bekanntem Systemprofil. [UbuntuGuest.kt](../app/src/main/java/ai/antigem/data/local/droidspaces/UbuntuGuest.kt) lädt das ausgewählte Archiv. [ubuntu.sh](../app/src/main/assets/droidspaces/ubuntu.sh) prüft Größe, SHA-256, System und Konto, bevor der neue Gast sichtbar wird. Das bestehende Ubuntu bleibt kompatibel. Am Gerät liefen zwei Ubuntu-Gäste mit systemd und NAT. Der zweite hatte für den Test eine separate Projektfreigabe.

**Geplante Erweiterungen aus Droidspaces.** Nach der Prüfung der aktuellen Terminal- und Umgebungsänderungen getrennt umsetzen. Referenz ist der Android-Code von `Droidspaces-OSS/dev` bei `863eed3c` unter `Android/app/src/main/java/com/droidspaces/app/`.

1. **Distributionsquellen umgesetzt.** Die beiden Standardquellen und eigene HTTPS-Kataloge sind verfügbar. Weitere Init-Systeme und Paketmanager benötigen eigene Installationsprofile und Gerätetests.
2. **Containeroptionen.** `util/ContainerConfigState.kt`, `ui/component/ContainerConfigForm.kt` und `ui/screen/SettingsScreen.kt` mit der eingebauten Engine abgleichen. Einstellungen für Netzwerk, DNS und Ports, Ordnerfreigaben, Speicher, CPU und Prozesslimits pro Gast anbieten. Optionen für Start, Init, Grafik, Ton und Gerätezugriff separat prüfen. Abhängigkeiten und nötige Neustarts vor dem Speichern anzeigen. Unprivilegierter Betrieb, NAT und Start bei Bedarf bleiben die Vorgaben. Bestehende Gastkonfigurationen bei einem Update erhalten.

**Schreibbarer Arbeitsbereich.** Das gesamte bisherige `~/projects` einbinden. Auf dem aktuellen Gerät ist die Quelle `/data/local/antigem/ubuntu-26.04/home/ubuntu/projects`. Die App ermittelt das ausgewählte Ubuntu, dessen Benutzernamen und die UID aus `ChrootManager.activeInstall`. Im Beispiel für Gastbenutzer `ubuntu` mit UID 1000 ergibt sich

```text
--bind=/data/local/antigem/ubuntu-26.04/home/ubuntu/projects:/home/ubuntu/projects:rw:owner=1000
```

Der Besitzer des Quellordners kann eine ganz andere UID haben. Die Besitzerzuordnung betrifft den Mount. Kein rekursives `chown`, kein pauschales `chmod` und keine Kopie des Projekts. Das übrige Home einschließlich `~/.ssh` bleibt privat. Gastprozesse können alle eingebundenen Projekte ändern und löschen. Eine Datensicherung muss den Arbeitsbereich getrennt vom Gastabbild erfassen. Eine Deinstallation des Gasts muss den Bind-Mount zuerst lösen.

**Prüfung.** Der Pfad muss kanonisch sein und dem bisherigen Benutzer gehören. Erst ein echter Test als normaler Gastbenutzer belegt den Schreibzugriff. Eine eindeutig benannte temporäre Datei unter `~/projects` anlegen, aus beiden Umgebungen lesen, den Eigentümer in Ubuntu prüfen, im Gast umbenennen und entfernen. Einen vorhandenen Unterordner außerhalb von `Android` ebenfalls prüfen. Bei fehlender Besitzerzuordnung kann Droidspaces auf einen einfachen Bind-Mount zurückfallen. Diesen Fall erkennen und bei fehlendem Schreibzugriff anhalten. Den privilegierten Modus niemals automatisch wählen.

## 4. Start, Stopp und Terminal

**Manuelle Steuerung implementiert.** [Droidspaces.kt](../app/src/main/java/ai/antigem/data/local/droidspaces/Droidspaces.kt) prüft den Arbeitsbereich, startet und stoppt auf ausdrückliche Anforderung und führt den Schreibtest mit dem Benutzer des jeweiligen Gasts aus. Der Gast startet mit NAT. Die Installationsauswahl für privilegierten Betrieb ist standardmäßig ausgeschaltet. Ein Tab behält seine eigene Sitzung. Start bei globaler Aktivierung und automatischer Wiederaufbau der Verbindung bleiben offen.

**Interaktiver Login.** Nach dem Benutzerwechsel prüft der Bash-Start das steuernde Terminal. Wenn es fehlt und `/usr/bin/script` verfügbar ist, erhält die Shell ein eigenes Pseudoterminal. Im laufenden Gast wurden die ursprüngliche Warnung und die Korrektur mit Jobsteuerung, Schnellbefehlen und Terminalgröße geprüft.

**Arbeitsumgebung.** Das Terminal-Plus und der Projektstart prüfen die gewählte Sitzung. Ein Fehler im Gast löst keinen Ersatzstart aus. Bereits gestartete Dienste überdauern das Schließen eines Tabs.

**Prüfung.** `cat /proc/1/comm`, `systemctl --failed`, `id`, `tty`, DNS, HTTPS, Strg+C, Größenänderung und mehrere Tabs prüfen. Veraltete PID und fehlende Benutzer müssen den Login stoppen.

## 5. IDE, Agenten und Bridge

**Editor, Git, Dateimanager, Run und Agenten im Gast-Terminal umgesetzt.** Die zur App passende Linux-Binary aus `agy_ide_bridge/` läuft unter dem normalen Gastkonto in einem temporären Verzeichnis. Die IDE prüft Version, UID, Arbeitsverzeichnis und eine zufällige Anfragekennung. HTTP/2 über `--stdin run` benötigt auch unter NAT keinen zusätzlichen Netzwerkport. Die Schlüssel bleiben bei ihrem ursprünglichen Konto. Für Agenten und Rückverbindungen sind in `LocalServerManager.kt` und den Agenten-Backends noch getrennte Berechtigungen und Lebenszyklen erforderlich. Hub, MCP und ADB bleiben getrennt.

**Prüfung.** Dasselbe Projekt im Terminal und im Editor öffnen. Datei ändern, Git-Status lesen und einen Agenten den Pfad und seine UID ausgeben lassen. Dienstabbruch, Wiederverbindung und Rückwechsel prüfen.

## 6. Build-Werkzeuge

### Gemeinsame Paketverwaltung in standalone-dev seit 18.12.2026

1. **Ziel wählen.** Der bisherige Eintrag für Android-Entwicklung wird zu „Pakete und Werkzeuge“. Er listet die registrierten AntiGem-Installationen und die verwalteten Droidspaces-Gäste. Ein angehaltener Gast braucht eine Startbestätigung. Termux behält seine Einrichtung, wenn es das lokale System ist. Die Auswahl verändert weder Linux-Standard noch Workspace oder Shells.
2. **Einmal anbieten.** Linux, Entwicklung, Android und Container bleiben getrennte Gruppen. Der Einstieg zur Versionsauswahl für JDK, SDK, NDK und CMake ist direkt beim Ziel sichtbar. Die alten Installationsschaltflächen in der Systemverwaltung entfallen. Die IDE verweist bei fehlenden Werkzeugen auf die zentrale Verwaltung. Die Ersteinrichtung eines neuen Systems und die Verwaltung von Agenten oder Plugins bleiben eigenständig.
3. **Ziel festhalten.** Für lokale Standardwerkzeuge bleibt die bekannte Einrichtung einschließlich Test-Builds erhalten. Andere Chroots verwenden ihren eigenen Pfad und Benutzer mit der gebündelten Einrichtung. Vor jeder Installation Identität und Bestand erneut prüfen. Kein Rückgriff auf das Standardsystem bei Fehlern.
4. **Debian und Ubuntu.** Das verwaltete Profil bestimmt Konto und Betriebssystemversion. Die Werkzeuge aus dem APT-Index des Ziels ermitteln. Die Gastinstallation bleibt an PID, Konto, Projektfreigabe und interaktives sudo gebunden.
5. **Nachweis.** Auswahl, Zielwechsel, Versionsprüfung und Abbruch testen. Die Debian-Einrichtung in einem separaten Gast mit eigener Freigabe prüfen und ihn entfernen. Die Oberfläche mit Testdaten separat prüfen, die fertige APK zur manuellen Installation bereitstellen.

**Getrennte Diagnose und Ausführung implementiert.** IDE und Run prüfen die Profile des ausgewählten Systems, lesen bekannte Projektdateien und führen Befehle als Gastkonto aus. Ein eigenes SDK im Gast bleibt Voraussetzung für Android-Builds. [BuildEnvironmentDialog.kt](../app/src/main/java/ai/antigem/ui/settings/BuildEnvironmentDialog.kt) bietet die lokale Umgebung und den Gast getrennt an. [AndroidToolInspector.kt](../app/src/main/java/ai/antigem/data/androiddev/AndroidToolInspector.kt) überträgt das Prüfskript über die Standardeingabe. Die Gastabfrage verwendet den laufenden Container und das verifizierte normale Konto. Eine fehlende Bridge blockiert die Shell-Prüfung nicht. Im Gast sind Installation, PATH-Änderungen und Projektzugriffe der IDE in dieser Ansicht noch gesperrt.

<a id="nächster-schritt-für-die-installation-im-gast"></a>

<a id="installation-im-ubuntu-gast"></a>

### Installation im Ubuntu- oder Debian-Gast

**In `standalone-dev` am 18.12.2026 umgesetzt.** [Gastverwaltung](../app/src/main/java/ai/antigem/ui/settings/GuestToolsDialog.kt) · [Prüfung und Ausführung](../app/src/main/java/ai/antigem/data/local/droidspaces/GuestTools.kt) · [Gerätetest](antigem-teststand.md).

1. [Pakete und Werkzeuge](../app/src/main/java/ai/antigem/ui/settings/PackageCenter.kt) wählt einen Gast oder eine lokale Installation. [PackageGuests](../app/src/main/java/ai/antigem/data/local/droidspaces/PackageGuests.kt) bindet Gast, PID, Konto und Freigabe an den Dialog. Ein Wechsel der Einstellungsansicht ändert den aktiven Workspace nicht. [ChrootTools](../app/src/main/java/ai/antigem/data/local/droidspaces/ChrootTools.kt) setzt einen registrierten Benutzer und den eigenen Pfad für weitere Chroots voraus.
2. Nur der Android-Angebotskatalog und der Auswahldialog sind gemeinsam. Der Dialog liest den Bestand und die verfügbaren JDKs aus dem Gast. Die Projektanalyse läuft nur über eine passende, verbundene Gast-Bridge. Vor der Bestätigung zeigt die App alle ausgewählten IDs, weitere Schritte, die zugehörigen Lizenztexte und den geschätzten Mindestbedarf einschließlich Reserve.
3. Der Gastauftrag prüft Auswahl, Benutzer, Gastprozess, Freigabe und Platz erneut. Die APK liefert die Skripte und ein Skript für die bestätigten Schritte. Die App überträgt das Archiv als normaler Benutzer. Nach der interaktiven sudo-Abfrage prüft die Einrichtung die begrenzte Kopie per SHA-256 in einem privaten Verzeichnis und entpackt sie dort. Eine Sperre in `/run` verhindert gleichzeitige Werkzeugeinrichtungen im selben Gast. In der Skriptschnittstelle wählt `ANTIGEM_RUNTIME=chroot` die direkte Linux-Installation innerhalb des laufenden Gastes.
4. Nach dem Schließen des privaten Terminals liest die App die Werkzeugliste erneut als normaler Benutzer. Im separaten Gast wurden Grundpakete, `adev`, `adev-new` sowie JDK 17 und 21 installiert. Die Gast-Bridge hat das Testprogramm mit Java 17 übersetzt und ausgeführt. Beide JDKs konnten die Klassendatei ausführen. Abbruch, falsches Passwort, beschädigtes Archiv und geänderte PID wurden am Gerät geprüft. Platzmangel und Lizenzprüfung wurden mit Testdaten geprüft.

**Noch zu prüfen und umzusetzen.** Nach ausdrücklicher Versions- und Lizenzauswahl ein kleines Android-Projekt mit SDK und Gradle-Wrapper bauen. Danach NDK/CMake, Flutter und React Native separat prüfen. Vor persistenten PATH-Änderungen den Profileditor und seine Schreibprüfung an das Gastkonto binden. Die Debian-Prüfung mit Java und APT ist im Teststand dokumentiert.

**Ausgangslage am 17.12.2026.** Dieselbe [Umgebungsprüfung](../app/src/main/assets/android-tools/inspect.sh) lief lesend in der Chroot-Shell und über `--user=ubuntu --stdin run` im bereits laufenden Gast. Vor und nach der Gastabfrage wurde die Prozesskennung geprüft. Der zweite Gast `debian-13` blieb unberührt.

| Prüfung | Lokaler Standard `ubuntu-26.04` | Gast `ubuntu-2404` |
| --- | --- | --- |
| System und Konto | Ubuntu 26.04.1 LTS, UID 10459 | Ubuntu 24.04.5 LTS, UID 1000, systemd |
| SDK-Ordner, Kommandozeilenwerkzeuge und `adev` | vorhanden | fehlen |
| Vom Prüfer gemeldete Werkzeugpakete | 8 | 0 |
| AAPT2 aus dem System | 2.19-debian | fehlt |

Für frische Systeme lädt **System vorbereiten und APT aktualisieren** den Paketindex und installiert die Grundpakete einschließlich `unzip`. Ohne Index kann die JDK-Liste leer sein.

## 7. Dateien und Android-Dienste

**Stand 19.12.2026.** [Freigaben](antigem-container-und-pakete.md#freigaben) lassen sich pro Gast auf einzelne Android-Ordner begrenzen oder entfernen. Die laufende Ansicht prüft die tatsächliche Einbindung und den Zugriff des normalen Linux-Benutzers. Im Debian-Testgast war der separate Projektordner schreibbar. Android erlaubte bei `/sdcard` sowie bei der Einzelfreigabe nur Lesezugriff.

`AntiGemDocumentsProvider`, Dateizugriff der Bridge, `DeviceAccess`, REA und `X11DesktopManager` an die Zielkennung binden. Android-Ordner wie `/sdcard` standardmäßig über getrennte Freigaben zugänglich machen, soweit Android und die gewählte Isolation es erlauben. Die bisher beobachtete schreibgeschützte FUSE-Sicht klar anzeigen. Bei fehlendem Direktzugriff einen durch AntiGem vermittelten Dateitransfer anbieten. Projekte und Toolchains bleiben auf dem Linux-Dateisystem.

**Prüfung.** Lesen und Schreiben als normaler Benutzer einzeln testen. Für X11 den Socket, XKB, XFCE und LXQt mit den tatsächlichen Gastrechten prüfen.

## 8. Lebenszyklus und Sicherung

### Containeroptionen ab 19.12.2026

**Erster Funktionsumfang auf dem Gerät geprüft.** [Bedienung](antigem-container-und-pakete.md#containeroptionen) · [Oberfläche](../app/src/main/java/ai/antigem/ui/components/GuestOptionsDialog.kt) · [Laufende Messwerte](../app/src/main/java/ai/antigem/data/local/droidspaces/GuestVitals.kt) · [Lokaler Helfer](../agy_ide_bridge/cmd/guestctl)

1. In der Gastkarte für verwaltete Profile die Optionen öffnen. Dieselbe Auswahl gilt bei laufendem und gestopptem Linux. Die Paketverwaltung bleibt in „Pakete und Werkzeuge“. Das Chroot behält seinen eigenen Ablauf in `ChrootManager` und `chrootctl.sh`.
2. Unter Android die Installation, Projektherkunft, PID und Konfiguration prüfen. Kernelmerkmale bestimmen die verfügbaren Limits. Laufzeitdaten und Mountrechte getrennt von den gespeicherten Werten anzeigen. Der normale Gastbenutzer prüft den Zugriff.
3. Änderungen an Hostname, DNS, Speicherlimit und Freigaben nur im Stillstand zulassen. Einen gleichzeitigen Start verhindern. Die vorhandene Projektzuordnung und fremde Konfigurationsfelder bewahren. Isolation, Boot und NAT bleiben unverändert.
4. Für sparse Images eine lokale Sicherung und Wiederherstellung mit Integritätsprüfung umsetzen. Das Gastdateisystem getrennt von externen Freigaben und der Konfiguration sichern. Erst nach vollständiger Prüfung atomar ersetzen. Verzeichnisinstallationen erhalten keine Image-Aktionen.
5. In einem entbehrlichen Gast Konfiguration, Zugriffsrechte, Neustart, geänderte Testdatei, Rücksicherung und Fehlerfälle prüfen. Die echten Installationen bleiben unangetastet. Portabler Export, weitere Netzmodi, Dienstverwaltung und Desktop folgen getrennt nach ihrem Funktionstest.

**Verbleibende Unterschiede zur Droidspaces-App und zur Chroot-Verwaltung**

| Bereich | Bisher verfügbar | Weiterer Prüfschritt |
|---|---|---|
| Gast verwalten | Konto, sudo, Terminal, IDE, Paketmenü, Stopp, Neustart, offene Terminalzahl | Aktive Jobs und Dienste vor dem Beenden einzeln erfassen. Abmeldung, Reparatur und Entfernen eines Gasts mit Bestandsschutz prüfen. |
| System | RAM-Limit bei Kernelunterstützung, Hostname, NAT mit eigenen DNS-Servern | CPU- und PID-Limits auf unterstützter Hardware prüfen. Auf dem Testgerät fehlen beide Freigaben im Engine-Check. Zusätzliche Netzwerkmodi separat prüfen. |
| Speicher | Nutzung, Freigaben, lokale Abbildsicherung mit Prüfsumme und Rücksicherung | Portabler Export und Import, Verzeichnisgäste, Migration und Größenänderungen auf separater Kopie testen. |
| Laufendes System | IP, RAM, CPU, PID, Laufzeit, systemd-Zustand und Prozessliste | systemd-Dienste einschließlich Protokollen und authentifizierten Aktionen pro Gast. X11 und Audio im passenden Namespace prüfen. |

Beim Beenden aktive Sitzungen, Builds und Dienste anzeigen. Gastzustand, App-Neustart und verwaiste Prozesse abgleichen. Abbildgröße, Ressourcenlimits und freien Speicher nachvollziehbar darstellen. Export, Sicherung und Wiederherstellung nur mit konsistentem Gastzustand durchführen. Beim Löschen die konkrete Installation bestätigen und fremde Mounts ausschließen.

**Prüfung.** Einen entbehrlichen Testgast stoppen, sichern und wiederherstellen. Der ursprüngliche Projektordner muss auch nach dem Entfernen dieses Gasts unverändert bestehen.

## 9. Diagnose und Abnahme

**Erste Diagnose implementiert.** Die App wertet den Rückgabewert von `requirements_met` und die einzelnen Merkmale der Engine aus. Eine vorhandene cgroup-v2-Hierarchie wird gesondert geprüft. Der tatsächliche Schreibzugriff wird nach dem Start separat getestet.

Die Einzelprüfungen der Engine um eine verständliche Übersicht für Root, Kernel, Namespaces, cgroups, Netzwerk, Speicher, Schreibzugriff und Dienstzustand ergänzen. Die UI unterscheidet fehlende Voraussetzungen, nicht geprüfte Funktionen und echte Betriebsergebnisse.

**Prüfung.** Auf Hardware mit und ohne passende Voraussetzungen prüfen. Die komplette Arbeitsfolge von der Gastinstallation bis zum Projektbuild testen. Termux und Ubuntu-Chroot anschließend erneut testen. Ergebnisse mit Revision und APK-Prüfsumme im [Teststand](antigem-teststand.md) festhalten.
