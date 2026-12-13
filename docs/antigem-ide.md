# Die erweiterte AntiGem-IDE ausprobieren

[Integrationsübersicht](antigem-integration.md) · [Android-Build und Versionsauswahl](antigem-build-tools.md) · Entwicklungszweig `standalone-dev`

Für diese Schritte den **Entwicklungsbuild mit der zugehörigen Bridge** verwenden. Die installierte Beta enthält die neuen Menüpunkte noch nicht. Im Projektwähler einen eigenen Testordner wählen. Das Symbol **`<>`** öffnet die IDE. Im Explorer eine Textdatei antippen. Der Play-Button im Hauptmenü öffnet die eigenständige Run-Seite. Der Play-Button in der IDE verwendet die aktive Datei oder das gewählte Profil.

## Projekt öffnen und durchsuchen

Auf der Startseite und in der horizontal verschiebbaren Leiste liegen Dateien, Git, Suche, [Schnellbefehle](antigem-befehle-und-ssh.md), Run, Ausgabe, Probleme und der Wechsel zur Build-Umgebung. Die verfügbaren Aktionen hängen von Projekt und Ziel ab. Bei einem lokalen Projekt öffnet das Terminalsymbol die Projektkonsole. Beim Ausblenden läuft die Sitzung weiter. Entsprechend bleibt auch der Speicher eines dort gestarteten Programms belegt.

Unter **Im Projekt suchen** zwischen **Dateinamen** und **Text** wählen. Ein guter Test ist eine gespeicherte Textdatei mit einem Begriff, den du im Editor anschließend durch einen anderen ersetzt. Den Tab offen lassen und nach dem neuen Text suchen. Der ungespeicherte Stand hat Vorrang. Ein Treffer führt zur Datei, bei der Textsuche auch zur Fundstelle. Für geschlossene Dateien braucht die Bridge den Endpunkt `/api/ide/find`. Fehlt er, beschränkt sich die Suche auf offene Tabs. Für große Projekte sind Dauer, Dateigröße und Anzahl der Treffer begrenzt.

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

IDE und Run lesen `.antigem/run.json` relativ zum Projekt. Im Chroot und auf einem verbundenen Rechner laufen die Dateizugriffe über die aktive Bridge. Geräteweite Befehle in `.antigem/global-run.json` gehören zum lokalen AntiGem-Home. Eine vorhandene `.ide/launch.json` dient als Rückfall, wenn die neue Datei nachweislich fehlt. Das Bearbeiten eines gültigen alten Profils kann eine Kopie am neuen Ort anlegen. Die alte Datei bleibt erhalten. Bei fehlerhaftem JSON zuerst die vorhandene Datei reparieren. Bei einem Konflikt neu laden und die Änderungen vergleichen.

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
