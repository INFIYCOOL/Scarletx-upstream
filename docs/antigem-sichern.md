# AntiGem sichern und nach einem Absturz weiterarbeiten

## Wenn nur die Sitzung beendet wurde

Die Git-Commits und die gespeicherten Dateien bleiben im Ubuntu-Dateisystem erhalten, solange die Installation und die Projektordner vorhanden sind. Zuerst im ursprünglichen Ubuntu-Terminal prüfen, ob der Stand noch da ist. In dieser Arbeitskopie liegt AntiGem unter `/home/ubuntu/projects/Android/antigem`.

```bash
cd "$HOME/projects/Android/antigem"
git status -sb
git log -3 --oneline
git -C ../antigem_plugins status -sb
git -C ../antigem_plugins log -3 --oneline
if [ -d ../antigem_languages ]; then git -C ../antigem_languages status -sb; fi
if [ -d ../termux-x11 ]; then
    git -C ../termux-x11 status -sb
    git -C ../termux-x11 log -3 --oneline
fi
```

Wenn das passt, im selben Verzeichnis `codex resume --last` verwenden. Bei mehreren Sitzungen öffnet `codex resume` die Auswahl. Das setzt voraus, dass die lokale Sitzungshistorie noch vorhanden ist. Die [Codex-Dokumentation](https://learn.chatgpt.com/docs/developer-commands?surface=cli) erklärt die Auswahl anhand des Arbeitsordners. In AntiGem kann auch der bisherige Chat noch vorhanden sein. Ein laufender Build kann einen Verbindungsabbruch überlebt haben. Vor einem neuen Build die Prozesse prüfen.

## Lokale Wiederherstellungspunkte in der App

Unter **Settings → Project checkpoints** heißt die selektive Option **Projects I choose**. Die Übersicht zeigt dann **Chosen projects**. Bei einem neuen Chat in einem Git-Projekt fragt AntiGem einmal nach. Mit Zustimmung legt die [Bridge](../agy_ide_bridge/pkg/checkpoint/snapshot.go) vor Chat-Nachrichten eigene Dateistände für dieses Projekt an. Die [Anbindung an Codex](../app/src/main/java/ai/antigem/data/agent/codex/CodexChatBackend.kt) gehört zum AntiGem-Chat. Wer im Terminal die Codex-CLI startet, sollte sich für diese Sitzung auf die Git-Sicherung stützen.

Diese internen Dateistände liegen auf demselben System wie die Bridge. Sie können auch noch unversionierte Dateien enthalten. Vor dem Aktivieren private Bilder, Schlüssel und andere vertrauliche Dateien außerhalb des Projekts aufbewahren oder geeignete Ausschlüsse prüfen. `.gitignore`, Größenlimits und die Aufbewahrungseinstellungen bestimmen mit, welche Dateien und alten Stände verfügbar sind. Änderungen an Ausschlüssen entfernen keine früheren Kopien. Das Zurückspringen im Chat und die Wiederherstellung der Projektdateien sind getrennte Aktionen.

## Mit einem Befehl eine Sicherung erstellen

Im AntiGem-Ordner ausführen. Für die App und den optionalen benachbarten Sprach-Fork `../antigem_languages` passen zwei Kombinationen zusammen.

| App | Sprach-Fork |
| --- | --- |
| `standalone-dev` | `languages-dev` |
| `antigem-canary` | `antigem-canary` |

Das Skript sichert das aktuell ausgecheckte Paar. Die Wiederherstellung liest den App-Zweig aus der Sicherung. Der externe Droidspaces-Quellcode und die Containerabbilder sind getrennt zu sichern. Für das Canary-Terminal nutzt AntiGem die separat installierte Droidspaces-CLI.

Im Nachbarordner `antigem_plugins` muss `toolchain-dev` oder der frühere Zweig `android-tools-dev` ausgecheckt sein. Die Unterprojekte `termux-am` und `termux-terminal-emulator` müssen in den festgelegten Revisionen vorliegen. Wenn `../termux-x11` vorhanden ist, wird der Fork auf `antigem-x11-dev` samt seinen 16 Unterprojekten mitgesichert. Fehlt der Ordner, entfällt dieser Teil. Vor der Übertragung die Liste in `Commits.txt` prüfen.

```bash
bash scripts/backup_development.sh
```

Das Skript legt pro Aufruf ein neues privates Verzeichnis unter `$HOME/AntiGem-Sicherungen` an und meldet den genauen Pfad. Es kann mit einem eigenen Zielordner aufgerufen werden, etwa `bash scripts/backup_development.sh "$HOME/Meine Sicherungen"`. Der allgemeine Zugriff auf `/sdcard` im aktuellen Ubuntu-Chroot ist schreibgeschützt. Für eine Kopie auf dem Laptop das geprüfte Archiv und die zugehörige Prüfsumme über einen eigenen beschreibbaren Ordner oder eine vertrauenswürdige Dateiübertragung kopieren. Eine zweite Kopie auf demselben Telefon hilft bei versehentlich gelöschten Arbeitsordnern. Gegen Geräteverlust hilft nur eine separate Kopie.

- **`entwicklungsstand.tar.gz`** enthält die erreichbare Historie der vorhandenen Entwicklungszweige als Git-Bundles und je die festgelegte Git-Revision der Unterprojekte. Mit den Sprachen und X11 sind das vier Zweige und 18 Unterprojekte. Vor der Freigabe des Archivs testet das Skript die Wiederherstellung ohne Netzwerk in einem eigenen Ordner.
- **`entwicklungsstand.tar.gz.sha256`** ist die Prüfsumme für die Übertragung. Die Datei getrennt vom Archiv mitnehmen.
- **`entwicklungsstand/WEITER.md`**, `Commits.txt` und die Dateien `*-Aenderungen.txt` liegen auch lesbar neben dem Archiv. Dort stehen diese Anleitung, die genauen Git-Stände und die Kurzbeschreibungen der Änderungen.

**Nur Commits sind gesichert.** Bei Änderungen an bereits versionierten Dateien bricht die Sicherung vorher ab. Neue, unversionierte Dateien lösen einen Hinweis aus und bleiben draußen. Vorher mit `git status` prüfen, ob noch gewünschte Änderungen fehlen. Nur die beabsichtigten Quelltexte einzeln auswählen. Keinen pauschalen Import privater Screenshots, Schlüssel oder Zugangsdaten vornehmen. Bereits in Git gespeicherte Inhalte sind auch in der erreichbaren Historie enthalten. Das Archiv vertraulich aufbewahren.

Der Ordner `Screenshots/` im AntiGem-Projektstamm ist in `.gitignore` eingetragen. Das gilt auch für Unterordner und alle Bildformate. Bilder direkt im Projektstamm sind davon ausgenommen. Die Sicherung bricht ab, wenn in der erreichbaren App-Historie Dateien aus `Screenshots/` auftauchen, auch wenn sie inzwischen wieder gelöscht wurden. Ein solcher Fall erfordert eine getrennte Prüfung der betroffenen Commits.

**Besonderheit bei X11.** CMake wendet beim Bauen sieben mitgelieferte Patches in Unterprojekten an. Die Sicherung enthält die ursprünglichen Commits der Unterprojekte und die Patchdateien des Forks. Sie nimmt keine lokalen Bearbeitungen innerhalb dieser Unterprojekte mit. Die Versionsgeschichte enthält einen öffentlichen Testschlüssel des ursprünglichen Projekts. Der [Dev-Build](antigem-x11-tastatur.md) verwendet einen eigenen lokalen Debug-Schlüssel. Dieser gehört weder ins Git noch ins Quellarchiv. Für ein späteres Update auf einem anderen Rechner muss derselbe lokale Debug-Schlüssel privat verfügbar sein.

Die Sicherung enthält weder die Chat-Historie noch ungespeicherte Editor-Tabs, das komplette Ubuntu, das lokale SDK, Gradle-Caches oder die erzeugten APKs. Das Skript nimmt keine Änderungen an den Arbeitskopien vor und lädt nichts hoch. Ein Abbruch kann einen unvollständigen neuen Ordner hinterlassen. Frühere Sicherungen bleiben erhalten. Nur Archive mit erfolgreicher Abschlussmeldung und passender Prüfsumme verwenden.

## Wenn der ursprüngliche Projektordner fehlt

Im Ordner mit der eigenen `entwicklungsstand.tar.gz` und der dazugehörigen Prüfsumme auf Ubuntu oder einem Linux-Laptop mit Git, Bash und GNU-Werkzeugen ausführen. Dabei immer einen neuen Zielordner verwenden. Die Prüfsumme erkennt Übertragungsfehler. Nur selbst erstellte oder vertrauenswürdige Archive und Skripte öffnen.

```bash
(
    set -e
    sha256sum -c entwicklungsstand.tar.gz.sha256
    auspacken=$(mktemp -d "$HOME/antigem-archiv.XXXXXXXX")
    tar -xzf entwicklungsstand.tar.gz -C "$auspacken"
    bash "$auspacken/entwicklungsstand/wiederherstellen.sh"
)
```

Das Skript erzeugt unter `$HOME` einen neuen Ordner `antigem-wiederhergestellt.…` und gibt den vollständigen Pfad aus. Alle enthaltenen Entwicklungszweige und Unterprojekte werden mit den gespeicherten Commit-IDs verglichen. Eine Sicherung mit X11 und Sprach-Fork prüft 22 Arbeitskopien. Ältere Archive ohne Sprach-Fork lassen sich weiterhin wiederherstellen. Die zwei älteren Termux-Unterprojekte gehören zu AntiGem, die übrigen 16 unter `termux-x11/lorie/src/main/cpp` zum X-Server. Die Wiederherstellung benötigt kein Netz. Für einen späteren Build können Abhängigkeiten aus dem Netz erforderlich sein. `origin` zeigt bei den wiederhergestellten Hauptprojekten zuerst auf das jeweilige lokale Bundle. Vor einer späteren Veröffentlichung die gewünschten Git-Server separat prüfen.

## Text für den Wiedereinstieg ohne alten Chat

> Für die Droidspaces-Integration in AntiGem und im Sprach-Fork auf `antigem-canary` arbeiten. In `../Droidspaces-OSS` den Quellcode auf `dev` als Referenz lesen. Für die bisherige Dev-Linie gehören `standalone-dev` und `languages-dev` zusammen. Im Plugin-Projekt gilt `toolchain-dev`, in `../termux-x11` gilt `antigem-x11-dev`. Lies `AGENTS.md`, `docs/antigem-integration.md`, `docs/antigem-teststand.md` und die dort verlinkten Howtos. Prüfe den Git-Stand und laufende Builds. Dokumentiere jede Änderung mit einem kurzen lokalen Commit. Bei unklaren Entscheidungen zuerst nachfragen. Keine privaten Bilder übernehmen. Keinen Emulator starten. Die installierte AntiGem-Beta und das laufende Ubuntu mit Codex erhalten. Die Bedienprobe für das Canary-Terminal steht in `docs/antigem-teststand.md`, die Anleitung in `docs/antigem-droidspaces.md`. Vor dem Start eines Gasts und Änderungen an seinen Benutzerkonten die Freigabe prüfen. Weitere Funktionen erst danach einzeln angehen. Beachte die Testgrenzen und Sicherungshinweise im aktuellen Teststand. Der XKB-Kopierfehler ist im App-Quellcode korrigiert. Jarvis’ Arbeitskopie und den gesicherten Link in Ubuntu erhalten. Lies `docs/antigem-x11-tastatur.md`. Der Fork liegt bereits vor. Die Pakete `ai.antigem`, `ai.antigem.x11`, `ai.antidev` und `ai.antidev.x11` waren installiert. Vor jedem Update prüfen, in welcher App Codex läuft. Beide Haupt-Apps können die Bridge im selben Ubuntu austauschen. Eine UI-Probe verwendet ausschließlich `dev.kriz84.antigem.uipreview` mit Testdaten. Für echte Dev-Tests einen eigenen Ubuntu-Ordner einplanen. Den endgültigen Anzeigenamen hat der Nutzer noch nicht festgelegt. Wine folgt nach den Tests. Die Schnellbefehle sind integriert. Der SSH-Schlüsselgenerator bleibt ein späterer Wunsch. Das Projekt `termux-ide-wine` auf `master-x11-submodule-tmp` dient als Referenz.
