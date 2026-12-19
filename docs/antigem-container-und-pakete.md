# Mehrere Linux-Container und Pakete in AntiGem

19.12.2026 · `standalone-dev` auf Basis von 2.0.9 Final · [Gerätetest](antigem-teststand.md) · [Roadmap](antigem-droidspaces-plan.md)

**Dein vorhandenes Ubuntu bleibt erhalten.** Unter **Where agents run → Droidspaces-Engine** hat jeder Gast eine eigene Zeile. Der Name ist entscheidend, denn zwei Instanzen derselben Ubuntu-Version können gleichzeitig laufen. Die App benötigt die separate Droidspaces-APK nicht.

## Containeroptionen

Unter **Where agents run → Droidspaces-Engine** den Namen antippen und **Containeroptionen** öffnen. Das funktioniert auch im Stillstand. Es öffnet weder eine Shell noch ändert es den Workspace. Für die Bedienung muss das AntiGem-Linux ausgewählt sein, dessen Projektordner bei der Einrichtung zugeordnet wurde. Auch das erste Canary-Ubuntu mit dem Namen `ubuntu-2404` wird erkannt.

| Ich möchte … | So geht es |
|---|---|
| die aktuelle Auslastung sehen | Beim laufenden Gast zeigt die Übersicht PID, systemd-Zustand, Laufzeit, IPv4, RAM, wirksames RAM-Limit, CPU und freien Platz im Gast. Der runde Pfeil fragt den aktuellen Stand erneut ab. |
| sehen, was im Gast läuft | **Prozesse** zeigt bis zu 100 PIDs und Programmnamen aus der Sicht des Linux-Kontos. Auch kurzlebige Prozesse der Abfrage können auftauchen. Befehlsargumente bleiben ausgeblendet. |
| Änderungen vornehmen | Arbeit speichern, einen verbundenen IDE-Workspace trennen, zurück zur Gastkarte und diesen Gast stoppen. Die Bestätigung zeigt Name, PID und offene Gastterminals. Ein Stopp beendet auch laufende Dienste und Builds. **Container neu starten** verbindet Stopp und manuellen Start. |
| den Rechnernamen oder DNS ändern | **System und Netzwerk** öffnen. Der Hostname ändert den Namen in Linux. Der Container behält seine Kennung. Bis zu drei IPv4-Adressen durch Kommas trennen oder das Feld für die Vorgabe der Engine leeren. NAT und Isolation bleiben erhalten. |
| den Speicherverbrauch begrenzen | Auf unterstützten Kerneln im selben Menü das RAM-Limit in MiB eintragen. Das Feld leeren, um die Grenze aufzuheben. Bei Builds genügend Platz für Gradle und Compiler lassen. Nach dem Start das aktive Limit in der Übersicht prüfen. |
| Werkzeuge installieren | **Einstellungen → Pakete und Werkzeuge** öffnen und das gewünschte System wählen. Die Gastkarte enthält einen Hinweis auf diese gemeinsame Auswahl. |

### Freigaben

Das gesamte `~/projects` bleibt an das bei der Einrichtung gewählte AntiGem-Linux gebunden. Wer im Gast dort Dateien löscht, löscht sie auch im Chroot. Die angezeigte Quelle und das Ziel `/home/ubuntu/projects` oder `/home/debian/projects` helfen beim Vergleich.

Im angehaltenen Gast unter **Freigaben** den gesamten Android-Speicher über `/sdcard` oder einzelne vorhandene Ordner wählen. Für **Download** ist das Ziel zum Beispiel `/mnt/Download`. Die erste Einzelauswahl entfernt das Häkchen bei `/sdcard`. Mit allen Häkchen aus trennt man die Android-Freigaben. **Speichern**, die Auswahl prüfen und bestätigen. Anschließend den Gast starten und die Ansicht erneut öffnen.

Android-Freigaben sind schreibgeschützt. Android kann zusätzlich das Lesen einschränken. Die laufende Ansicht prüft den Einhängepunkt und ob das normale Linux-Konto den Ordner auflisten kann und Schreibrechte meldet. Einzelne Dateien können weitere Einschränkungen haben. Für den Projektordner gibt es auf der Gastkarte zusätzlich den echten Schreibtest mit temporärer Datei.

### Sicherung und Wiederherstellung

**Jeder Image-Gast hat einen lokalen Sicherungsplatz.** Das Abbild enthält die Linux-Konten, private Daten, installierte Programme und alle Dateien innerhalb des Gastdateisystems. Die Konfiguration und extern eingebundene Ordner wie `~/projects` und `/sdcard` bleiben beim Wiederherstellen auf ihrem aktuellen Stand. Sichere Projekte zusätzlich. Die lokale Kopie kann bei einem Verlust des Handys oder des gesamten Gastverzeichnisses ebenfalls verloren gehen.

1. Den Gast stoppen und **Containeroptionen → Sicherung und Wiederherstellung** öffnen. Der belegte Platz auf dem Handy kann viel kleiner als die maximal mögliche Abbildgröße sein. Für den Vorgang braucht es Platz für eine weitere Kopie.
2. **Sicherung erstellen** wählen, bestätigen und die App geöffnet lassen. Erst nach der Prüfung erscheinen Datum und Größe. Für das Ersetzen einer vorhandenen Sicherung den exakten Containernamen eintippen.
3. Zum Zurücksetzen **Linux wiederherstellen** wählen. Dabei gehen nach der Sicherung im Gast entstandene Änderungen verloren. Namen eingeben, bestätigen und erst nach Erfolg wieder starten. Die Sicherung bleibt erhalten.
4. **Sicherung löschen** entfernt nach Namensbestätigung nur die lokale Kopie. Der Container bleibt bestehen.

Der Helfer aus der APK arbeitet im privaten Gastverzeichnis. Er sperrt den Start in AntiGem, prüft Zustand und Abbild vor dem Austausch erneut und kopiert nur belegte Bereiche. Die Kopie `.antigem-rootfs.v1` enthält am Ende eine Prüfsumme. Sie ist für die Wiederherstellung desselben Gasts vorgesehen und enthält sensible Daten. Verzeichnisinstallationen erhalten keine Abbildaktionen. Für eine portable Sicherung, Größenänderung oder Migration ist ein eigener Ablauf vorgesehen.

## Einen weiteren Gast erstellen

1. Vor dem ersten Start die Projekte sichern. Ein normal eingerichteter Gast kann das **gesamte `~/projects` des ausgewählten Ubuntu-Chroot** lesen, ändern und löschen. Zwei Gäste haben eigene Systemdateien und Paketdatenbanken, sehen aber dieselben Projekte. Den Pfad im Dialog prüfen. Android-Speicher wird nach Möglichkeit schreibgeschützt eingebunden.
2. **Container erstellen** antippen. Die Suche findet auch die Systemversion oder die Quelle. Bei einer Netzwerkstörung können die anderen Quellen weiter Ergebnisse liefern. Die Liste lässt sich neu laden. Bei Problemen mit dem Network Interceptor die [Netzwerkhinweise](antigem-droidspaces.md#wenn-die-distributionsliste-nicht-lädt) beachten.
3. Für einen ersten Versuch bei **Linux Containers** nach **Ubuntu noble** suchen. Alternativ im Droidspaces-Katalog **Ubuntu 24.04 Minimal** wählen. Über **URL · SHA-256** die Downloadadresse und die erwartete Prüfsumme ansehen.
4. Einen eindeutigen Namen wie `ubuntu-build` vergeben. AntiGem schlägt bei belegten Namen einen freien Namen vor. Kleinbuchstaben, Zahlen und Bindestriche sind erlaubt. Mit einem Buchstaben beginnen, ohne Bindestrich abschließen, höchstens 32 Zeichen verwenden.
5. Die Option **Privilegierter Container ohne Benutzer-Namespace** für den üblichen Betrieb ausgeschaltet lassen. Der Standard nutzt einen eigenen Benutzer-Namespace und NAT. Bei Loop- und ext4-Unterstützung sind 16, 32, 64 oder 128 GiB möglich. Die angegebene Größe ist die Obergrenze eines wachsenden Abbilds. Das Verzeichnis hat keine eigene Größenbegrenzung.
6. Installieren und auf das Ende der Prüfung warten. Der neue Gast bleibt zunächst gestoppt. Erst aus seiner eigenen Zeile heraus starten. Schreibzugriff und die **IDE-Bridge in diesem Container** mit den entsprechenden Schaltflächen testen.

### Woher kommen die Abbilder?

Die [Droidspaces-Anleitung im dev-Zweig](https://github.com/ravindu644/Droidspaces-OSS/blob/236271139743997141a1cf079a6b6eff5b879152/Documentation/Usage-Android-App.md#L58-L62) nennt die beiden vorinstallierten Quellen.

| Quelle | Adresse |
| --- | --- |
| Droidspaces | <https://raw.githubusercontent.com/Droidspaces/Droidspaces-rootfs-builder/refs/heads/main/rootfs.json> |
| Linux Containers | <https://raw.githubusercontent.com/Droidspaces/linuxcontainers-mirror/refs/heads/main/rootfs.json> |

Eigene Kataloge im gleichen JSON-Format mit Name und HTTPS-Adresse hinzufügen. Sie bleiben auf dem Gerät gespeichert und lassen sich wieder aus der Liste entfernen. Das Entfernen einer Quelle lässt bereits installierte Systeme unverändert. Nur vertrauenswürdige Herausgeber auswählen. Die Prüfsumme belegt die Übereinstimmung mit dem Katalog. Dessen Herausgeber kann sowohl das Archiv als auch die Prüfsumme austauschen.

Die App filtert nach ARM64 und unterstützt aktuell Installationsprofile für **Ubuntu 22.04, 24.04, 26.04 sowie Debian 12 und 13**. Den Filter **Nur unterstützte Abbilder** ausschalten, um weitere Distributionen samt Grund der Sperre zu sehen. Für OpenWrt und Alpine fehlen passende Konto-, Init- und Paketabläufe. Ein passender Name allein genügt auch bei Ubuntu und Debian nicht. AntiGem prüft Dateigröße bis 2 GiB, SHA-256 und nach dem Entpacken Systemversion, Konto, systemd und benötigte Werkzeuge. Fehler brechen die Einrichtung ab, bevor der Container in der Liste erscheint.

## Sicher das richtige System treffen

### „Use this“ und „Manage workspace“ verstehen

Auf dem Testgerät steht `ubuntu-26.04` unter **Where agents run → Ubuntu chroot**. Die beiden Einträge `ubuntu-2404` und `debian-13` gehören zur **Droidspaces engine**. Ein grünes „Running“ bedeutet, dass das System läuft. Für die Auswahl sind zwei weitere Angaben wichtig.

| Anzeige | Was sie bedeutet |
| --- | --- |
| **Phone default** / **Lokaler Standard** | Das Ubuntu, das AntiGem dauerhaft für die lokale Bridge, die lokalen Agentendienste und das normale Terminal auswählt. Unter „Where agents run“ steht dort „in use“. |
| **Active workspace** / **Aktive Arbeitsumgebung** | Das aktuelle Ziel für IDE, Dateien, Run und das Standardterminal. Bei verbundenem Gast trägt dieser die Markierung. Das bisherige Chroot bleibt als lokaler Standard gespeichert. |

Im Terminal auf das Sitzungssymbol neben dem Blitz tippen und **Manage workspace** (auf Deutsch **Arbeitsumgebung verwalten**) öffnen. Die Übersicht enthält beide Listen. Über **Manage** kommst du in die jeweilige Verwaltung. Das Antippen einer Zeile allein ändert keine Zuordnung.

| Dein Ziel | Dein Weg |
| --- | --- |
| Den Gast verlassen und im bisherigen Chroot weiterarbeiten | Oben **Disconnect / Trennen** wählen und die Rückfrage bestätigen. Offene Gast-Terminals und der Container laufen weiter. |
| Ein anderes registriertes Chroot als Standard verwenden | Nach dem Trennen beim gewünschten Chroot **Als lokalen Standard festlegen** wählen, Pfad und Konto prüfen. Bei einem aktiven PC oder Server zuerst unter **Where agents run** zum Telefon zurückkehren. |
| Ein weiteres Chroot finden oder installieren | Im neuen Terminaldialog **Install another / find existing** öffnen. **Zur Liste hinzufügen** registriert ein gefundenes AntiGem-System. Eine Neuinstallation aus diesem Dialog lässt den bisherigen Standard ebenfalls bestehen. Du kannst anschließend den Wechsel prüfen oder abbrechen. |
| Einmalig mit einem anderen System arbeiten | Unter **Neue Sitzung** das gewünschte System wählen. Die Verwaltungsseite eines Chroots hat außerdem einen eigenen Terminalknopf für genau diese Installation. |
| Einen Gast auswählen | Beim Gast **Manage** öffnen, den Gast bei Bedarf starten und beim eingerichteten Benutzer **Als Arbeitsumgebung verwenden** wählen. |

**Warum steht auf der alten Seite „Use this“?** In **Where agents run → Ubuntu chroot → Install another / find existing** übernimmt „Use this“ eine gefundene Installation mit AntiGem-Manifest direkt als lokalen Standard. Dazu speichert AntiGem unter anderem den Pfad und das Benutzerkonto und bietet an, die App neu zu öffnen. Ist bereits „in use“ beim gewünschten Ubuntu zu sehen, brauchst du diesen Schritt nicht. Bei mehreren registrierten Installationen gibt es dort auch Auswahlkreise für den Pfad. Ein dort ausgewählter Pfad wird für die Bridge beim Neustart wirksam. Eine aktive DS-Verbindung vorher trennen. „Adopt“ ist eine gesonderte Übernahme eines fremden oder älteren Linux-Systems, bei der AntiGem Prozesse anhalten und das Konto anpassen kann.

**Vor „Wechseln und neu öffnen“** die Arbeit in allen Fenstern sichern. Diese Bestätigung prüft die gewählte Installation erneut, beendet bei einem Chroot-Wechsel die bisherige lokale Bridge und öffnet AntiGem neu. Laufende Agenten und Terminals können enden. Bei ungespeicherten IDE-Änderungen ist die Bestätigung gesperrt. Abbrechen behält den bisherigen Standard. Ein gerade hinzugefügtes Ubuntu bleibt in der Liste.

**Der Projektordner bleibt beim ursprünglichen Chroot.** Die vorhandenen Container verwenden den beim Einrichten gespeicherten Pfad und Eigentümer von `~/projects`. Beim Wechsel auf ein zweites Chroot kopiert AntiGem weder Projekte noch Build-Tools. Bei einer abweichenden Freigabe kann die Gastprüfung fehlschlagen. Dann das ursprüngliche Ubuntu wieder als lokalen Standard wählen. Für einen zweiten Terminal-Tab reicht die einzelne Fensterauswahl.

### Ein Fenster im anderen Ubuntu öffnen

Auf `standalone-dev` im Terminal neben dem Blitz auf das Sitzungssymbol tippen. Dieselben Ziele stehen in der Seitenleiste. **Der Stern markiert die Arbeitsumgebung.** Das normale Plus in der Seitenleiste öffnet das Standardterminal. Bei aktivem Gast ist das eine weitere Shell im Gast.

| Was möchtest du tun? | So geht es |
| --- | --- |
| Trotz aktivem Gast zweimal ins bisherige Ubuntu wechseln | Unter **Neue Sitzung** die Zeile mit **Chroot · ubuntu** antippen. Das Menü erneut öffnen und dieselbe Zeile wählen. Beide Fenster erscheinen unter **Offene Sitzungen**. |
| Eine einzelne Shell im Gast starten | Auf den Containernamen mit **Droidspaces · ubuntu** tippen. Ohne bekanntes Ziel **Neue Droidspaces-Shell** wählen. |
| Zu einem laufenden Codex zurückkehren | Unter **Offene Sitzungen** das vorhandene Fenster wählen. Am Präfix **DS** oder **Chroot** erkennst du das System auch bei geändertem Fenstertitel. |
| Die Arbeitsumgebung wechseln | **Arbeitsumgebung verwalten → Trennen** wählen und die Rückfrage bestätigen. Ungespeicherte Änderungen vorher sichern. Der Container und seine offenen Terminals laufen weiter. Bei Bedarf einen anderen Gast auswählen und **Als Arbeitsumgebung verwenden** antippen. |

Ein einzelnes Fenster ändert weder IDE, Dateien und Run noch andere Terminals. Die Schnellbefehle einer lokalen Shell gehören zu ihrem System. Die automatische Git-Auswahl im Terminal erfordert eine passende IDE-Verbindung und steht in Gast-Tabs noch aus.

Termux lässt sich bei eingerichteter Shell direkt öffnen, durch langes Drücken mit Bash. Ein fehlendes Termux ist ausgegraut. Der Eintrag **SSH** erscheint bei aktivierter SSH-Shell. Das Öffnen des Menüs startet keinen Container und führt keinen Kerneltest aus.

Als Gastziele erscheinen der aktive Workspace und gegebenenfalls ein anderer bekannter Gast. Dafür bevorzugt AntiGem den aktuellen Gast-Tab, dann den zuletzt bestätigten Gast. Ist das Ziel mehrdeutig oder der Gast inzwischen neu gestartet, den aktuellen Prozess in der Verwaltung auswählen. So überprüfst du direkt in jedem Fenster, welches Ubuntu läuft.

```sh
hostname
cat /etc/os-release
cat /proc/1/comm
id
```

Der zweite Ubuntu-Gast im Gerätetest meldete den vergebenen Namen, Ubuntu 24.04.5, `systemd` und UID 1000. Das bisherige Chroot meldet auf diesem Gerät Ubuntu 26.04, `init` und die Android-App-UID. Die **Build-Umgebungen** des ausgewählten Containers werden dort direkt ausgelesen. In einem frischen Gast können `ANDROID_HOME` und `JAVA_HOME` deshalb leer sein.

## Pakete und Werkzeuge

Öffne **Einstellungen → Pakete und Werkzeuge** oder **Settings → Packages and tools**. Dieser Eintrag ersetzt „Android Development“. Wähle zuerst ein Ziel. Die Auswahl gilt für diese Ansicht. Sie ändert weder deinen Standard noch den IDE-Workspace oder eine laufende Shell.

- **AntiGem Linux** listet registrierte Installationen mit Benutzer und Pfad. Der Zusatz „Lokaler Standard“ markiert die lokale Standardumgebung. Bei Termux als Standard gibt es einen eigenen PRoot-Einstieg.
- **Droidspaces** zeigt Name, Distribution und Status. Ein laufender Gast hat eine PID. Für einen angehaltenen Gast fragt die App vor dem Start nach. Er läuft nach dem Schließen des Menüs weiter. Die Schaltfläche zum Aktualisieren liest die Liste neu ein.
- **Ziel wechseln.** Schließe die Paketansicht und tippe ein anderes System an. Eine unbestätigte Paketauswahl wird verworfen. Bei geänderter PID, anderem Konto oder abweichender Projektfreigabe musst du das Ziel erneut prüfen.

| Bereich | Was du dort findest |
| --- | --- |
| [Build-Werkzeuge](#build-werkzeuge) oben | SDK-Plattformen, Build-Tools, NDK, CMake, JDK und die Einrichtung für Flutter und Node.js |
| Linux | Grundlagen, Git und SSH, Archive, Dateiverwaltung, Netzwerkdiagnose, eigene APT-Paketnamen und Updates |
| Entwicklung | Compiler, Python, Node.js, Go, Rust, Clang und Ninja. Beim lokalen Standard zusätzlich die Einrichtung von REA |
| ADB · USB | Pakete der Distribution für adb, fastboot und USB |
| Docker | Docker Engine, Compose und Podman mit Hilfsprogrammen |

Die Auswahl bleibt beim Wechsel der Gruppen erhalten. Vor dem Start die zusammengefasste Liste prüfen. Paketquellen und Versionen hängen vom jeweiligen System ab. Die App kann Pakete zur Installation anfordern. Für laufende Containerdienste im Gast müssen auch Kernel, cgroups, Speicher- und Netzwerktreiber passen. Paketskripte können Dienste starten. Die Auswahl ändert die Isolationsstufe des Gasts nicht.

Im Gast **sudo-Passwort einrichten** öffnen und das eigene Passwort dort zweimal eingeben. Es gibt kein allgemeines AntiGem-Passwort. Bei einer Paketaktion öffnet AntiGem ein separates Terminal für `sudo` und APT. Passwort nur dort eingeben. Die App speichert es nicht. Gast-APT verweigert Paketentfernungen und verwendet keine automatische Zustimmung. Bei einer einzelnen Installation kann APT selbst ohne weitere Rückfrage fortfahren. Der privilegierte Modus ändert die Isolation gegenüber Android. Auch in diesem Modus bleibt die Paketverwaltung an das Gastkonto gebunden.

**Check the tools** liegt bei den Build-Werkzeugen des lokalen Standards. Dort bleiben auch Projektprüfung und Test-APKs. Für ein anderes registriertes Ubuntu kann die Prüfung der Werkzeuge diese Chroot starten. Sie verwendet den eigenen Linux-Benutzer und die gebündelten Skripte. Bei einer Altinstallation ohne bekannte Benutzerkennung muss die Verwaltung zuerst das System erkennen. Eine Gast-IDE ist für die Versionsauswahl entbehrlich. Sie liefert zusätzliche Angaben aus dem geöffneten Projekt.

**Verwaltung und Installation.** Passwort, Freigaben und Containerverwaltung bleiben unter „Where agents run“. ADB Connect übernimmt weiterhin das Koppeln, die REA-Seite verwaltet Agentenzugriff und Werkzeuggruppen. REA und die Reparatur der Telefon-ADB-Verbindung sind an den lokalen Standard gebunden. Bei Termux stehen die REA- und ADB-Einrichtung direkt unter der Zielzeile. Im Servermodus bietet die Paketverwaltung nur den Bereich **Server · ADB** an. Die Ersteinrichtung neuer Systeme, Agenten, Plugins und der Desktop behalten ihre eigenen Abläufe.

## Die IDE mit einem Gast verbinden

1. **Where agents run → Droidspaces-Engine** öffnen und den gewünschten laufenden Container antippen. Das normale Konto des Systems auswählen, etwa `ubuntu`. Bei einem bereits eingerichteten, passenden Gast ist keine Neuinstallation nötig.
2. **Als Arbeitsumgebung verwenden** wählen. Im vorigen Build auf `standalone` heißt die Schaltfläche **IDE mit diesem Container verbinden** und betrifft dort nur die IDE. AntiGem prüft den Schreibzugriff mit einer temporären Datei in der Projektfreigabe. Die separate Schaltfläche für den kurzen Bridge-Test prüft die Verbindung einmalig.
3. Nach der Erfolgsmeldung zur IDE wechseln. In der Kopfzeile muss zum Beispiel **DS · ubuntu@ubuntu-2404** stehen. Die Projektliste und die offenen Tabs gehören zu diesem Gast. Die bisherigen Editor-Tabs bleiben beim Wechsel erhalten.
4. Über **Projekte** einen Ordner unter `/home/ubuntu/projects` oder eine Datei auswählen. Für einen ersten Versuch einen eigenen Testordner verwenden. Die IDE kann dort Dateien bearbeiten, suchen und den Git-Status lesen. Änderungen in der gemeinsamen Projektfreigabe sind auch im Chroot sichtbar.
5. Über das Terminalsymbol eine Shell für das Gastprojekt öffnen. Mit `pwd`, `id -u` und `cat /proc/1/comm` Projekt, Benutzer und Init-System prüfen. Für ein unprivilegiertes Standard-Ubuntu sind UID 1000 und `systemd` zu erwarten.
6. Im Gast setzt die Git-Ansicht ein installiertes `git` voraus. Ein Push verwendet die Git- und SSH-Konfiguration des Gastkontos. AntiGem kopiert keine privaten Schlüssel aus dem Chroot. Mit `git remote -v` im Projekt das Ziel prüfen.
7. Vor dem Wechsel alle Dateien speichern. Das **×** neben dem Gastnamen trennt die Arbeitsumgebung nach Bestätigung und zeigt die vorherige Umgebung wieder an. Der Container läuft weiter. Bei offenen Änderungen warnt die App vor dem Verwerfen.

**Falls die Verbindung abbricht**, bleiben die Tabs im laufenden App-Prozess erhalten. Bei unveränderter Container-PID und Freigabe **Neu verbinden** wählen. Nach einem Neustart des Containers offene Entwürfe zuerst an einen sicheren Ort kopieren. Dann die alte Verbindung schließen und aus der Containerverwaltung neu verbinden. Beim Beenden der App können ungespeicherte Entwürfe verloren gehen.

## Was die beiden Ubuntu-Systeme teilen

Ubuntu 26.04 im Chroot und Ubuntu 24.04 in Droidspaces haben eigene Systemdateien, Benutzerkonten, installierte Programme und Home-Verzeichnisse. Beide nutzen den Android-Kernel. Der Container kann durch seine getrennten Namespaces ein eigenes `systemd` als Prozess 1 starten.

Das gesamte `~/projects` des ausgewählten Chroots ist bei dieser Einrichtung im Gast **schreibbar eingebunden**. Ein Bind-Mount macht dieselben Dateien unter einem weiteren Pfad zugänglich. Die Zuordnung der Benutzer-IDs erlaubt dem normalen Gastkonto den Zugriff. Speichern, Löschen, `git switch`, `git add` und Änderungen unter `.git` wirken sofort auf beide Ansichten. Auch lokale Build-Ergebnisse und `local.properties` liegen häufig dort. Vor einem Branchwechsel in der jeweils anderen IDE speichern. Für ein unabhängiges Experiment einen eigenen Checkout oder Git-Worktree anlegen.

| Pfad | Verhalten |
| --- | --- |
| `~/projects/Android/antigem` | Ein gemeinsamer Projektordner. Die Versionsverwaltung sieht dieselben lokalen Änderungen. |
| `<Projekt>/.antigem/run.json` | Gemeinsame Befehle. Die gewählte Umgebung führt sie mit ihren eigenen Programmen aus. |
| `~/.antigem/global-run.json` | Im Gast die persönlichen Run-Profile dieses Gastkontos. |
| `~/.ssh`, `~/.codex`, `~/.gradle`, `/opt/antigem` | Getrennt, solange keine weitere Freigabe dafür eingerichtet wurde. |

Die folgenden Prüfungen in beiden Shells lesen nur Daten. Stimmen Gerät und Inode eines Projektordners überein, sehen beide Shells dort denselben Ordner.

```sh
hostname
cat /proc/1/comm
id -u
stat -Lc '%d:%i %n' ~/projects ~/projects/Android/antigem
```

### Den Suchpfad prüfen

`PATH` enthält durch Doppelpunkte getrennte Verzeichnisse. `cat $PATH` versucht diesen ganzen Text als Dateinamen zu öffnen. `printenv PATH` zeigt den Wert. Die erste Zeile unten zeigt alle Verzeichnisse einzeln. Der zweite Befehl meldet nur fehlende Verzeichnisse.

```sh
printf '%s\n' "$PATH" | tr ':' '\n'
printf '%s\n' "$PATH" | tr ':' '\n' | while IFS= read -r dir
do
    [ -z "$dir" ] || [ -d "$dir" ] || printf 'Fehlt %s\n' "$dir"
done
```

Im geprüften Ubuntu-24.04-Gast kam `/snap/bin` aus `/etc/environment`. Dieser Ordner fehlte. Bei der Programmsuche geht die Shell zum nächsten Eintrag weiter. Dafür braucht man weder Snap noch ein leeres Verzeichnis anzulegen.

## Die gemeinsame Arbeitsumgebung testen

1. Im Entwicklungsbuild den Gast aktivieren. **Dateien**, **IDE** und **Run** zeigen dieselbe DS-Kopfzeile. Verlauf, Favoriten und Ordnerauswahl sind pro Gast und Konto getrennt. Beim Wechsel die Zwischenablage für Dateivorgänge neu befüllen.
2. Unter **Dateien** einen Testordner im Projektverzeichnis öffnen und in der IDE als Projekt auswählen. Über das Terminalsymbol öffnet sich die Shell im Projekt. Das normale **+** startet im Home-Verzeichnis desselben Kontos. Offene Tabs behalten ihr ursprüngliches Ziel.
3. In der IDE **Run** öffnen. Einen Befehl `pwd && id -u && cat /proc/1/comm` anlegen und starten. Die Ausgabe muss das Gastprojekt, `1000` und `systemd` enthalten. Über **Run** lassen sich auch vorherige Aufträge anzeigen und stoppen. Ein Auftrag kann nur in seiner ursprünglichen Arbeitsumgebung erneut gestartet werden.
4. Über **Agenten** in der IDE ein im Gast installiertes Programm wählen. Die Schaltfläche wird nach der Projektauswahl aktiv. `command -v codex` im Gast zeigt, ob dort Codex gefunden wird. Wenn ein Programm fehlt, bleibt eine Shell im Gast verfügbar. Für die App-Chats laufen die bisherigen Dienste weiter. Die Anmeldung im Gast erfolgt separat.
5. Die Auswahl gilt bis zum Trennen oder zum Ende des App-Prozesses. Mit **×** in einer der drei Kopfzeilen oder über **Arbeitsumgebung verwalten → Trennen** im Sitzungsmenü zurückwechseln. Bei offenen Änderungen erscheint eine Rückfrage. Bereits gestartete Prozesse behalten ihr Ziel.

### Wo arbeitet Codex?

Startest du `codex` im Chroot, laufen seine normalen Shell-Befehle dort, auch wenn der Stern im Sitzungsmenü beim Gast steht. Startest du ihn im Gast, findet er die Programme des Gasts. Durch die schreibbare Einbindung von `~/projects` können beide dieselben Dateien ändern. Ein Branchwechsel oder das Löschen einer Datei ist damit sofort in beiden Fenstern sichtbar. Die installierten Programme unter `/opt/antigem` gehören dagegen zum jeweiligen System.

| Wo du Codex öffnest | Wo der Befehl ausgeführt wird |
| --- | --- |
| In der Gast-IDE über **Agenten → codex** | Im gewählten Container, in einer neuen interaktiven Shell im Projektordner. Entspricht dem Aufruf von `codex` im dortigen Terminal. |
| In einem bereits geöffneten Terminal | Im ursprünglichen System dieses Fensters, auch nach einem Wechsel der Arbeitsumgebung. |
| Im eingebauten AntiGem-Chat | Beim Dienst, mit dem dieser Chat verbunden ist. Ein Chat im bisherigen Ubuntu bleibt dort. Eine eigene Gastverbindung für den Chat steht noch aus. |

Zum Vergleichen kannst du Codex in jedem Fenster bitten, `pwd`, `cat /etc/os-release`, `cat /proc/1/comm`, `id -u` und `command -v java` auszuführen. Auf dem Testgerät haben beide Ubuntu-Systeme denselben Projektpfad. Nur der Gast meldet `systemd` und UID 1000. Ein Gespräch wird durch den Start aus der Gast-IDE weder verschoben noch fortgesetzt.

### Build-Werkzeuge

**Einstellungen → Pakete und Werkzeuge → System auswählen → Build-Werkzeuge · SDK, NDK, CMake, JDK**. Der große Knopf steht direkt unter der Zielzeile. Nach der Einrichtung einen zuvor blockierten Build selbst erneut starten.

1. Im Gast zuerst über dessen Verwaltung das **sudo-Passwort** für das angezeigte Konto einrichten. Bei Ubuntu heißt es `ubuntu`, bei Debian `debian`.
2. Bei einem frischen Gast **System vorbereiten und APT aktualisieren** wählen. Die Grundpakete enthalten unter anderem Git, Python, zip und unzip. Der aktualisierte Paketindex liefert die JDK-Versionen. Nach dem Abschluss das private Terminal schließen. Die App prüft die Werkzeuge noch einmal als Gastbenutzer.
3. **Build-Werkzeuge und Versionen** öffnen. Bei Bedarf den Android-Katalog laden. Für ein leeres SDK die angebotenen Kommandozeilenwerkzeuge und ein passendes JDK ab 17 mit auswählen. Die Projektvorgaben bestimmen die Plattform, Build-Tools und gegebenenfalls NDK und CMake. Mehrere Versionen sind möglich. Eine verbundene Gast-IDE liefert nur die Anforderungen des eigenen Projekts.
4. **Installation prüfen** zeigt Pakete, Abhängigkeiten, Speicher und Lizenzen. Nach **Auswahl installieren** das Passwort ausschließlich bei der sudo-Abfrage eingeben. Die Werkzeugeinrichtung installiert ihre APT-Abhängigkeiten nach der Bestätigung automatisch. Das Terminal bis zum Ende geöffnet lassen. Bei einer geänderten Prozesskennung, einem anderen Konto oder einer geänderten Freigabe den Gast erneut öffnen und die Auswahl prüfen.
5. In einem neuen Gast-Tab mit `command -v javac`, `java -version`, `command -v adev` und `printf '%s\n' "$ANDROID_HOME"` prüfen. OpenJDK liegt unter `/usr/lib/jvm`. Das SDK liegt im Gast unter `/opt/antigem/android-sdk`. Ein vorhandenes `adev` benötigt für Builds zusätzlich das SDK. Das gemeinsam genutzte `~/projects` enthält den Quellcode. Ein absoluter Pfad in `local.properties` kann nur in einem der Systeme gültig sein.

**Warum Debian eigene Prüfungen braucht.** Beide Systeme verwenden APT. Die App prüft die Distributionskennung und Version in `/etc/os-release` sowie das Konto passend zum installierten Profil. Für Docker Compose heißt das Paket in der Debian-Auswahl `docker-compose`, in der Ubuntu-Auswahl `docker-compose-v2`. Die lokale APT-Liste liefert die angebotenen JDK-Versionen. Im Test mit Debian 13 waren es Java 21 und 25. Die ARM64-Anpassung für NDK 27, 28 und 29 verlangt Clang, LLD und LLVM in Version 18, 19 beziehungsweise 21. Fehlt das passende Pakettrio, bleibt die Version unter den nicht unterstützten Einträgen mit Begründung sichtbar. Aktualisiere bei veraltetem Index zuerst APT. Eine andere NDK-Version wird nie automatisch als Ersatz gewählt.

**Optionale Werkzeuge.** Node.js lädt nvm nach. Flutter verwendet den Stable-Kanal und benötigt Java und die SDK-Kommandozeilenwerkzeuge. Die zusätzliche Unterstützung für Release-Builds erfordert Flutter. Die Gastansicht der Build-Umgebung ist weiterhin nur zum Lesen gedacht. Der Editor für dauerhafte PATH-Änderungen bleibt beim lokalen System.

Die HTML-Vorschau, die direkte Einbindung der App-Chats und weitere Optionen für Mounts, Sicherungen, Netzwerk, Ressourcen und Desktop sind im [Neun-Schritte-Plan](antigem-droidspaces-plan.md) eingeordnet.
