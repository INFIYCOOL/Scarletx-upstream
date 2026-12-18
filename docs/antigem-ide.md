# Die erweiterte AntiGem-IDE ausprobieren

[Integrationsübersicht](antigem-integration.md) · [Android-Build und Versionsauswahl](antigem-build-tools.md) · Entwicklungszweig `standalone-dev`

Für diese Schritte den **Entwicklungsbuild mit der zugehörigen Bridge** verwenden. Die installierte Beta enthält die neuen Menüpunkte noch nicht. Im Projektwähler einen eigenen Testordner wählen. Das Symbol **`<>`** öffnet die IDE. Im Explorer eine Textdatei antippen. Der Play-Button im Hauptmenü öffnet die eigenständige Run-Seite. Der Play-Button in der IDE verwendet die aktive Datei oder das gewählte Profil.

## IDE im Droidspaces-Gast

Unter **Where agents run → Droidspaces-Engine** den laufenden Gast auswählen und **Als Arbeitsumgebung verwenden** antippen. In der IDE zeigt die Kopfzeile das Konto und den Containernamen. Zum Wechsel und zum Umgang mit offenen Entwürfen siehe [Gast-IDE](antigem-container-und-pakete.md#die-ide-mit-einem-gast-verbinden). Dateien, Run, neue Terminalfenster und der Agentenstart im Projekt verwenden jetzt denselben Gast. Git verwendet die Schlüssel des Gastkontos. [Gemeinsame Dateien und getrennte Konten](antigem-container-und-pakete.md#was-die-beiden-ubuntu-systeme-teilen) erklären den Unterschied.

## Projekt öffnen und durchsuchen

Auf der Startseite und in der horizontal verschiebbaren Leiste liegen Dateien, Git, Suche, [Schnellbefehle](antigem-befehle-und-ssh.md), Run, Ausgabe, Probleme und der Wechsel zur Build-Umgebung. Die verfügbaren Aktionen hängen von Projekt und Ziel ab. Bei einem lokalen Projekt öffnet das Terminalsymbol die Projektkonsole. Beim Ausblenden läuft die Sitzung weiter. Entsprechend bleibt auch der Speicher eines dort gestarteten Programms belegt.

Unter **Im Projekt suchen** zwischen **Dateinamen** und **Text** wählen. Ein guter Test ist eine gespeicherte Textdatei mit einem Begriff, den du im Editor anschließend durch einen anderen ersetzt. Den Tab offen lassen und nach dem neuen Text suchen. Der ungespeicherte Stand hat Vorrang. Ein Treffer führt zur Datei, bei der Textsuche auch zur Fundstelle. Für geschlossene Dateien braucht die Bridge den Endpunkt `/api/ide/find`. Fehlt er, beschränkt sich die Suche auf offene Tabs. Für große Projekte sind Dauer, Dateigröße und Anzahl der Treffer begrenzt.

## Git-Übersicht

Ab dem Dev-Quellstand auf Basis von **2.0.9-beta.6** in der IDE **Git → Git-Übersicht** öffnen. Die Übersicht ist auch im Bestätigungsfenster vor einem Push erreichbar. Die App und ihre IDE-Bridge müssen dieselbe Funktion unterstützen. Bei einer älteren Bridge bleibt das Projektterminal verfügbar.

| Tab | Was du dort prüfen kannst |
| --- | --- |
| **Push & SSH** | Lokaler Branch, Zielbranch, Git-Remote und bereinigte Adresse. Bei mehreren Push-Zielen alle Adressen prüfen. Bei besonderen Git-Regeln bleibt der Zielbranch offen. Die SSH-Anzeige trennt die Konfigurationsdatei, die Erreichbarkeit des Agenten, den erkannten Schlüssel und das Ergebnis der Anmeldung. |
| **Abgleich** | Der erste Eintrag vor dem Pfeil ist der Ausgangspunkt. „Lokal → Push-Ziel, 2 voraus“ bedeutet, dass es lokal zwei zusätzliche Commits gibt. „Push-Ziel → Original, 1 zurück“ bedeutet, dass dem Standardbranch des Forks ein Commit des Originals fehlt. Der aktive Dev-Branch kann diesen Commit schon enthalten. |
| **Projekte** | Ein in der IDE bekanntes Projekt auswählen. Die Übersicht zeigt dessen Pfad, Branches, Commit-Kürzel und Ziele. Das im Editor geöffnete Projekt bleibt unverändert. |

Beim Öffnen, beim Aktualisieren mit dem Kreispfeil und beim Projektwechsel liest die Übersicht die lokalen Git-Daten. „Gleicher gespeicherter Commit“ bezieht sich auf den letzten bekannten Stand. Für eine Live-Prüfung **Server prüfen** wählen, die angezeigten Adressen kontrollieren und mit **Prüfen** bestätigen. Die Bridge liest die Branch-Spitzen und den Standardbranch mit `git ls-remote`. Sie schreibt keine Git-Referenzen und führt weder Push noch Merge oder Branchwechsel aus. Ein erfolgreicher Lesetest bestätigt keine Schreibrechte.

Bei einem neuen Commit auf dem Server kann die Historie lokal fehlen. In diesem Fall zeigt die Übersicht verschiedene Commit-Stände ohne erfundene Anzahl an. Bei bekannter Historie lassen sich bis zu drei fehlende Commit-Titel aufklappen. Nach Änderungen an Branch, Zielen oder Agentenverknüpfung die Übersicht neu laden.

### Vergleichsziele einrichten

Die Bridge ermittelt das Push-Ziel aus der Git-Konfiguration. Für Original und Spiegel verwendet sie die Remotes `upstream` und `gitea`, sofern vorhanden. Die folgenden **optionalen, projektlokalen** Angaben haben Vorrang. Beispiel für den App-Fork mit einem bereits eingerichteten SSH-Alias `gitea-lan`. Den Platzhalter für den Eigentümer vor dem Ausführen ersetzen.

```bash
git config --local antigem.originalUrl https://github.com/antigem/antigem.git
git config --local antigem.mirrorUrl git@gitea-lan:EIGENTUEMER/antigem.git
```

Diese beiden Angaben ändern weder `origin` noch das Push-Ziel. Sie liegen in der lokalen Git-Konfiguration und fehlen in einem neuen Klon oder einer wiederhergestellten Quellsicherung. Den Pfad des jeweiligen Repositories beachten. Der Spiegel kann einen anderen Namen haben. Zugangsdaten gehören nicht in die Adressen.

### Neue Branches des Originalprojekts ansehen

[Sync fork auf GitHub](https://docs.github.com/en/pull-requests/how-tos/work-with-forks/syncing-a-fork) aktualisiert den gewählten Branch im Fork. Bei uns zeigt `origin` auf den eigenen Fork. Daher holt `git fetch origin` nur die dort vorhandenen Branches. Zum Nachsehen im Original reicht im AntiGem-Ordner ein Lesetest.

```bash
git ls-remote --heads https://github.com/antigem/antigem.git new_ui
```

Um regelmäßig Änderungen des Originals zu vergleichen, erst `git remote -v` prüfen. Falls `upstream` noch fehlt, einmalig [das Original als Remote einrichten](https://docs.github.com/en/pull-requests/how-tos/work-with-forks/configuring-a-remote-repository-for-a-fork).

```bash
git remote add upstream https://github.com/antigem/antigem.git
```

Danach zeigen diese Befehle die Branches des Originals und die neuen Commits der Oberfläche gegenüber der Basis. Die Arbeitskopie bleibt auf dem bisherigen Zweig.

```bash
git fetch --no-tags upstream
git branch -r --list 'upstream/*'
git log --oneline upstream/standalone..upstream/new_ui
```

`upstream/new_ui` bleibt eine lokale Referenz auf das Original. Dadurch entsteht auf dem eigenen GitHub- oder Gitea-Server kein neuer Branch. Dieser Vergleich führt auch keinen Merge aus.

### Terminal-Agent für ein Projekt verbinden

Wenn das Terminal erfolgreich zugreift und in der IDE „SSH-Anmeldung fehlgeschlagen“ steht, kann der Bridge der Zugang zum entsperrten Agenten fehlen. Ein Server kann den öffentlichen Schlüssel erkennen, obwohl die Anmeldung scheitert.

1. Im funktionierenden Ubuntu-Terminal unter demselben Benutzer wie die Bridge mit `ssh-add -l` prüfen, ob der passende Schlüssel geladen ist. Falls ja, direkt mit Schritt 3 fortfahren.
2. Falls kein Agent läuft, in einem **separaten Terminal** mit `ssh-agent bash` eine Shell mit Agent öffnen. In dieser Shell mit `ssh-add -t 30m ~/.ssh/git` den eigenen Schlüssel für 30 Minuten laden. Den Dateinamen gegebenenfalls anpassen. Die Passphrase nur dort eingeben.
3. In **Push & SSH → Terminal-Agent verbinden** den Befehl für dieses Projekt kopieren, prüfen und im Terminal mit dem entsperrten Schlüssel ausführen. Die App führt ihn nicht aus. Er legt unter `~/.ssh/` einen Link zum Socket an. Dabei bleibt der private Schlüssel im bisherigen Speicherort. Der Agent kann mehrere Schlüssel enthalten. Nur bei vertrauenswürdigen Projekten verwenden.
4. Die Übersicht über den Kreispfeil neu laden und **Server prüfen** bestätigen. „Agent-Socket für dieses Projekt verbunden“ bestätigt allein die Verbindung zum Socket. Nach Ablauf der 30 Minuten kann der Agent weiterlaufen und keine Schlüssel mehr enthalten. Bei Bedarf erneut `ssh-add` ausführen.
5. Unter **Terminal-Agent trennen** den Befehl kopieren und in derselben Umgebung ausführen. Er entfernt den Link und lässt den Agenten laufen. Einen inaktiven Link vor dem erneuten Verbinden auf diese Weise entfernen. Vor dem Verschieben des Projekts oder dem Ändern der Ziele trennen, da für die neue Kombination ein anderer Linkname gilt.

Die Bridge verwendet die Verknüpfung für bestätigte Serverprüfungen und bestätigte Pushes in diesem Projekt. Bei einem eigenen SSH-Befehl oder einem bereits erreichbaren Agenten der Bridge entfällt die manuelle Verbindung. Ein neuer Agent in einer anderen Shell ändert die Umgebung der laufenden Bridge nicht automatisch.

## Git-Push prüfen

Vor dem Push das angezeigte Ziel, den Branch und die Angaben zum SSH-Agenten lesen. Die IDE lässt das Git der Bridge arbeiten. Der aktive SSH-Zugang einer anderen Terminalsitzung kann davon abweichen. Bei „Permission denied“ im Projektterminal mit dem funktionierenden Terminal vergleichen.

```bash
id -un
printf 'HOME=%s\n' "$HOME"
git branch --show-current
git remote get-url --push origin
test -S "$SSH_AUTH_SOCK" && printf '%s\n' 'SSH-Agent-Socket vorhanden'
```

Die Remote-Adresse kann bei HTTPS Zugangsdaten enthalten. Nur lokal ansehen. Ein vorhandener Socket sagt noch nichts über den passenden Schlüssel oder die Schreibberechtigung auf GitHub aus. Ein privates Repository, ein falscher Eigentümer und ein abweichender Benutzer sind getrennt zu prüfen. Beim X11-Fork ist das erwartete Ziel `git@github.com:kriz84/termux-x11.git`.

## Dateien und Symbole finden

1. Im Projekt eine Datei `Demo.kt` mit folgendem Inhalt anlegen und speichern.

   ```kotlin
   class Beispiel {
       fun begruessen() = "Hallo"
   }
   ```

2. Im Menü **⋮ → Go to symbol** nach `begr` suchen. Der Eintrag `begruessen` führt zu Zeile 2 in `Demo.kt`. Die IDE liest zuerst die offenen Text-Tabs. Eine ungespeicherte Änderung hat Vorrang vor einer gleichnamigen Datei auf dem Datenträger.
3. Über **Scan project** die übrigen Quelldateien des Projekts einmal einlesen. Über **Rescan project** den Stand nach einem Git-Wechsel oder Änderungen außerhalb der IDE erneuern. Bei einer älteren Bridge oder Verbindungsfehlern bleiben die offenen Tabs verwendbar.
4. Über **⋮ → Code suggestions** Vorschläge einschalten und in einer weiteren Kotlin-Datei `beg` tippen. Ab zwei Zeichen erscheinen bis zu 24 passende Namen und Schlüsselwörter. Die aktuelle Datei hat Vorrang. Die Einstellung bleibt lokal gespeichert. Sie löst keine projektweite Dateisuche aus.

[Editor](../app/src/main/java/ai/antigem/ui/ide/ProjectSymbolsDialog.kt) und [Go-Bridge](../agy_ide_bridge/pkg/handlers/project_symbols.go) verwenden [dieselben Regeln](../agy_ide_bridge/pkg/handlers/editorassets/ide/declarations.rules). Diese erkennen typische Deklarationen etwa in Kotlin, Java, Python, C/C++, Go, Rust und JavaScript. Mehrzeilige Deklarationen, Kommentare und Bezeichner mit Sonderzeichen können zu fehlenden oder ungenauen Treffern führen. Die Vorschläge kennen weder Typen noch Sichtbarkeitsregeln. Ein Sprachserver, ein Debugger und ein visueller Layoutdesigner sind eigene spätere Arbeiten.

Der Scan liefert Namen und Fundstellen. Er startet keine Projektbefehle. Die Bridge überspringt symbolische Links, versteckte Verzeichnisse und typische Ausgabeordner wie `build`, `node_modules` und `generated`. Sie begrenzt die Arbeit unter anderem auf 2.000 Quelldateien, 512 KiB pro Datei, insgesamt 20 MiB, 6.000 Symbole und sechs Sekunden. Bei einer Begrenzung kann die IDE einen unvollständigen Index melden. Die lokale Suche in den offenen Tabs hat ein eigenes Limit von 3.000 Symbolen.

## Dasselbe Profil in IDE und Run nutzen

IDE und Run lesen `.antigem/run.json` relativ zum Projekt. Im Gast, im Chroot und auf einem verbundenen Rechner laufen die Dateizugriffe über die aktive Bridge. Globale Befehle in `.antigem/global-run.json` gehören im Gast zum jeweiligen Gastkonto und sonst zum lokalen AntiGem-Home. Eine vorhandene `.ide/launch.json` dient als Rückfall, wenn die neue Datei nachweislich fehlt. Das Bearbeiten eines gültigen alten Profils kann eine Kopie am neuen Ort anlegen. Die alte Datei bleibt erhalten. Bei fehlerhaftem JSON zuerst die vorhandene Datei reparieren. Bei einem Konflikt neu laden und die Änderungen vergleichen.

Das folgende Beispiel gehört in einen **leeren Testordner mit `Demo.kt`**. Bereits angelegte Profile erhalten und bei Bedarf nur die Einträge aus `configurations` übernehmen. Der erste Befehl gibt den Projektpfad aus. Der zweite simuliert eine Warnung, damit sich die Navigation ohne SDK-Download ausprobieren lässt.

```json
{
  "version": "1.0",
  "configurations": [
    {
      "name": "Projektpfad",
      "command": "printf '%s\\n'",
      "args": ["${workspaceFolder}"],
      "cwd": "${workspaceFolder}"
    },
    {
      "name": "Warnung testen",
      "command": "printf '%s\\n'",
      "args": ["Demo.kt:2:9: warning: Testmeldung"]
    }
  ]
}
```

1. **Projektpfad** in der IDE und in Run starten. Beide Ausgaben sollen denselben Pfad zeigen. So lässt sich auch ein Pfad mit Leerzeichen prüfen.
2. **Warnung testen** in der IDE starten. In der Ausgabe das Käfer-Symbol **Build problems** antippen, gegebenenfalls aktualisieren und die Meldung wählen. Erwartet wird `Demo.kt` in Zeile 2, Spalte 9.
3. Das Terminal bleibt über **Run → Show run output** erreichbar. Eine geöffnete Datei mit ungespeicherten Änderungen darf durch den Sprung nicht neu geladen werden.

[RunCommand](../app/src/main/java/ai/antigem/data/ide/RunCommand.kt) behandelt `command` als ausführbaren Shellcode. `args` ist eine Liste einzelner Argumente, `env` eine Zuordnung von Variablennamen zu Werten und `cwd` der Arbeitsordner. Relative Ordner beziehen sich auf das Projekt. `${workspaceFolder}` kann in beiden Ansichten benutzt werden. `${file}`, `${fileBasename}`, `${fileBasenameNoExtension}`, `${fileDirname}` und `${fileExt}` brauchen die aktive Datei der IDE. `fileExt` enthält den Punkt, beispielsweise `.kt`. Nur verständliche und vertrauenswürdige Befehle starten. In der JSON-Datei stehen die Werte im Klartext. Dort keine Zugangsdaten speichern.

## Echte Fehlermeldungen

[Build problems](../app/src/main/java/ai/antigem/ui/ide/BuildProblemsDialog.kt) liest auf Wunsch eine Momentaufnahme der IDE-Ausgabe. [Der Parser](../app/src/main/java/ai/antigem/data/ide/BuildDiagnostics.kt) erkennt unter anderem Kotlin-, Java-, C/C++-, Rust- und Python-Fundstellen. Doppelte Meldungen werden zusammengefasst. Die Auswertung berücksichtigt höchstens 2.400 zurückliegende Terminalzeilen, die letzten 524.288 Zeichen und höchstens 160 unterschiedliche Meldungen. Bei sehr langen Builds kann der ursprüngliche Fehler schon aus dem Terminalpuffer verschwunden sein. Eine leere Liste ist kein Nachweis für einen erfolgreichen Build.

Ein Sprung öffnet eine Textdatei erst nach dem Antippen. Relative Fundstellen werden vom Arbeitsordner des Laufs aus aufgelöst. Die IDE prüft Projekt, Laufzeit und den normalisierten Pfad erneut. Absolute Pfade außerhalb des gewählten Projekts und externe URLs werden ausgelassen. Bei einem Android-Profil mit `adev ./gradlew` vor dem Start die [Werkzeugprüfung](antigem-build-tools.md#beim-start-aus-ide-und-run) beachten.
