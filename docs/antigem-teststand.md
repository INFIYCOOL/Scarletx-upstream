# AntiGem Dev ausprobieren und den Build prüfen

Stand 19.12.2026 · [Übersicht](antigem-integration.md) · [Sicherung und Wiederherstellung](antigem-sichern.md) · [Gitea Actions](antigem-gitea.md)

## Droidspaces-Containeroptionen auf standalone-dev

**AntiGem-2.0.9-Containers.apk** · ARM64-Debug · `ai.antidev` · Version 2.0.9, Code 169 · Build aus `e3a011ac` · Sprachen `fc4e716` · Android-Plugin `d74a78a`. Das Zertifikat stimmt mit dem Packages-Build überein. Vor dem manuellen Aktualisieren Arbeit sichern und laufende Sitzungen beenden. Das optionale Root-Modul und der X11-Begleiter bleiben unverändert.

Unter **Where agents run → Droidspaces-Engine → Gast → [Containeroptionen](antigem-container-und-pakete.md#containeroptionen)** den Zustand ansehen. Für eine erste eigene Prüfung im laufenden Gast **Freigaben** aufrufen und die Anzeige des Linux-Kontos mit den erwarteten Ordnern vergleichen. Zum Ändern der Optionen und für Sicherungen das Linux vorher stoppen.

| Prüfung am 19.12.2026 | Ergebnis |
|---|---|
| Automatisierte Tests | 174 ausgewählte Android-Unit-Tests in 33 Gruppen einschließlich 58 Droidspaces-Tests, 40 Python-Tests und 18 Go-Pakete mit Tests bestanden. |
| Separater Gerätetest | Debian 13 mit systemd, UID 1000, NAT, 16-GiB-Abbild und eigenem Projektordner. Die geänderten DNS-Server, der Hostname und 768 MiB RAM-Limit waren nach dem Start wirksam. Auch das Zurücksetzen auf die Vorgaben wurde beim erneuten Start geprüft. |
| Freigaben | Der normale Benutzer konnte Dateien im separaten Projektordner schreiben. Die Einzelfreigabe `/mnt/Download` und danach `/sdcard` waren jeweils schreibgeschützt lesbar. |
| Lokale Sicherung | Sicherung anlegen, ersetzen, Gast erneut starten, Dateien innen und außen ändern, stoppen und wiederherstellen. Im Linux kehrte der ursprüngliche Inhalt zurück. Im Projektordner blieb die neuere Datei auch nach dem Entfernen des Testgasts erhalten. |
| Fehlerfälle | Unzulässige Eingaben, veralteter Stand, falscher Bestätigungsname, Änderung am laufenden Gast, Start während der Sicherung, gekürzte Sicherung und Manipulation eines Datenblocks abgewehrt. Das Originalbild blieb bei den Fehlerfällen erhalten. |
| Vorhandene Installationen | `ubuntu-2404` ohne Profilmarker und `debian-13` mit Profilmarker wurden nur ausgelesen. Beide blieben gestoppt. Konfigurationsprüfsummen und Dateistatus der Abbilder stimmten vor und nach der Abfrage überein. |
| Virtueller Bildschirm | Separate Vorschau-App mit Testdaten, 1080 × 2340 Pixel bei 295 dpi. Deutsche und englische Ansicht, Freigaben, Bestätigung und Namensprüfung, schreibgeschützte laufende Ansicht und Prozesse geprüft. Vorschau-App und Testbildschirm entfernt. |
| APK | Signatur, X11-Paar, Archiv, DEX, Bridge-Binaries, Setup-Dateien und 263 Droidspaces-Texte je Sprache geprüft. Der statische ARM64-Helfer aus der APK ist bytegleich mit dem im Gasttest verwendeten Programm. |
| Datei | 97.809.286 Bytes · SHA-256 `89aec1cb1e652338abe6fe51948262375f073d80f8c34e28f3a983f3f9f87e7d` |

**Grenzen der Prüfung.** Die echte Gaststeuerung und die Oberfläche wurden getrennt getestet. Die installierte Haupt-App blieb unverändert. Damit steht der vollständige Ablauf vom Antippen bis zum Root-Auftrag in der aktualisierten App noch aus. Die lokale Sicherung gilt für den einzelnen Image-Gast. Sie ersetzt keine externe Sicherung von `~/projects` oder dem Handy. Der [Plan](antigem-droidspaces-plan.md#8-lebenszyklus-und-sicherung) nennt die weiteren Funktionen.

## Pakete und Werkzeuge auf standalone-dev

**AntiGem-2.0.9-Packages.apk** · ARM64-Debug · `ai.antidev` · Version 2.0.9, Code 169 · Build aus `84a0e749` · Sprachen `4ea6d63` · Android-Plugin `d74a78a` (1.2.8). Das Zertifikat stimmt mit dem GuestTools-Build überein. Vor dem manuellen Aktualisieren alle Arbeiten speichern und laufende Sitzungen beenden.

Im Menü **Einstellungen → Pakete und Werkzeuge** [ein System wählen](antigem-container-und-pakete.md#pakete-und-werkzeuge). Der Knopf für die [Android-Werkzeuge](antigem-container-und-pakete.md#build-werkzeuge) steht vor den APT-Gruppen. Prüfe bei einem frischen Gast zuerst das sudo-Konto und aktualisiere den Paketindex.

| Prüfung am 18.12.2026 | Ergebnis |
| --- | --- |
| Automatisierte Tests | 168 ausgewählte Android-Unit-Tests in 32 Gruppen, darunter 52 für Droidspaces. 40 Python-Tests und Tests in 17 Go-Paketen bestanden. Die Offline-Prüfung des Plugins umfasste auch Wiederholung nach Abbruch und mehrere Versionen. |
| Separater Gerätetest | Debian 13 Minimal für ARM64 aus dem Droidspaces-Katalog. Eigenes 16-GiB-Abbild, systemd, UID 1000, NAT und separate schreibbare Projektfreigabe. Die App-Aufträge installierten die Grundpakete, `adev`, `adev-new`, OpenJDK 21 und über die normale APT-Auswahl `tree`. Der Gastbenutzer `debian` kompilierte und startete ein Java-Programm. Die wiederholte Einrichtung mit den gebündelten Skripten 1.2.8 meldete den neuen Menüpfad. |
| Paketangebot | Der Debian-Index enthielt die JDKs 21 und 25. Für die vorgesehenen ARM64-Anpassungen waren die LLVM-Paketgruppen 18 und 19 vorhanden. Version 21 fehlte. Das getrennt geprüfte Paket `aapt` lieferte `/usr/bin/aapt2` in Version 2.19-debian. Auch `zipalign` war installierbar. |
| Abbruch und Trennung | Bei abweichender PID endete der echte Auftrag vor der Passwortabfrage. Strg+C beendete ihn mit Code 130. In beiden Fällen blieb die JDK-Auswahl unverändert. Der Testgast wurde gestoppt und entfernt. Der vorhandene Ubuntu-Gast behielt seine PID. Die Abfrage des lokalen Ubuntu 26.04 meldete weiterhin acht Werkzeugpakete. |
| Bildschirm | Separate Vorschau auf einem virtuellen Bildschirm mit 1080 × 2340 Pixeln und 295 dpi, rund 586 dp Breite. Englische APT-Auswahl für Git, SSH und Docker Compose sowie deutsche Gruppen und Versionsauswahl geprüft. NDK 27 und SDK-Plattformen 35 und 36 blieben beim Wechsel ausgewählt. Für NDK 29 zeigte die gesperrte Zeile die fehlenden LLVM-21-Pakete. Feste Testdaten mit deaktivierter Werkzeuginstallation. Vorschau-App entfernt und Display geschlossen. |
| APK | Signatur, X11-Paar, Archiv, DEX, beide Bridge-Binaries, sechs Setup-Dateien, Prüfskript, Engine und BusyBox geprüft. 12.202 englische und 1.819 deutsche Texte, darunter jeweils 200 für Droidspaces und 339 für Schnellbefehle. Die Testaktivität fehlt in der Dev-APK. |

**Grenzen des Tests.** Kein Android-SDK-Lizenztext wurde für den Nutzer bestätigt. SDK, NDK, CMake, Flutter und React Native wurden in diesem Debian-Gast nicht installiert oder gebaut. Für Debian 12, weitere registrierte Chroots und den bestätigungspflichtigen Containerstart wurden die Zuordnungen mit Testdaten geprüft. Die Live-Installation in einem zweiten Chroot und die ADB- und REA-Einrichtung stehen als Gerätetests noch aus.

SHA-256 für 97.809.213 Bytes

```text
8d92257546d60632e3e9632775e65eddcfd13772a4578ab561ad212f3652f8cb
```

## Gastwerkzeuge und Codex auf standalone-dev

**AntiGem-2.0.9-GuestTools.apk** · ARM64-Debug · `ai.antidev` · Version 2.0.9, Code 169 · Build aus `dcf15a7c` · Sprachen `668c07e`. Das Zertifikat stimmt mit dem Workspaces-Build überein. Vor dem manuellen Aktualisieren alle Arbeiten speichern und laufende Sitzungen beenden. [Ubuntu-Gast einrichten](antigem-container-und-pakete.md#build-werkzeuge) · [Codex in Bash und im Chat](antigem-befehle-und-ssh.md#codex-im-terminal).

| Prüfung am 18.12.2026 | Ergebnis |
| --- | --- |
| Automatisierte Tests | 163 ausgewählte Android-Unit-Tests in 31 Gruppen, darunter 47 für Droidspaces und 24 für Schnellbefehle. 37 Python-Tests und Tests in 17 Go-Paketen bestanden. |
| Separater Gerätetest | Ubuntu 24.04.5 mit systemd, UID 1000, NAT, unprivilegiertem Betrieb, eigenem 16-GiB-Abbild und eigener Projektfreigabe. Die aus dem App-Code erzeugten Aufträge installierten `adev`, `adev-new`, die Grundpakete und OpenJDK 17 und 21. Der APT-Index bot 8, 11, 17, 21 und 25 an. |
| Gast-IDE | Über die echte Bridge und das Run-Terminal ein kleines Java-Programm mit JDK 17 kompiliert und ausgeführt. Die Klasse war im Testordner lesbar und lief auch mit JDK 21. Das lokale Ubuntu meldete weiter acht Werkzeugpakete. Der vorhandene Gast behielt seine PID. Der Testgast wurde gestoppt und entfernt. |
| Fehlerfälle | Beschädigte Übertragung und veraltete PID vor der Passwortabfrage abgewiesen. Drei falsche Eingaben und Strg+C brachen den Auftrag ohne die angeforderte Installation ab. Die Prüfung nach dem nächsten erfolgreichen Lauf fand beide JDKs und keine temporären Gastarchive. Platzmangel und fehlende Lizenzzustimmung mit Testdaten geprüft. |
| Virtueller Bildschirm | separate Vorschau-App, 1080 × 2340 Pixel bei 295 dpi, rund 586 dp Breite. Englische Ansicht mit SDK 35 und 36 sowie deutsche Ansicht mit NDK 27 und 29. Ziel, Schritte, Speicher und Lizenzanzeige geprüft. Feste Testdaten mit gesperrter Installation. Die Bildschirmprobe und der echte Installationslauf waren getrennte Tests. |
| Codex | 20 CLI-Vorlagen und 33 Chatbefehle mit eigenen deutschen und englischen Beschreibungen. Beide Bash-Startvarianten mit `/codex resume` und `/codex-chat plan` geprüft. Vorschau für `codex resume --last`, eine Frage mit Anführungszeichen und `/plan` an die simulierte Terminaleingabe übergeben. In der IDE war die Chatvorlage nur kopier- und bearbeitbar. Die Suche nach „Antwort kopieren“ fand `/copy`. Die Test-App wurde entfernt und das Display geschlossen. |
| APK | Signatur, X11-Paar, Archiv, DEX, beide Bridge-Binaries, sechs Setup-Dateien, Engine und BusyBox geprüft. 12.191 englische und 1.788 deutsche Texte, darunter jeweils 189 für Droidspaces und 339 für Schnellbefehle. Die Test-Aktivität fehlt in der Dev-APK. |
| Datei | 97.809.213 Bytes · SHA-256 `072b04a5178602ad7126275e3c06c21c3025a6ed5db5e3ba1b40d3dfbebe91a2` |

**Offen** bleiben die Installation lizenzpflichtiger Android-Pakete und vollständige Android-, Flutter- und React-Native-Builds im Gast. Es wurden keine Android-Lizenzen stellvertretend akzeptiert. Die Chatvorlagen wurden keinem laufenden Codex-Chat zugeschickt.

## Gemeinsame Workspace-Verwaltung auf standalone-dev

**AntiGem-2.0.9-Workspaces.apk** · ARM64-Debug · `ai.antidev` · Version 2.0.9, Code 169 · Build aus `0257a0b8` · Sprachen `e675c4d`. Das Signaturzertifikat stimmt mit dem Sessions-Build überein. Vor dem manuellen Aktualisieren alle Arbeiten speichern und laufende Sitzungen beenden. [Lokalen Standard, aktiven Gast und einzelne Terminalfenster unterscheiden](antigem-container-und-pakete.md#use-this-und-manage-workspace-verstehen).

| Prüfung am 17.12.2026 | Ergebnis |
| --- | --- |
| Automatisierte Tests | 157 ausgewählte Android-Unit-Tests in 30 Gruppen, 37 Python-Tests und Tests in 17 Go-Paketen bestanden. Die fünf neuen Tests prüfen die Zuordnung nach Pfad, Konto, Prozesskennung und Manifest sowie die Sperre bei aktiven Gast- oder Remote-Verbindungen. |
| Virtueller Bildschirm | Separate Test-App auf dem Telefon bei 1080 × 2340 Pixeln und 295 dpi, rund 586 dp Breite. Die echten Zeilen und den Bestätigungsdialog auf Englisch und Deutsch mit zwei Chroots und zwei Containern bedient. Alle vier Zeilen lieferten das erwartete Ziel. Abbrechen behielt den Standard. Bei ungespeicherten IDE-Änderungen blieb die Bestätigung gesperrt. |
| Umfang der Bedienprobe | [Testansicht](../app/src/uiSmoke/kotlin/ai/antigem/smoke/WorkspacePreview.kt) mit simulierten Aktionen. Den lokalen Standard nur im Arbeitsspeicher der Test-App gewechselt und anschließend den Gast wieder markiert. Kein echter Bridge-Stopp oder App-Neustart. Die Test-App wurde entfernt und das virtuelle Display geschlossen. |
| Gerät, nur lesend | Beide Gastfreigaben verweisen auf `ubuntu-26.04/home/ubuntu/projects` mit Eigentümer 10459. Gast-PID vor und nach dem Test gleich. [Die Umgebungsprüfung](antigem-droidspaces-plan.md#nächster-schritt-für-die-installation-im-gast) meldete acht Werkzeugpakete im Chroot und null im Ubuntu-Gast. |
| APK | Signatur, X11-Paar, Archiv, DEX, beide Bridge-Binaries, Engine und BusyBox geprüft. 12.119 englische und 1.716 deutsche Texte, darunter jeweils 173 für Droidspaces. Die Sprachdateien stimmen mit dem Gitea-Buildverweis überein. Die Testansicht fehlt wie vorgesehen in der Dev-APK. |
| Datei | 97.809.213 Bytes · SHA-256 `6b61213226b9e4ba415de30445f551216fe5d7e0297ffb625c1f785d5696c83b` |

**Nach der Installation** im Terminal neben dem Blitz **Manage workspace** öffnen. Beim bisherigen Ubuntu, beim laufenden Gast und beim gestoppten Debian jeweils **Manage** öffnen und wieder zurückgehen. Für diese Probe genügt das vorhandene Ubuntu. Ein echter Standardwechsel mit Neustart und eine zweite lokale Installation sind noch separat zu prüfen.

## Sitzungsmenü auf standalone-dev

**AntiGem-2.0.9-Sessions.apk** · ARM64-Debug · `ai.antidev` · Version 2.0.9, Code 169 · Build aus `88365d55` · Sprachen `324ecb6`. Das Zertifikat stimmt mit dem Workspace-Build überein. Vor dem manuellen Aktualisieren offene Arbeiten speichern und laufende Sitzungen beenden. [Die beiden Ubuntu-Systeme im Terminal auswählen](antigem-container-und-pakete.md#ein-fenster-im-anderen-ubuntu-öffnen).

| Prüfung am 17.12.2026 | Ergebnis |
| --- | --- |
| Automatisierte Tests | 152 ausgewählte Android-Unit-Tests in 29 Gruppen bestanden. Fünf neue Tests prüfen die Zielauswahl bei wechselnden Arbeitsumgebungen, mehreren Chroots und Gästen, fehlenden Installationen, geänderten Konten, Termux und SSH. Außerdem 37 Python-Tests und Tests in 17 Go-Paketen bestanden. |
| Menü auf dem Gerät | Separate Test-App auf dem virtuellen Display mit 1080 × 2340 Pixeln bei 295 dpi, rund 586 dp Breite. Menüansicht mit Beispielzielen auf Deutsch und Englisch bedient. Chroot bei aktivem Gast zweimal gewählt, dann Gast bei aktivem Chroot. Der Stern blieb jeweils auf der Arbeitsumgebung. Die Zeilen waren 100 Pixel hoch, Termux ohne Installation deaktiviert. |
| Startparameter | In der Test-App zwei Chroot-Installationen simuliert. Die echte Funktion `ChrootManager.terminalArgs` wählte den vorgegebenen Pfad, das Konto und `--quick`. Das Standardziel blieb erhalten. Ein ausgetauschtes Konto wurde abgewiesen. |
| Umfang der Bedienprobe | Die Test-App ersetzte die Aktionen für Shell-Start und Verwaltung durch eine Ergebnisanzeige. Kein Root-Befehl für einen Shell-Start, kein Wechsel im laufenden AntiGem. Test-App anschließend entfernt und virtuellen Bildschirm geschlossen. |
| APK | Signatur, X11-Paar, Archiv, DEX, Engine, BusyBox und beide Bridge-Binaries kontrolliert. 12.108 englische und 1.705 deutsche Texte, darunter jeweils 162 für Droidspaces. Sprachdateien aus dem Gitea-Buildverweis mit den lokalen Fassungen verglichen. |
| Datei | 93.821.757 Bytes · SHA-256 `3a587391a4c8f627c37a1cac1f52af3cd061ea140843a85491a7bd07168efeb5` |

**Nach der Installation** bei aktivem Gast aus dem Menü neben dem Blitz zwei echte Chroot-Fenster öffnen. In beiden `cat /proc/1/comm` prüfen. Im Chroot dieses Geräts steht `init`, im Gast `systemd`. Einen Schnellbefehl im jeweiligen Fenster einfügen. In der Seitenleiste prüfen, dass das normale Plus weiter den Gast öffnet. Danach über **Arbeitsumgebung verwalten → Trennen** zurückkehren und kontrollieren, dass die bestehenden Fenster erhalten bleiben.

## Gemeinsame Arbeitsumgebung auf standalone-dev

**AntiGem-2.0.9-Workspace.apk** · ARM64-Debug · `ai.antidev` · Version 2.0.9, Code 169 · Build aus `5197874b` · Sprachen `bfc738d`. Das Zertifikat stimmt mit dem Gast-IDE-Build überein. Vor dem manuellen Aktualisieren offene Arbeiten speichern und laufende Sitzungen beenden. [Arbeitsumgebung auswählen und prüfen](antigem-container-und-pakete.md#die-gemeinsame-arbeitsumgebung-testen).

| Prüfung am 17.12.2026 | Ergebnis |
| --- | --- |
| Automatisierte Tests | 147 ausgewählte Android-Unit-Tests in 28 Gruppen, davon 43 für Droidspaces. Außerdem 37 Python-Tests und Tests in 17 Go-Paketen bestanden. |
| Gast auf dem Telefon | Eigenes unprivilegiertes Ubuntu 24.04 mit systemd, NAT, DNS, UID 1000 und separater schreibbarer Projektfreigabe. Der bereits laufende Gast behielt seine Prozess-ID. Testgast, Abbild, Archiv und Testverzeichnis anschließend entfernt. |
| Dateizugriff | Kotlin-Client und Linux-Bridge des APK-Builds im Testgast geprüft. Anlegen, Kopieren, Umbenennen, Rechte, Dateiinformationen, Suche, ZIP, Entpacken, Lesen und Löschen funktionierten. Dazu Projektbaum, Git, 20 parallele Lesevorgänge und Schreibkonflikte bei lokalen und globalen Run-Profilen. |
| Run und Terminal | Arbeitsordner, UID, systemd, private Variable und Rückgabewert 17 geprüft. Das einmalige Skript war danach entfernt. Wiederholung desselben Auftrags, falsche Prüfsumme und leeres Skript abgewiesen. Ein Debian-Paket über das Gastterminal gebaut und aus dem Testordner gelesen. Strg+C beendete einen laufenden Auftrag. |
| Agenten und Ausfall | Ein Testprogramm anstelle des Codex-CLI bestätigte die interaktive Projekt-Shell. Das normale Terminal startete im Gast-Home. Keine Anmeldung bei einem Anbieter. Beim Abbruch der Gast-Bridge blieb der Client offline, bis die Verbindung erneut angefordert wurde. |
| APK | Signatur, Kennung, X11-Paar, Archiv, DEX, Engine, BusyBox und beide Bridge-Binaries kontrolliert. 12.105 englische und 1.702 deutsche Texte, darunter jeweils 159 für Droidspaces. Sprachdateien aus dem Gitea-Buildverweis mit der lokalen Fassung verglichen. |
| Datei | 93.821.757 Bytes · SHA-256 `dd03eed29da7d73dcde9f45823b4044bba23052d5225750b468e992b8e475558` |
| Linux-Bridge im Gast und im APK-Archiv | SHA-256 `e23f68b84dc9863613e82e14febd4bfc45bb41f0cf6904e4f6805f57c3428dd5` |

Offen bleiben die Bedienprobe der neuen Oberfläche auf dem Telefon, der Start mit einer echten Agentenanmeldung und ein vollständiger Android-Projektbuild im Gast. Die Test-APK wurde für die manuelle Installation bereitgestellt. `standalone` bleibt auf dem vorigen Gast-IDE-Stand.

## Gast-IDE auf standalone und standalone-dev

**AntiGem-2.0.9-DS-IDE.apk** · ARM64-Debug · `ai.antidev` · Version 2.0.9, Code 169 · App `a142422d` · Sprachen `c645355`. Das Zertifikat stimmt mit dem vorigen Container-Build überein. Das Update wird manuell installiert. Vorher Arbeit speichern und die aktive Sitzung beenden.

| Prüfung am 17.12.2026 | Ergebnis |
| --- | --- |
| Automatisierte Tests | 144 ausgewählte Android-Unit-Tests in 27 Gruppen, davon 40 für Droidspaces. Außerdem 37 Python-Tests und Tests in 17 Go-Paketen bestanden. |
| Gast auf dem Telefon | Separates Ubuntu 24.04 mit systemd, NAT, UID 1000 und eigenem Projektordner. Die bereits laufende Ubuntu-Instanz behielt ihre Prozess-ID. Testgast, Abbild, Archiv und eigener Testordner anschließend entfernt. |
| IDE-Transport | Kotlin-Client in der JVM mit der Linux-Binary des APK-Builds über private Prozessleitungen und die echte Container-CLI verbunden. Falsche Identität und ein fremdes Netzwerkziel wurden abgelehnt. Projektliste, Baum, Ordneransicht, Download, Suche, 20 parallele Leseanfragen, Speichern, Konflikt, Git-Status, Staging und Übersicht im Testprojekt geprüft. |
| Ausfall | Ausschließlich den Bridge-Prozess im Testgast beendet. Client offline, kein automatischer Zugriff auf das Chroot. Nach der ausdrücklichen Neuverbindung war die gespeicherte Datei wieder lesbar. Getrennte Bearbeitungspuffer und Erhalt offener Änderungen zusätzlich im Unit-Test geprüft. |
| APK | Signatur, Kennung, X11-Paar, Archiv, DEX, Engine, BusyBox und beide Bridge-Binaries geprüft. 12.100 englische und 1.697 deutsche Texte mit jeweils 154 Droidspaces-Einträgen. |
| Datei | 89.052.549 Bytes · SHA-256 `009cf79c0b2340bed5789aa25fca69c9aa35620d24412bbf346909e9786a0ff0` |
| Linux-Bridge im Gast und im APK-Archiv | SHA-256 `8d8248a2b2c9827560781146f50461bbcebd586ab562da3eff03d54959f98ac0` |

**Offener Gerätetest.** In der [Anleitung zur Gast-IDE](antigem-container-und-pakete.md#die-ide-mit-einem-gast-verbinden) die Kopfzeile, die Auswahl eines Projekts, die Terminalöffnung im Projekt und den Rückwechsel mit einer ungespeicherten Testdatei prüfen. Der Test hat die laufende App und die persönlichen Projekte unberührt gelassen. Kein Push aus dem Testgast, kein Gitea-Runner-Build. Workflow-Datei und Shell-Skripte lokal geprüft.

## Canary mit Katalogen und Paketverwaltung

**AntiGem-Canary-2.0.9-Containers.apk** · ARM64-Debug · `ai.antidev` · Version 2.0.9, Code 169 · App `d051bcf5` · Sprachen `0b146b6`. Das Zertifikat stimmt mit dem vorigen Final-Build überein. Vor dem manuellen Update die laufende Arbeit sichern und die App schließen. Das vorhandene Ubuntu und die App-Daten behalten. Die separate Alpha bleibt unberührt.

| Prüfung | Ergebnis am 17.12.2026 |
| --- | --- |
| Automatische Tests | 141 ausgewählte Android-Unit-Tests in 27 Gruppen, darunter 37 für Droidspaces. Außerdem 37 Python-Tests und die Tests in 17 Go-Paketen bestanden. |
| Kataloge | 18 ARM64-Einträge von Droidspaces und 50 vom Linux-Containers-Spiegel. Davon 9 bzw. 5 mit passendem Profil und Metadaten. Das sind Momentaufnahmen. |
| Installation auf dem Telefon | Den vom App-Code erzeugten Installer mit Ubuntu noble vom Spiegel und eigenem Testordner ausgeführt. Die Android-Shell ließ die 2-GiB-Grenze zuerst überlaufen. Mit der Korrektur über BusyBox erfolgreich eingerichtet, gleichen Namen abgewiesen, kein automatischer Start. |
| Zwei parallele Gäste | Vorhandenes Ubuntu 24.04 blieb unter gleicher Prozesskennung aktiv. Der getrennte unprivilegierte Gast lief mit systemd, UID 1000, NAT, DNS und 16-GiB-Ext4-Abbild. Der Testordner war mit der vorgesehenen Eigentümerzuordnung schreibbar. |
| Bridge und Diagnose | Der separat gebaute Linux-Prozess aus demselben Quellstand antwortete im Testgast mit Version 2.0.9, UID, Anfragekennung und Projektpfad. Die endgültige Linux-Binary wurde zusätzlich lokal über einen simulierten Gastkanal geprüft. Im frischen Gast meldete das echte Prüfskript `ANDROID_HOME` und `JAVA_HOME` als ungesetzt. |
| Gast-Pakete | Im Testgast über ein Pseudoterminal ein einmaliges Passwort eingerichtet, per sudo die Paketlisten aktualisiert und `tree` installiert. APT bot Docker Engine, Compose und Podman an. Deren Dienste wurden nicht getestet. Der Testgast wurde samt Abbild und Protokollen wieder entfernt. |
| APK-Inhalt | Signatur, Paketkennung, native Engine und BusyBox, Installationsskript, beide Bridge-Binaries, X11-Paar, Archiv und DEX geprüft. 12.086 englische und 1.683 deutsche Texte, darunter je 140 Droidspaces-Texte. |
| Datei | 88.999.125 Bytes · SHA-256 `9fb7a82fe7d6d0847d0636146bf14fa35e7f4a806e04534fbeb4709d68af0f36` |

**Noch auf dem Bildschirm prüfen.** Die APK wurde für das manuelle Update bereitgestellt. Danach anhand der [Anleitung](antigem-container-und-pakete.md) den Katalog öffnen, zwischen den Quellen wechseln und die Namensvorschläge prüfen. Die Paketvorschau nacheinander im Chroot und im Gast öffnen und die Zielzeile kontrollieren. Für diesen Vergleich ist keine Installation nötig. Der Gerätetest deckte die erzeugten Kommandos ab. Die Touch-Bedienung der neuen Dialoge bleibt offen.

## Voriger Canary-Build auf Basis von 2.0.9 Final

**AntiGem-Canary-2.0.9-Final.apk** ist das ARM64-Debug-Update für `ai.antidev` von Code 168 auf 169. Die APK wurde aus `09c6ae72` mit dem deutschen Sprachpaket aus `4937ca4` gebaut. Der Gitea-Job verwendet `47dc974` mit identischen deutschen Texten und aktualisiertem Index. Der [Vergleich aller Branches](antigem-2.0.9-und-v3.md) beschreibt die getrennte Alpha und den gemeinsam erreichbaren Chroot.

| Prüfung | Ergebnis |
| --- | --- |
| Quellstand | Beide Original-Referenzen `v2.0.9` und `standalone` sind Vorfahren des Builds. Die Versionsdatei, das Original-Changelog und der v2-Updater stimmen mit `a2d1a86a` überein. |
| Automatische Tests | Alle 131 ausgewählten Android-Unit-Tests in 24 Gruppen, 34 Python-Tests und die Tests in 16 Go-Paketen bestanden. |
| Paket und Signatur | Die Prüfsumme der auf dem Gerät installierten Beta 7 entspricht der gesicherten Vorgänger-APK. Das Zertifikat der Final stimmt mit dieser APK und dem X11-Begleiter überein. |
| Inhalt | Die Android- und Linux-Bridge enthalten die vollständige Final-Versionsdatei. Geprüft wurden auch die Versionsauswahl der Bridge, X11, Engine, BusyBox, 120 DEX-Klassen, sechs Setup-Dateien, 283 Schnellbefehls- und 97 Droidspaces-Texte je Sprache. |
| Sprachen | 12.043 englische und 1.640 deutsche Einträge. Keine veralteten deutschen Quelltexte oder Platzhalterwarnungen. |
| SHA-256 der APK | `e5b1ef44df4fdb9ffc5e8152092897a71fa88e26e84e829c780c4a6017ec1e53` |

**Noch offen ist die Bedienprobe der Final auf dem Gerät.** Laufende Arbeiten sichern, Canary beenden und die APK im Download-Ordner als Update öffnen. Daten und Ubuntu beibehalten. In Canary die Version 2.0.9 prüfen, eine DS-Shell öffnen und die getrennten Build-Umgebungen sowie die IDE-Projektsuche ausprobieren. Die Einstellungen der Nachrichtenwarteschlange eignen sich zum Prüfen der neuen deutschen Texte. Bei einem parallelen Alpha-Test dasselbe Ubuntu ausschließlich in Canary verwalten.

## Vorherige Beta 7 mit direkter DS-Shell und eigener Containerkarte

Der Stand für **AntiGem-Canary-2.0.9-beta.7-DS-Shell.apk** ist `7fc86965`, das Sprachpaket liegt bei `73fd28b`. Die zugehörige lokale Sicherung enthält nach erfolgreicher Paketprüfung `Pruefung.txt` und `SHA256SUMS`. Die App-Kennung bleibt `ai.antidev`. Vor dem Aktualisieren Arbeit sichern und laufende Sitzungen beenden. Das Gastabbild bleibt erhalten.

| Prüfung | Ergebnis |
| --- | --- |
| Bestand | Der Nutzer bestätigte die getrennte Anzeige der beiden Build-Umgebungen in der vorherigen APK. Das DS-Konto `ubuntu` hatte auf dem Gerät ein gesperrtes Passwort und keine sudo-Berechtigung. |
| Tests | 131 Android-Unit-Tests in 24 Gruppen bestanden, davon 27 für Droidspaces. Alle 29 ausgewählten Python-Tests bestanden. Der deutsche Sprachbestand enthält alle 97 Droidspaces-Texte. |
| Schnellstart | Den kompilierten Code zur Zielauswahl im bisherigen Chroot mit der laufenden AntiGem-Engine geprüft. Die erste Auswahl dauerte über `android-su` 1.789 ms einschließlich Engine-Status, Liste, Konto und Prüfung. Die drei folgenden Abfragen derselben PID dauerten 114, 108 und 109 ms. Die Messung endet vor dem PTY-Start und enthält keine UI-Zeiten. |
| Passwort | Der Test prüfte das Hostverzeichnis, die PID, die Benutzerkennung und die sudo-Konfiguration im laufenden Gast. Die Änderungen an Passwort und Gruppe waren durch Testbefehle ersetzt. Mit und ohne steuerndes Terminal verhinderten ein Abbruch und ein gesperrtes Konto die Gruppenvergabe. Beide Konten und die vorhandenen Gruppen blieben unverändert. |

**Bedienprobe nach dem Update**

1. In **Where agents run** die Karte unter der lokalen Installation prüfen. **ubuntu-2404** öffnet die Gastverwaltung. Nur das Chroot darf derzeit als aktive Agentenumgebung erscheinen, wenn es als Standard gewählt ist.
2. Bei laufendem Ubuntu zweimal **Neue Droidspaces-Shell** wählen, einmal über das Sitzungsmenü und einmal über die Seitenleiste. Beide Tabs sollen ohne Verwaltungsdialog starten. Mit `echo $$` unterschiedliche Shell-Prozesse bestätigen. Das normale Plus behält das Standardziel.
3. Die [optionale Passwortvergabe](antigem-droidspaces.md#sudo-mit-eigenem-passwort-einrichten) selbst ausführen. In einem neuen Tab `id -nG` und `sudo apt update` prüfen. Die echte Passwortvergabe und die Bedienprobe der neuen UI stehen aus.

## Frühere Canary mit separater Build-Diagnose und Jobsteuerung

**AntiGem-Canary-2.0.9-beta.7-Environments.apk** aus `b33f7e04` aktualisiert `ai.antidev` mit Versionscode 168 und derselben Debug-Signatur wie die Ubuntu-APK. Das Ubuntu-Abbild und der X11-Begleiter können weiterverwendet werden. Vor dem Update Arbeit sichern und laufende Sitzungen beenden. Die Installation und die Bedienprobe der neuen Oberfläche auf dem Telefon stehen noch aus.

| Prüfung | Ergebnis |
| --- | --- |
| APK | 94.256.051 Bytes, SHA-256 `42fe2321935bf2ee3ec569ea38106f744bad2007236dea1fb541f8b74caef1e3` |
| Tests | 125 ausgewählte Android-Unit-Tests in 22 Gruppen bestanden, davon 21 für Droidspaces, 3 für die Laufzeit und 5 für die neue Umgebungsabfrage. Alle 29 ausgewählten Python-Tests bestanden. |
| Paketinhalt | Beide IDE-Bridges, Android-Setup, X11-Paar, Engine, Prüfskript und beide Sprachdateien geprüft. Lokales Sprachpaket aus `bf88b70` mit 11 neuen englischen und deutschen Texten. |
| Laufendes Ubuntu-Chroot | Benutzer-Shell und `adev` lieferten auf dem Telefon Ubuntu 26.04.1, acht SDK-Pakete und `ANDROID_HOME=/opt/antigem/android-sdk`. Bei Build-Tools 36.0.0 war `zipalign` für eine andere CPU gebaut. Der frühere allgemeine Abfragefehler ließ sich bei der Wiederholung nicht auslösen. |
| Laufender Gast | Ubuntu 24.04.5 mit systemd als PID 1, UID 1000, NAT, funktionierendem DNS und HTTPS. Die Diagnose meldete null SDK-Pakete und ein ungesetztes `ANDROID_HOME`. Das ganze Projektverzeichnis war mit Besitzerzuordnung eingebunden, Android-Speicher nur lesbar. |
| Jobsteuerung | In einer separaten Testsitzung im Gast beide Bash-Warnungen reproduziert. Der kompilierte Login-Befehl lieferte bei simulierter Trennung `monitor on`, funktionierendes Anhalten, `bg`, `fg`, die vorgegebene Terminalgröße und registrierte Funktionen für `/git` und `/q`. Ein vorhandenes steuerndes Terminal blieb direkt verbunden. |

**Bedienprobe nach dem Update**

1. Je einen normalen und einen [Droidspaces-Tab](antigem-droidspaces.md#das-richtige-ubuntu-finden) öffnen. Die Umgebung muss auch nach dem Umbenennen eines Tabs im Sitzungsmenü erkennbar bleiben. Im Gast `set -o | grep monitor` ausführen und die Bildschirmgröße ändern.
2. In **Build-Umgebung** zwischen Chroot und Gast wechseln. Benutzer, Version und `ANDROID_HOME` mit der jeweiligen Shell vergleichen. Mehrmals rasch wechseln und auf veraltete Einträge achten. Unter **Werkzeuge** im Chroot den betroffenen Dateinamen prüfen.
3. Das Ziel in den Codex-Einstellungen ablesen. Ein Wechsel der Diagnose darf keine Installation starten oder das Ziel ändern. Der [weitere Ausbau](antigem-droidspaces-plan.md) umfasst die IDE-Bridge und die gemeinsame Umgebungswahl.

## Frühere Canary mit Ubuntu und gemeinsamer Projektablage

**AntiGem-Canary-2.0.9-beta.7-Ubuntu.apk** aus `61afc193` enthält die eigene Droidspaces-Engine und ersetzt die frühere Engine-APK. Nur diese neue APK ist für den Versuch erforderlich. Sie aktualisiert die Dev-App `ai.antidev` mit Versionscode 168 und derselben Debug-Signatur. Die eigenständige App `ai.antigem` und der X11-Begleiter bleiben separat. Die APK wurde gebaut und geprüft. Es wurde kein Gast auf dem Telefon eingerichtet.

| Prüfung | Ergebnis |
| --- | --- |
| APK | 99.204.860 Bytes, SHA-256 `e68c0f67214a883e58f6b9d8602a724db28b921a203537df79e68f08d01560a8` |
| Tests | 118 ausgewählte Android-Unit-Tests in 21 Gruppen, davon 20 für Droidspaces und 2 für die Laufzeitkennungen. 29 Python-Tests, davon 8 für den Controller und 7 für den Installer. |
| Archiv und Benutzer | SHA-256 des Ubuntu-Archivs und alle 10.062 Einträge kontrolliert. Mit der statischen BusyBox den Benutzer in einem temporären Verzeichnis für UID 1000 und 10459 eingerichtet. Die Benutzer- und Gruppendateien stammen aus dem Archiv. Der Test verwendet relative Pfade und überspringt `chown`. |
| Schreibtest | Im Testverzeichnis wurden ein schreibbarer gemeinsamer Ordner, ein getrenntes Verzeichnis und ein geänderter Isolationsmodus geprüft. Ein echter Bind-Mount auf Android bleibt zu testen. |
| Paketinhalt | Beide IDE-Bridges, Android-Setup, X11-Paar, 88 Droidspaces-Texte je Sprache, 120 ausgewählte Klassendefinitionen, beide ARM64-Programme und die Installationsskripte überprüft. Sprach-Fork `f0e3414`. Der Gitea-Workflow wurde lokal geprüft. |

**Erster Versuch auf dem Gerät.** Arbeit und das gesamte bisherige `~/projects` sichern. Die Sitzung in der Dev-App vor dem Aktualisieren beenden. Im Terminal die [Engine prüfen](antigem-droidspaces.md#engine-auf-dem-gerät-testen), dann [Ubuntu einrichten und den Schreibtest ausführen](antigem-droidspaces.md#ubuntu-einrichten-und-den-ganzen-projektordner-teilen). Zunächst den Direktmodus und die unprivilegierte Installation wählen. Auf dem Telefon stehen systemd, NAT, SELinux, Schreibrechte und der echte Login zur Prüfung aus. Die [nächsten Schritte](antigem-droidspaces-plan.md) betreffen insbesondere die IDE-Bridge, die globale Auswahl und die Build-Werkzeuge.

## Frühere Canary mit eigener Droidspaces-Engine

**AntiGem-Canary-2.0.9-beta.7-Engine.apk** aus `9df44954` aktualisiert `ai.antidev` mit Versionscode 168 und derselben Debug-Signatur wie die vorherige Canary-APK. Die separate App `ai.antigem` und der X11-Begleiter bleiben erhalten. Vor dem Installieren Arbeit sichern, Schnellbefehle exportieren und laufende Sitzungen beenden.

| Prüfung | Ergebnis |
| --- | --- |
| APK | 94.495.683 Bytes, SHA-256 `c354c93bfa6ebe3d84e68674f9a7765ec66fbc0267536d63d967d0a6411e5b29` |
| Engine | Statische ARM64-Programme aus drei Builds bytegleich. Droidspaces 7.6.0 und BusyBox mit `idshift` im temporären Verzeichnis ohne Android-Root geprüft. Prüfsummen, beide Lizenzdateien, Pfade, Modul und fehlende Verweise auf den externen Starter in der APK kontrolliert. |
| Tests | 112 ausgewählte Android-Unit-Tests, davon 16 für die Engine und Container. 22 Python-Tests, davon 8 für den Controller in einem isolierten Verzeichnis. |
| Regression | X11-Zuordnung und Signatur, beide IDE-Bridges, Android-Setup, 60 englische und deutsche Droidspaces-Texte und 117 ausgewählte Klassendefinitionen geprüft. |

**Gerätetest offen.** [Engine einrichten und prüfen](antigem-droidspaces.md#engine-auf-dem-gerät-testen). Zunächst im Direktmodus bleiben. Eine leere Containerliste ist beim ersten Aufruf korrekt. Ein systemd-Start, echte NAT-Verbindungen, der Schreibtest unter `~/projects` und der optionale Boot-Dienst wurden mit dieser APK noch nicht auf Android getestet. Die historische Messung unten stammt aus der früheren Fremdinstallation.

## Vorherige Canary mit externer Droidspaces-App

**AntiGem-Canary-2.0.9-beta.7-Droidspaces.apk** ist das ARM-Debug-Update für AntiGem Dev. Die APK hat dieselbe Signatur wie AliasCheck, den Paketnamen `ai.antidev` und den Versionscode 168. Sie ersetzt die Dev-App bei der Installation. Die bestehende Beta unter `ai.antigem` und der X11-Begleiter bleiben separat. Vor dem Aktualisieren Schnellbefehle exportieren, Arbeit sichern und laufende Sitzungen beenden. Den Chat im bisherigen Ubuntu vorher abschließen. Während des Builds wurde keine App installiert.

| Prüfung | Ergebnis |
| --- | --- |
| App und Sprach-Fork | `antigem-canary` bei `e28d3b0f` und `2f243c9`. Je 29 neue Texte für Englisch und Deutsch. |
| SHA-256 der APK | `9374c58664439e0d23c7e8e7c5ffcb788d44175e4b93a5c7070f5baca17ee3bf` |
| Tests | 107 ausgewählte Android-Unit-Tests einschließlich 11 für Droidspaces, 217 Go-Tests und 14 Python-Tests bestanden. |
| Terminal | Bash mit Ubuntu-Profilen, interaktivem Pseudoterminal und simuliertem Droidspaces-Aufruf. Der mitgelieferte Terminalparser erkannte Kategorie, Umlaute und Alias-Vorschau. Eine abweichende PID oder UID und ein fehlendes Terminal verhinderten die Anmeldung. |
| Gerät | Die Bestandsabfrage aus dem neuen Code fand im installierten Backend 7.5.0 einen gestoppten Container. Der Vergleich mit 7.6.0 erfolgte über den aktuellen Quellcode auf `dev` und Tests mit JSON-Beispielen. |
| Paket | Signatur, Manifest, X11-Paar, beide IDE-Bridges, Android-Setup, Sprachdateien und kompilierte Klassen kontrolliert. |

**Bedienprobe nach der Installation** gemäß [Anleitung](antigem-droidspaces.md#einen-container-im-terminal-öffnen). Die neue Oberfläche und der echte Login im Gast bleiben auf dem Telefon zu testen.

1. Neben einem bestehenden Ubuntu-Tab das Sitzungsmenü und anschließend **Droidspaces-Terminal** öffnen. Einen gestoppten Container wählen und wieder zurückgehen. Der Container muss gestoppt bleiben.
2. Nur bei gewünschtem Start **Container starten** wählen. Bei fehlendem normalen Konto muss die Anleitung erscheinen. Mit vorhandenem Konto **Tab öffnen** wählen und `id`, `pwd`, `tty` und `cat /proc/1/comm` prüfen.
3. Im Gast-Tab mit Bash `/git push` öffnen und abbrechen. Auch bei einem im Chroot als direkt markierten Testalias muss im Gast die Vorschau erscheinen. Strg+C, Tastatur, Größenwechsel und den Tabwechsel zum bisherigen Ubuntu prüfen.
4. Den Gast-Tab beenden. Der Container soll weiterlaufen. In Droidspaces bei Bedarf manuell stoppen. Die IDE und die lokalen Agenten sollen in ihrer ursprünglichen Umgebung bleiben.

## Beta 7 mit Direktstart aus der Vorschau

Für diesen Test `AntiGem-Dev-2.0.9-beta.7-AliasCheck.apk` verwenden. Vor dem Aktualisieren Befehle exportieren, Arbeit sichern und laufende Sitzungen beenden. X11 bleibt unverändert.

Die ARM-Debug-APK aus `7db3cfe6` hat Paketname `ai.antidev`, Versionscode 168 und dieselbe Signatur wie die vorherige Aliases-APK. SHA-256 der Datei ist `71c9708d64592a091abc37ad399ccbd669977d4ff18d29999eff8f01fea9d223`. Das deutsche Paket ist auf `c5c505e` festgelegt. Beide Sprachen enthalten alle 283 Texte der Schnellbefehle.

Bestanden haben 96 ausgewählte Android-Unit-Tests, 217 Go-Tests und 14 Python-Tests. Der neue Test prüft Auswahl, Widerruf, Verlauf und konkurrierende Änderungen. Der separate Bash-Test lief mit den Ubuntu-Profilen, einem lokalen SSH-Ersatz und dem Terminalparser. APK, IDE-Bridges, X11-Paar und Setup-Dateien wurden geprüft. Die APK wurde für diese Prüfung nicht installiert. Folgende Bedienprobe bleibt auf dem Gerät offen.

1. Dem globalen Befehl `pwd` den Alias `wo` geben und den Direktstart ausgeschaltet lassen. In einem neuen Bash-Tab `/wo` eingeben. Unter der Vorschau den Haken setzen. Dabei darf kein Befehl ins Terminal geschrieben werden.
2. In einem neuen Tab muss `/wo` den Pfad ohne Dialog ausgeben. Über das Blitzmenü den Befehl öffnen und den Haken entfernen. Ein weiterer neuer Tab muss wieder die Vorschau öffnen.
3. Ein Alias mit einer Eingabevariable oder einer Ordnerbindung muss weiter die Vorschau anzeigen. Der Hinweis erklärt, warum der Haken dort fehlt. Ein Import setzt den Direktstart zurück.

## Beta 7 mit Bash-Kürzeln und korrigiertem Ziehen

Für diesen Stand `AntiGem-Dev-2.0.9-beta.7-Aliases.apk` aus **Downloads** verwenden. Vorher Befehle exportieren, die Arbeit speichern und die Sitzungen schließen. Paket `ai.antidev`, Versionscode 168 und X11 bleiben gleich.

- In einem neuen Ubuntu-Tab `type -t /git` prüfen. Danach `/git push` eingeben. Erwartet werden `function` und anschließend die gefilterte Liste. Es wird nichts gepusht.
- Die [Kürzel](antigem-befehle-und-ssh.md#eigene-kürzel-und-ein-ssh-alias) ändern, eine Kategorie anlegen und für `pwd` den Alias `/wo` vergeben. Im neuen Tab die Vorschau testen. Dann den Direktstart einschalten, wieder einen frischen Tab öffnen und mit `/wo` das Arbeitsverzeichnis ausgeben lassen. Ein exportiertes und wieder importiertes Menü muss beim nächsten Tabstart für `/wo` wieder die Vorschau öffnen.
- Unter **Sortieren** am Griff nach unten ziehen, den Finger auf dem Display lassen und mehrmals die Richtung wechseln. Die gewählte Zeile muss bis zum Loslassen mitgehen. Auch am oberen und unteren Rand testen. **Abbrechen** verwirft die Änderung.

Der Fehler der vorherigen APK ließ sich mit den tatsächlichen Ubuntu-Profilen in einem isolierten Terminal nachstellen. Der neue Startweg bestand dieselbe Probe mit wiederholten Suchen, eigenem Kürzel, Vorschau, einem lokalen Direktbefehl und einem Ordnerwechsel. Die Touch-Bedienung bei 580 dp bleibt eine Geräteprüfung.

## Vorherige Beta 7 mit Slash-Suche, Sortierung und optionalen Vorgabewerten

Für diesen Stand im Android-Ordner **Downloads** die Datei `AntiGem-Dev-2.0.9-beta.7-Slash.apk` verwenden. Paketname `ai.antidev` und Versionscode 168 bleiben gleich. Die [Schnellbefehle](antigem-befehle-und-ssh.md#mit-einem-schrägstrich-suchen) vor dem Update exportieren, die Arbeit sichern und laufende Sitzungen beenden. X11 bleibt unverändert.

### Bedienprobe

1. In einem neuen Ubuntu-Bash-Tab `/git push` eingeben. Enter öffnet die gefilterte Kategorie. Die Vorschau schließen, wiederholen und prüfen, ob der Titel erhalten bleibt. Für diese Probe keinen Push ausführen.
2. Mit der eingebauten deutschen Übersetzung und den unveränderten Vorlagen `/q Speicherplatz` eingeben. Die vier Treffer decken Ordner, Dateisysteme, NAS-Volumes und Docker ab. Mit `/qnap Speicherplatz` bleibt die Abfrage der NAS-Volumes übrig. Eine eigene Kategorie „Mein NAS“ mit `/q '@Mein NAS'` öffnen.
3. Eine Liste filtern. Über **Sortieren** erst A → Z testen, dann einen Eintrag am Griff über den sichtbaren Rand ziehen und per Pfeil zurückschieben. Mit **Abbrechen** verwerfen. Anschließend die Reihenfolge speichern, das Menü schließen und erneut öffnen. Die übrigen Einträge und der Verlauf sollen ihre Plätze behalten.
4. Bei einer Testvorlage mit zwei Variablen nur einen Wert speichern. Nach dem Kopieren erneut öffnen und beide Felder prüfen. Mit aktivem Projekt einen globalen Wert für **Dieser Ordner** überschreiben. In einem anderen Projekt bleibt der globale Wert wirksam.

### Automatische Prüfungen

Der Funktionsstand `ba00b6f8` bestand 92 ausgewählte Android-Unit-Tests einschließlich 18 Tests für die Schnellbefehle, 217 Bridge-Tests und acht Python-Tests für Gitea und Changelog. Die vier deutschen Beschreibungen für die Speicherplatzsuche stammen aus `languages-dev` bei `5039f03`.

Eine separate Bash über ein Pseudoterminal lieferte die Ausgaben aller zehn Kürzel. Der mitgelieferte Termux-Parser verarbeitete wiederholte Suchanfragen und Umlaute byteweise und stellte den Fenstertitel wieder her. Lokale JVM-Prüfungen deckten 500 zufällige Listenauswahlen, 40 JSON/XML-Rundläufe, 1.000 Verschiebungen und beide Sortierrichtungen mit Umlauten und doppelten Namen ab. Die Touch-Bedienung bei 580 dp bleibt eine Geräteprüfung.

## Vorherige Beta 7 mit Variablensuche und erweiterter Befehlssammlung

Vor dem Wechsel von Beta 6 über **Blitz → Zahnrad** die eigenen Befehle exportieren. Den Export mit Klartextwerten nur an einem geschützten Ort ablegen. Offene Dateien und Sitzungen sichern und AntiGem beenden. Im Android-Ordner **Downloads** die Datei **`AntiGem-Dev-2.0.9-beta.7-QuickAccess.apk`** öffnen und das vorhandene Paket `ai.antidev` aktualisieren. Die bisherige X11-Dev-App kann installiert bleiben. Bei einem Fehler die vorhandene App und ihre Daten behalten.

### Bedienprobe auf dem Telefon

1. Im Terminal den Blitz öffnen. In einer frischen Sammlung gibt es 141 Beispiele. Bei einer vorhandenen Sammlung prüfen, dass eigene Befehle, Änderungen, Favoriten und früher entfernte Beispiele ihren Zustand behalten. Das Menü schließen und erneut öffnen. Die neuen Vorlagen sollten jeweils nur einmal vorkommen.
2. Unter **Variablen** eine globale Variable `MAIL` mit der Beschreibung „Testadresse“ und einem fiktiven Wert anlegen. Beim Anlegen eines Befehls nach der Beschreibung suchen. Langes Drücken oder das Info-Symbol zeigt Beschreibung und Wert, kurzes Tippen fügt `@[$MAIL]` ein.
3. Die [Testvorlage](antigem-befehle-und-ssh.md#eine-variable-ausprobieren) speichern und `MAIL` zu `CONTACT` umbenennen. Die Anzahl betroffener Vorlagen und die neue Vorschau prüfen. Falls es eine gleichnamige Ordnervariable gibt, im betreffenden Projekt zusätzlich die Werte kontrollieren.
4. Im richtigen Git-Ordner **git remote -v** und **git push · gitea · dry run** prüfen. Das Terminal wartet nach dem Einfügen auf Enter. Ein Probelauf greift auf den Server zu. Für die QNAP-Einträge zuerst die SSH-Sitzung zum NAS auswählen.

### Lokaler Teststand

- Basis `standalone-dev` mit Beta 7 bei `a8045999`. Der App-Quellstand `9b0656ad` enthält die neuen Schnellbefehle. Sprachpaket `568486d`, Android-Skripte `0eb0d6e` und X11 `991b430`.
- Lokale Debug-APK mit Versionscode 168 und 83.559.964 Bytes. SHA-256 `b037ba24378895d68ca438d6c00ba151e465eb3ae18fa8c4988f9fc57436c299`. Die Signatur stimmt mit der installierten Dev-Beta 6 und X11 Dev überein. Beide IDE-Bridges enthalten Beta 7. Alle 254 Schnellbefehlstexte sind auf Deutsch und Englisch enthalten. Bei der DEX-Prüfung ließen sich alle 93 von D8 gemeldeten Bibliotheksklassen und zwölf Klassen für die Schnellbefehle nachweisen.
- 88 gezielte Android-Unit-Tests einschließlich 14 Schnellbefehls- und Archivtests, 217 Go-Tests der IDE-Bridge, zwei Changelog-Tests und sechs Tests für Gitea und X11 bestanden. Alle 141 Vorlagen mit Testwerten aufgelöst und mit `bash -n` geprüft. 53 unterschiedliche Git-Vorlagen liefen zusätzlich gegen lokale Test-Repositories. QNAP-Befehle wurden auf dem NAS nicht ausgeführt.
- Bei optimierten APKs ermittelt die Prüfung den Pfad der X11-Verknüpfungen über `android.app.shortcuts` im Manifest und die Ressourcentabelle. Ein lokaler Test mit `aapt2 optimize --shorten-resource-paths` bestätigt auch den verkürzten Dateinamen. Das Zielpaket muss in jeder vorhandenen Sprach- und Gerätekonfiguration stimmen.
- Je 500 Messungen mit warmem Dateicache in der Ubuntu-JVM auf dem Telefon. Einlesen, Prüfen und Gruppieren brauchten bei 141 Vorlagen im Median 0,73 ms und beim 95. Perzentil 1,39 ms. Bei 321 Vorlagen waren es 0,95 und 1,41 ms. Die Messung umfasst weder Kaltstart noch Darstellung auf dem Bildschirm.
- Für den lokalen Kotlin-Schritt zunächst die Ergebnisse des letzten Dev-Builds `011badce` aus dem Gradle-Cache laden und im selben Buildverzeichnis auf den neuen Stand wechseln. Der inkrementelle Build lief mit einem Worker, Kotlin im Gradle-Prozess und `-Xmx2350m`. Die [Einstellungen für Ubuntu ARM64](antigem-ubuntu-arm64-build-tools.md) gelten für die lokale Arbeitskopie.
- Die Bedienprobe der neuen Version bei 580 dp bleibt offen. Beim Erstellen der APK blieben die installierte App und die laufende Sitzung unverändert.

## Frühere Beta 6 mit Schnellbefehlen im Terminal

**`AntiGem-Dev-2.0.9-beta.6-QuickAccess.apk`** in Android unter **Downloads** auswählen. Der Dateiname unterscheidet den Build vom vorherigen mit gleicher Versionsnummer. Das Paket `ai.antidev` bleibt bei Version 167. Vor dem Aktualisieren offene Arbeiten sichern und die laufende Codex-Sitzung beenden. Die X11-Begleit-App bleibt unverändert. Bei einem Fehler App und Daten behalten.

### Erste Bedienprobe

1. Im Terminal den Blitz links vom Sitzungstitel antippen. Unter **Git & GitHub** den Namen **git status** gedrückt halten. In der Vorschau muss `git status -sb` erscheinen. Die Eingabezeile bleibt leer.
2. Die Beschreibung gedrückt halten, den Editor schließen und über die drei Punkte den Befehl anheften. Das Menü schließen und den Blitz gedrückt halten. Der Befehl sollte in den Favoriten stehen.
3. Am leeren Shell-Prompt **Einfügen** wählen. Die Zeile muss bis zur Eingabetaste stehen bleiben. Danach unter **Zuletzt verwendet** nachsehen.
4. Über das Zahnrad **Größere Tippflächen** einschalten. Bei 580 dp Mindestbreite das Öffnen, Verschieben der Leiste und Wechseln der Sitzung mit sichtbarer Tastatur ausprobieren.
5. Die [Git-Auswahl, Variablen und Sicherung](antigem-befehle-und-ssh.md) prüfen. Beim ersten Import im Bestätigungsdialog **Abbrechen** wählen, damit der bisherige Stand erhalten bleibt.

### Build und Prüfungen

- APK aus `standalone-dev` bei `011badce` einschließlich des GitHub-Updates `a6cf078c`. Sprachpaket `57f31de`, Plugins `0eb0d6e` und X11 `991b430`. **87.569.189 Bytes**, SHA-256 `64bb76dc58df2ecc7cb6640406d1811725f74a998628599cc7ae9f814122230f`.
- Die Signatur passt zur installierten Dev-Beta 6 und zu X11 Dev. ZIP-Prüfsummen, 16-KiB-Ausrichtung, gemeinsame UID, X11-Loader, beide ARM64-Bridges mit `/api/git/quick-refs`, Menüklassen, Setup-Dateien und Sprachdateien wurden in der APK geprüft. Englisch und Deutsch enthalten jeweils alle 110 Schnellbefehls-Texte. Das deutsche Paket umfasst insgesamt 1.296 von 11.702 Texten.
- 85 gezielte Android-Unit-Tests bestanden, davon elf für Schnellbefehle und Sicherungen. 202 Go-Tests und zwei Changelog-Tests bestanden. Alle 20 Vorlagen ließen sich auflösen. Alle 15 Git-Vorlagen liefen mit einem isolierten Dateisystem-Remote. Der Test der IDE-Bridge übergab Namen aus einem Beispielprojekt an das kompilierte Android-Datenmodell.
- Das Einlesen, Prüfen und Gruppieren der Beispieldaten dauerte in der Ubuntu-JVM auf dem Testtelefon im Median rund 0,32 ms bei 20 und 2,34 ms bei 200 Befehlen. Jeweils 500 Durchläufe mit warmem Dateicache. Die Messung umfasst keine Anzeigezeit und keinen Kaltstart.
- **Noch offen** sind Installation und Bedienprobe auf dem S24 Ultra, einschließlich der Android-Dateiauswahl und der sichtbaren Reaktionszeit. Die aktive App und die laufende Ubuntu-Bridge blieben beim Build unverändert.

## Vorherige Beta 6 mit Git-Übersicht

**`AntiGem-Dev-2.0.9-beta.6-mit-X11.apk`** bleibt als frühere Ausgabe separat gesichert. Der Build verwendet `standalone-dev` bei `7175457e`, `toolchain-dev` bei `0eb0d6e`, `languages-dev` bei `cda7876` und `antigem-x11-dev` bei `991b430`. Die Erweiterungen ab Beta 4 stehen im [Dev-Änderungsprotokoll](../CHANGELOG_DEV.md).

1. Offene Dateien speichern und laufende Arbeiten im Ubuntu-Chroot beenden. Das Update kann die Terminalsitzung mit Codex schließen.
2. Die genannte APK im Android-Dateimanager öffnen und **Aktualisieren** wählen. Die Dev-App bleibt unter `ai.antidev`. Die installierte X11-Dev-App ist bytegleich mit der eingebetteten Version. Bei einem Installationsfehler die vorhandene App und ihre Daten behalten.
3. Zuerst AntiGem Dev starten und nach dem Start der zugehörigen Bridge die [Git-Übersicht](antigem-ide.md#git-übersicht) öffnen. Erst lokal prüfen und anschließend bei Bedarf die Serverabfrage bestätigen. Beim Wechsel zur regulären App kann diese die gemeinsame Ubuntu-Bridge erneut austauschen.

| Bereich | Ergebnis |
| --- | --- |
| Bridge | 201 Go-Tests bestanden. Ein Test mit echtem Git, einem lokalen Bare-Repository und simuliertem SSH prüfte die Verknüpfung zum Agenten. Nur der bestätigte Test-Push erhielt den verknüpften Socket. |
| Android | Vollständiger Debug-Build erfolgreich. Die inkrementelle Kotlin-Kompilierung dauerte 10 Minuten 16 Sekunden, der gezielte Testlauf 1 Minute 20 Sekunden und der anschließende APK-Schritt 7 Minuten 48 Sekunden. |
| Gezielte Tests | 72 von 72 bestanden, keine übersprungen. 28 für Android-Werkzeuge und Profile, 22 für IDE, Run und Schnellbefehle, 8 für die Git-Übersicht, 3 für Codex-Plugins, 3 für Agentenstatus, 6 für X11 und 2 für Chroot-Freigaben. Der lokale SDK-Katalog und beide Projektverzeichnisse waren eingebunden. |
| APK | `ai.antidev` · Version 2.0.9-beta.6 (167) · 83.086.524 Bytes · SHA-256 `fc69d080b697836d6bfb3691cf5e9495dac3ef4b41b2220f78b690d564738fe7`. Signatur und gemeinsame UID passen zur installierten Dev-Beta 4 und zu X11 Dev. ZIP-Prüfsummen, 16-KiB-Ausrichtung und X11-Loader geprüft. |
| Inhalte | Die entpackten ARM64-Bridges für Android und Ubuntu stimmen mit den neu gebauten Dateien überein. Beide enthalten Beta 6 und `/api/git/overview`. Die Git-Ansicht ist im DEX-Code enthalten. Keine UI-Test-Activity. Die sechs Setup-Dateien und die Sprachdateien stimmen mit den Quellen überein. |
| Projekte | Die Android-Datenklassen konnten die Offline-Antworten der neuen Bridge für App, Plugins, Sprachen und X11 einlesen. Geprüft wurden Dev-Branch, Standardbranch und Alias des privaten Spiegels. |
| Sprachen | Alle 60 neuen englischen und deutschen Texte sind enthalten. Das deutsche Paket umfasst 1.232 von 11.648 Texten. Keine veralteten Texte oder Warnungen bei der Prüfung dieses Pakets. |

**Noch offen** sind die manuelle Installation, die Bedienprobe der drei Tabs auf Android und ein Test mit einem echten SSH-Agenten über die aktualisierte App. Die laufende App und die installierte Ubuntu-Bridge blieben beim Build unverändert. Die Angaben zum Gesamttest unter Beta 5 beziehen sich auf den früheren Build.

## Früherer Stand mit Beta 5 und X11

Die frühere ARM64-Debug-APK mit der Kennung `ai.antidev` und Version **2.0.9-beta.5** (166) ist separat als `AntiGem-Dev-2.0.9-beta.5-mit-X11.apk` gesichert. Der Merge `48955951` von `standalone` bei `babd1bba` erfolgte erst um 15:06 Uhr Ortszeit. Ein früherer, unterbrochener Build hatte noch die Beta 4 (165) stehen lassen.

1. Vor dem Update die Arbeit in der laufenden Dev-App speichern. Android kann den Prozess beim Aktualisieren beenden. Die APK direkt über die auf diesem Telefon geprüfte Beta 4 mit gemeinsamer UID installieren. Eine Deinstallation oder Datenlöschung ist dafür nicht vorgesehen. Bei einer anderen Signatur oder einer früheren Einzel-APK ohne gemeinsame UID zuerst die Daten sichern und den Wechsel prüfen.
2. Das reguläre Paket `ai.antigem` und sein X11-Paket bleiben separat. Die installierte Dev-Begleit-App `ai.antidev.x11` stimmt bytegenau mit der eingebetteten App überein. Das zusätzliche `.deb` wird nur für das lokale Termux-System benötigt.
3. **Wichtig bei gemeinsamem Ubuntu.** Die beiden Haupt-Apps können im selben Chroot dieselbe ausführbare Datei `/usr/local/bin/agy_ide_bridge` und denselben laufenden Dienst verwenden. Bei abwechselndem Start kann sich deshalb der Funktionsumfang ändern, sogar bei gleicher Beta-Nummer. Für parallele Tests einen eigenen Ubuntu-Ordner benutzen. Den aktiven Chroot mit Codex während der Sitzung weiterlaufen lassen.
4. Unter **Settings → Language** bei Bedarf **Deutsch** wählen. Das Sprachpaket enthält 1.137 von 11.553 englischen Texten, darunter alle 285 neuen oder geänderten Dev-Texte. Übrige Texte erscheinen auf Englisch. Unter **Android-Entwicklung** die [Installationsskripte 1.2.7 importieren](antigem-build-tools.md#die-passenden-skripte-laden), bevor ARM64-Werkzeuge repariert werden. Ein App-Update allein verändert die vorhandenen SDK-Pakete nicht.
5. [IDE und Projektsuche](antigem-ide.md), [Schnellbefehle](antigem-befehle-und-ssh.md) sowie [Shell-Vorgaben](antigem-build-tools.md#path-und-android_home-dauerhaft-setzen) ausprobieren. Bei Codex verwendet die App für entfernte Plugins jetzt die vom Katalog gelieferte `remotePluginId`. Die [Installation von Test Android Apps](#wenn-der-codex-katalog-lädt-und-installieren-404-meldet) über den Codex-App-Server war erfolgreich. Ein echter Push zum GitHub-Konto steht noch aus.

| Geprüfter Bereich | Ergebnis für Beta 5 |
| --- | --- |
| Quellstand | App `standalone-dev` bei `c934be78`, Plugin `toolchain-dev` bei `0eb0d6e`, X11 `antigem-x11-dev` bei `991b430`, Sprachen `languages-dev` bei `717462f`. Reine Anleitungsänderungen sind nach dem Build möglich. |
| APK | SHA-256 `0e9ef82af87b0ab5e6ceb100ef496c3645753643d42e441b88efd258d7b4adbf`. Versionsangaben aus APK und Gradle-Metadaten stimmen überein. Signatur wie bei der installierten Dev-Beta 4. Beide APKs, gemeinsame UID, X11-Loader, Dateiinhalte, ZIP-Prüfsummen und 16-KiB-Ausrichtung geprüft. |
| IDE-Bridge | Android- und Linux-Bridge in der APK stimmen entpackt mit den neu erzeugten Go-Dateien überein. Beide enthalten Beta 5 und `/api/ide/find`. Der aktive Ubuntu-Dienst blieb unverändert. |
| Komponenten | Menüindex mit 474 Zeilen generiert. Alle sechs Setup-Dateien, Englisch und Deutsch stimmen bytegenau mit den Quellen überein. Keine UI-Test-Activity in der Dev-APK. |
| Gezielte Tests | **61 von 61 bestanden**. 28 für Android-Werkzeuge und Profile, 22 für IDE, Run und Schnellbefehle, 3 für Codex-Plugins, 6 für X11, 2 für Chroot-Freigaben. Beide Projekte und der gespeicherte SDK-Katalog waren eingebunden. |
| Weitere Tests | 193 Go-Tests der Bridge, 5 Prüfungen des Profilhelfers, 6 simulierte Chroot-Prüfungen und der Pakete-Test des Plugins bestanden. Deutsch bestand die Text- und Platzhalterprüfung ohne Warnung. |
| Gesamtlauf unter Ubuntu | 298 JUnit-Tests, 286 bestanden, 10 fehlgeschlagen und 2 übersprungen. Die neun Codex-Fälle scheitern in `resource()` an denselben fünf fehlenden Dateien wie bei Beta 4. Auch `babd1bba` enthält sie nicht. Für den zehnten Fehler lehnt `dash` das Array in `termux-api` ab. Beim separaten JUnit-Lauf mit `mksh` als `sh` im Testprozess bestanden alle fünf Tests der Klasse. Beide OpenCode-Fälle benötigen Beispieldaten. |

### Wenn der Codex-Katalog lädt und Installieren 404 meldet

Die Beobachtung betrifft **Einstellungen → Codex → Plugins**. Die Android-Entwicklungsskripte aus `antigem_plugins` haben einen eigenen Installationsweg.

- Am 13.12.2026 lieferte `plugin/list` aus dem Ubuntu-Chroot mit Codex 0.177.4 nach 45,7 Sekunden 21.371 entfernte Einträge. Jeder enthielt eine `remotePluginId`. Bei **Test Android Apps** unterschied sie sich vom Kurznamen `test-android-apps`. Die erste Listenabfrage mit einem 45-Sekunden-Limit lief in eine Zeitüberschreitung. Die erfolgreiche zweite Abfrage über den App-Server entspricht der RPC-Methode der App. Die App hat dafür ein Zeitlimit von 90 Sekunden.
- Beim Installieren aus dem entfernten Katalog übergibt der [Katalogadapter](../app/src/main/java/ai/antigem/data/agent/codex/CodexPluginCatalog.kt) die Server-ID im Feld `pluginName`. Lokale Marktplätze verwenden ihren Pfad und den Namen. Bei älteren Antworten ohne ID bleibt der Name als Rückfallwert. Entfernen und Aktivieren verwenden weiterhin die lokale Konfigurationskennung. Die [drei Tests](../app/src/test/java/ai/antigem/data/agent/codex/CodexPluginCatalogTest.kt) prüfen diese Auswahl.
- Im anschließenden Vergleich meldete `plugin/read` das Plugin sowohl mit dem Namen als auch mit der Server-ID als verfügbar. Beide Antworten hatten dieselbe Kennung. Der 404 im Screenshot kam von `plugin/install` mit dem Kurznamen. Der Lesevergleich allein bestätigt deshalb weder einen erfolgreichen Installationsauftrag noch die alleinige Ursache des Fehlers.
- **Echte Installation mit Zustimmung des Nutzers**. Ein frischer Abruf von `openai-curated-remote` meldete **Test Android Apps 0.1.2** zunächst als verfügbar und nicht installiert. Der lokale Codex-App-Server erhielt einmal `plugin/install` mit `remoteMarketplaceName` und der Server-ID als `pluginName`, genau wie im neuen App-Code. Die Antwort erforderte keine weitere Anmeldung. Die anschließende Abfrage mit `plugin/read` bestätigte dieselbe ID, `installed=true`, `enabled=true` und `localVersion=0.1.2`. Das Plugin blieb installiert. Es wurde für diesen Test kein Plugin-Werkzeug ausgeführt.
- Namensauflösung und HTTPS zu `chatgpt.com` funktionierten im Chroot. Für den erfolgreichen Installationsauftrag war keine Änderung an Technitium nötig. Das bestätigt den Weg über den Codex-App-Server. Eine Bedienprobe des Installationsknopfs in der vollständigen neuen Dev-App und andere Plugins sind davon getrennt.
- In der Dev-App die Plugin-Liste neu öffnen und unter **Installed** nachsehen. Für neu hinzugekommene Werkzeuge einen neuen Chat öffnen. Falls andere Installationen scheitern, Uhrzeit, HTTP-Status und den Namen des Plugins festhalten. Keine Cookies, Tokens oder vollständigen Protokolle veröffentlichen. Bei einer Namensauflösungsstörung zuerst die betroffene Domain im Technitium-Abfrageprotokoll prüfen.

**Weitere Möglichkeit für weniger RAM und CPU.** [CodexPluginsPage](../app/src/main/java/ai/antigem/ui/codex/CodexPluginsPage.kt) trennt die Listen bei der Anzeige erneut, sortiert geöffnete Kataloge und erzeugt bei der Suche kombinierte Kleinbuchstaben-Texte. Bei über 21.000 Einträgen lohnt ein eigener Vergleich mit einmal sortierten Listen je Katalog und einer Suche nur im sichtbaren Reiter. Dabei die tatsächlich belegte Speichermenge und die Verzögerung beim Tippen vergleichen. Diese separate Optimierung ist im geprüften APK-Stand noch offen.

### UI-Probe am Telefon

Die separate Vorschau verwendet die echten Dialoge mit Beispieldaten. Der erste Paketname `ai.antidev.preview` wurde vom virtuellen Bildschirm wegen der Vorsilbe als Teil der Haupt-App behandelt. Beim Test wechselte diese Vorschau auf das Hauptdisplay. Sie wurde gestoppt und entfernt. Die neue Testkennung `dev.kriz84.antigem.uipreview` ist unabhängig von beiden AntiGem-Paketen. Sie lässt sich über den virtuellen App-Starter öffnen und schließt die Activity bei einem Layout auf dem Hauptbildschirm.

Getestet auf dem virtuellen Display mit 1080 × 2340 Pixeln und 295 dpi, in Deutsch und Englisch, mit heller und dunkler Oberfläche.

| Bedienprobe | Beobachtung |
| --- | --- |
| Werkzeugübersicht | Die Gesamtansicht zeigt die Kategorien. Die NDK-Seite zeigt bei eingerichteter Basis nur NDKs. Die CMake-Seite trennt Ubuntu 4.2.3 von der SDK-Auswahl bis 4.1.2 und kennzeichnet den abweichenden 3.22.1-Eintrag. |
| Auswahl und Bestätigung | NDK 27 und 29 zusammen im Plan. Bei SDK 35 und 36 blieb die Auswahl beim Wechsel zur Build-Tools-Seite erhalten. Ohne die benötigten Build-Tools erschien ein Hinweis. Mit 35.0.0 standen alle drei Pakete im Plan. Für Java wurde separat JDK 25 gewählt. Keine Installation ausgeführt. |
| Fortschritt | Bei 35 Prozent waren nur die beiden ausgewählten NDK-Kennungen sichtbar. |
| Shell-Vorgaben | Die Wahl von JDK 21 löste JDK 17 ab. Die Prüfung zeigte SDK, JAVA_HOME, PATH, Platform-Tools und Zieldatei. Speichern war in der Vorschau deaktiviert. |
| IDE und Schnellbefehle | Der Blitz öffnete die Befehle. Einen Git-Befehl angeheftet, bearbeitet und auf das Beispiel zurückgesetzt. Eine Ordner-Variable `MAIL` angelegt, in eine eigene Vorlage eingefügt und in Run wiedergefunden. Der Test empfing eine einzelne vorbereitete Terminalzeile mit Beispielwert. Auch Apostroph und Dollarzeichen in einem Git-Kommentar blieben ein Argument. |

Während der Probe wurde das Testfenster einmal neu geöffnet. Gespeicherte Testvorlagen und die angeheftete Zeile blieben erhalten. Die Test-App hat keinen produktiven Terminalbefehl ausgeführt. Beide temporären Pakete wurden einschließlich ihrer Daten deinstalliert. Die virtuellen Displays wurden geschlossen. Es wurde kein Emulator verwendet. Die vollständige Dev-App ist separat zu testen, insbesondere gemeinsamer Ubuntu-Dienst, echter Git-Push, Desktopstart und APK-Update.

### Build auf dem Telefon

Für diesen Build wurden die [speichersparenden Einstellungen](antigem-ubuntu-arm64-build-tools.md#weniger-schreibzugriffe-und-ram-beim-bauen) verwendet. Gradle hat eine ältere Kotlin-Ausgabe von Beta 5 aus dem Build-Cache geladen. Erst nach Rückkehr zum unveränderten Dev-Quellstand wurde inkrementell kompiliert. Tests und Verpackung liefen in separaten Gradle-Prozessen. Der APK-Schritt dauerte 8 Minuten 40 Sekunden mit maximal 1.620 MiB Java-Heap. Beim letzten Messpunkt erfasste der Kernel für den Gradle-Prozess 1,95 GiB maximalen residenten Speicher und 653,5 MiB angeforderte Schreibvorgänge. Diese Werte erfassen weder alle Kindprozesse noch alle Build-Phasen.

Für einen Neubau mit X11 die [Anleitung zum APK-Paar](antigem-x11-tastatur.md#beide-apks-mit-einem-befehl-bauen) verwenden. Für die isolierte UI-Probe gibt es `-PantigemUiSmoke=true` mit der eigenen Kennung `dev.kriz84.antigem.uipreview` und den Testdaten aus `app/src/uiSmoke`. In einem separaten Buildordner ohne X11-Parameter bauen. Die Test-App ist nur für ein virtuelles Display gedacht und schließt sich auf dem Hauptbildschirm. Der Testkatalog verwendet ausschließlich Beispieldaten. Beide Varianten erzeugen standardmäßig denselben APK-Dateinamen.

## Frühere Prüfungen unter Beta 4

Die folgenden Messungen und Testzahlen beziehen sich auf die frühere Beta 4 mit Skripten 1.2.6. Sie ergänzen die Ergebnisse oben.



| Bereich | Ergebnis |
| --- | --- |
| Gezielte App-Tests | **45 von 45 bestanden**. 22 für die Android-Werkzeuge, 15 für IDE und Run, 2 für Chroot-Freigaben und 6 für X11. Beide echten App-Projekte und der lokal gespeicherte Google-Paketkatalog waren eingebunden. |
| Projektanalyse | Im vorhandenen Ubuntu fehlen für diesen Checkout `platforms;android-37.1` und `ndk;27.1.12297006`. Die alte globale NDK-Vorgabe wurde erkannt. Im getrennten Test-SDK waren alle angeforderten Versionen vorhanden. Für `termux-x11` erkannte die Analyse API 34 und die gemeinsame NDK-Version `29.0.14206865` in beiden Modulen. |
| Versionswahl | Das Plugin bestand die Tests für Paketpläne, Java-Auswahl, Migration, eigene Gradle-Werte, Abbruch und Wiederholung. Vier Gradle-Module erzeugten in einem Lauf vier ARM64-Bibliotheken mit NDK r27b und r28c. Dabei kamen CMake 3.22.1, CMake 3.31.6 und `ndk-build` zum Einsatz. Im zweiten SDK erzeugte r29 mit LLVM 21 ebenfalls eine ARM64-Testbibliothek sowie `libXlorie.so`. |
| Automatische Downloads | Im Testprojekt blieben automatische JDK-Downloads aus. Android 36 war nutzbar. Die absichtlich fehlende Plattform 35 stoppte den Build. Die Liste der registrierten SDK-Pakete samt Prüfsummen blieb gleich. |
| Editor und Bridge | **188 Go-Tests bestanden**, inklusive der Symbolsuche im echten Checkout. Das [IDE-Beispiel](antigem-ide.md) lieferte den Projektpfad mit Leerzeichen und die Warnung in `Demo.kt` bei Zeile 2, Spalte 9. |
| Einstellungen | Der generierte Suchindex umfasst 465 Zeilen. Beide neuen Dev-Aktionen erscheinen jeweils einmal unter `X11_DESKTOP`. Die sieben ergänzten Texte lassen die bestehenden Übersetzungskennungen unverändert. |
| Freigaben | Sechs Tests mit simulierten Mounts in Bash, dash und mksh bestanden. Es gab keinen echten Remount und keinen Stopp von Ubuntu. |
| X11 für XFCE und LXQt | [Tastaturdaten](antigem-x11-tastatur.md) von Ubuntu 24.04 und 26.04 inklusive des gesicherten Verzeichnislinks geprüft. Die vom App-Build kompilierte Klasse kopierte beim ursprünglichen Link alle 318 Einträge korrekt. Die Layouts für Deutschland, Österreich und die USA ließen sich aus allen Kopien kompilieren. 36 Y/Z-Vergleiche mit `libxkbcommon` bestanden. |
| X11-APK | `ai.antidev.x11` bei `991b430`. Host und Begleit-App teilen im Manifest `ai.antidev` als UID. Empfänger, Paket und Startverknüpfung zeigen auf die Dev-Variante. Beide APKs waren mit demselben lokalen Zertifikat signiert und hatten kein `testOnly`. Die Paketprüfung bestand sowohl mit als auch ohne optionales `.deb`. Beim Wechsel zur reinen Ubuntu-Variante blieb kein vorheriges Terminalpaket im APK zurück. Die Gegenproben mit der früheren einzelnen App und dem ersten X11-Build mit Testkennzeichen schlugen wie erwartet an. Alle drei LOAD-Segmente von `libXlorie.so` hatten 16 KiB Ausrichtung. |
| X11-Terminal | Die Linux-Bridge aus dem APK verarbeitete eine Kopie des `.deb` aus einem Test-Paketcache und eine lokale Kopie. Die Dateien, Skripte und Java-Namen blieben unverändert. Debian- und Pacman-Paket enthielten identische Nutzdaten. Es wurde kein Paket installiert. |
| X11-Loader | Zehn JVM-Proben mit dem öffentlichen Zertifikat der APK und nachgebildeten Android-APIs 24 und 35. Passender Signierer akzeptiert, fehlende App, fehlender Signierer, zwei Signierer und anderes Zertifikat abgewiesen. Die Assertions waren ausgeschaltet. |
| Wiederherstellung | Die ältere Sicherung mit zwei Repos und die erweiterte mit drei Repos und 18 Unterprojekten ließen sich ausschließlich über lokale Dateien wiederherstellen, auch in Verzeichnissen mit Leerzeichen. Eine absichtlich beschädigte Kopie des `xkbcomp`-Archivs wurde bei der Prüfung der SHA-256-Summen erkannt. |
| APK-Inhalt | Signatur v2, ZIP-Prüfsummen und `zipalign -c -P 16 4` bestanden. Alle sechs nativen Bibliotheken für `arm64-v8a` und `armeabi-v7a` hatten mindestens 16 KiB ELF-Segmentausrichtung. Beide eingebetteten Bridges enthalten die Routen für Projektdeklarationen und Umgebung. Die sechs Setup-Dateien stimmen mit dem Plugin überein. |

Die APK verwendet `targetSdk 28` aus dem vorhandenen Projekt. Ausrichtung und Signatur erlauben noch keine Aussage über das Laufzeitverhalten auf einem Gerät mit 16-KiB-Seiten. [Prüfung der fertigen APK](antigem-ubuntu-arm64-build-tools.md)

### Bekannte Testfehler aus Beta 4

Bei `:app:testDebugUnitTest` ohne Filter wurden **273 Tests** erfasst. **261 bestanden, 10 scheiterten, 2 wurden übersprungen.** Die 45 gezielten Tests sind enthalten und bestanden auch in diesem Lauf. Der Vergleich mit den 263 Tests der vorherigen Sicherung ergab dieselben zehn fehlgeschlagenen Testmethoden.

- Neun Fälle aus [CodexTranscriptTest](../app/src/test/java/ai/antigem/data/agent/codex/CodexTranscriptTest.kt#L22) scheitern am Einlesen der Testdaten. Die fünf Dateien `live_model_switch.jsonl`, `history_turns.json`, `history_meta.json`, `live_review.jsonl` und `midturn.json` fehlen unter `app/src/test/resources/codex/` bereits in der Basis `464aa0b8`. Keine privaten Chats als Ersatz verwenden.
- [OpenCodeTranscriptTest](../app/src/test/java/ai/antigem/data/agent/opencode/OpenCodeTranscriptTest.kt) überspringt zwei Fälle ohne die zugehörigen Aufzeichnungen.
- [TermuxRelocationTest.generatedScriptsAreValidShell](../app/src/test/java/ai/antigem/data/local/TermuxRelocationTest.kt#L93) prüft auch den Bash-Starter `termux-api` mit `sh -n`. Ubuntu verwendet hier `dash`. Das lehnt das Bash-Array `EXTRA_ARGS=()` ab. Beim Wiederholungslauf mit `mksh` als `sh` ausschließlich im Testprozess bestanden alle fünf Tests aus `TermuxRelocationTest`. Alle fünf generierten Dateien bestanden `bash -n` und `mksh -n`. Die System-Shell blieb unverändert.

Der HTML-Bericht unter `app/build/reports/tests/testDebugUnitTest/index.html` gehört jeweils zum letzten Testlauf. Ein gefilterter Lauf überschreibt den Bericht der vollständigen Suite.

## Auf einem Linux-Laptop nachbauen

Diese Anleitung baut die **einzelne Debug-App ohne X11-Kopplung**. Für den Desktop stattdessen den [gemeinsamen Build](antigem-x11-tastatur.md#beide-apks-mit-einem-befehl-bauen) ausführen. Beide Varianten schreiben an denselben Ausgabepfad. Aus dem AntiGem-Ordner arbeiten. App und Plugin müssen nebeneinander liegen. Die [Offline-Wiederherstellung](antigem-sichern.md) bringt auch die beiden Termux-Unterprojekte mit. Nur wenn sie in einem gewöhnlichen Git-Checkout fehlen, `git submodule update --init --depth 1 termux-am termux-terminal-emulator` ausführen. Für einen frischen Build können der Gradle-Wrapper, Go-Module und Projektabhängigkeiten Netz benötigen.

Für einen **x86-64-Linux-Laptop** JDK 21, Go 1.26.12 gemäß den beiden `go.mod`-Dateien, ein passendes Android SDK und `ANDROID_HOME` vorbereiten. Benötigt werden die Plattformen 36, 37.0 und 37.1, Build-Tools 36.0.0 und NDK 27.1.12297006. Die ARM64-Anpassungen aus Ubuntu auf dem Telefon bleiben auf dem Telefon. Unter **Ubuntu ARM64** zusätzlich das [Howto für aapt2 und zipalign](antigem-ubuntu-arm64-build-tools.md) verwenden und den dortigen Schritt 4 ausführen.

```bash
git status -sb
git -C ../antigem_plugins status -sb
git submodule status
java -version
go version
printf 'SDK=%s\n' "${ANDROID_HOME:?ANDROID_HOME fehlt}"
export ANTIGEM_TEST_PROJECT="$PWD"
if [ -d ../termux-x11 ]; then export ANTIGEM_TEST_X11_PROJECT="$(realpath ../termux-x11)"; fi
```

Für den optionalen Katalogtest `ANTIGEM_TEST_REPOSITORY_XML` auf den absoluten Pfad einer lokalen Kopie von [repository2-4.xml](https://dl.google.com/android/repository/repository2-4.xml) setzen. Fehlt eine der drei Variablen, kehrt der zugehörige Integrationstest ohne Prüfung der externen Daten zurück.

```bash
./gradlew --no-daemon --max-workers=1 \
    -Pandroid.builder.sdkDownload=false -Dorg.gradle.java.installations.auto-download=false \
    "-PandroidDevScriptsDir=$(realpath ../antigem_plugins/android-dev/skills/android-dev/scripts)" \
    :app:testDebugUnitTest \
    --tests 'ai.antigem.data.agent.codex.CodexPluginCatalogTest' \
    --tests 'ai.antigem.data.androiddev.*' \
    --tests 'ai.antigem.data.ide.*' \
    --tests 'ai.antigem.data.x11.*' \
    --tests 'ai.antigem.data.local.chroot.ChrootShareTest' \
    :app:assembleDebug
```

Das ist der Aufruf für den Linux-Laptop. Der tatsächliche Test lief auf ARM64 mit einem eigenen `GRADLE_USER_HOME`, einem Worker, Kotlin im Gradle-Prozess, ausgeschalteter Dateisystemüberwachung und dem separaten `aapt2`. Für Beta 5 lief die JVM ohne dateigestützten Heap. Die Anpassungen für das Telefon gelten nur für den separaten Testordner. `/dev/shm` blieb bei 256 MiB.

Die folgenden Prüfungen laufen unabhängig von der Oberfläche. Den Go-Test in einer separaten Arbeitskopie mit einem eigenen Testbenutzerverzeichnis ausführen. Für die Chroot-Tests muss `mksh` im Suchpfad liegen oder über `MKSH` angegeben sein, damit diese Shell mitgeprüft wird.

```bash
python3 scripts/tests/test_build_profile.py -v
python3 scripts/tests/test_chroot_shares.py -v
bash ../antigem_plugins/android-dev/tests/test-packages.sh
( cd agy_ide_bridge && go test -p 1 -count=1 -timeout 120s ./... )
```

Weitere Prüfungen für ein vorbereitetes Test-SDK stehen im [Howto zur Werkzeugauswahl](antigem-build-tools.md#nachvollziehbare-prüfungen).

## Was mit der vollständigen App noch zu prüfen ist

Die folgenden Schritte sind eine Checkliste für eine separate Testinstallation. Das aktive Ubuntu mit der laufenden Codex-Sitzung dafür nicht anhalten.

1. **Settings → Android Development → Build environment** öffnen. Laufzeit, `ANDROID_HOME`, `PATH` und die erkannten Programme mit einem neu geöffneten Terminal im selben System vergleichen. Nach `NDK` und `PATH` in den Einstellungen suchen.
2. **Choose tool versions** mit und ohne Verbindung prüfen. Zwei SDK-Plattformen und zwei NDKs auswählen, den Plan öffnen und abbrechen. Bis dahin darf kein SDK-Paket installiert sein. Auf einem kleinen Display und mit TalkBack die Schaltflächen prüfen.
3. Nur in einer isolierten Testumgebung die [Entwicklungsskripte importieren](antigem-build-tools.md#die-passenden-skripte-laden), Installation und Wiederholung testen. Vor der Bestätigung Zielsystem, Paket-IDs, Speicher und Lizenzen prüfen. Ein Zielwechsel muss die alte Auswahl entwerten.
4. Das [IDE-Beispiel](antigem-ide.md) im Editor und auf der Run-Seite ausprobieren. Einen Treffer aus einem anderen Tab und aus dem Projektindex öffnen, zu einer Warnung springen und ungespeicherte Änderungen prüfen. Die Profile zusätzlich auf Telefon und verbundenem PC vergleichen.
5. [Eigene Chroot-Freigaben](antigem-chroot-mounts.md) mit einem entbehrlichen Testordner kontrollieren. `/sdcard` bleibt standardmäßig schreibgeschützt. Den bestehenden Ubuntu-Desktop der Beta erhalten.
6. **X11 am Gerät testen.** In einem eigenen Test-Ubuntu die [Dev-Begleit-App und beide Desktop-Sitzungen](antigem-x11-tastatur.md#gerätetest-steht-aus) prüfen. Erst nach den Gerätetests die späteren Erweiterungen wie Wine angehen.
