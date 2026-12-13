# XFCE und LXQt starten trotz XKB-Verzeichnislink

[Übersicht](antigem-integration.md) · [Teststand](antigem-teststand.md) · [Arbeitsstand sichern](antigem-sichern.md)

**Stand 13.12.2026.** Die Korrektur für die Tastaturdateien steckt in AntiGem auf `standalone-dev`, Commit `c83c95b1`. Die installierte Beta nutzt weiterhin die funktionierende Kopie, die Jarvis im Ubuntu-Chroot angelegt hat. Den Ordner und den gesicherten Link vorerst beide liegen lassen. Für diesen Fehler ist keine Desktop-Neuinstallation erforderlich.

## Offen – Termux:X11 für AntiGem Dev

- [ ] **Auf den Fork warten.** Der Nutzer forkt [antigem/termux-x11](https://github.com/antigem/termux-x11) selbst und gibt Bescheid, sobald er verfügbar ist. Erst danach in diesem Fork einen eigenen Branch mit der Endung `-dev` verwenden. Änderungen einzeln dokumentieren.
- [ ] **Dev-Paket und gemeinsamen Prozess abgleichen.** Die unten genannten Werte in der Build-Variante für die Begleit-App prüfen. Die regulären Pakete und die laufende Beta erhalten.
- [ ] **Dev-APKs zusammen prüfen.** Beide mit demselben lokalen Debug-Schlüssel signieren und Paketkennungen, Manifest, Prozess, Zertifikate und Zugriffsrechte der beiden APKs vergleichen. Keine Signierschlüssel ins Repository oder in die Quellsicherung aufnehmen.
- [ ] **Schritt 1 in AntiGem Dev prüfen.** Der heutige Download verweist auf das reguläre Release. Vor einem Installationsversuch sicherstellen, dass die Dev-App das passende Paket auswählt und keine vorhandene App ersetzt.
- [ ] **Gerätetest nach Absprache.** In einem getrennten Ubuntu erst XFCE und dann LXQt starten. Tastatureingabe einschließlich Y/Z und Umlauten, Schließen und Wiederverbinden sowie Wechsel zwischen den beiden Ubuntu-Installationen prüfen. Die laufende Codex-Sitzung erhalten.

| Merkmal | Reguläre ARM-App | Ziel für die Dev-Variante |
| --- | --- | --- |
| AntiGem | `ai.antigem` | `ai.antidev` |
| Termux:X11 | `ai.antigem.x11` | `ai.antidev.x11` |
| Gemeinsame Android-UID im Manifest und Name des Prozesses | `ai.antigem` | `ai.antidev` |

Der [X11-Manager](../app/src/main/java/ai/antigem/data/x11/X11DesktopManager.kt) bildet die Paketkennung mit `BuildConfig.APPLICATION_ID + ".x11"`. Die Start-Schaltfläche setzt dieselbe Android-UID voraus. Das [AntiGem-Manifest](../app/src/main/AndroidManifest.xml) verwendet dafür die jeweilige App-ID. Beim geprüften Stand der Begleit-App setzt der [Build des Moduls lorie-app](https://github.com/antigem/termux-x11/blob/master/lorie-app/build.gradle) bereits einen Debug-Platzhalter für `ai.antidev`. Die App-ID, die Prozessprüfung und das [sharedUid-Manifest](https://github.com/antigem/termux-x11/blob/master/lorie-app/src/sharedUid/AndroidManifest.xml) enthalten weiterhin die regulären Werte. Beim Fork den dann aktuellen Stand erneut prüfen. [Android-Dokumentation zu gemeinsamen Benutzerkennungen](https://developer.android.com/guide/topics/manifest/manifest-element#uid)

Der Fork gehört zum gemeinsamen Gerätetest der beiden Dev-Apps. Die Übertragung der Tastaturdateien lässt sich unabhängig davon im AntiGem-Quellbaum prüfen.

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
