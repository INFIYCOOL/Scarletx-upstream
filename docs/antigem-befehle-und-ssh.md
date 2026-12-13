# Befehlsvorlagen und SSH-Schlüssel in AntiGem

[Zurück zur Integrationsübersicht](antigem-integration.md) · Entwurf vom 13.12.2026

**Stand** – Zwei Wünsche für eine spätere Etappe nach den laufenden IDE- und Werkzeugtests. Diese Notiz beschreibt die Bedienung und Integrationspunkte. Sie enthält weder Zugangsdaten noch eine Kopie der lokalen DaRemote-Bilder. Für die Beispiele werden erfundene Werte verwendet.

## 1. Befehle mit wiederverwendbaren Variablen

**Einstieg über Run → Global oder Projekt.** Die Liste, das Plus, mehrzeilige Befehle, Duplizieren und der Geltungsbereich haben bereits ein Gegenstück in [RunScreen](../app/src/main/java/ai/antigem/ui/run/RunScreen.kt). Die lokalen Vorlagen `Liste_befehle.jpg`, `Variable_erstellen.jpg` und `Vorlage_command_mit_variable.jpg` zeigen vor allem, was der Editor zusätzlich braucht.

1. In der Befehlsliste **Variablen** öffnen. Über **+** einen Namen, eine Beschreibung, den Wert und den Geltungsbereich erfassen. Beispiel für den Namen ist `MAIL`. In der Liste steht `$MAIL` mit der Beschreibung „Adresse für Testausgaben“. Die erste Fassung sollte sich auf gewöhnliche Textwerte beschränken.
2. Unter **Neuer Befehl** oder **Bearbeiten** im Textfeld den Cursor setzen. **Variablen** öffnet die Auswahl und fügt dort den markierten Platzhalter ein. Ein Chip oberhalb des Befehls führt zurück zu seiner Definition. Der Befehl bleibt mehrzeilig bearbeitbar.
3. Eine ungefährliche Probe könnte `printf '%s\n' @[$MAIL]` sein. Mit dem Beispielwert `test@example.invalid` soll genau diese Adresse als einzelnes Argument ankommen. Die Kombination aus Paketaktualisierung und Mailadresse im Bild diente nur zum Zeigen der Oberfläche.
4. Vor dem Ausführen Ziel, Arbeitsverzeichnis, Vorlagentext und verwendete Variablennamen prüfen. Bei einem fehlenden Wert zur Variablenverwaltung führen. Abbrechen startet nichts. Beim Löschen anzeigen, welche Vorlagen noch darauf verweisen.
5. Die IDE kann dieselben Projektbefehle starten. Ein Schnellzugriff im Terminal wäre später sinnvoll. Dort **Einfügen** und **Ausführen** getrennt anbieten.

### Umsetzungspunkte für später

- [RunProfiles](../app/src/main/java/ai/antigem/data/ide/RunProfiles.kt) und [RunConfigManager](../app/src/main/java/ai/antigem/data/ide/RunConfigManager.kt) kennen Projektprofile, globale Befehle und ältere Profile. Die Vorlage kann die Referenz speichern. Persönliche Werte sollen beim Teilen des Projekts auf dem eigenen Gerät bleiben. Ein globaler Eintrag in der Liste bedeutet keine automatische Änderung an `.bashrc`.
- [RunCommand](../app/src/main/java/ai/antigem/data/ide/RunCommand.kt) ist der gemeinsame Ort für die Auflösung in IDE und Run. `@[$MAIL]` wäre ein sichtbarer Vorlagenplatzhalter nach dem Vorbild des Bildes. Bereits vorhandene Shellvariablen wie `$MAIL`, `$HOME` und IDE-Platzhalter wie `${workspaceFolder}` behalten ihre Bedeutung. Bezeichner prüfen und Texte als Daten übergeben. Weder erneute Shell-Auswertung noch rekursive Ersetzung.
- Die [Umgebungsübersicht](antigem-build-tools.md) zeigt beobachtete Prozesswerte. Eigene Vorlagenvariablen werden getrennt bearbeitet. Zugangsdaten gehören nicht in Projektdateien, Verlauf, Vorschautext oder Chat. Vor einer späteren Umsetzung klären, ob Variablen zusätzlich pro Server gelten sollen und wie gleichnamige Einträge behandelt werden.

**Prüffälle** – Globale Befehle ohne Projekt, zwei gleichnamige Variablen in verschiedenen Projekten, Bearbeiten ohne Verlust der Referenz, ein Wert mit Leerzeichen, Apostroph und Dollarzeichen, unbekannte Variable, Abbruch, Wechsel zwischen Termux und Ubuntu sowie ein verbundenes Ziel ohne Shellzugriff.

## 2. SSH-Schlüsselpaar erstellen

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
