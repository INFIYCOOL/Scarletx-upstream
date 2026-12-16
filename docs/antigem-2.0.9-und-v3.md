# AntiGem 2.0.9 Final und die erste v3-Alpha

Stand 17.12.2026 · [Teststand und APK](antigem-teststand.md) · [Droidspaces-Plan](antigem-droidspaces-plan.md) · [Änderungen in Canary](../CHANGELOG_DEV.md)

**Canary enthält die komplette [2.0.9 Final](https://github.com/antigem/antigem/releases/tag/v2.0.9).** Die [3.0.0 Alpha 1](https://github.com/antigem/antigem/releases/tag/v3.0.0-alpha.1) bleibt ein eigener Test auf dem Telefon. Wer die Oberfläche vergleichen möchte, kann die Alpha mit einem Testprojekt öffnen und Ubuntu 26.04 in Canary weiterlaufen lassen.

## Zwei Apps können dasselbe Ubuntu finden

| Installation | Android-Paket | Versionscode |
| --- | --- | --- |
| Bisherige Canary und ihr Update | `ai.antidev` | 168 → 169 |
| Offizielle v2 Final | `ai.antigem` | 169 |
| Offizielle v3 Alpha 1 | `ai.antialp` | 170 |

Die drei Paketnamen trennen die privaten Android-Daten. **Für die Root-Umgebung entscheidet der Pfad.** In beiden Versionen durchsucht `ChrootManager.scan()` die Registry und die Verzeichnisse unter `/data/local/antigem`. Beide Kontrollskripte können bei einem Versionswechsel die Bridge in `<Ubuntu-Ordner>/usr/local/bin/agy_ide_bridge` ersetzen. Die Alpha hat die zusätzlichen Canary-Endpunkte für Git, Projektsuche und Build-Umgebungen nicht. Das kann bei gemeinsamem Ubuntu trotz getrennter Apps die IDE beeinträchtigen.

Für den Alpha-Test das produktive Ubuntu dort weder auswählen noch neu einrichten, stoppen, aktualisieren oder löschen. Für einen späteren Linux-Vergleich eine zweite Installation mit eigenem Pfad verwenden. Für die Bedienprobe der Oberfläche reichen ein separater Testchat und ein Wegwerfprojekt. Die vorhandenen Terminals und das Root-Dateisystem wurden bei der Aktualisierung des Quellcodes nicht umgestellt.

Die Pfade stehen im [Kontrollskript von Canary](../app/src/main/assets/chroot/chrootctl.sh), im [Kontrollskript der Alpha](https://github.com/antigem/antigem/blob/815823191e6234593c9cb7ec56ebbc2ca11b1c27/app/src/main/assets/chroot/chrootctl.sh#L529-L537) und im [ChrootManager der Alpha](https://github.com/antigem/antigem/blob/815823191e6234593c9cb7ec56ebbc2ca11b1c27/app/src/main/java/ai/antigem/data/local/chroot/ChrootManager.kt#L374-L388).

## Warum beim Synchronisieren nur ein Commit zu sehen war

Der eigene GitHub-Branch `standalone` und das Original standen auf `a2d1a86a`. Dieser Commit ergänzt lediglich das Changelog nach dem Release-Tag. Von der bisherigen Canary-Basis `a8045999` aus waren es insgesamt drei Commits.

| Commit | Änderung |
| --- | --- |
| `0327e950` | Abschluss von v2 und Wechsel der Updatequelle auf die Versionsdatei von `main` |
| `dad91faa` | Korrektur der Versionsdatei, Tag `v2.0.9` |
| `a2d1a86a` | Veröffentlichung des vollständigen Änderungsprotokolls |

Der Merge `09c6ae72` enthält alle drei. Gegenüber der letzten Beta änderten sich upstream nur [version.json](../version.json), [CHANGELOG.md](../CHANGELOG.md) und die URL in [AppUpdateManager.kt](../app/src/main/java/ai/antigem/data/updater/AppUpdateManager.kt). Nachrichtenwarteschlange, Vorlesen und Team-Chats aus der langen Release-Liste waren schon in der Beta-Basis. Die Fork-Historie bleibt im eigenen Änderungsprotokoll.

Die [Versionsdatei auf main](https://github.com/antigem/antigem/blob/815823191e6234593c9cb7ec56ebbc2ca11b1c27/version.json) führt Stable 169, Beta 168 und Alpha 170 parallel. Die v2-App liest Stable und bei aktivierten Betas zusätzlich Beta. Damit gewinnt 169, auch wenn im JSON weiterhin `2.0.9-beta.7` steht. Die v2-Bridge trifft dieselbe Wahl. Eigene Canary-Updates weiterhin mit der passenden, gleich signierten APK installieren.

## Alle 13 Branches des Originals

Die Spalte „Eigene Commits“ zählt Git-Commits, die von `standalone` aus nicht erreichbar sind. Einzelne Features können trotzdem enthalten sein, etwa nach einem zusammengefassten Merge. Dafür wurden zusätzlich die jeweiligen Quelldateien geprüft.

| Branch | Spitze | Eigene Commits | Was bedeutet das für Canary? |
| --- | --- | ---: | --- |
| `standalone` | `a2d1a86a` | 0 | Vollständig übernommen. |
| `main` | `81582319` | 27 | v3 mit neuer Oberfläche, Gradle-Modulen und eigenem Alpha-Kanal. Separat testen. |
| `agy_beta` | `0709f593` | 1 | Quoten und Countdown bis zum Zurücksetzen sind in v2 bereits in `QuotaGroupUi.kt` enthalten. |
| `antigem_bot_mcp` | `4daaca2d` | 1 | Die optionale Anbindung der separaten Android-App `ai.antigem.box` fehlt. Sie umfasst den Begleitdienst, Einstellungen und MCP-Vorgaben für Agenten. Sie verwaltet keine Linux-Gäste. |
| `chat_fix` | `2a0fa03c` | 11 | Der Kern ist enthalten. `ChatTails`, `FeedWindow`, Vorschauen in der Bridge und die macOS-Behandlung des Codex-Hilfsprogramms sind vorhanden. |
| `context_meter` | `0da9f6af` | 1 | v2 zeigt Token und Cache-Details. Die experimentelle Aufschlüsselung nach Ursachen, geschätzten Kosten und erneut gelesenem Kontext über `UsageAnalyzer`, `UsageLimitTracker` und `UsageInspector` fehlt. |
| `deepseek` | `f5e59dea` | 1 | DeepSeek Harness ist bereits mit Backend, Einstellungen und Go-Paket `dsh` enthalten. |
| `master` | `4b1244a8` | 5 | Historische Migration von 1.2.1 auf `ai.antigem`. Das heutige Backup unterstützt die Auswahl für SSH-Schlüssel schon. Das ist kein Droidspaces-Backup. |
| `antigem_server_mode` | `012c3d5e` | 0 | Vollständige Historie in v2. |
| `chroot` | `b6abe509` | 0 | Vollständige Historie in v2. |
| `network_interceptor` | `a5c7101d` | 0 | Vollständige Historie in v2. |
| `ondevice_llm` | `ae71cde3` | 0 | Vollständige Historie in v2. |
| `x86_64_support` | `d9b37412` | 0 | Vollständige Historie in v2. Diese Canary-APK ist für ARM64 gebaut. |

`new_ui` wurde beim Abruf nicht mehr als eigener Branch angeboten. Im GitHub-Fork war `main` noch nicht vorhanden. Der Vergleich erfolgte direkt gegen das Original unter lokalen Referenzen mit dem Präfix `antigem-readonly/`. Der lokale Arbeitsbranch blieb `antigem-canary`.

## Was die Alpha für unsere Erweiterungen bedeutet

Zwischen den beiden Originalspitzen unterscheiden sich 436 Dateien, einschließlich verschobener Klassen. Der [Entwicklungsstand der Oberfläche](https://github.com/antigem/antigem/blob/815823191e6234593c9cb7ec56ebbc2ca11b1c27/docs/eta_ui_guide/PROGRESS.md) beschreibt den neuen Chat, die Seitenleiste, Eingabe, Modellauswahl, Darstellung und Ersteinrichtung. Der Umbau der Einstellungen läuft. Die Suche und die Navigation zu Terminal, Verbindungen und Geräten sind für unsere Containerkarte besonders wichtig.

* **Terminal und IDE.** Die Alpha passt Menüverhalten, Editorfarben und den Zurück-Button an. Die Slash-Befehle im Chat sind unabhängig von unserer Bash-Integration. Die native Droidspaces-Engine, das Blitzmenü, die zusätzlichen Git-Funktionen und die Auswahl der Build-Umgebung bleiben Erweiterungen von Canary. Im Go-Teil des Originals unterscheidet sich zwischen v2 und v3 nur `pkg/buildinfo/buildinfo.go`.
* **Zwei kleine Änderungen für einen separaten Versuch.** [LocalTerminalManager](https://github.com/antigem/antigem/blob/815823191e6234593c9cb7ec56ebbc2ca11b1c27/app/src/main/java/ai/antigem/data/local/LocalTerminalManager.kt#L22-L26) ergänzt die aktuelle Paket-ID im SSH-Suchpfad. [LocalServerManager](https://github.com/antigem/antigem/blob/815823191e6234593c9cb7ec56ebbc2ca11b1c27/app/src/main/java/ai/antigem/data/local/LocalServerManager.kt#L72-L80) passt Pfade in mitgelieferten Git- und Backup-Skripten beim Entpacken und Vergleichen an. Mit `ai.antidev` und `ai.antirel` getrennt prüfen. Das Laden eines SSH-Schlüssels und die Freigabe durch den Agenten bleiben eigene Schritte.
* **Build.** v3 teilt Code in `wire-proto`, `i18n-core`, `chat-models`, `chat-engine` und `pet-engine` auf. Die [ReleaseConfig](https://github.com/antigem/antigem/blob/815823191e6234593c9cb7ec56ebbc2ca11b1c27/buildSrc/src/main/kotlin/ai/antigem/build/ReleaseConfig.kt#L23-L41) koordiniert App und Termux-Helfer. Ein selbst gebauter v3-ARM-Debug-Build verwendet standardmäßig ebenfalls **ai.antidev**. Für einen späteren Port eine dritte freie ID mit zehn ASCII-Zeichen, den passenden X11-Begleiter und ein eigenes Test-Ubuntu einplanen.

Eine unverbindliche Git-Simulation mit `git merge-tree --write-tree` gegen die aktualisierte Canary ergab fünf Konflikte. Betroffen waren `CHANGELOG.md`, `app/build.gradle.kts`, `termux-am-build/build.gradle.kts`, `IdeScreen.kt` und `ServersSettingsScreen.kt`. Die Simulation hat weder den Branch gewechselt noch einen Merge begonnen. Auch automatisch zusammengeführte Stellen wie `LocalTerminalDialog` müssten auf dem Telefon getestet werden.

**Empfehlung für die Reihenfolge.** Die Containeroptionen und die Anbindung von IDE, Dateien, Agenten und Builds gemäß [Plan](antigem-droidspaces-plan.md) auf der Final weiterführen. Den Wechsel auf v3 erst auf einem eigenen Branch erproben, sobald die benötigten Einstellungen stabil sind. Beim jetzigen Alpha-Test sind die Erreichbarkeit von „Where agents run“, der Terminalwechsel und die Bedienbarkeit der Seitenleiste bei 580 dp besonders aufschlussreich.

## Sprachpaket

Der [deutsche Beitrag im Original](https://github.com/antigem/antigem_languages/commit/590acb36c846d04732156827ef22cfc34c2ed5b9) enthält 11.373 Einträge. Von den im Fork fehlenden Schlüsseln passen 10.466 zum englischen Katalog. 10.403 davon wiederholen den englischen Ausgangstext. Die verbleibenden 63 ergänzen unter anderem die Warteschlange, OpenCode-Konten, Teams und die Terminalschrift. Die 1.577 bisherigen Einträge blieben unverändert. Damit hat Canary 1.640 deutsche Einträge mit aktuellen Quellprüfsummen. Der englische Katalog hat 12.043 Schlüssel, davon 680 zusätzliche für den Fork.

Übernommen wurden die passenden deutschen Ergänzungen mit Urheberangaben. Andere Sprachdateien, die Liste der Berechtigten und die englische Datei blieben unverändert. Die Sprach-Commits sind `4937ca4` für die Texte und `47dc974` für den Download-Index. Der Canary-Job auf Gitea bezieht genau diesen Stand aus dem GitHub-Fork.
