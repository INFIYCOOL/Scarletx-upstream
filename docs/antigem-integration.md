# AntiGem und Termux IDE Wine – Stand für die weitere Entwicklung

Stand 18.12.2026. **AntiGem hat bereits eine IDE.** Entwicklung auf `standalone-dev`, Freigabe auf `standalone`. Die bisherige Canary-Arbeit einschließlich der [Gast-IDE](antigem-container-und-pakete.md#die-ide-mit-einem-gast-verbinden) ist in beiden App-Zweigen enthalten. Die Nachbarprojekte behalten ihre eigenen Entwicklungszweige.

- [Canary auf 2.0.9 Final und die v3-Alpha](antigem-2.0.9-und-v3.md) mit Branch-Vergleich, Hinweisen zur gemeinsamen Ubuntu-Installation und Kandidaten für spätere Übernahmen.
- [Arbeitsstand sichern](antigem-sichern.md) und die Entwicklung nach einer Unterbrechung fortsetzen.
- [Dev-Änderungsprotokoll](../CHANGELOG_DEV.md) ab Beta 4. Für jede Änderung einen kurzen englischen Eintrag unter der passenden Version in [changelog_dev.json](../scripts/changelog_dev.json) ergänzen. Mit `python3 scripts/changelog_dev.py` aus der vollständigen Historie erzeugen und beide Dateien zusammen einchecken. `CHANGELOG.md` und `scripts/changelog_history.py` bleiben beim Originalprojekt. Die getesteten APKs stehen im Teststand.
- [Debug-APK und Teststand](antigem-teststand.md) mit Anleitung für den Laptop, bekannten Testfehlern und Checkliste für das Telefon.
- [Gitea Actions](antigem-gitea.md) für ARM64, Debug und Release, Paketnamen und Signaturschlüssel.
- [IDE ausprobieren](antigem-ide.md) mit einem Projektprofil, einer künstlichen Warnung und einer Suche nach Funktionen.
- [Umgebungen und Android-Versionen](antigem-build-tools.md) mit PATH, Projektanforderungen, Mehrfachauswahl und Lizenzprüfung.
- [Ubuntu ARM64 und aapt2](antigem-ubuntu-arm64-build-tools.md) mit den Gründen für das separate Werkzeug und einem reproduzierbaren Test.
- [Freigaben und Mounts](antigem-chroot-mounts.md) mit der Korrektur für mksh sowie der Unterscheidung zwischen gesichertem Eintrag und aktivem Mount.
- [Droidspaces als weitere Linux-Umgebung](antigem-droidspaces.md) mit eigener ARM64-Engine, Ubuntu-Installer, schreibbarer Freigabe von `~/projects`, Gerätediagnose und dem [Plan für Ubuntu, IDE und Builds](antigem-droidspaces-plan.md). Referenz ist `../Droidspaces-OSS` auf `dev` mit Version 7.6.0.
- [Weitere Container und Pakete](antigem-container-und-pakete.md) erklärt die beiden Kataloge, eigene Quellen, die Auswahl des Gasts und die Paketverwaltung für Chroot und Droidspaces.
- [Im Sitzungsmenü das Ubuntu wählen](antigem-container-und-pakete.md#ein-fenster-im-anderen-ubuntu-öffnen) und [prüfen, wo Codex läuft](antigem-container-und-pakete.md#wo-arbeitet-codex).
- [Die lokale Ubuntu-Installation auswählen und den Gast-Workspace verwalten](antigem-container-und-pakete.md#use-this-und-manage-workspace-verstehen).
- [Tastaturkorrektur und Termux:X11 Dev](antigem-x11-tastatur.md) für XFCE und LXQt, gemeinsamer Build und Gerätetest.
- [Schnellbefehle und Variablen](antigem-befehle-und-ssh.md) über den Blitz neben dem Sitzungsnamen. Terminal, Run und IDE teilen Kategorien, Favoriten und Sicherungen. Der SSH-Schlüsselgenerator und Wine sind zurückgestellt.

| Arbeitskopie | Untersuchte Basis | Rolle |
| --- | --- | --- |
| `antigem` | `standalone-dev` und `standalone` auf Basis von 2.0.9 Final bei `a2d1a86a` | Zielprojekt |
| `../antigem_plugins` | `toolchain-dev` bei `d74a78a` | Setup-Skripte, Befehle und Anleitungen für die Android-Entwicklung |
| `../antigem_languages` | `antigem-canary` bei `4ea6d63` | Eigenes Englisch und deutsche Teilübersetzung |
| `../termux-x11` | `antigem-x11-dev` bei `991b430` | Separate X11-App für `ai.antidev`, nativer X-Server und optionaler Terminalbefehl |
| `../termux-ide-wine` | `master-x11-submodule-tmp` bei `bb525314` | IDE, Wine, Desktop und Files als Referenz. Die lokalen Notizen stehen in `docs/antigem-portierung.md` dieses Nachbarprojekts. |

## Einstieg auf dem Telefon

Auf dem Bild `Hauptmenü_Chat.jpg` steht noch „Select Project“. Den Projektordner auswählen und über **`<>` zwischen dem Symbol für einen neuen Chat und dem Terminal** den Editor öffnen. Der runde Play-Button rechts neben dem Ordner öffnet die eigenständige Run-Seite. Der Play-Button innerhalb der IDE dient der aktiven Datei oder dem gewählten Profil. [Screenshot des Editors](readme/screens/code_editor.webp) · [Anleitung zur IDE](../user_docs/04-projects-and-ide.md).

Die zwei weiteren Screenshots der AntiGem Beta zeigen den [Projektwähler](../app/src/main/java/ai/antigem/ui/ide/ProjectSidebar.kt#L109) mit `termux-ide-wine`. „Explorer“ listet dessen Dateien, „Git“ zeigt `master-x11-submodule-tmp` und die unversionierte Datei `docs/antigem-portierung.md`. **Das gewählte Projekt bestimmt den angezeigten Branch.** Für diese Analyse im Projektwähler `antigem` auswählen und im Explorer `docs/antigem-integration.md` öffnen. Erst [das Antippen einer Datei](../app/src/main/java/ai/antigem/ui/ide/IdeScreen.kt#L411) füllt die leere Editoransicht. Ein Git-Branchwechsel im ersten Projekt ist dafür unnötig.

| Im Bild | Bedeutung im Code |
| --- | --- |
| Editor, Terminal, Browser, Notizen, Ordner, Play | [ChatScreen](../app/src/main/java/ai/antigem/ui/chat/ChatScreen.kt#L2465) ordnet die Aktionen den Symbolen zu. [MainActivity](../app/src/main/java/ai/antigem/MainActivity.kt#L595) wechselt die sichtbare Compose-Seite. Die [Seitenübersicht](../app/src/main/java/ai/antigem/ui/components/PageOverview.kt#L274) kennt dieselben Ziele. |
| „Ubuntu chroot · Partial“ | [SettingsDialog](../app/src/main/java/ai/antigem/ui/settings/SettingsDialog.kt#L1289) fasst Bridge und Hub zusammen. Auf dem Bild ist die Bridge auf 1336 grün und der AGY-Hub auf 1337 rot. Codex und OpenCode werden separat als bereit angezeigt. „Partial“ bewertet hier die Verbindungen und sagt nichts über den SDK-Status aus. |
| Ubuntu 24.04 und 26.04 | Beide sind eingetragen. 26.04 ist im Bild ausgewählt und läuft. Die Sitzung wurde als Ubuntu 26.04.1 LTS auf AArch64 bestätigt. |
| „Shared folders“ und „Mounts“ | Gespeicherte Freigaben und tatsächlich eingebundene Pfade sind zwei verschiedene Zustände. [Fehlerbericht mit isolierter Reproduktion](antigem-chroot-mounts.md). |
| „When AntiGem exits → Keep running“ | Bridge und Agenten dürfen nach dem Schließen weiterlaufen. Die aktive Codex-Sitzung hängt an dieser Umgebung. Ein kompletter Chroot-Stopp würde sie unterbrechen. |

## Was wo läuft

AntiGem nutzt Termux-Bibliotheken und Pakete in einer eigenen Android-Anwendung. [AntiGemApplication](../app/src/main/java/ai/antigem/AntiGemApplication.kt#L132) initialisiert die Chroot-Verwaltung. Die von Kotlin und Jetpack Compose angezeigte Seite und die Umgebung, in der ein Prozess läuft, werden unabhängig gewählt.

```text
Chat ────────► Bridge im aktiven System ──► Codex app-server / OpenCode / weitere Agenten
Editor ──────► IdeApiClient ──────────────► Bridge ──► Projektdateien und Projektbaum
Dateimanager ► FileExplorerApi ───────────► Bridge ──► Dateisystem und Archive
IDE-Run ──┐
Run-Seite ┴──► RunManager ──► LocalPtySession ───────► Shell im Zielsystem
X11 Desktop ─► X11DesktopManager ──► X-Server auf Android + Desktopsitzung in Linux
```

- **AntiGem lokal.** [LocalEnvironmentManager](../app/src/main/java/ai/antigem/data/local/LocalEnvironmentManager.kt#L197) verwaltet unter anderem `files/home` und `files/usr`. [TermuxRelocation](../app/src/main/java/ai/antigem/data/local/TermuxRelocation.kt#L12) passt Paketpfade an. Die Paket-ID muss beim heutigen Verfahren dieselbe Byte-Länge wie `com.termux` haben. Die ARM64-Debug-App nutzt `ai.antidev`, die reguläre App `ai.antigem` ([Gradle](../app/build.gradle.kts#L1148)).
- **Ubuntu-Chroot.** [LocalServerManager](../app/src/main/java/ai/antigem/data/local/LocalServerManager.kt#L496) startet oder übernimmt die Linux-Bridge. [ChrootManager](../app/src/main/java/ai/antigem/data/local/chroot/ChrootManager.kt#L763) und [chrootctl.sh](../app/src/main/assets/chroot/chrootctl.sh#L717) führen Terminalbefehle im ausgewählten Ubuntu als Benutzer aus. Android-Dateipfade und Ubuntu-Dateipfade können sich auf verschiedene Objekte beziehen. Die [Chroot-Anleitung](chroot.md) beschreibt Benutzer, Mounts und das Verhalten beim Wechsel.
- **Server und PC.** [AuthPreferences](../app/src/main/java/ai/antigem/data/preferences/AuthPreferences.kt#L274) unterscheidet `currentRemoteMode` für die entfernte Bridge und `remoteShell` für den Shell-Zugang. Ein verbundener PC kann Dateizugriff erlauben und Shell-Befehle ablehnen. Der [Run-Bildschirm](../app/src/main/java/ai/antigem/ui/run/RunScreen.kt#L147) berücksichtigt diesen Fall. Ein neuer Startweg sollte dabei keine Befehle still auf dem Telefon ausführen.
- **Bridge.** Der Go-Server führt die [Projekt- und Dateirouten](../agy_ide_bridge/main.go#L595) zusammen. [Codex](../agy_ide_bridge/pkg/codex/manager.go#L281) startet mit der Prozessumgebung der Bridge und kann sie ergänzen. Ein späteres `export` in einem einzelnen Terminal ändert die Umgebung bereits laufender Prozesse nicht.

## IDE im Vergleich

| Bereich | Stand auf `standalone-dev` | Mögliche weitere Ergänzung aus dem ersten Projekt |
| --- | --- | --- |
| Editor und Projekt | Sora 0.23.6, Tabs, Projektbaum, Suche, Speichern, Git, Diffs und Vorschau. Die [Symbolsuche](antigem-ide.md) bezieht auf Wunsch weitere Projektdateien ein. | Referenzen, Umbenennen und typgestützte Navigation |
| Sprachunterstützung | [CodeEditorView](../app/src/main/java/ai/antigem/ui/ide/CodeEditorView.kt) bietet optionale Vorschläge aus Deklarationen und Schlüsselwörtern. Die bisherige Syntaxanzeige für Kotlin, C++ und andere Sprachen bleibt erhalten. | Java-Modell und Klassenindex, XML-Werkzeuge, clangd für C/C++ |
| Start und Build | Einzeldateien, gemeinsame Projektprofile, Terminalausgabe, [Vorlagen](../app/src/main/java/ai/antigem/data/run/RunTemplates.kt), statische Gradle-Analyse und Sprung zu erkannten Fehlerstellen | Dynamisches Gradle-Modell, Build-Varianten und Korrekturvorschläge |
| Debugger und Layouts | Befehle und Editoransichten. In den untersuchten IDE-Pfaden fehlt eine vergleichbare integrierte Bedienung. | Haltepunkte, Schrittsteuerung über JDI/GDB, XML-Designer und Ressourcen-Vorschau |
| Grafische Linux-Projekte | X11-Desktop und Terminal | Vorlagen und dedizierte Start- und Stoppsteuerung je Projekt |

### Projektprofile in IDE und Run

Auf der Ausgangsbasis las die IDE Profile nur über Android-Dateipfade, obwohl der Editor selbst Ubuntu-Dateien über die Bridge öffnen konnte. Die beiden Startwege behandelten Argumente und Umgebungsvariablen unterschiedlich. Auf `standalone-dev` gelten nun folgende Regeln.

1. [RunConfigManager](../app/src/main/java/ai/antigem/data/ide/RunConfigManager.kt) nutzt im Chroot und auf einem PC die aktive Bridge. Lokale Dateien und `.antigem/global-run.json` im AntiGem-Home bleiben lokal. [RunTemplates](../app/src/main/java/ai/antigem/data/run/RunTemplates.kt) sucht `adev` im Chroot unter `/usr/local/bin`.
2. [RunProfileStore](../app/src/main/java/ai/antigem/data/ide/RunProfiles.kt) verwendet `.antigem/run.json`. Nur bei bestätigtem Fehlen liest er `.ide/launch.json`. Beim Öffnen oder Speichern eines gültigen alten Profils entsteht eine Kopie am neuen Ort. Die alte Datei bleibt erhalten. Bei ungültigem JSON kann man die Originaldatei zur Reparatur öffnen. Bei einem Verbindungsfehler entsteht kein leeres Profil.
3. Der Speichervorgang vergleicht Laufzeit, Quelle und Inhalt. Die neue Bridge erkennt fehlende Dateien und schützt eine Neuanlage mit exklusivem Öffnen. Fremde Felder bleiben bei Edits unter gleichem Profilnamen erhalten. Beide Dialoge melden fehlgeschlagene Schreibvorgänge.
4. [RunCommand](../app/src/main/java/ai/antigem/data/ide/RunCommand.kt) löst Projekt, aktive Datei, `cwd`, `args` und `env` in beiden Ansichten auf. Dateiabhängige Profile brauchen die IDE. Der Terminaltitel enthält keine zusätzlichen `env`-Werte. Ein Projektbefehl selbst ist weiterhin ausführbarer Shell-Code. Nur vertrauenswürdige Befehle starten.

[Profiltests](../app/src/test/java/ai/antigem/data/ide/RunProfilesTest.kt) prüfen Dateifehler, Wechsel der Laufzeit und Shell-Argumente mit Leerzeichen und Anführungszeichen. Die [Bridge-Tests](../agy_ide_bridge/pkg/handlers/ide_tree_read_test.go) prüfen HTTP-Fehler und Schreibkonflikte. Auf dem Telefon zusätzlich in beiden Ansichten öffnen, ändern, erneut öffnen und das Profil mit einem ungefährlichen Befehl ausführen.

### Was sich übernehmen lässt

Im Quellprojekt liegen die Klassen unter `termux-ui/src/main/java/com/termux/ui/`. Der Einstieg ist `activity/IdeActivity.java`. Die gemeinsame Navigation über `UiNavigation` und den Host `LocalGamesHost` würde in AntiGem die vorhandene App-Navigation verdoppeln. Für die spätere Umsetzung bieten sich einzelne Funktionen an.

| Quellbaustein | Zu klärende Anpassung an AntiGem |
| --- | --- |
| `ide/IdeWorkspace`, `IdeToolchain` | Der erste Fork erwartet ein privates Verzeichnis und Termux-Konstanten. In AntiGem Projekt über die Bridge auswählen und Tools in der zugehörigen Laufzeit suchen. |
| `IdeCodeEditor`, `IdeProjectIndex`, `IdeClangdSession` | Der erste Fork kompiliert eine eigene Sora-Revision `0.23.4-ce8de8e-SNAPSHOT`. AntiGem [bindet 0.23.6 ein](../app/build.gradle.kts#L345). Vor einer Übernahme die Editor-APIs vergleichen und nur eine Sora-Version einbinden. |
| `IdeToolingRuntime`, `IdeToolingRpc` | Einige Werkzeuge laufen in einem separaten JVM-Prozess über JSON-RPC, andere als Android-Plugins. Eine JVM im Chroot sieht andere Pfade als ein Android-ClassLoader. Die Grenzen sind im ersten Projekt in `docs/development/ide-plugins.md` beschrieben. |
| `IdeBuildService`, `IdeJobStore`, `IdeSupervisor` | Nutzerbefehle, Hintergrundjobs und deren Abbruch mit AntiGems vorhandenen Run-Sitzungen abstimmen. Nur die Prozesse des jeweiligen Jobs beenden. |
| `IdeJdiBackend`, `IdeGdbBackend`, `IdeLayoutDesigner` | Erst nach verlässlichem Projektmodell und korrekter Zuordnung von Quellpfaden anschließen. Für JDI und GDB getrennte Funktionstests vorsehen. |

## Files, Desktop und Wine

**Files.** Der vorhandene [Dateimanager](../app/src/main/java/ai/antigem/ui/files/FileExplorer.kt) bietet bereits Operationen für Ordner, Dateien, Rechte, Archive, Suche und Transfers. [FileExplorerApi](../app/src/main/java/ai/antigem/data/files/FileExplorerApi.kt#L165) verwendet die aktive Bridge. [AntiGemDocumentsProvider](../app/src/main/java/ai/antigem/data/files/AntiGemDocumentsProvider.kt#L61) kennt getrennte Wurzeln für das lokale Home und Ubuntu. Das ist ein Vorbild für die IDE. Aus dem ersten Fork wären später gezielte Verknüpfungen zu importierten EXE-Dateien, Laufwerken und Projekten nützlich. Ein zweiter vollständiger Dateimanager hätte derzeit wenig Nutzen.

**Desktop.** [X11DesktopManager](../app/src/main/java/ai/antigem/data/x11/X11DesktopManager.kt#L98) bietet XFCE und LXQt. Beide Sitzungsprogramme wurden in diesem Ubuntu gefunden. Die [Korrektur für den XKB-Verzeichnislink](antigem-x11-tastatur.md) ist im Dev-Zweig getestet. Ein grafischer Start mit der passenden Dev-Begleit-App steht aus. Im [Chroot-Startweg](../app/src/main/java/ai/antigem/data/x11/X11DesktopManager.kt#L515) bleibt der X-Server auf Android. AntiGem bindet den Socket-Ordner in `/tmp/.X11-unix` ein und startet die Linux-Sitzung als Benutzer mit `DISPLAY=:0`. Der erste Fork nutzt dagegen eine eingebettete `X11SessionView` für Desktop, Wine und grafische IDE-Projekte. Für weitere Desktops zunächst Sitzungsprogramm, Fensterverwaltung und Grafikvoraussetzungen einzeln prüfen. Eine Karte für Hyprland, Plasma oder GNOME im ersten Fork belegt keine funktionierende Sitzung in diesem Ubuntu.

**Wine.** Im untersuchten AntiGem-Stand fehlt eine vergleichbare Verwaltung für EXE-Importe, Profile, getrennte C-Laufwerke und Laufzeitkomponenten. Im ersten Fork führen `LocalGamesActivity`, `LaunchTasks`, `LocalGameOrchestratorService` und `GameSessionActivity` durch den Start. `GameStoragePaths` verwaltet App-Daten unter `files/front`, darunter `wine`, `prefixes` und `launches`. Der Paketindex unterscheidet unter anderem Native-glibc- und RootFS-Komponenten. Ein bereits installiertes Ubuntu-Chroot ist nicht automatisch ein kompatibles Wine-RootFS. Vor einer Umsetzung sind die Architektur der EXE, der Übersetzer, die Wine-Version, die Anzeige und die Trennung von Agenten- und Wine-Prozessen zu klären.

**Zwei wichtige Unterschiede zum ersten Fork**

- Dessen `TermuxLocalGamesHostFactory` übergibt Skripte und Spezifikationen an einen Termux-Dienst mit Runner- und Sitzungsparametern. AntiGems gleichnamiger [TermuxService](../app/src/main/java/ai/antigem/app/TermuxService.kt) leitet an [AntiGemService](../app/src/main/java/ai/antigem/data/service/AntiGemService.kt#L157) weiter. Dessen Startlogik übernimmt Vordergrunddienst, Wake-Lock und Stopp. Für Wine- und Desktopaufträge braucht es eine bewusste Zuordnung zu den Startwegen von AntiGem.
- Der gemeldete Rückkehrfehler des ersten Forks betrifft dessen Wechsel zwischen `TERMINAL` und `GAMES`. In AntiGem ist die IDE bereits eine Compose-Seite. Den einmaligen Seitenwechsel unabhängig von der Wahl der Laufzeit und einem Neustart halten. Die Ursache des alten Rückkehrfehlers bleibt offen.

## Umgebungsübersicht und Versionsauswahl

Im Menü [Pakete und Werkzeuge](antigem-container-und-pakete.md#pakete-und-werkzeuge) bestimmt die Auswahl das Installationsziel unabhängig vom Workspace. Die [Anleitung zur Versionswahl](antigem-build-tools.md) beschreibt den Weg über **Settings → Packages and tools → Ziel → Build tools**. Unter **Build environment** erscheinen bekannte Laufzeiten, die exportierten Namen, ausgewählte Werte, die Reihenfolge im `PATH` sowie SDK- und Projektangaben. Die Shell, `adev` und die bereits laufende Bridge können verschiedene Werte besitzen. Inaktive Chroots werden bei der Bestandsabfrage nicht gemountet. Für die Chroot-Abfrage als Benutzer gibt es [`exec-running`](../app/src/main/assets/chroot/chrootctl.sh). Der Bereich **Mounts** vergleicht konfigurierte und tatsächliche Ziele.

**Choose tool versions** führt die installierten Paket-IDs mit den statisch erkannten Anforderungen der Module und einem auf Wunsch geladenen Katalog zusammen. Die [Projektanalyse](../app/src/main/java/ai/antigem/data/androiddev/AndroidProjectInspector.kt) wertet keine Gradle-Befehle aus. Dynamische Angaben können offen bleiben. Für die Installation ist eine konkrete Auswahl samt Prüfung von Ziel und Lizenzen nötig. Das Setup-Plugin bietet einen getrennten Migrationsschritt für die globale NDK-Überschreibung an.

Die [Settings-Suche](../app/src/main/java/ai/antigem/ui/settings/search/SettingsSearchApi.kt) liest die Markierungen an den statischen Einstellungen. Die englischen Originaltexte stehen in [en.json](../app/src/main/assets/i18n/en.json). Neue Zeilen nach [AGENTS.md](../AGENTS.md) markieren. Dynamische Paketnamen und Benutzerwerte gehören nicht in den Suchindex.

### Tatsächlich überprüfter Werkzeugstand

Die folgenden drei Variablen lieferten in der untersuchten Codex-Shell und über `adev` dieselben Ergebnisse. Das ist eine Momentaufnahme im aktiven Ubuntu, keine Aussage über andere Terminal-Tabs, die zweite Ubuntu-Installation oder entfernte Rechner.

| Variable | Wert |
| --- | --- |
| `ANDROID_HOME` | `/opt/antigem/android-sdk` |
| `ANDROID_SDK_ROOT` | `/opt/antigem/android-sdk` |
| `JAVA_HOME` | `/usr/lib/jvm/java-21-openjdk-arm64` |

`../antigem_plugins/android-dev/skills/android-dev/scripts/android-setup.sh` unterscheidet das Termux-Setup mit PRoot und die direkte Installation in Ubuntu. Das Skript richtet dort die Android-Umgebung über `/etc/profile.d/antigem-android.sh` ein. `adev-chroot` setzt zusätzlich Java-, SDK- und Werkzeugpfade für einen Befehl.

| Voraussetzung | Projekt und Befund |
| --- | --- |
| Java | JDK 21 ist vorhanden. |
| Android SDK | [app/build.gradle.kts](../app/build.gradle.kts#L160) setzt 37 mit Minor 1. Vorhanden sind `android-36` und `android-37.0`, Build-Tools 36.0.0. Der abgefragte Katalog bietet die lokal fehlende Plattform 37.1 an. |
| NDK | Der [Versionskatalog](../gradle/libs.versions.toml#L3) verlangt 27.1.12297006. Diese Version ist abrufbar. Das globale Gradle-Skript setzt standardmäßig die installierte 28.2.13676358 durch. Im isolierten SDK bauten r27b und r28c mit getrennten Host-Compilern und dem ARM64-Python von Ubuntu jeweils `libtermux.so`. Den Wechsel r27b → r28c → r27b bestätigten die kompilierten NDK-Header und Compilerpfade. |
| Gradle und Go | Der [Wrapper](../gradle/wrapper/gradle-wrapper.properties) nennt 9.6.1. [Bridge](../agy_ide_bridge/go.mod#L3) und [netcap](../netcap/go.mod#L3) deklarieren Go 1.26.12. Die README nennt einen älteren Mindeststand. Für die Tests wurde Go 1.26.12 separat bereitgestellt. |
| Native Bibliotheken | Der [AntiGem-Wrapper für libtermux](../termux-terminal-emulator-build/build.gradle.kts#L26) setzt bereits Linkeroptionen für 16-KB-Ausrichtung. Die Warnung des anderen Forks darf man nicht pauschal auf AntiGem übertragen. Neue native Bibliotheken und das fertige APK separat prüfen. |

## Welche Repositories später relevant werden

**Für das aktuelle APK-Paar sind alle drei Repositories vorhanden.** Die beiden AntiGem-Submodule sind über [.gitmodules](../.gitmodules) festgelegt. Eine eigene Kopie ist erst bei Änderungen an ihren Quellen sinnvoll.

| Quelle | Wann sie gebraucht wird |
| --- | --- |
| [termux/TermuxAm](https://github.com/termux/TermuxAm) bei `fdc83ef1` und [termux/termux-app](https://github.com/termux/termux-app) bei `43317b78` | Für den vollständigen AntiGem-Build in `termux-am` und `termux-terminal-emulator`. Beide wurden für die Tests in den festgelegten Revisionen initialisiert. Der zweite Eintrag ist das festgelegte Upstream-Termux. |
| [antigem/antigem_plugins](https://github.com/antigem/antigem_plugins) | Lokal bereits vorhanden. Die App lädt Setup-Dateien von der [konfigurierten Quelle](../app/src/main/java/ai/antigem/data/androiddev/AndroidDevManager.kt#L362). Eine Änderung im Nachbarordner allein hätte keine Auswirkung auf die installierte App. |
| [kaspersigi/android-sdk-linux-aarch64](https://github.com/kaspersigi/android-sdk-linux-aarch64) | [Optionale Quelle für zwei Ubuntu-Hilfsprogramme](antigem-ubuntu-arm64-build-tools.md). Der Test beschränkte sich auf `aapt2` und `zipalign`. Die App und das Plugin laden diese Quelle nicht automatisch. |
| [antigem/termux-x11](https://github.com/antigem/termux-x11) | Der Nutzer hat den Fork unter `../termux-x11` bereitgestellt. [Dev-Begleit-App](antigem-x11-tastatur.md) für `ai.antidev.x11`, gemeinsamen Prozess und Signierung auf `antigem-x11-dev` pflegen. |
| [jiaxinchen-max/termux-app-packages](https://github.com/jiaxinchen-max/termux-app-packages) | Relevant für eigenständig gehostete IDE- und Wine-Komponenten. `IdeToolingRuntime` prüft das URL-Präfix, Größe und SHA-256. Ein Fork allein stellt die referenzierten Release-Dateien nicht bereit. Quellen, Artefakte und Prüfsummen zusammen planen. |
| [jiaxinchen-max/AndroidIDE](https://github.com/jiaxinchen-max/AndroidIDE) und Sora | Im ersten Projekt liegen bereits ausgewählte Quellen, Lizenzen und `upstream-lock.json` unter `third-party/`. Ein zusätzlicher Fork ist für den Vergleich der Schnittstellen entbehrlich. |

## Weitere Wünsche aus DaRemote

Die [Howtos zu Befehlsvorlagen mit Variablen und zur SSH-Schlüsselerstellung](antigem-befehle-und-ssh.md) beschreiben die späteren Erweiterungen von Run, Private Space und dem SSH-Serverdialog. Beide sind vorerst nur dokumentiert. Die vier lokalen Referenzbilder bleiben außerhalb von Git.

## Reihenfolge der Entwicklung

1. **Freigaben am Gerät nachprüfen.** Die Skripttests für Start, Status und Backup sind bestanden. In einem getrennten Ubuntu eine Testfreigabe einbinden und Lese- und Schreibrechte aus beiden Sichten prüfen.
2. **Laufzeit und Projektpfade prüfen.** Ein Profil in Ubuntu, lokal und auf dem PC über Editor und Run-Seite öffnen, ändern, erneut öffnen und vergleichen. Offline- und Schreibfehler dürfen vorhandene Profile nicht löschen.
3. **Werkzeuge im Entwicklungsbuild testen.** In einem isolierten Ubuntu die Mehrfachauswahl samt Abbruch, Neuversuch und Versionswechsel zweier Projekte ausprobieren. Keine automatische Änderung des bestehenden SDK.
4. **IDE am Gerät prüfen.** Das Beispiel aus dem [IDE-Howto](antigem-ide.md) verwenden. Danach Sprachserver, Debugger und Layoutdesigner getrennt planen.
5. **X11 am Gerät prüfen.** Für den [Test der Dev-Apps](antigem-x11-tastatur.md) einen eigenen Ubuntu-Ordner wählen. XFCE, LXQt, die Tastatur und die Wiederverbindung prüfen.
6. **Grafik und Wine erproben.** Weitere Desktops und eine isolierte Wine-Umgebung erst nach den bisherigen Gerätetests bewerten. Der Wechsel zwischen Editor, Chat und Anzeige darf laufende Agenten nicht beenden.

App, Plugin und X11 werden nur in den Entwicklungszweigen geändert. Laufende Installationen bleiben unangetastet. Laut Projektanweisung keinen Emulator ohne ausdrücklichen Auftrag starten.
