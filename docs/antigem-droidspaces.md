# Droidspaces als weitere Linux-Umgebung für AntiGem

Stand 17.12.2026 · [Container erstellen und Pakete verwalten](antigem-container-und-pakete.md) · [Übersicht](antigem-integration.md) · [Teststand](antigem-teststand.md) · [Schnellbefehle](antigem-befehle-und-ssh.md)

Die ARM64-Builds von `standalone` und `standalone-dev` enthalten bei aktivierter Engine eine **eigene Droidspaces-Engine**. Die separate Droidspaces-App kann deinstalliert bleiben. AntiGem verwaltet eigene Container und ein eigenes optionales Boot-Modul. Es kann Ubuntu und Debian aus den Katalogen einrichten. Einen vorhandenen Gast kannst du weiterverwenden und [mit der IDE verbinden](antigem-container-und-pakete.md#die-ide-mit-einem-gast-verbinden). Auf `standalone-dev` folgen auch Dateien, Run, der Agentenstart aus der IDE und neue Terminalfenster der [Arbeitsumgebung](antigem-container-und-pakete.md#die-gemeinsame-arbeitsumgebung-testen). Bestehende Chats behalten ihre bisherige Umgebung. Der [Neun-Schritte-Plan](antigem-droidspaces-plan.md) beschreibt den Weg zur gemeinsamen Auswahl.

## Das richtige Ubuntu finden

Auf `standalone-dev` kannst du im [Sitzungsmenü neben dem Blitz](antigem-container-und-pakete.md#ein-fenster-im-anderen-ubuntu-öffnen) und in der Seitenleiste für jedes neue Fenster ein Ziel wählen. Das funktioniert in beiden Richtungen. Auch bei aktivem Gast kannst du mehrere Chroot-Shells öffnen. Der Stern markiert die Arbeitsumgebung. Das normale **Plus** in der Seitenleiste folgt weiterhin dem Standard. Über **Arbeitsumgebung verwalten → Trennen** kehrst du für IDE, Dateien, Run und das Standardterminal zur vorherigen Umgebung zurück.

Das Menü zeigt bekannte Gäste mit Namen und Konto. Ist noch kein Gast bekannt, erkennt **Neue Droidspaces-Shell** einen einzelnen installierten, laufenden Gast mit eindeutigem Benutzer automatisch. Andernfalls öffnet sich die Verwaltung. Für weitere Tabs merkt sich die App das geprüfte Ziel bis zum Ende des App-Prozesses. Eine kurze Prüfung der Prozesskennung bleibt erhalten. Der Login prüft erneut die Kennung und das Benutzerkonto. Der Kerneltest läuft nur bei der Einrichtung und auf ausdrückliche Anforderung.

Unter **Where agents run** befindet sich unter der lokalen Umgebung die eigene **Droidspaces-Engine**-Karte. Jede Zeile öffnet die Verwaltung des jeweiligen Gasts. **Container erstellen** öffnet die Distributionsliste. **Engine und Einrichtung** öffnet die Gesamtübersicht. **Läuft** zeigt den Zustand des Gasts. Die Auswahl der Agentenumgebung steht weiter oben.

Das Präfix **DS** oder **Chroot** bleibt auch dann sichtbar, wenn Codex den Fenstertitel ändert. Die folgenden Werte stammen vom Testgerät. Die Benutzerkennung im Chroot kann auf einem anderen Gerät abweichen.

| Merkmal | Ubuntu-Chroot | Droidspaces |
| --- | --- | --- |
| Anzeige in der Shell | `ubuntu@localhost` | `ubuntu@antigem-ubuntu` |
| `grep ^PRETTY_NAME= /etc/os-release` | Ubuntu 26.04.1 LTS | Ubuntu 24.04.5 LTS |
| `cat /proc/1/comm` | `init` | `systemd` |
| `id -u` | 10459 | 1000 |
| `ANDROID_HOME` beim Test | `/opt/antigem/android-sdk` | ungesetzt |

`localhost` ist hier der Rechnername. Anhand der Ausgabe allein lässt sich keine SSH-Verbindung erkennen. Beide Shells sehen dieselben Projekte. Programme, Shell-Profile und SDK-Verzeichnisse liegen getrennt.

**Build-Umgebung** schlägt in der lokalen ARM64-Version den aktiven Tab vor. Zwischen **Ubuntu-Chroot** und **Droidspaces** kann man direkt wechseln. Benutzer, Systemversion und Zeitpunkt stehen über dem Ergebnis. Im Chroot sind Benutzer-Shell, `adev` und IDE-Bridge eigene Quellen. Die Gradle-Projektdaten werden erst beim Öffnen der Gradle-Ansicht abgefragt. Für den Gast wird ausschließlich seine Benutzer-Shell untersucht. Bei gestopptem Container erscheint ein Hinweis. Das Öffnen des Dialogs startet ihn nicht.

Die Auswahl gilt nur für die Diagnose. Die Codex-Einstellungen zeigen an, wo eine Installation oder ein Update ankommt. Ein Gast-Tab überträgt weder das Chroot-SDK noch eine bestehende Codex-Installation in den Gast. Eine erfolgreiche Abfrage von null SDK-Paketen ist bei einem frisch installierten Ubuntu zu erwarten.

## Engine auf dem Gerät testen

1. In **Where agents run** die **Droidspaces-Engine** öffnen. Für Einrichtung und Verwaltung der Engine benötigt AntiGem Android-Root. Der Aufruf prüft zunächst den Installationsstand.
2. **Engine einrichten und prüfen** wählen. Die Dateien kommen aus der APK. Android-Root kopiert sie nach `/data/local/antigem/droidspaces/releases/<Prüfsumme>`. AntiGem prüft alle acht Dateien anhand des Manifests aus der APK. Erst nach erfolgreicher Prüfung ersetzt es den Verweis `bin`. Unerwartete Verzeichnisse oder Prüfsummen führen zum Abbruch. Ein Update setzt voraus, dass der eigene Dienst und die Container gestoppt sind.
3. **Droidspaces 7.6.0 · ARM64**, **Direktmodus** und den Pfad zum bisherigen Ubuntu kontrollieren. Auf dem Testgerät ist das `/data/local/antigem/ubuntu-26.04/home/ubuntu/projects`. Ein vorhandener Ordner und die passende UID belegen noch keinen Schreibzugriff im Gast.
4. Die Prüfungen für Namespaces, systemd, NAT, Terminal, Loop und ext4 sowie Besitzerzuordnung ablesen. Ein fehlender Netzwerk-Bridge-Treiber allein verhindert NAT mit veth nicht. Die Engine verwendet für die Diagnose kurzlebige Testgeräte und speichert Netzwerkmerkmale pro Boot. Die Prüfung startet keinen Gast. Beim erneuten Öffnen führt **Geräteunterstützung prüfen** die Tests noch einmal aus.
5. Die zunächst leere Containerliste ist erwartet. Dialog schließen und prüfen, dass das bisherige Ubuntu weiterhin funktioniert.

## Ubuntu einrichten und den ganzen Projektordner teilen

**Vor dem ersten Start das bisherige `~/projects` sichern.** Gast und Chroot greifen auf dieselben Dateien zu. Ein gelöschtes Projekt verschwindet in beiden Umgebungen. Die Quellcode-Sicherung von AntiGem enthält andere Projekte und unversionierte Änderungen nicht automatisch.

1. Im bisherigen Ubuntu mit `id -u`, `stat -c %u "$HOME/projects"` und `ls -A "$HOME/projects"` den Eigentümer und vorhandene Projekte prüfen. Die Diagnose in AntiGem muss zur ausgewählten Ubuntu-Installation passen.
2. Nach der Geräteprüfung **Container erstellen** öffnen. Im [Katalog](antigem-container-und-pakete.md) Ubuntu 24.04 und einen freien Namen wählen. Das Häkchen für **Privilegierter Container ohne Benutzer-Namespace** beim ersten Versuch ausgeschaltet lassen. Der Standard erfordert unter anderem Benutzer-Namespaces und die Besitzerzuordnung für Bind-Mounts. Bei fehlender Unterstützung die angezeigte Diagnose festhalten. Die App schaltet nicht selbstständig auf privilegierten Betrieb um.
3. Bei Unterstützung für Loop und ext4 ist ein wachsendes Abbild bis 64 GiB vorausgewählt. Es stehen auch 16, 32 und 128 GiB sowie ein Verzeichnis zur Auswahl. Die Grenze reserviert keinen physischen Speicherplatz. Die Projektdateien bleiben außerhalb des Abbilds. Die Platzprüfung verlangt 2 GiB plus die doppelte Archivgröße im Dateisystem des App-Caches. Weitere Installationen und Builds benötigen zusätzlichen Platz.
4. **Installieren** lädt das gewählte ARM64-Archiv und vergleicht Größe und SHA-256 beim Download und vor dem Entpacken. Die App entpackt in einem eigenen Mount-Namespace. Sie veröffentlicht das Ergebnis unter `Containers/<Name>` erst nach erfolgreicher Einrichtung. Es gibt keinen automatischen Start. Bei Ausfall des offiziellen Katalogs bietet die App einen fest hinterlegten Download für [Ubuntu 24.04 Minimal](https://github.com/Droidspaces/Droidspaces-rootfs-builder/releases/tag/v20261214-211154) an.
5. Den vergebenen Namen wählen und **Container starten** antippen. Der Gast nutzt NAT. Die Startprüfung vergleicht Quellpfad, Benutzerkennung und gespeicherten Isolationsmodus. Bei einem Wechsel des bisherigen Ubuntu zuerst die ursprüngliche Installation wieder auswählen.
6. Als **ubuntu** auf **Schreibzugriff auf Projekte prüfen** tippen. Die Prüfung erwartet systemd als PID 1, legt eine einmalig benannte Datei unter `~/projects` an und benennt sie um. AntiGem kontrolliert aus Sicht von Android den ursprünglichen Pfad, Eigentümer und die Länge. Der Gast entfernt die Testdatei anschließend. Erst die Erfolgsmeldung bestätigt den gemeinsamen Schreibzugriff. Bei einem Fehler keine Projekte bearbeiten.
7. **Tab öffnen** und die folgenden Befehle einzeln ausführen. In der Auflistung müssen auch Verzeichnisse außerhalb von `Android` erscheinen. Für den DNS-Test braucht das Telefon eine Netzwerkverbindung.

```bash
id
cat /proc/1/comm
systemctl --failed --no-pager
findmnt -T "$HOME/projects"
ls -A "$HOME/projects"
getent hosts archive.ubuntu.com
```

Mit `exit` endet der Tab. Der Gast läuft weiter. Zum Beenden im Engine-Dialog **Container stoppen** bestätigen, sobald keine Arbeiten mehr laufen. Ein Neustart von Android oder ein Boot-Modul ist für diesen Test nicht erforderlich.

### Was geteilt wird

| Bereich | Verhalten |
| --- | --- |
| `~/projects` | Ganzes Verzeichnis des ausgewählten Ubuntu unter `/home/ubuntu/projects`. Im Standardmodus sieht der Gast die UID 1000 über die Besitzerzuordnung des Mounts. AntiGem ändert weder Besitzer noch Rechte der Originalprojekte. Individuelle Dateirechte gelten weiterhin. |
| `~/.ssh` und übriges Home | Werden nicht eingebunden. Zugangsdaten innerhalb des freigegebenen Projektordners sind für den Gast zugänglich. |
| `/sdcard` | Falls `/storage/emulated/0` existiert, wird ein schreibgeschützter Bind-Mount angefordert. Android-FUSE und SELinux können auch den Lesezugriff einschränken. |
| `/opt/antigem` | Gehört zum jeweiligen System. Die Gast-IDE startet eine eigene temporäre Bridge. Die Anbindung von `adev` im Gast steht noch aus. |

Das Standardkonto heißt `ubuntu`. Direkt nach der Installation sind die Passwörter für root und ubuntu gesperrt. Der Installer entfernt die mitgelieferten SSH-Hostschlüssel und deaktiviert die SSH-Dienste einschließlich Socket-Aktivierung. Das Terminal verwendet die lokale Engine. Bei der optionalen privilegierten Installation entfällt die Isolation der Benutzerkennungen. Dann erhält der normale Gastbenutzer die UID des Quellordners, sofern diese zwischen 10000 und 65533 liegt. Die Wahl erfolgt nur bei der Einrichtung und erfordert die separate Bestätigung **Privilegiert installieren**.

### sudo mit eigenem Passwort einrichten

Es gibt kein Standardpasswort. Eine frische Installation hat auch keine Mitgliedschaft für `ubuntu` in der Gruppe `sudo`. Daher scheitert die Paketverwaltung selbst dann, wenn bereits ein anderes Ubuntu auf dem Gerät eingerichtet ist.

1. In **Where agents run → Droidspaces-Engine** die Zeile **ubuntu-2404** öffnen. Den Gast bei Bedarf starten und **ubuntu** auswählen.
2. **sudo für ubuntu einrichten** wählen und den Hinweis bestätigen. Die Schaltfläche setzt den laufenden, von AntiGem eingerichteten Ubuntu-Gast mit passender Projektfreigabe und Benutzerkennung voraus.
3. Im separaten Terminal auf die Aufforderung von `passwd` warten. Das neue Passwort zweimal direkt auf der Tastatur eingeben. Während der Eingabe bleiben die Zeichen unsichtbar. Das Passwort gehört weder in den Chat noch in eine Befehlszeile oder die Schnellbefehle.
4. Nach der Erfolgsmeldung das Einrichtungsfenster schließen und **Neue Droidspaces-Shell** öffnen. Bereits laufende Prozesse behalten ihre bisherige Gruppenzugehörigkeit. Ein Container-Neustart ist für eine neue Anmeldung nicht erforderlich.
5. In der neuen Shell die folgenden Befehle einzeln aufrufen. `id -nG` muss `sudo` enthalten. Zum Aktualisieren das gerade gesetzte Passwort verwenden.

```bash
cat /proc/1/comm
id -nG
sudo apt update
```

Spätere Passwortänderungen sind direkt im Gast mit `passwd` möglich. Die Einrichtung über AntiGem setzt auch ein vorhandenes Passwort neu. Das Root-Konto bleibt gesperrt. Die Aufgabe erteilt keine pauschale passwortlose Freigabe. Bei einem Abbruch nach erfolgreicher Passwortänderung, aber vor der Aufnahme in die Gruppe, die Einrichtung erneut ausführen. Die Meldung zu `/var/lib/apt/lists/partial` rechtfertigt keine pauschale Änderung von Dateirechten.

### Optionaler Root-Dienst

Für den ersten Test reicht der Direktmodus. Erst ein erfolgreicher Basistest zeigt die Schaltfläche **Boot-Modul installieren**. Nach separater Bestätigung legt AntiGem `module.prop` und `service.sh` unter `/data/adb/modules/antigem_droidspaces` an. Beim nächsten manuellen Neustart soll der Root-Manager den AntiGem-Dienst starten. Die Einstellungen erlauben keinen automatischen Gaststart. Über die Root-Verwaltung lässt sich das Modul deaktivieren oder entfernen. Danach manuell neu starten. Die Deinstallation der APK entfernt die Dateien außerhalb des App-Speichers nicht.

#### Vergleich der beiden installierten Module am 17.12.2026

Beide Dienste liefen gleichzeitig aus verschiedenen ausführbaren Dateien. Die Prüfsummen von AntiGems beiden Moduldateien stimmten mit denen im Canary-Repository überein. Die drei Skripte und die Regeldatei des Originals entsprachen dem [Droidspaces-Stand 863eed3c](https://github.com/ravindu644/Droidspaces-OSS/tree/863eed3ccdefc265566d8d11c3dcd48bad86b9d0/Android/app/src/main/assets/boot-module) einschließlich des [Autostartskripts](https://github.com/ravindu644/Droidspaces-OSS/blob/863eed3ccdefc265566d8d11c3dcd48bad86b9d0/init/android-service/vendor/bin/droidspaces_autoboot.sh).

| Aufgabe | Droidspaces 7.6.0 | AntiGem Droidspaces 1.0 |
| --- | --- | --- |
| Start | `post-fs-data.sh` prüft die native Integration und den Daemon-Modus. `service.sh` prüft später den Zustand. | `service.sh` prüft Markierung und Prüfsummen der eigenen Dateien und startet nur den eigenen Dienst. |
| Gäste | `droidspaces_autoboot.sh` sortiert ausdrücklich markierte Container nach Priorität und Name. | Gäste bleiben bis zur Nutzeraktion gestoppt. |
| Diagnose | Startprotokoll, temporärer Kernel-Logmitschnitt und aktualisierte Modulbeschreibung | Feste Modulbeschreibung, Statusabfrage in der App, keine eigene Boot-Fehlerhistorie |
| SELinux | Eigene Domäne `droidspacesd` mit Regeln in `sepolicy.rule` | Im Test unter `ksu`, ohne eigene Regeldatei und ohne Wechsel in die Originaldomäne |

**Empfehlung für eine spätere Modulversion.** Den eigenen Dienst anhand von PID-Datei, tatsächlicher Binärdatei und erfolgreicher Engine-Abfrage identifizieren. Die generische Prozesssuche des Originals kann bei parallelen Diensten den ersten Treffer beider Installationen liefern. In der App den letzten Start, Ergebnis und gegebenenfalls einen kurzen Fehlergrund anzeigen. Eine kleine, begrenzte Statusdatei außerhalb des geprüften Moduls genügt. Die aktuelle Prüfung in `control.sh` vergleicht auch `module.prop` byteweise. Eine dynamisch überschriebene Beschreibung würde als Konflikt erscheinen.

Boot-Prioritäten erst mit einer ausdrücklichen Autostart-Option je Gast ergänzen. Das Grundverhalten bleibt Start bei Bedarf. Den [frühen Boot-Schritt](https://topjohnwu.github.io/Magisk/guides.html#boot-scripts), das Mitschneiden des Kernelprotokolls und die weitreichenden Regeln der Originaldomäne nur bei einem konkret nachgewiesenen Bedarf neu bewerten. [Android unterscheidet globale und domänenbezogene SELinux-Modi](https://source.android.com/docs/security/features/selinux). Bei der Messung war Android global im Modus `Enforcing`. Mit geladenen Regeln beider Module ist die Funktionsfähigkeit ohne Originalmodul noch offen. Ein solcher Test benötigt eine eigene Freigabe und einen Neustart. Bei der Bestandsaufnahme wurden beide Module unverändert gelassen.

### Engine reproduzieren

Die Skripte für [Build](../scripts/droidspaces/build.sh) und [Anpassungen](../scripts/droidspaces/antigem.patch) verwenden temporäre Git-Arbeitskopien. Droidspaces stammt vom festgelegten `dev`-Commit, BusyBox vom zugehörigen Gitlink. Ein vorhandener Klon unter `../Droidspaces-OSS` oder die über `DROIDSPACES_SOURCE` und `BUSYBOX_SOURCE` angegebenen Repositories dienen als Quellen. Fehlende Commits lädt das Skript über HTTPS. Die bestehenden Arbeitskopien bleiben unverändert.

Vorausgesetzt sind Git, GNU Make, GCC, binutils, flex, bison, bzip2 und ein statischer ARM64-musl-Compiler. Auf Debian kann das Skript mit `aarch64-linux-gnu-gcc`, `musl-dev:arm64` und den passenden Linux-Headern eine temporäre Compiler-Hülle herstellen. Für eine lokal entpackte Toolchain unterstützt es `MUSL_SYSROOT`. Das Zielverzeichnis muss neu sein.

```bash
work=$(mktemp -d)
bash scripts/droidspaces/build.sh "$work/engine"
python3 scripts/tests/test_droidspaces.py
python3 scripts/tests/test_ubuntu_guest.py
./gradlew -Pabi=arm64 -PdroidspacesAssetsDir="$work/engine" :app:assembleDebug
python3 scripts/tests/check_droidspaces_apk.py app/build/outputs/apk/debug/*.apk "$work/engine"
```

Die Gradle-Option lässt sich zu den vorhandenen Optionen für den Sprachstand, die Build-Werkzeuge und X11 hinzufügen. Ohne das Paket meldet der Dialog die fehlende Engine. Das reine ARM64-Paket enthält die beiden ausführbaren Programme, Installationshelfer, Versionsangaben und Lizenztexte. Die [Quellen von Droidspaces](https://github.com/kriz84/Droidspaces-OSS/tree/863eed3ccdefc265566d8d11c3dcd48bad86b9d0) und [BusyBox](https://github.com/Droidspaces/busybox-droidspaces/tree/ce8fe28eb4dd696dff8f94410a62b1ca269199ca) sind getrennt versioniert.

In [Gitea Actions](antigem-gitea.md) stehen `standalone` und `standalone-dev` zur Auswahl. `check` prüft Skripte und Tests. `verify` baut beide Varianten mit temporären Schlüsseln. `debug`, `release` und `both` verwenden die hinterlegten Schlüssel und stellen die geprüften Dateien als Gitea-Vorabrelease bereit. Der Runner benötigt Zugriff auf die festgelegten Git-Commits einschließlich des Sprachpakets.

## Einen Container im Terminal öffnen

Diese Bedienfolge gilt für Container, die AntiGem selbst eingerichtet hat. Ein Container aus der separaten Droidspaces-App erscheint hier absichtlich nicht.

1. Im Dialog einen vorhandenen Gast wählen. Bei **Gestoppt** den Start ausdrücklich bestätigen. Dienste im Gast können dabei mitstarten.
2. Bei laufendem Gast System, PID 1, Netzwerk und Containertyp prüfen. Normalen Linux-Benutzer auswählen und **Tab öffnen** antippen.
3. Mit `id`, `pwd`, `tty` und `cat /proc/1/comm` Benutzer, Arbeitsordner, Terminal und Init-Prozess prüfen. Bei systemd zeigt `systemctl --failed` fehlgeschlagene Dienste. Nach `exit` läuft der Container weiter.
4. In Bash öffnen `/git push` und `/q Speicherplatz` die Suche. Auch ein Alias mit aktiviertem Direktstart öffnet im Gast die Vorschau. **Einfügen** überträgt die geprüfte Zeile, Enter startet sie.

### Bash meldet „no job control in this shell“

Beim Benutzerwechsel über `su -c` kann Bash den Zugriff auf das steuernde Terminal verlieren, obwohl Ein- und Ausgabe weiterhin funktionieren. Dann erscheint häufig auch `cannot set terminal process group (-1)`. In der aktualisierten APK prüft AntiGem nach dem Benutzerwechsel den Zugriff auf `/dev/tty`. Fehlt er, startet das in Ubuntu enthaltene `/usr/bin/script` die interaktive Bash in einem eigenen Pseudoterminal. Die Ausgabe des Protokolls geht nach `/dev/null`. Eine bereits verbundene Bash braucht diesen Zwischenschritt nicht.

Nach dem Update einen **neuen** DS-Tab öffnen. Mit `set -o | grep monitor` sollte `on` erscheinen. Für einen Funktionstest `sleep 30` starten, mit Strg+Z anhalten, mit `bg` fortsetzen, mit `fg` zurückholen und mit Strg+C beenden. Bestehende Tabs übernehmen einen geänderten Startbefehl erst beim nächsten Öffnen. Das Systemabbild bleibt erhalten.

### Was AntiGem überprüft

- Die [Auswahl](../app/src/main/java/ai/antigem/ui/components/DroidspacesDialog.kt) startet beim Öffnen keinen Gast. Der [CLI-Zugriff](../app/src/main/java/ai/antigem/data/local/droidspaces/Droidspaces.kt) liest den Status und für gestoppte Container die Zeile `name=` aus der gespeicherten Konfiguration. Konfigurationsdateien werden nie als Shell-Code eingelesen.
- Bei der Auswahl eines laufenden Gasts liest eine Diagnose mit den Standardrechten der Container-CLI den Namen von PID 1 sowie Kontonamen, UIDs und Shells. Die Anmeldung verwendet `--user=… run -- …`. Bei `enter` wäre bei fehlendem `su` ein Rückfall auf eine andere Shell möglich. AntiGem prüft die Container-PID erneut und kontrolliert im Gast Terminal, UID, Benutzername und Home-Verzeichnis. Scheitert die Prüfung, endet der Login. Eine Anmeldung als root bietet der Tab nicht an.
- Der Gast bekommt beim Bash-Start die globalen Kürzelnamen. Befehlsinhalte, gespeicherte Variablenwerte, Projektkürzel und Berechtigungen zum Direktstart bleiben in AntiGem. Für Kürzelnamen sind 1024 Zeichen einschließlich Trennzeichen reserviert, damit der Aufruf in die 4096 Byte von `su -c` bei Droidspaces passt. Weitere Befehle bleiben über den Blitz und die Suche verfügbar. Ein neuer Tab übernimmt geänderte Kürzel.
- Für diesen Tab fragt AntiGem keine Git-Vorschläge aus dem aktuellen IDE-Projekt ab. Die Terminal-Bridge benötigt eine ausdrücklich angegebene Sitzung, wenn gerade ein Gast aktiv ist. Das ist keine zusätzliche Sicherheitsgrenze gegenüber einem vertrauenswürdigen Terminalwerkzeug mit explizitem Sitzungszugriff.

## Quellstand und installierte Version

Die Referenz für die Entwicklung ist `../Droidspaces-OSS` auf **`dev`**. Am 16.12.2026 wurden `main` von `7a4822dc` um 70 und `dev` von `69db2c66` um 27 Commits vorgezogen. Beide zeigten danach auf [863eed3c, Version 7.6.0](https://github.com/kriz84/Droidspaces-OSS/tree/863eed3ccdefc265566d8d11c3dcd48bad86b9d0). Ein Git-Update ändert die auf Android installierte App und das Backend nicht. Die früher separat installierte CLI meldete damals 7.5.0. Das neue Paket verwendet ausschließlich den eigenen Build aus 7.6.0.

Ab 7.6.0 meldet [`info`](https://github.com/kriz84/Droidspaces-OSS/blob/863eed3ccdefc265566d8d11c3dcd48bad86b9d0/src/container/info.c) das Feld `unprivileged`. Fehlt das Feld, erscheint **Containertyp nicht gemeldet**. Bei einem [unprivilegierten Container](https://github.com/kriz84/Droidspaces-OSS/blob/863eed3ccdefc265566d8d11c3dcd48bad86b9d0/Documentation/Features.md#unprivileged-container) ordnet ein Benutzer-Namensraum die UIDs des Gasts einem getrennten Bereich auf dem Gerät zu. Der Containertyp und die Wahl eines normalen Login-Kontos sind zwei getrennte Entscheidungen. Der neue Tab ändert weder Dateibesitz noch Containertyp.

### Beide Droidspaces-Branches lokal aktualisieren

Dieses Beispiel gilt in der Arbeitskopie `../Droidspaces-OSS` mit einem bereits synchronisierten GitHub-Fork als `origin`. Vorher mit `git status -sb` die Arbeitskopie prüfen. Bei eigenen noch offenen Änderungen zuerst die Arbeit sichern. `--ff-only` bricht bei auseinandergegangener Historie ab. Die Befehle enden wieder auf `dev`.

```bash
(
  set -e
  git fetch --no-tags origin refs/heads/main:refs/remotes/origin/main refs/heads/dev:refs/remotes/origin/dev
  git switch main
  git merge --ff-only origin/main
  git switch dev
  git merge --ff-only origin/dev
  git branch -vv
)
```

Der Ablauf holt beide Branches aus deinem Fork. Wie man [zusätzliche Branches des Originalprojekts betrachtet](antigem-ide.md#neue-branches-des-originalprojekts-ansehen), zeigt das Beispiel für AntiGem.

## Was bedeutet „ein eigenes Linux“?

Ein *rootfs* ist der Dateibaum einer Distribution mit Programmen, Bibliotheken und Konfiguration. Beide Varianten benötigen ihn. Der Unterschied liegt im Start.

| Eigenschaft | Bestehendes Ubuntu-Chroot | Droidspaces im Gerätetest |
| --- | --- | --- |
| Distribution | Ubuntu 26.04.1 LTS | Ubuntu 22.04.5 LTS im ext4-Abbild |
| Kernel | Android auf ARM64 | Derselbe Android-Kernel 6.1.162 |
| PID 1 | Android `init` | Ubuntu `systemd` 249 |
| Prozesse | Prozessraum von Android | Eigener PID-Namensraum |
| Netzwerk | Gemeinsames `localhost` | NAT mit eigener Adresse und eigenem `localhost` |
| Mounts | AntiGem bereitet die Einbindungen vor | Droidspaces übernimmt das Einhängen und den Lebenszyklus |
| Dienste | AntiGem startet die benötigten Prozesse | systemd führt Dienste und Timer im Gast aus |

Droidspaces ähnelt einem LXC-Systemcontainer. Der Monitor richtet unter anderem den PID-Namensraum ein, startet das Gast-Init und wartet auf dessen Ende. Dadurch können etwa ein Webserver, ein SSH-Dienst oder ein Timer unabhängig vom Terminal laufen. Das kann im selben Linux-Kernel wie Android geschehen. Der Kernel wird durch ein anderes Ubuntu-Image nicht ausgetauscht. Ein OpenWrt-Gast hat wiederum seine eigene Dienstverwaltung, typischerweise procd.

**Die Trennung hat Grenzen.** Im Test waren die PID-, Netz- und Mount-Namensräume verschieden, der Benutzer-Namensraum von Android und Gast war derselbe. Ein privilegierter Container mit vollem Hardwarezugriff und Android-Speicher ist kein sicherer Ort für fremden Code. Für die Entwicklung einen eigenen normalen Benutzer vorsehen. Freigaben, Geräte und zusätzliche Rechte nur für den konkreten Bedarf aktivieren. `Allow Sandboxing` ist eine gesonderte Option für Werkzeuge wie Bubblewrap. Weder diese Option noch ein positiver Kerneltest garantieren, dass die Codex-Sandbox für einen bestimmten Benutzer funktioniert.

## Historischer Gerätetest mit der separaten Droidspaces-App

Die folgenden Befunde und Beispielbefehle stammen vom früheren Test mit der Fremdinstallation. Sie belegen keinen Start der neuen AntiGem-Engine.

- Der frühere Starttest fand mit App und Backend 7.5.0 statt. Die erneute Bestandsabfrage mit dem Code aus Canary fand auf dem Gerät einen gestoppten Container. Für diese Abfrage wurde kein Gast gestartet.
- `check` meldete alle Pflichtprüfungen und alle Empfehlungen als erfüllt. PID, IPC, Mounts, Netzwerk- und User-Namespaces sowie cgroup v2 sind vorhanden. Speicherlimit und CPU-Zuordnung sind verfügbar. CPU-Quoten, Prozesslimit und Macvlan meldete diese Kombination als nicht verfügbar. Der Kernel musste für diesen Test nicht verändert werden.
- Ein vorhandener, zunächst gestoppter Container wurde über die installierte App auf dem virtuellen Bildschirm gestartet. Der frei gewählte Containername ist keine Versionsangabe. Das System meldete Ubuntu 22.04.5 LTS, `/usr/lib/systemd/systemd` als PID 1 und `running`. Zehn Dienste liefen, kein Dienst war fehlgeschlagen.
- Die CLI übergab ein Argument mit Leerzeichen korrekt. `run` reichte den Exitcode 13 eines Testprozesses weiter. Über `--stdin` kamen sieben Testbytes bei `wc -c` an. Die direkte Route zum Gast bestand über die Droidspaces-Bridge.
- Der SSH-Dienst war aktiv. Es gab keinen normalen lokalen Login-Benutzer. Bash und `su` waren vorhanden. Weder `tmux` noch die AntiGem-Bridge wurden im Suchpfad gefunden. Es erfolgten kein SSH-Login und keine Installation.
- Nach dem Test meldete Droidspaces erfolgreiches Aushängen des Abbilds. `show` listete wieder einen installierten und keinen laufenden Container. Das AntiGem-Chroot blieb in Betrieb. Netzwerkmodus, Freigaben, Kernel, Benutzer und Zertifikate blieben unverändert.

### Nachprüfen auf Android

Die folgenden Beispiele gelten in einer Android-Root-Shell. Aus dem AntiGem-Chroot lässt sich eine einzelne Zeile wie `android-su -c '/data/local/Droidspaces/bin/droidspaces --json show'` verwenden. Eine eventuell fehlende ADB-Verbindung ist für den Zugriff über AntiGems Android-Automatisierung unerheblich. Bei der Entwicklung eines eigenen Droidspaces-Builds die Testvorgaben in dessen `AGENTS.md` beachten.

```sh
ds=/data/local/Droidspaces/bin/droidspaces
"$ds" --version
"$ds" --json check
"$ds" --json show
```

Für einen **bereits laufenden** Container den Beispielnamen ersetzen. Die folgenden Diagnosebefehle benötigen kein SSH und verändern keine Gastkonfiguration.

```sh
name='Mein Ubuntu'
"$ds" --name="$name" --json info
"$ds" --name="$name" run -- cat /etc/os-release
"$ds" --name="$name" run -- cat /proc/1/comm
"$ds" --name="$name" run -- systemctl is-system-running
"$ds" --name="$name" run -- systemctl --no-pager --failed
```

`systemctl` setzt systemd voraus. `run` ohne Benutzerauswahl führt die Diagnose standardmäßig als root im Gast aus. Für die Kontrolle eines bereits vorhandenen Benutzerkontos dessen Namen einsetzen.

```sh
account='entwicklung'
"$ds" --name="$name" --user="$account" run -- id -u
```

## Welches Netzwerk passt?

Für den ersten eigenen Ubuntu-Gast ist NAT vorgesehen. Die Engine verwendet dafür 172.29.0.0/16, die Bridge ag-br0 oder die Variante ohne Bridge und eigene Schnittstellennamen. Vor dem Start bleibt auf Überschneidungen mit LAN, VPN und anderen Containern zu prüfen.

| Modus | Bedeutung für AntiGem |
| --- | --- |
| **Host** | Android und Gast teilen den Netzwerkstack. Einfachster direkter Weg zur Bridge auf `127.0.0.1`. Zwei freie Ports für Bridge und Hub sowie die Authentifizierung prüfen. Auch andere Gastdienste verwenden Androids Schnittstellen. |
| **NAT** | Eigener Netzwerkstack. Terminal und Diagnose über die CLI funktionieren unabhängig von SSH. Geplant ist ein privater Transport über die CLI für die Dienste von IDE und Hub. |
| **Gateway** | Ein weiterer Gast wie OpenWrt übernimmt Routing und DNS. Erreichbarkeit getrennt prüfen. Zum Einstieg kein zweiter Gast nötig. |
| **None** | Offline. Ein lokales Terminal bleibt sinnvoll. Netzwerkabhängige Funktionen offen als nicht verfügbar kennzeichnen. |
| **Macvlan** | Auf dieser Gerätekonfiguration nicht verfügbar. Auch bei Unterstützung braucht die Verbindung vom Telefon eine eigene Prüfung. |

**Vor einem Wechsel auf Host** die laufenden Dienste im Gast prüfen. Im getesteten NAT-Gast lauschte SSH auf allen Gastadressen. Bei gemeinsamem Netzwerk kann ein Dienst so auch an den Telefonschnittstellen lauschen. Ein Netzwerkmanager im Gast könnte die Android-Verbindung verändern. Für den ersten Terminaltest den bestehenden Modus beibehalten. Für getrennte Entwicklungsumgebungen ist NAT eine gute Ausgangslage. Den Host-Weg separat mit einem dafür eingerichteten Gast prüfen.

## Weitere Arbeiten

Der [Neun-Schritte-Plan](antigem-droidspaces-plan.md) führt die offenen Änderungen und Tests pro Teilsystem auf.

**Sitzungsregeln.** Das Schließen eines Tabs beendet nur dessen Prozess. Ein vom Benutzer gestarteter Container bleibt beim Schließen von AntiGem an. Änderungen der aktiven Umgebung benötigen einen klaren Wechsel mit Rückweg. Ein verschwundener Gast darf nicht zu einer Ausführung desselben Befehls im Chroot, auf Android oder als root führen. Bei einem Neustart alte Ports, Prozesse und aktive Projekte erneut zuordnen.

## Einstiegspunkte im Quellcode

| Bereich | Relevante Stellen |
| --- | --- |
| Installation | [Engine.kt](../app/src/main/java/ai/antigem/data/local/droidspaces/Engine.kt), [UbuntuGuest.kt](../app/src/main/java/ai/antigem/data/local/droidspaces/UbuntuGuest.kt), [control.sh](../app/src/main/assets/droidspaces/control.sh) und [ubuntu.sh](../app/src/main/assets/droidspaces/ubuntu.sh). Das Android-System führt die äußeren Skripte aus. Bei der Einrichtung im Gast-Dateisystem muss jeder externe Befehl über die eigene BusyBox laufen. |
| Auswahl und Laufzeit | [LinuxRuntime](../app/src/main/java/ai/antigem/data/local/LinuxRuntime.kt), [AuthPreferences](../app/src/main/java/ai/antigem/data/preferences/AuthPreferences.kt), [LocalEnvironmentManager](../app/src/main/java/ai/antigem/data/local/LocalEnvironmentManager.kt) und [RunConfigManager](../app/src/main/java/ai/antigem/data/ide/RunConfigManager.kt). Aktuell unterscheidet der lokale Modus Termux und Ubuntu-Chroot. Zusätzlich gibt es Serverziele. |
| Chroot und Terminal | [ChrootManager](../app/src/main/java/ai/antigem/data/local/chroot/ChrootManager.kt), [chrootctl.sh](../app/src/main/assets/chroot/chrootctl.sh) und [LocalTerminalManager](../app/src/main/java/ai/antigem/data/local/LocalTerminalManager.kt). Ein Droidspaces-Abbild niemals als vorhandenes Chroot übernehmen oder parallel mounten. |
| Bridge und Ports | [LocalServerManager](../app/src/main/java/ai/antigem/data/local/LocalServerManager.kt), [RemoteServerManager](../app/src/main/java/ai/antigem/data/remote/RemoteServerManager.kt) mit `syncLocalForwards` und [Go-Bridge](../agy_ide_bridge/main.go). Die SSH-Weiterleitung ist wiederverwendbar. Die Serverlogik für Start, Stopp und tmux muss separat geprüft werden. |
| Dateien und Build-Werkzeuge | [AntiGemDocumentsProvider](../app/src/main/java/ai/antigem/data/files/AntiGemDocumentsProvider.kt), [ChrootSetup](../app/src/main/java/ai/antigem/data/local/chroot/ChrootSetup.kt) und [AndroidDevManager](../app/src/main/java/ai/antigem/data/androiddev/AndroidDevManager.kt). Die bisherigen Installationspfade und Root-Aufrufe gelten für das Chroot. |
| Desktop | [X11DesktopManager](../app/src/main/java/ai/antigem/data/x11/X11DesktopManager.kt), [Droidspaces X11](https://github.com/kriz84/Droidspaces-OSS/blob/863eed3ccdefc265566d8d11c3dcd48bad86b9d0/src/android/x11.c) und [Grafik und Audio](https://github.com/kriz84/Droidspaces-OSS/blob/dev/Documentation/Graphics-and-Audio.md). |

Bei Droidspaces sind [Monitor](https://github.com/kriz84/Droidspaces-OSS/blob/863eed3ccdefc265566d8d11c3dcd48bad86b9d0/src/monitor/monitor.c), [Gaststart](https://github.com/kriz84/Droidspaces-OSS/blob/863eed3ccdefc265566d8d11c3dcd48bad86b9d0/src/boot/init.c) und [Befehlsausführung](https://github.com/kriz84/Droidspaces-OSS/blob/863eed3ccdefc265566d8d11c3dcd48bad86b9d0/src/container/exec.c) entscheidend. Im Verzeichnis `Android/app/src/main/java/com/droidspaces/app/util/` liegen `ContainerManager.kt`, `ContainerCommandBuilder.kt`, `ContainerInitManager.kt`, `ContainerInstaller.kt` und `RootfsRepository.kt`.

- `--json check` liefert auch bei fehlenden Voraussetzungen Exitcode 0. Das Feld `requirements_met` auswerten.
- `--json show` nennt die Gesamtzahl und die laufenden Container. Bei einem gestoppten Gast war `total` gleich 1 und `running` leer. Für die Auswahl gestoppter Container liest AntiGem zusätzlich die eigenen Verzeichnisse unter `/data/local/antigem/droidspaces/Containers/`. Nur die benötigten Metadaten aus der Host-Konfiguration lesen. Niemals eine Konfiguration als Shell-Skript laden.
- `--json info` liefert Laufzeitdaten zu einem aktiven Gast. Nutzereingaben und Gastdaten bleiben Daten. Alle dynamischen Argumente begrenzen, validieren und getrennt quoten. Weder vollständige Konfigurationen noch Zugangsdaten protokollieren.
- Die eigene CLI verwendet den abstrakten Socket `antigem_droidspaces`. Client und Server prüfen den Root-Peer und den PID-Namespace. Monitor, Mount-Wurzel und cgroups sind von der Standardinstallation getrennt. Das Modul installiert keine permissive SELinux-Regel. Eine Einschränkung durch die vorhandene Geräte-Policy ist im Gerätetest zu klären.

## Wenn die Distributionsliste nicht lädt

Die neue Canary-Version lädt die [beiden Quellen](antigem-container-und-pakete.md) getrennt. Bei einem Fehler die andere Quelle auswählen und später neu laden. Die folgenden Beobachtungen betreffen den früheren Test mit der separaten Droidspaces-App.

Die Android-App zeigte wiederholt `CertPathValidatorException: Trust anchor for certification path not found`. Sie lädt den [offiziellen Katalog](https://github.com/Droidspaces/Droidspaces-rootfs-builder/blob/main/rootfs.json) über HTTPS. Die Anfrage geht von `github.com` per Weiterleitung an `raw.githubusercontent.com`. Android-`curl` und Ubuntu-`curl` erhielten mit Zertifikatsprüfung denselben gültigen Katalog. Dessen Git-Blob stimmte mit der GitHub-Abfrage überein. Alle 18 ARM64-Einträge stimmten bei URL, Größe und deklarierter Prüfsumme mit den [Release-Metadaten](https://github.com/Droidspaces/Droidspaces-rootfs-builder/releases/tag/v20261214-211154) überein.

**Auf dem Testgerät funktionierte die Liste wieder, sobald der Network Interceptor von AntiGem ausgeschaltet war.** Bei erneutem Auftreten zuerst prüfen, ob der Interceptor für Droidspaces aktiv ist. Die Zertifikatsprüfung eingeschaltet lassen. Bleibt der Fehler bestehen, die VPN- und HTTPS-Filter für die App sowie beide Zielhosts vergleichen. [Android beschreibt mögliche Ursachen der Zertifikatsmeldung](https://developer.android.com/privacy-and-security/security-ssl).

**Ausweichweg.** Im Browser ein passendes ARM64-Archiv auswählen, die SHA-256-Prüfsumme der heruntergeladenen Datei kontrollieren und in Droidspaces unter **Container → + → Install from file** die gepackte Datei auswählen. Die Datei muss ein startbares Init-System enthalten. Für einen Versuch einen neuen Namen vergeben. Das vorhandene Chroot und das bestehende Abbild bleiben erhalten.

Die für das Telefon erzeugte HTML-Übersicht vom 16.12.2026 enthält zusätzlich 50 ARM64-Einträge aus dem [Linux-Containers-Spiegel](https://github.com/Droidspaces/linuxcontainers-mirror). [Ubuntu 26.04 heißt Resolute](https://releases.ubuntu.com/resolute/). Dieses zusätzliche Image wurde nur auf Erreichbarkeit und gemeldete Größe geprüft. Am 16.12. wurde dabei noch kein Abbild installiert. Am 17.12. lief ein eigener Testgast mit Ubuntu 24.04 aus diesem Spiegel. Die Spiegel-Links können ablaufen. Prüfsummen gelten nur für den jeweils angegebenen Build.

## Weiterführende Dokumentation

- [Installation auf Android](https://github.com/kriz84/Droidspaces-OSS/blob/dev/Documentation/Installation-Android.md) und [Oberfläche mit Bildern](https://github.com/kriz84/Droidspaces-OSS/blob/dev/Documentation/Usage-Android-App.md)
- [CLI und JSON](https://github.com/kriz84/Droidspaces-OSS/blob/dev/Documentation/Linux-CLI.md), [Einstellungen und Rechte](https://github.com/kriz84/Droidspaces-OSS/blob/dev/Documentation/Features.md) und [Netzwerkmodi](https://github.com/kriz84/Droidspaces-OSS/blob/dev/Documentation/Networking-From-Zero.md)
- [Kernelvoraussetzungen](https://github.com/kriz84/Droidspaces-OSS/blob/dev/Documentation/Kernel-Configuration.md), [Samsung-Buildaktion](https://github.com/Andromodgod/Samsung_KernelSU_SUSFS/blob/main/.github/actions/droidspaces/action.yml) und [Fehlersuche](https://github.com/kriz84/Droidspaces-OSS/blob/dev/Documentation/Troubleshooting.md). Die Buildaktion zeigt vorgesehene Optionen. Für die tatsächlich laufende Konfiguration zählen die Geräteprüfungen.
