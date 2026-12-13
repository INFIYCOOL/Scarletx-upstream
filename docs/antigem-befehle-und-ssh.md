# Schnellbefehle und SSH in AntiGem Dev

Stand 13.12.2026 · [IDE](antigem-ide.md) · [Build-Umgebung](antigem-build-tools.md)

## 1. Schnellbefehle verwenden

Im vollständigen Terminal das Seitenmenü mit den Sitzungen öffnen und **Schnellbefehle** wählen. Optional lässt sich die Zusatztaste `COMMANDS` einrichten. Dieselbe Sammlung ist über **Run** und über den Blitz in der IDE erreichbar. In der eingebetteten Projektkonsole der IDE dafür den Blitz der IDE benutzen.

- Die Sammlung beginnt mit 15 bearbeitbaren Befehlen. Darunter sind `git status -sb`, `git diff --staged`, `git switch`, `git commit` und `git push`. Häufige Befehle oben anheften. Ein Beispiel lässt sich duplizieren oder einzeln zurücksetzen. **Fehlende Beispiele wiederherstellen** ergänzt gelöschte Beispiele und erhält Änderungen an den übrigen.
- **Global** gilt für alle Projekte. **Dieser Ordner** gilt für die Kombination aus Ziel und Projektpfad. Eine Ordner-Variable hat Vorrang vor der gleichnamigen globalen Variable. Im Terminal bestimmt das aktive IDE-Projekt die Sammlung. Ein `cd` im Terminal ändert den Arbeitsordner der Shell unabhängig davon.
- Das Terminal fügt mit **Einfügen** nur eine Zeile ein. Erst die Eingabetaste sendet sie an die Shell. Vor dem Einfügen prüfen, ob eine leere Eingabezeile bereitsteht. In Run und der IDE startet **Ausführen** nach Prüfung des Ziels den Befehl. Dort funktionieren auch mehrzeilige Vorlagen.

### Eine Variable ausprobieren

1. **Schnellbefehle → Variablen → Neue Variable** öffnen. Als Namen `MAIL` und als Beschreibung etwa „Testadresse“ wählen. Den Wert `test@example.invalid` eintragen oder für eine Rückfrage bei jeder Verwendung leer lassen.
2. Unter **Befehle → Neuer Befehl** den Cursor nach dem Leerzeichen hinter `printf '%s\n'` setzen. Über die Variablenauswahl `MAIL` einfügen. Die fertige Zeile lautet `printf '%s\n' @[$MAIL]`.
3. Speichern und den Befehl zur Prüfung öffnen. Bei Bedarf den Wert für diesen Lauf eingeben. Im Terminal **Einfügen** wählen, die Zeile prüfen und erst dann Enter drücken. Als Ausgabe erscheint die Testadresse.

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
