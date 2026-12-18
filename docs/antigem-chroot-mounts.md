# Ubuntu-Chroot in AntiGem – schreibgeschützter Speicher und fehlende Freigabe

Untersuchung vom 13.12.2026 für `standalone-dev`, Basis `464aa0b8`. [Zurück zur Integrationsanalyse](antigem-integration.md). Ausgangsbefund vor der Korrektur. Der Code auf `standalone-dev` enthält inzwischen die unten beschriebene Änderung. Die laufende Installation und ihre Mounts wurden nicht verändert.

## Was die beiden Pfade bedeuten

| Pfad in der laufenden Ubuntu-Sitzung | Erwartung | Festgestellt |
| --- | --- | --- |
| `/sdcard` | Android-Speicher mit aktiviertem „Read-only /sdcard“ | Eigener FUSE-Mount mit `ro,nosuid,nodev,noexec,noatime`. Schreibzugriff für den aktuellen Nutzer verneint. |
| `/sdcard/AntiGem` | Unterordner dieses Speichers | Existiert auf dem schreibgeschützten Mount. |
| `/home/ubuntu/AntiGem` | Gesonderte Freigabe von `/storage/emulated/0/AntiGem` mit `rw` | Kein eigener Mount. Leeres, für den aktuellen Nutzer beschreibbares Verzeichnis auf dem Ubuntu-Root-Dateisystem (F2FS). Andere Geräte- und Inode-Kennung als `/sdcard/AntiGem`. |
| `/home/ubuntu/projects/Android/antigem` | Entwicklung im Ubuntu-Dateisystem | F2FS mit `rw`, außerhalb des Freigabeziels. |

Die Prüfung benutzte die Mount-Tabelle, Verzeichnismetadaten und `test -w`. Es wurde keine Schreibprobe ausgeführt. Solange `/home/ubuntu/AntiGem` nicht gemountet ist, landen Dateien dort nur in Ubuntu. Ein späterer Mount verdeckt vorhandene Dateien an diesem Ziel, solange er aktiv ist. Nach erfolgreicher Einbindung würden Änderungen über die Freigabe die echten Android-Dateien betreffen.

## Warum /sdcard schreibgeschützt ist

In **Settings → Where agents run → Ubuntu chroot → Manage → Settings** sind auf dem Bild „Phone storage at /sdcard“ und „Read-only /sdcard“ aktiv. Die gelesene Konfiguration in `/.antigem/chroot.conf` bestätigt `NS_MODE=private`, `SDCARD=1`, `SDCARD_RO=1` und `STORAGE=1`.

[sdcard_bind](../app/src/main/assets/chroot/chrootctl.sh#L258) bindet den Speicher ein und setzt den Mount mit `remount,bind,ro` auf nur lesbar. Auch ein Prozess mit UID 0 kann über diesen schreibgeschützten Mount keine gewöhnlichen Dateiänderungen vornehmen. [do_mounts](../app/src/main/assets/chroot/chrootctl.sh#L359) unterdrückt in diesem Fall die allgemeine Freigabe von `/storage`, selbst wenn die entsprechende Einstellung gespeichert ist. So bleibt kein zweiter allgemeiner Zugriff auf den Telefonspeicher offen.

Die einzeln konfigurierte Freigabe wird [separat ausgewertet](../app/src/main/assets/chroot/chrootctl.sh#L386). Es ist kein Abschalten des allgemeinen Schreibschutzes erforderlich, um ihre Verarbeitung zu untersuchen. Ob nach einem erfolgreichen Mount die Android-Dateirechte das Schreiben durch den Ubuntu-Nutzer erlauben, bleibt separat zu testen.

## Warum die einzelne Freigabe fehlt

1. [ChrootConfig.toConf](../app/src/main/java/ai/antigem/data/local/chroot/ChrootModels.kt#L57) serialisiert eine Liste mit Semikolon als Trenner zwischen Ordnern. Jedes Element hat das Format `Quelle|Ziel|Modus`. [ChrootManager](../app/src/main/java/ai/antigem/data/local/chroot/ChrootManager.kt#L206) prüft Pfade vor dem Speichern.
2. Tatsächlich gespeichert war `/storage/emulated/0/AntiGem|/home/ubuntu/AntiGem|rw`. Die Konfigurationsdatei endet mit einem Zeilenumbruch. Ihr Änderungszeitpunkt lag vor dem Start des aktuellen Namespace-Halters.
3. Der Mount-Namespace der untersuchten Shell entsprach dem Eintrag in `/.antigem/run/holder.ns`. In der Mount-Tabelle gab es keinen Eintrag für das Freigabeziel. Das Feld „Shared folders“ zeigt die Konfiguration. Die Liste „Mounts“ stammt aus dem [aktuellen Status](../app/src/main/java/ai/antigem/data/local/chroot/ChrootManager.kt#L569).
4. Das Startprotokoll `/.antigem/run/holder.log` enthielt genau die Meldung `skipping bind, not a folder path:` mit leerem Quellpfad. Diese Meldung entsteht bei der [Pfadprüfung](../app/src/main/assets/chroot/chrootctl.sh#L303), bevor der eigentliche Bind-Mount versucht wird.
5. Die Shell-Ausdrücke unmittelbar davor liefern in mksh einen leeren Quell- und Zielpfad. Ein isolierter Test mit derselben Eingabe reproduzierte die Meldungsursache. [Android verwendet mksh als System-Shell](https://android.googlesource.com/platform/system/core/+/refs/heads/main/shell_and_utilities/README.md). Getestet wurde eine temporär entpackte Ubuntu-Version von mksh, ohne Systeminstallation.

## Reproduktion ohne Root oder Mount

Nur die Zeichenkettenverarbeitung aus [do_mounts](../app/src/main/assets/chroot/chrootctl.sh#L290) und [backup_tar](../app/src/main/assets/chroot/chrootctl.sh#L937) verwenden. Der folgende Ausschnitt schreibt in die Standardausgabe. In jeder zu prüfenden Shell separat ausführen.

```sh
e='/storage/emulated/0/AntiGem|/home/ubuntu/AntiGem|rw'
bsrc=${e%%|*}
brest=${e#*|}
bdst=${brest%%|*}
bmode=${brest#*|}
bt=${e#*|}
bt=${bt%%|*}
printf 'src=<%s> dst=<%s> mode=<%s> backup=<%s>\n' "$bsrc" "$bdst" "$bmode" "$bt"
```

| Shell | Quelle und Ziel | Modus | Ziel für die Backup-Ausnahme |
| --- | --- | --- | --- |
| mksh R59 | beide leer | gesamtes Element | leer |
| Dash | beide vollständig | `rw` | `/home/ubuntu/AntiGem` |
| Bash 5.3 | beide vollständig | `rw` | `/home/ubuntu/AntiGem` |

Bei mksh hat der ungeschützte senkrechte Strich in diesen Mustern eine Sonderbedeutung. Im isolierten Gegenversuch mit wörtlichem Trennzeichen (`\|` in den Mustern) ergaben alle drei Shells die erwarteten Felder. Der Ausschnitt zeigt den ursprünglichen Fehler.

### Auswirkung auf Sicherungen

[backup_tar](../app/src/main/assets/chroot/chrootctl.sh#L937) zerlegt den Eintrag nochmals. Bei leerem Ziel fehlt der vorgesehene Ausschluss `./home/ubuntu/AntiGem/*`. Daraus allein folgt keine Aussage über den Inhalt bisheriger Sicherungen. Die Korrektur unten behandelt nun beide Stellen. Der Test prüft die Archivliste mit entbehrlichen Testdaten.

### Korrektur und Tests auf standalone-dev

Start und Sicherung verwenden jetzt `for_each_bind` mit einem wörtlichen Trennzeichen. Nur `ro` und `rw` sind zulässig. Falls der Nur-Lese-Remount fehlschlägt, wird der neu eingebundene Ordner wieder ausgehängt. „Mounts“ vergleicht konfigurierte Ziele mit den tatsächlichen Mountpunkten und zeigt auch eine Abweichung im Modus. Ein Treffer belegt den Mountpunkt, die Schreibrechte des Ubuntu-Nutzers hängen zusätzlich vom Dateisystem ab.

`python3 scripts/tests/test_chroot_shares.py -v` prüft die Shellfunktionen mit simulierten Mounts und einem echten temporären TAR-Archiv. Für eine entpackte mksh `MKSH=/pfad/zu/mksh` voranstellen. Bash, Dash und mksh R59 bestanden alle sechs Fälle. Zwei JVM-Tests in `ChrootShareTest` prüfen ungültige Modi und die Zuordnung zum richtigen Ubuntu. Beide liefen auch im Gradle-Test der App.

### Noch am Gerät zu prüfen

- Einzelne und mehrere Freigaben, Leerzeichen und eckige Klammern im Quellpfad, `ro`, `rw`, ungültige Einträge und verschachtelte Ziele prüfen. Ein fehlerhafter Eintrag darf weitere korrekte Freigaben nicht verhindern.
- Aktuellen Status und gespeicherte Freigaben in der UI unterscheiden. Einen fehlenden Mount erkennbar machen, bevor jemand Dateien im ungemounteten Ziel ablegt.
- [ChrootManager.ctlFile](../app/src/main/java/ai/antigem/data/local/chroot/ChrootManager.kt#L269) übernimmt eine geänderte Asset-Datei aus der installierten App. Bei laufendem privatem Namespace kehrt [start_mounts](../app/src/main/assets/chroot/chrootctl.sh#L400) früh zurück. Ein Neustart der Bridge allein baut die Mounts daher nicht neu auf. Ein vollständiger Stopp würde auch die laufende Codex-Sitzung betreffen.
- Erst in einer separaten Testsitzung mit entbehrlichen Dateien Android- und Ubuntu-Sicht, Lese- und Schreibrechte sowie Sicherung und Wiederherstellung prüfen. Die allgemeine `/sdcard`-Freigabe soll dabei schreibgeschützt bleiben.

### Passive Werkzeugprüfung

Die Android-Entwicklung verwendet für Status und Bestandsabfrage `exec-running`. Der Aufruf setzt im privaten Modus einen vorhandenen Namespace und im globalen Modus vorhandene Mounts voraus. Bei gestopptem Ubuntu bricht er ab, ohne `start_mounts` aufzurufen. Die Statusabfrage kopiert auch keine Setup-Dateien. Die Shelltests simulieren beide Modi ohne Root-Zugriff und prüfen, dass die Abfrage weder die Shell-Auswahl noch die Rechte von `/tmp` verändert.
