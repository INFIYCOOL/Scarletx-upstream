# Schnellbefehle und SSH in AntiGem Dev

Stand 18.12.2026 · [IDE](antigem-ide.md) · [Build-Umgebung](antigem-build-tools.md) · [Gitea Actions](antigem-gitea.md)

## 1. Schnellbefehle verwenden

Im Terminal den **Blitz links neben dem Sitzungsnamen** antippen. Die Leiste lässt sich als Ganzes verschieben. Falls sie ausgeblendet ist, stehen weiterhin das Seitenmenü mit den Sitzungen und die optionale Zusatztaste `COMMANDS` zur Verfügung. Die IDE, ihre Projektkonsole und **Run** nutzen dieselbe Sammlung.

| Geste | Wirkung |
| --- | --- |
| Blitz antippen | Suche, Favoriten, Verlauf, alle Befehle, Variablen und Kategorien öffnen |
| Blitz gedrückt halten | Im Terminal und in der Projektkonsole direkt zu den Favoriten springen |
| Kategorie antippen | Befehle mit Kurzbeschreibung anzeigen |
| Kategorie gedrückt halten | Namen oder Symbol ändern. Beim Löschen einer eigenen Kategorie wechseln ihre Einträge in allen Ordnern zu den eigenen Befehlen. |
| Befehl antippen | Eingaben prüfen, Variablen ausfüllen und die fertige Zeile ansehen |
| Name oder Befehlszeile gedrückt halten | Vorlage mit Platzhaltern ansehen. Gespeicherte Variablenwerte bleiben in dieser Vorschau verborgen. |
| Symbol oder Beschreibung gedrückt halten | Befehl direkt bearbeiten und bei Bedarf in eine andere Kategorie verschieben |
| Drei Punkte antippen | Bearbeiten, anheften, duplizieren, zurücksetzen oder löschen |

Für kleine Bedienelemente **Blitz → Zahnrad → Größere Tippflächen** aktivieren. Der Blitz hat dann 60 statt 48 dp Tippfläche. Zum Tab-Wechsel bleiben 8 dp Abstand. Die Kategoriezeilen wachsen von mindestens 56 auf 68 dp. Die Mindestbreite des Android-Displays kann unverändert bleiben.

- Eine frische Sammlung enthält **194 Vorlagen**. Die beiden Codex-Kategorien ergänzen die bisherigen 141 Vorlagen einmalig. Bearbeitete Einträge, eigene Kürzel, Favoriten und früher gelöschte Beispiele behalten ihren Zustand. **Zahnrad → Fehlende Beispiele wiederherstellen** ergänzt fehlende Vorlagen.
- Mit **+** einen Befehl in der geöffneten Kategorie anlegen. **Neue Kategorie** ist auf der Startseite erreichbar. Die Suche dort berücksichtigt auch Kurzbeschreibungen und Kategorienamen. **Zuletzt verwendet** merkt sich die letzten 15 unterschiedlichen Vorlagen beim Kopieren, Einfügen oder Ausführen. Eingegebene Einzelwerte werden dabei nicht in den Verlauf geschrieben.
- **Global** gilt für alle Projekte. **Dieser Ordner** gilt für die Kombination aus Ziel und Projektpfad. Eine Ordner-Variable hat Vorrang vor der gleichnamigen globalen Variable. Im Terminal bestimmt das aktive IDE-Projekt die Sammlung. Ein `cd` im Terminal ändert den Arbeitsordner der Shell unabhängig davon.
- Das Terminal fügt mit **Einfügen** nur eine Zeile ein. Erst die Eingabetaste sendet sie an die Shell. Vor dem Einfügen prüfen, ob eine leere Eingabezeile bereitsteht. In Run und der IDE startet **Ausführen** nach Prüfung des Ziels den Befehl. Dort funktionieren auch mehrzeilige Vorlagen.

### Mit einem Schrägstrich suchen

Nach dem Update einen **neuen Bash-Tab** im Ubuntu-Chroot oder in der lokalen Bash öffnen. Am leeren Prompt `/git push` eingeben und Enter drücken. Das öffnet die Git-Treffer. Den Suchtext kann man anschließend im Menü ändern. Erst nach Auswahl, Prüfung, **Einfügen** und erneutem Enter läuft der ausgewählte Befehl.

| Eingabe | Ergebnis |
| --- | --- |
| `/q` | Startseite mit den Kategorien |
| `/q Speicherplatz` | Suche in Namen, Befehlen, Beschreibungen und Kategorien der aktuellen Sprache |
| `/git`, `/gitea`, `/ssh` | Jeweilige Kategorie |
| `/linux`, `/files`, `/android` | System, Dateien oder Android-Werkzeuge |
| `/qnap`, `/docker`, `/personal` | NAS, Container oder eigene Befehle |
| `/codex`, `/codex resume` | 20 Codex-Befehle für die Shell oder nur die Vorlagen zum Fortsetzen |
| `/codex-chat`, `/codex-chat plan` | 33 Befehle für die Eingabe in einer laufenden Codex-Sitzung oder nur passende Treffer |
| `/qnap status` | Nur passende NAS-Befehle |
| `/q '@Mein NAS: status'` | Suche in der eigenen Kategorie „Mein NAS“. Im Suchfeld des Blitzmenüs `/q @Mein NAS: status` ohne Anführungszeichen verwenden. |

Die Kürzel stehen unter den Kategorienamen. Für eigene Kategorien dient `/q @Name` als Einstieg. In Bash sind das gewöhnliche Argumente. Suchtexte mit Sonderzeichen in einfache Anführungszeichen setzen. Eine Shell wertet beispielsweise `$`, `;` und `*` schon beim Eingeben aus. Vertrauliche Werte gehören weder in die Suche noch in den Shell-Verlauf.

Die App stellt Bash die Kürzel beim ersten Prompt bereit. Bestehende Pfade oder Funktionen gleichen Namens behalten Vorrang. `type -t /git` sollte im neuen Tab `function` ausgeben. Die App bearbeitet weder `.bashrc` noch `.profile`. Ein eigenes Profil kann den Startbefehl ersetzen. In anderen Shells und über SSH lassen sich die Kürzel im Suchfeld der Blitz-Startseite verwenden.

### Codex im Terminal

1. **Am Bash-Prompt** im gewünschten Ubuntu das Blitzmenü öffnen und **Codex CLI** wählen. Mit `codex --version` lässt sich prüfen, ob Codex dort erreichbar ist. `codex resume` öffnet die Sitzungsauswahl. `codex resume --all` erweitert die Suche auf andere Projektordner desselben Codex-Profils. Geteilte Projektdateien allein teilen keine Chats.
2. **Im laufenden Codex** das Eingabefeld leeren. Über **Blitz → Codex Chat** beispielsweise `/status`, `/skills`, `/plan` oder `/mcp` wählen. Beschreibung lesen, **Einfügen** antippen und die Eingabe in Codex mit Enter bestätigen. Die Vorschau lässt sich auch in der IDE öffnen und kopieren. Für Chatbefehle gibt es dort keinen Shell-Start und in Bash keine Direktausführung.
3. **Die Listen filtern.** In einem neuen Bash-Tab öffnen `/codex` und `/codex-chat` die Kategorien. Sobald Codex selbst die Eingabe übernimmt, das Blitzmenü verwenden. Eigene gleichnamige Kürzel behalten Vorrang. Bei Bedarf die Kategorie lange drücken und ein anderes Kürzel eintragen.

Die Auswahl wurde mit `codex --help` der installierten Version 0.178.0 und der [Codex-Befehlsreferenz](https://learn.chatgpt.com/docs/developer-commands?surface=cli) abgeglichen. Der laufende Client zeigt seine verfügbaren Befehle nach Eingabe von `/`. Manche Funktionen hängen von Version, Konto oder aktivierten Optionen ab. Die Vorlage für `codex exec` wählt eine schreibgeschützte Sandbox. Bei fehlender Kernel-Unterstützung kann diese Anfrage scheitern.

### Eigene Kürzel und ein SSH-Alias

1. **Blitz → Zahnrad → Kürzel der globalen Suche** ändert `/q`, etwa in `/suche`. Dort **Speichern** antippen.
2. Eine Kategorie gedrückt halten und **Kürzel der Kategorie** ändern. Aus `/git push` wird zum Beispiel `/repo push`. Bei **Neue Kategorie** schlägt die App aus „Mein NAS“ automatisch `/mein_nas` vor. Das Kürzel lässt sich ändern oder leeren.
3. Für einen einzelnen Befehl dessen Symbol gedrückt halten oder den Eintrag über die drei Punkte bearbeiten. Ist in deiner SSH-Konfiguration der Host `nas` eingerichtet, trage als feste Befehlszeile `ssh nas` und als **Befehlsalias** `ssh_nas` ein. Der führende Schrägstrich steht bereits im Feld. Den Hostnamen durch deinen eigenen SSH-Host ersetzen.
4. Ohne **Direkt in Bash ausführen** öffnet `/ssh_nas` die Prüfung mit Eingabefeldern. Mit der Option startet Enter am Bash-Prompt die gespeicherte Zeile unmittelbar in derselben Shell. Das Beispiel verwendet deren SSH-Konfiguration, Schlüssel und Agenten. Im Suchfeld des Menüs startet die Eingabe niemals einen Befehl.
5. **Speichern und einen neuen Bash-Tab öffnen.** Die App übernimmt Änderungen sofort ins Menü. Bereits laufende Shells haben ihre eigenen Definitionen. Nach dem Ändern oder Entfernen eines direkten Alias alte Tabs nach Abschluss der Arbeit schließen. Dort kann die alte Definition weiterlaufen.

Der Direktstart lässt sich auch in der Terminalvorschau ändern. Gib zum Beispiel `/ssh_nas` ein und setze unter der angezeigten Zeile den Haken bei **/ssh_nas in neuen Bash-Tabs ohne Bestätigung ausführen**. Die Auswahl wird sofort gespeichert. Das Antippen startet keine Verbindung. In einem neuen Bash-Tab reicht anschließend `/ssh_nas` mit Enter. Um die Vorschau wieder einzuschalten, öffne den Befehl über den Blitz und entferne den Haken. Schließe ältere Tabs, sobald du dort fertig bist.

Kürzel gelten eindeutig für die gesamte Sammlung. Erlaubt sind bis zu 32 Zeichen aus `a–z`, `0–9`, `_` und `-`, beginnend mit einem Buchstaben. Pfade wie `/usr` oder `/etc` sind reserviert. Direkte Aliase gelten für globale, feste Einzeiler ohne Vorlagenvariablen. Sie nehmen keine weiteren Argumente entgegen. Für Ordnerbefehle und Vorlagen mit Eingabefeldern bleibt die Vorschau aktiv. Beim Import aus JSON oder XML werden alle Aliase zunächst mit Vorschau eingerichtet. Vor dem Freischalten die Befehlszeile prüfen.

Unter Ubuntu startet `su -l` zuerst eine äußere Login-Shell. Das systemd-Profil legt dort `PROMPT_COMMAND` als Array an. Bash exportiert solche Arrays nicht. Der korrigierte Starter gibt der interaktiven Bash den Initialisierer über `/usr/bin/env` mit. Eine private Tabelle enthält nur die Kürzel und ausdrücklich für den Direktstart freigegebene Zeilen. Sie wird beim Start im Ubuntu-Benutzerkontext über einen Dateideskriptor gelesen. Die App übergibt keine Befehlsinhalte in den Prozessargumenten. Die normale Menüsuche übermittelt dem aktiven Tab lediglich den Suchtext.

### Sortieren und Werte merken

**Sortieren** neben dem Suchfeld öffnet die Reihenfolge der sichtbaren Einträge. Auf der Startseite sind das die Kategorien. Innerhalb einer Kategorie, unter **Alle Befehle**, **Favoriten** oder **Variablen** lassen sich die jeweiligen Einträge ordnen. Erst filtern, um nur bestimmte Plätze zu vertauschen. Den Griff ziehen, bei Bedarf die Richtung wechseln und erst am gewünschten Platz loslassen. Am oberen und unteren Rand scrollt die Liste mit. Alternativ die Pfeile, **A → Z** oder **Z → A** verwenden. **Speichern** übernimmt die Reihenfolge. **Abbrechen** verwirft den Entwurf.

Die Befehlslisten teilen eine Reihenfolge. Wer etwa Favoriten tauscht, tauscht auch deren Plätze in der Gesamtliste. Beim ersten Sortieren bleibt die bisherige Anordnung der übrigen Einträge erhalten. Ein neu angehefteter Befehl kommt nach oben. **Zuletzt verwendet** bleibt zeitlich sortiert. JSON und XML sichern auch die gewählte Reihenfolge. Vor einem Wechsel zurück zu einer älteren APK den bisherigen Export aufbewahren.

In der Befehlsprüfung stehen Beschreibung, Eingabefelder und die fertige Zeile. Standardmäßig bleibt eine Änderung einmalig. Für jede Variable einzeln **Wert fürs nächste Mal speichern** oder **Gespeicherten Wert ersetzen** anhaken. Wenn ein Projekt aktiv ist, kann man einen globalen Wert für **Diesen Ordner** überschreiben. Ein bestehender Ordnerwert bleibt auf diesen Ordner beschränkt. Kopieren, Einfügen und Ausführen speichern die markierten Werte bei der Bestätigung. Beim Zurückgehen vor der Bestätigung bleibt die Sammlung unverändert.

### Git und Gitea ausprobieren

1. Im richtigen Repository zuerst **Git & GitHub → git status** antippen. Die Vorschau zeigt `git status -sb`. Zum Testen **Einfügen** antippen und die Zeile am Prompt prüfen.
2. **git switch** öffnen. Die Auswahl für `@[$BRANCH]` enthält lokale Branches. Vor einem Wechsel den Arbeitsstand prüfen. Für einen reinen Menütest genügt es, einen Branch auszuwählen und die Vorschau wieder zu schließen.
3. Für **git fetch …** oder **Gitea → git ls-remote** mit `@[$REMOTE]` einen eingerichteten Remote-Namen wählen. Bei **git merge** zeigt `@[$REMOTE_BRANCH]` lokal bekannte Namen wie `origin/feature/name`. Die Namen stammen aus der IDE-Bridge. Die Liste löst weder Fetch noch Push aus. Der zuletzt bekannte Stand kann älter als der auf dem Server sein.
4. Bei Ubuntu-Chroot den angezeigten **Git-Ordner für Vorschläge** mit `pwd` vergleichen. Der Shell-Ordner ist je nach Sitzung nicht zuverlässig erkennbar. Bei Bedarf ein IDE-Projekt wählen oder den absoluten Pfad eintragen und **Git-Namen laden** antippen. Das ändert nur die Vorschläge. Der Befehl läuft weiterhin im aktuellen Ordner der Shell. Auch ohne passende Bridge kann man Werte von Hand eingeben.

Die Vorlage `git push` verwendet die Git-Konfiguration der Shell. `git push -u` verweist ausdrücklich auf `origin`. **git push · HEAD** lässt das Ziel auswählen. Vor dem Push lässt sich in der [Git-Übersicht](antigem-ide.md#git-übersicht) das Ziel prüfen.

### Git-Remote und SSH-Host unterscheiden

`origin` und `gitea` sind Namen für Remotes im aktuellen Repository. Üblicherweise stehen sie in `.git/config`. `git rev-parse --git-path config` zeigt den Pfad auch bei mehreren Arbeitskopien. Ein Name bezeichnet je nach Projekt eine andere URL. `gitea-lan` ist dagegen ein Host-Eintrag in `~/.ssh/config`. Den können alle Git-Projekte desselben Ubuntu-Benutzers verwenden.

```bash
cd ~/projects/Android/antigem
git rev-parse --show-toplevel
git remote -v
git remote get-url --push --all gitea
git branch --show-current
git push --dry-run gitea HEAD
```

Die letzte Zeile nimmt Kontakt zum Server auf und zeigt den geplanten Push. Zum Vergleichen nach einem `git fetch --all` dient **origin ↔ gitea**. Erst nach der Zielprüfung **git push gitea HEAD** wählen. Das schreibt den aktuellen Branch unter seinem eigenen Namen auf Gitea.

In AntiGem ist `gitea` schon eingerichtet. In einem weiteren vorhandenen Projekt mit eigenem Gitea-Repo einmal **git remote add gitea** auswählen und dessen URL eintragen, etwa `git@gitea-lan:kriz/mein-projekt.git`. Für einen frischen Klon direkt von Gitea eignet sich `git clone -o gitea -- git@gitea-lan:kriz/mein-projekt.git`. Ein globaler Eintrag mit einer festen Projekt-URL könnte Änderungen im falschen Repository landen lassen.

### Weitere Vorlagen

| Bereich | Beispiele und Ziel |
| --- | --- |
| SSH | `cat ~/.ssh/config` liest die Einstellungen. `nano ~/.ssh/config` öffnet sie zum Bearbeiten. `ssh -G` zeigt die wirksame Konfiguration für einen Host. |
| Dateien & Editoren | `cat`, `less`, `nano`, `grep`, `find`, `tail -f`, Prüfsummen und Ordnergrößen. Für einen eingegebenen Dateipfad einen relativen oder absoluten Pfad verwenden. Ein als Wert eingegebenes `~` bleibt wörtlich erhalten. |
| Linux und Android | Speicher, Mounts, PATH, SDK, Gradle und ADB im gewählten Terminal prüfen. `systemctl` und `journalctl` setzen ein passendes System voraus. |
| QNAP | Die 15 Abfragen für Modell, Firmware, Temperatur, RAID, Freigaben, Pakete und Netzwerk in der SSH-Sitzung des NAS starten. Die Auswahl orientiert sich an `Qnap_Control-Center`. Die Verfügbarkeit hängt vom Modell, QTS und den Leserechten ab. |
| Docker | Container, Compose-Projekte, belegten Platz, Ports und Logs auf dem Docker-Host prüfen. |

### Das Menü sichern oder übertragen

1. **Blitz → Zahnrad** öffnen. **JSON** oder **XML** exportieren und im Android-Dateidialog einen Speicherort auswählen. Die Datei enthält Kategorien, Symbole, Vorlagen aller Ordner, Variablen, Favoriten, Verlauf und die Einstellung für größere Tippflächen. Die Zuordnung zu Ziel und Projektpfad bleibt erhalten.
2. Gespeicherte Werte werden standardmäßig durch leere Werte ersetzt. Für eine vollständige Sicherung vorher **Gespeicherte Variablenwerte im Klartext einschließen** aktivieren. Die Option wird nach dem Export zurückgesetzt. Befehlszeilen und Beschreibungen stehen immer im Klartext in der Datei.
3. Vor dem Import den aktuellen Stand sichern. **JSON oder XML importieren** öffnet die Dateiauswahl. Die App prüft die Datei und zeigt die Anzahl der Kategorien, Befehle und Variablen. **Menü ersetzen** überschreibt die gesamte Sammlung einschließlich bestehender Werte. **Abbrechen** erhält die Sammlung.
4. Auch eine gültige Datei kann riskante Shell-Befehle enthalten. Nur eigene oder vertrauenswürdige Sicherungen verwenden. Beim Import wird kein Befehl ausgeführt.

### Eine Variable ausprobieren

1. **Schnellbefehle → Variablen → Neue Variable** öffnen. Als Namen `MAIL` und als Beschreibung etwa „Testadresse“ wählen. Den Wert `test@example.invalid` eintragen oder für eine Rückfrage bei jeder Verwendung leer lassen.
2. Unter **Eigene Befehle → +** den Cursor nach dem Leerzeichen hinter `printf '%s\n'` setzen. In der Variablenauswahl nach `MAIL` oder „Testadresse“ suchen. Gespeicherte Variablen und Eingaben, die erst beim Verwenden abgefragt werden, stehen in getrennten Gruppen. Gedrückt halten oder auf das Info-Symbol tippen zeigt Beschreibung und Wert. Kurz antippen fügt den Platzhalter ein. Die fertige Zeile lautet `printf '%s\n' @[$MAIL]`.
3. Speichern und den Befehl zur Prüfung öffnen. Bei Bedarf den Wert für diesen Lauf eingeben. Im Terminal **Einfügen** wählen, die Zeile prüfen und erst dann Enter drücken. Als Ausgabe erscheint die Testadresse.
4. Unter **Variablen** den Namen in `CONTACT` ändern. Vor dem Speichern zeigt die App die Anzahl betroffener Vorlagen an. Danach steht im Beispiel `@[$CONTACT]`. `$MAIL` und `@[$MAIL_BOX]` bleiben erhalten. Ein bereits vergebener Name im gleichen Bereich blockiert das Speichern.

Beim Umbenennen einer Ordnervariable ändern sich nur Vorlagen dieses Ordners. Eine globale Umbenennung aktualisiert globale Vorlagen sowie Ordnervorlagen ohne lokalen Ersatz für den alten Namen. Prüfe bei gleichnamigen Ordnervariablen anschließend, welchen Wert eine globale Vorlage im jeweiligen Ordner erhält. Über die Detailansicht können Mitlesende am Bildschirm gespeicherte Werte sehen.

Die App übergibt den Wert als ein einzelnes Argument. Den Platzhalter nach einem Leerzeichen außerhalb von Anführungszeichen einsetzen. Verschachtelte Shell-Befehle und Here-Dokumente sind bei diesen Vorlagen gesperrt. Gewöhnliche Shell-Variablen wie `$MAIL` und `$HOME` behalten ihre Bedeutung. Die Schnellbefehle verändern keine Login-Datei.

[QuickCommandStore](../app/src/main/java/ai/antigem/data/ide/QuickCommandStore.kt) speichert die Sammlung lokal im App-Verzeichnis für Daten ohne automatisches Backup. Die Werte sind Klartext und können im Terminalverlauf oder in Ausgaben erscheinen. Passwörter, Tokens und Schlüssel gehören in einen geeigneten geschützten Speicher. Das Git-Backup des Entwicklungsstands enthält keine persönlichen Vorlagen.

## 2. SSH-Schlüsselpaar erstellen (geplant)

**Einstieg über Private Space → SSH-Schlüssel → + → Schlüsselpaar erstellen.** Beim Einrichten eines Servers unter **Where agents run → SSH** zusätzlich **Aus Private Space auswählen** oder **Neu erstellen** anbieten. Der lokale Bildschirm `create_key.jpg` dient als Beispiel für Bezeichnung, öffentlichen und privaten Anteil, RSA, Ed25519 und Speichern.

1. Bezeichnung und optional einen Kommentar eingeben. Den gewünschten Schlüsseltyp auswählen. Vor der Umsetzung die beiden Formate mit der in AntiGem enthaltenen Bibliothek und den unterstützten Android-Versionen prüfen.
2. Das Schlüsselpaar lokal erzeugen. Den öffentlichen Schlüssel und seinen Fingerabdruck zeigen. Den privaten Teil standardmäßig verdecken. Eine Passphrase und ihre Bestätigung vorsehen. Bei Namenskollisionen ein neues Paar separat ablegen.
3. **Speichern** legt den Eintrag im entsperrten Private Space ab. **Öffentlichen Schlüssel kopieren** gibt nur den öffentlichen Anteil weiter. Ein Serverzugang kann auf den Eintrag verweisen. Die Anlage allein verändert keinen Server.
4. Im Serverdialog den gespeicherten Eintrag auswählen und die Verbindung über den vorhandenen Test prüfen. Ein gesperrter Speicher, eine falsche Passphrase oder ein Abbruch lassen bestehende Verbindungen und Schlüssel unverändert.

### Vorhandene Bausteine und Grenzen

- [SpaceModel](../app/src/main/java/ai/antigem/data/privatespace/SpaceModel.kt) kennt `SSH_KEY` mit Host, Benutzer, privatem und öffentlichem Schlüssel sowie Passphrase. [SpaceItemsUi](../app/src/main/java/ai/antigem/ui/privatespace/SpaceItemsUi.kt) hat bereits einen Filter für diese Einträge.
- [ServersSettingsScreen](../app/src/main/java/ai/antigem/ui/settings/ServersSettingsScreen.kt) kann Schlüssel und Passphrase entgegennehmen. [SshSessionFactory](../app/src/main/java/ai/antigem/data/ssh/SshSessionFactory.kt) verwendet JSch. Vor dem Anschluss prüfen, wie verschlüsselte Schlüssel bei einer direkten Übergabe entschlüsselt werden und wie ein Serverprofil eine Referenz statt einer zweiten Kopie speichern kann.
- [PcConnect.clientKey](../app/src/main/java/ai/antigem/data/pc/PcConnect.kt) erzeugt bereits ein eigenes ECDSA-Paar für die PC-Kopplung. Dieses Paar bleibt unberührt. Die gewünschte Funktion verwaltet eigene, benannte SSH-Zugänge.
- Ein privater Schlüssel, der in einem geteilten Bild sichtbar war, darf für neue Verbindungen nicht wiederverwendet werden. Bei einem verwendeten Paar den alten Zugang widerrufen und ein neues Paar anlegen. [Hinweise zum Widerruf von Zugangsdaten](https://docs.github.com/en/authentication/keeping-your-account-and-data-secure/revoking-your-credentials)

**Prüffälle** – Beide Schlüsseltypen mit frischen Testdaten, passphrasengeschütztes Speichern und Wiederöffnen, falsche Passphrase, gesperrter Speicher, doppelte Bezeichnung, nur öffentlichen Teil kopieren, Abbruch ohne Datei, keine privaten Inhalte in Logs oder normalen Profil-Exporten und unveränderte PC-Kopplung.
