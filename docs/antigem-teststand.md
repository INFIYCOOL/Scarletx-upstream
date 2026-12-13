# AntiGem Dev ausprobieren und den Build prüfen

Stand 13.12.2026 · [Übersicht](antigem-integration.md) · [Sicherung und Wiederherstellung](antigem-sichern.md)

**Die Debug-APK wurde im Ubuntu-Chroot auf dem ARM64-Telefon gebaut.** Du findest sie unter `app/build/outputs/apk/debug/antiGem-debug.apk`. Der Quellstand liegt auf `standalone-dev`, die Setup-Dateien stammen aus `antigem_plugins` auf `android-tools-dev`, Version 1.2.6. Die X11-App stammt aus `../termux-x11` auf `antigem-x11-dev`. Die drei genauen Commit-IDs stehen bei jeder [Sicherung](antigem-sichern.md) in `Commits.txt`.

Die APK hat die Kennung `ai.antidev`, Versionsname `2.0.9-beta.4` und Versionscode 165. Das reguläre ARM-Paket heißt `ai.antigem`. Für den Desktop ist das [APK-Paar mit eingebetteter X11-App](antigem-x11-tastatur.md#beide-apks-mit-einem-befehl-bauen) vorgesehen. Die frühere einzelne Debug-APK besitzt keine gemeinsame UID. Die APK wurde weder installiert noch gestartet. Die laufende Beta, der Chroot mit Codex und das dortige SDK blieben für die Tests erhalten. Kein Emulator wurde benutzt.

## Was bereits geprüft ist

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

## Warum der komplette App-Testlauf noch fehlschlägt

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
    --tests 'ai.antigem.data.androiddev.*' \
    --tests 'ai.antigem.data.ide.*' \
    --tests 'ai.antigem.data.x11.*' \
    --tests 'ai.antigem.data.local.chroot.ChrootShareTest' \
    :app:assembleDebug
```

Das ist der Aufruf für den Linux-Laptop. Der tatsächliche Test lief auf ARM64 mit einem eigenen `GRADLE_USER_HOME`, einem Worker, Kotlin im Gradle-Prozess, ausgeschalteter Dateisystemüberwachung und dem separaten `aapt2`. Die JVM konnte in einem temporären Verzeichnis einen dateigestützten Heap bis 5.200 MiB anlegen. Diese Anpassungen für das Telefon sind keine allgemeinen Projektvorgaben. `/dev/shm` blieb bei 256 MiB.

Die folgenden Prüfungen laufen unabhängig von der Oberfläche. Den Go-Test in einer separaten Arbeitskopie mit einem eigenen Testbenutzerverzeichnis ausführen. Für die Chroot-Tests muss `mksh` im Suchpfad liegen oder über `MKSH` angegeben sein, damit diese Shell mitgeprüft wird.

```bash
python3 scripts/tests/test_chroot_shares.py -v
bash ../antigem_plugins/android-dev/tests/test-packages.sh
( cd agy_ide_bridge && go test -p 1 -count=1 -timeout 120s ./... )
```

Weitere Prüfungen für ein vorbereitetes Test-SDK stehen im [Howto zur Werkzeugauswahl](antigem-build-tools.md#nachvollziehbare-prüfungen).

## Was auf einem Gerät noch offen ist

Die folgenden Schritte sind eine Checkliste für eine separate Testinstallation. Das aktive Ubuntu mit der laufenden Codex-Sitzung dafür nicht anhalten.

1. **Settings → Android Development → Build environment** öffnen. Laufzeit, `ANDROID_HOME`, `PATH` und die erkannten Programme mit einem neu geöffneten Terminal im selben System vergleichen. Nach `NDK` und `PATH` in den Einstellungen suchen.
2. **Choose tool versions** mit und ohne Verbindung prüfen. Zwei SDK-Plattformen und zwei NDKs auswählen, den Plan öffnen und abbrechen. Bis dahin darf kein SDK-Paket installiert sein. Auf einem kleinen Display und mit TalkBack die Schaltflächen prüfen.
3. Nur in einer isolierten Testumgebung die [Entwicklungsskripte importieren](antigem-build-tools.md#die-passenden-skripte-laden), Installation und Wiederholung testen. Vor der Bestätigung Zielsystem, Paket-IDs, Speicher und Lizenzen prüfen. Ein Zielwechsel muss die alte Auswahl entwerten.
4. Das [IDE-Beispiel](antigem-ide.md) im Editor und auf der Run-Seite ausprobieren. Einen Treffer aus einem anderen Tab und aus dem Projektindex öffnen, zu einer Warnung springen und ungespeicherte Änderungen prüfen. Die Profile zusätzlich auf Telefon und verbundenem PC vergleichen.
5. [Eigene Chroot-Freigaben](antigem-chroot-mounts.md) mit einem entbehrlichen Testordner kontrollieren. `/sdcard` bleibt standardmäßig schreibgeschützt. Den bestehenden Ubuntu-Desktop der Beta erhalten.
6. **X11 am Gerät testen.** In einem eigenen Test-Ubuntu die [Dev-Begleit-App und beide Desktop-Sitzungen](antigem-x11-tastatur.md#gerätetest-steht-aus) prüfen. Erst nach den Gerätetests die späteren Erweiterungen wie Wine angehen.
