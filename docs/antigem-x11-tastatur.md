# XFCE und LXQt starten trotz XKB-Verzeichnislink

[Übersicht](antigem-integration.md) · [Teststand](antigem-teststand.md) · [Arbeitsstand sichern](antigem-sichern.md)

**Stand 13.12.2026.** Die Korrektur für die Tastaturdateien steckt in AntiGem auf `standalone-dev`, Commit `c83c95b1`. Die installierte Beta nutzt weiterhin die funktionierende Kopie, die Jarvis im Ubuntu-Chroot angelegt hat. Den Ordner und den gesicherten Link vorerst beide liegen lassen. Für diesen Fehler ist keine Desktop-Neuinstallation erforderlich.

## Zwei Apps für den Test

Der Nutzer hat [Termux:X11](https://github.com/antigem/termux-x11) als Nachbarprojekt `../termux-x11` bereitgestellt. Die eigenen Änderungen liegen auf `antigem-x11-dev` ab `3b7cc0a`. Die installierte Beta und ihre X11-App bleiben auf dem Telefon. Die Namen **AntiGem Dev** und **Termux:X11 Dev** sind vorläufig. Der endgültige Anzeigename kann später in den Textressourcen geändert werden.

| Merkmal | Installierte Beta | Gemeinsamer Dev-Build |
| --- | --- | --- |
| App-ID | `ai.antigem` | `ai.antidev` |
| X11-App-ID | `ai.antigem.x11` | `ai.antidev.x11` |
| Gemeinsame Android-UID und Prozessname | `ai.antigem` | `ai.antidev` |
| Erlaubnis für die X11-Empfänger | `ai.antigem.permission.RUN_COMMAND` | `ai.antidev.permission.RUN_COMMAND` |
| Befehl im lokalen Terminal | `antigem-termux-x11` | `antigem-termux-x11-dev` |
| Ubuntu-Chroot | Server direkt aus der X11-App | Server direkt aus der X11-App |

Die Host-ID hat wie `com.termux` zehn Zeichen, weil die App Pfade in Termux-Paketen byteweise anpasst. Der [X11-Manager](../app/src/main/java/ai/antigem/data/x11/X11DesktopManager.kt) bildet die Kennung der Begleit-App aus `BuildConfig.APPLICATION_ID + ".x11"`. Der Prozessname betrifft die X11-Oberfläche. Der native X-Server läuft als separater Prozess mit dem passenden Paketnamen in `--nice-name`. Die Dev-App sucht beim Starten und Stoppen nach diesem Paketnamen.

Der übliche [Debug-Build](../app/src/debug/AndroidManifest.xml) entfernt `sharedUserId`. Erst `-Px11DevApk=…` aktiviert das [Dev-Manifest für X11](../app/src/x11Dev/AndroidManifest.xml), welches die UID aus dem [Hauptmanifest](../app/src/main/AndroidManifest.xml) erhält. Der [Gradle-Build](../app/build.gradle.kts) bündelt die lokale X11-App ausschließlich in den Debug-Assets. Der Download des regulären X11-Releases bleibt der regulären App vorbehalten. Für ARM64 stellt der X11-Fork die Paketnamen in `lorie-app` und `lorie`, die Startverknüpfung und den Empfänger aufeinander ein.

**Updates beachten.** Android markiert [gemeinsame Benutzerkennungen](https://developer.android.com/guide/topics/manifest/manifest-element#uid) seit API 29 als veraltet. Der vorhandene Startweg setzt sie noch voraus. Bei einer älteren Installation von `ai.antidev` ohne diese Kennung erst die Dev-Daten sichern und einen Wechsel separat planen. Die frühere einzelne Dev-APK und die neue gekoppelte Dev-APK sind keine austauschbaren Update-Pakete. Für die beiden hier gebauten APKs kommt derselbe lokale Debug-Schlüssel zum Einsatz. Auf Wunsch des Nutzers gibt es keine dauerhafte Schlüsselkopie. Nach Verlust des temporären Schlüssels beide APKs gemeinsam neu bauen und auf einem regulären Gerät einen Wechsel der Signatur berücksichtigen.

## Beide APKs mit einem Befehl bauen

Im App-Ordner auf `standalone-dev` arbeiten. Die [Quellsicherung](antigem-sichern.md) stellt die beiden Nachbarprojekte `../antigem_plugins` auf `toolchain-dev` und `../termux-x11` auf `antigem-x11-dev` samt Unterprojekten offline wieder her. Bei einem frischen Checkout ohne Unterprojekte die festgelegten Commits mit `git -C ../termux-x11 submodule update --init --recursive --depth 1` laden. CMake wendet sieben im Fork enthaltene Patches lokal an. Die Commit-IDs der Unterprojekte bleiben dabei unverändert.

Für beide Projekte sind JDK 21, Bash und Python 3 nötig. AntiGem braucht zusätzlich die [Werkzeuge aus dem Teststand](antigem-teststand.md#auf-einem-linux-laptop-nachbauen). Die beiden Gradle-Wrapper wählen ihre eigenen Gradle-Versionen. Für den X11-Fork wurden diese Pakete verwendet.

| Bestandteil | Getesteter Stand |
| --- | --- |
| Plattform und Build-Tools | `platforms;android-34` und `build-tools;36.0.0` einschließlich eines auf dem Host ausführbaren `aidl` |
| Native Bibliothek | `ndk;29.0.14206865` aus `lorie/version.gradle`, CMake 3.22.1, Ninja, Bison, M4, Patch und Python 3 |
| ARM64 unter Ubuntu | LLVM 21 für r29. AntiGem selbst behält r27b mit LLVM 18. [Versionsauswahl](antigem-build-tools.md) ab lokalem Plugin 1.2.6. |
| Prüfung | `apksigner`, `zipalign`, `aapt2`, für den optionalen Terminalbefehl zusätzlich `dpkg-deb` |

**Auf Ubuntu ARM64** die beiden Programme aus dem [ARM64-Howto](antigem-ubuntu-arm64-build-tools.md) über `AAPT2` und `ZIPALIGN` auswählen. Im Test lief `aidl` aus dem Ubuntu-Paket `1:10.0.0+r36-4`. Die x86-64-Datei des separaten Test-SDK wurde dort als `aidl.x86_64` aufbewahrt und `build-tools/36.0.0/aidl` auf die ARM64-Datei verlinkt. Nur das Test-SDK wurde angepasst. Vor dem Bauen mit `file -L` die Architektur von `aidl` kontrollieren. Die App richtet Bison, M4 und diese AIDL-Anpassung bisher nicht selbst ein.

`ANDROID_HOME` muss auf das vorbereitete AntiGem-SDK zeigen. Liegen alle Pakete in einem SDK, genügt dieser Pfad. Bei zwei SDKs zusätzlich `X11_ANDROID_HOME` auf das vorbereitete X11-SDK setzen. Beide Projekte müssen dasselbe Android-Benutzerverzeichnis für den Schlüssel benutzen. Auf einem x86-64-Linux-Rechner verwendet der Aufruf standardmäßig die Programme aus den Android Build-Tools. Auf ARM64 vorher `ARM_WORK` wie im verlinkten Howto setzen.

```bash
(
    set -eu
    if [ "$(uname -m)" = aarch64 ]; then
        export AAPT2="${ARM_WORK:?}/out/bin/aapt2"
        export ZIPALIGN="$ARM_WORK/out/bin/zipalign"
    fi
    if [ -f ../antigem_languages/languages/de/de.json ]; then
        export ORG_GRADLE_PROJECT_devGermanPack="$(realpath ../antigem_languages/languages/de/de.json)"
    fi
    bash scripts/build_x11_dev.sh
)
```

Das [Build-Skript](../scripts/build_x11_dev.sh) installiert nichts und benötigt weder Root noch ein angeschlossenes Gerät. Automatische SDK- und JDK-Beschaffung sind für die Gradle-Aufrufe ausgeschaltet. Wrapper und Bibliotheken können beim ersten Lauf Netz benötigen. Mit vollständig vorbereiteten Caches erlaubt `GRADLE_OFFLINE=1` den Offline-Modus für Gradle. Für einen reinen Ubuntu-Test kann `X11_WITH_COMMAND=0` das zusätzliche Paket auslassen.

1. `:lorie-app:assembleSharedUidDebug -Px11DevArm64=true` baut die Begleit-App. Die IDE-Option `android.injected.build.abi` hatte im ersten Versuch [`android:testOnly`](https://developer.android.com/guide/topics/manifest/application-element#testOnly) gesetzt. Das verhindert den normalen Installationsweg. Die neue Option begrenzt die native Architektur direkt im Debug-Build.
2. `:shell-loader:buildCompanionPackage -Px11DevCommand=true` erstellt den optionalen Befehl für `/data/data/ai.antidev/files/usr`. Der Loader vergleicht vor dem Start den SHA-256-Fingerabdruck des X11-Signierers. Für Ubuntu entfällt dieser Weg.
3. Der App-Build erhält `-Px11DevApk` und bei Bedarf `-Px11DevDeb` sowie die lokalen Entwicklungsskripte. Der Testlauf liest beide Projekte. [Die APK-Prüfung](../scripts/tests/test_x11_pair.py) vergleicht Kennungen, Prozess, Berechtigungen, Signatur, `testOnly`, Startverknüpfung, native ARM64-Bibliothek, ZIP-Ausrichtung und den Inhalt der eingebetteten Pakete.

## Gerätetest steht aus

1. Erst nach Freigabe die geprüfte `app/build/outputs/apk/debug/antiGem-debug.apk` installieren. Auf dem Telefon des Nutzers waren zu Beginn nur `ai.antigem` und `ai.antigem.x11` installiert. Die Entwicklungsversion hat ein eigenes App-Datenverzeichnis.
2. Für den Test ein eigenes Ubuntu mit einem freien Namen wie `ubuntu-dev` verwenden. Die Apps können beide unter `/data/local/antigem` suchen. Die laufende Ubuntu-Installation der Beta mit Codex weder übernehmen noch beenden. Auch der X11-Socket unter `/tmp/.X11-unix` gehört zur jeweiligen Sitzung.
3. In **AntiGem Dev → Settings → X11 Desktop → Install bundled Termux:X11 Dev** die eingebettete App prüfen. Der Android-Installer öffnet sich erst nach dem Tippen. Vor der Bestätigung den Dev-Namen kontrollieren. Bei einer Warnung über einen falschen Build die installierte Beta unangetastet lassen.
4. Im Ubuntu-Chroot muss Schritt 2 als entbehrlich erscheinen. Im lokalen Terminal ist der Linux-Befehl getrennt auswählbar. Dort kann APT die Abhängigkeit `xkeyboard-config` aus dem X11-Repository beziehen.
5. Mit dem ursprünglichen Ubuntu-Verzeichnislink in der **Testinstallation** XFCE starten. Eingabe von Y, Z und Umlauten, Schließen, Wiederverbinden und Stoppen prüfen. Dann LXQt ebenso prüfen. Bei einem Wechsel des Test-Ubuntu sollte das Protokoll die erneute Tastaturübertragung zeigen. Bei Problemen die letzten Meldungen von Schritt 4 aufheben.

## Warum der Start vor dem Desktop abbrach

Die Fehlermeldung im früheren Build lautete „The Ubuntu chroot has no keyboard files (/usr/share/X11/xkb). Install the desktop (step 3) again.“ Beide Desktops benutzen denselben Startweg. Der X-Server läuft auf der Android-Seite. Er benötigt eine lokale Kopie der Ubuntu-Tastaturdaten im Ordner `files/x11/xkb`. Diesen Ordner bekommt der Server als `XKB_CONFIG_ROOT`, bevor die jeweilige Linux-Sitzung startet.

In diesem Ubuntu 26.04 war `xkb-data` bereits installiert. Der ursprüngliche Name `/usr/share/X11/xkb` war ein symbolischer Link auf `../xkeyboard-config-2`. Der alte Aufruf `tar -C /usr/share/X11 -cf - xkb` archivierte genau einen Verweis. Am Ziel fehlte das zugehörige Verzeichnis. Ein Fehler beim Kopieren führte zur gleichen Meldung wie ein fehlendes Paket.

Jarvis hat den Link als `/usr/share/X11/xkb.antigem-original` gesichert und am bisherigen Pfad einen echten Ordner mit den Daten angelegt. Diese Kopie kann bei einem Paket-Update von den Paketdateien abweichen. Den Link in die alte Position zurückzusetzen, während die bisherige Beta weiterverwendet wird, kann den Startfehler zurückbringen.

## Was AntiGem jetzt macht

1. [XkbFiles](../app/src/main/java/ai/antigem/data/x11/XkbFiles.kt) prüft `/usr/share/X11/xkb` und bei fehlenden oder unvollständigen Daten `/usr/share/xkeyboard-config-2`. Die Prüfung umfasst `rules/evdev`, `keycodes/evdev`, `types/complete`, `compat/complete` und `symbols/us`.
2. `tar -C "$xkb" -cf - .` betritt zuerst das gewählte Verzeichnis. Dadurch werden auch bei einem Verzeichnislink die Inhalte übertragen. Die von Jarvis vorgeschlagene [Option `-h` von GNU tar](https://www.gnu.org/software/tar/manual/tar.pdf#page=157) würde auch weiteren Links innerhalb des Baums folgen. Der Root-Befehl hier beschränkt das auf den Einstieg.
3. Der Empfänger entpackt in einen temporären App-Ordner, prüft die Zielpfade und erzeugt interne Dateiverweise wie `rules/xorg → base` als eigenständige Dateikopien. Erst nach Prüfung des Ergebnisses wird die neue Kopie übernommen.
4. Beim nächsten Start des X-Servers wird die Kopie nur wiederverwendet, wenn Pfad und Erstellungszeit des ausgewählten Ubuntu übereinstimmen und die fünf geprüften Dateien vorhanden und gefüllt sind. Nach erfolgreicher Desktop-Installation wird die Kopie beim nächsten Start erneuert.
5. Die App unterscheidet unvollständige Ubuntu-Daten, Übertragungsfehler und Speicherfehler. Bei einem Kopierfehler zeigt das Protokoll von Schritt 4 den konkreten Fehler.

## Selbst prüfen, ohne die Reparatur zu ändern

Der folgende Bash-Block liest nur die Dateinamen und die installierte Paketversion. Er startet keine Oberfläche. Wenn der Backup-Link existiert, prüft er ihn mit und ohne Auflösung des Verzeichnisses.

```bash
(
    set -euo pipefail
    dpkg-query -W xkb-data
    cd /usr/share/X11
    for name in xkb xkb.antigem-original; do
        [ -d "$name" ] || continue
        printf '\n%s zeigt auf %s\n' "$name" "$(readlink -f "$name")"
        printf 'Einträge beim Archivieren des Namens   '
        tar -cf - "$name" | tar -tf - | wc -l
        printf 'Einträge beim Archivieren des Inhalts '
        tar -C "$name" -cf - . | tar -tf - | wc -l
    done
)
```

| Geprüfte Daten | Quelle | Ergebnis der neuen Übertragung |
| --- | --- | --- |
| Ubuntu 26.04, `2.46-2` | Ursprünglicher Link, Jarvis’ Kopie und direktes Paketverzeichnis | Je 293 Dateien, 3 Dateiverweise und 22 Verzeichnisse einschließlich des Wurzeleintrags. Insgesamt 318 Einträge. |
| [Ubuntu 24.04, `2.41-2ubuntu1`](https://packages.ubuntu.com/noble/xkb-data) | Offizielles Paket in einem isolierten Ordner entpackt | 290 Dateien, 3 Dateiverweise und 23 Verzeichnisse. Insgesamt 316 Einträge. |

Ein Vergleich mit Jarvis’ vorgeschlagenem Aufruf mit `-h` bestätigte alle 318 Einträge des gesicherten Ubuntu-26.04-Links. Die Anzahl hängt von der Paketversion ab. Für alle vier Quellen wurden die Dateiinhalte einschließlich der drei Verweise bytegenau verglichen. `xkbcomp` kompilierte die Layouts `de`, `at` und `us` aus jeder Kopie. Ein leerer Suchpfad scheiterte wie erwartet. Mit [libxkbcommon und explizitem Suchpfad](https://xkbcommon.org/doc/current/group__context.html) wurden zusätzlich die Regelsätze `evdev`, `base` und `xorg` mit allen drei Layouts geprüft. Die Tasten Y und Z lagen in allen 36 Kombinationen an den erwarteten Stellen.

Die [sechs automatisierten Tests](../app/src/test/java/ai/antigem/data/x11/XkbFilesTest.kt) verwenden temporäre Testdaten, `/bin/sh` und `tar`. Im [Build-Howto](antigem-ubuntu-arm64-build-tools.md) sind sie über `--tests 'ai.antigem.data.x11.*'` enthalten. Der grafische Start und die Eingabe am Gerät stehen noch aus.
