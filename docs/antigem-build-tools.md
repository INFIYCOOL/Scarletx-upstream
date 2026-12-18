# Android-Werkzeuge prüfen und Versionen für ein Projekt auswählen

[Zurück zur Integrationsanalyse](antigem-integration.md) · [Warum im Ubuntu-Chroot ein anderes aapt2 nötig ist](antigem-ubuntu-arm64-build-tools.md) · Stand 18.12.2026

**Droidspaces auf `standalone-dev`.** Für [die Einrichtung im Ubuntu- oder Debian-Gast](antigem-container-und-pakete.md#build-werkzeuge) die Zeile mit Gastname, Benutzer und PID prüfen. Der Paketkatalog ist gemeinsam. Der vorhandene Werkzeugstand, die Passworteingabe und das SDK gehören zum ausgewählten Gast. Die folgenden Hinweise zu Termux und zum lokalen Chroot gelten weiter für die lokale Auswahl.

**Schnelleinstieg für bestehende Apps.** In `standalone-dev` das Projekt auswählen, dann **Settings → Packages and tools → Ziel → Build tools** öffnen. [Build environment](#umgebung-und-path-im-entwicklungsbuild) zeigt unter anderem `ANDROID_HOME` und den Suchpfad. [Build tools and versions](#versionen-auswählen) vergleicht die Projektvorgaben mit dem installierten Bestand. Erst der bestätigte Plan installiert Pakete. Die passenden Setup-Skripte für 2.0.9 liegen in `antigem_plugins` auf `toolchain-dev` (1.2.8).

## Bereits implementierte Prüfungen

- [Projektanalyse](../app/src/main/java/ai/antigem/data/androiddev/AndroidProjectInspector.kt) liest Gradle-Dateien, `projectDir`, Versionen, Wrapper und ausgewählte Properties. Sie startet kein Projekt. Noch unbekannte oder dynamische Angaben bleiben offen. Bei diesem Checkout ergeben sich drei Plattformen und zweimal NDK 27.1.12297006.
- [Paketkatalog](../app/src/main/java/ai/antigem/data/androiddev/AndroidPackages.kt) liest auf Anforderung den [Google-Index](https://dl.google.com/android/repository/repository2-4.xml) und trennt Kanal, Vorschau, veraltete Pakete und Linux-Archivgröße. Die letzte gültige Fassung bleibt für den Offline-Betrieb im App-Cache.
- [Shellprüfung](../app/src/main/assets/android-tools/inspect.sh) trennt fehlende, leere und vorhandene Entwicklungspfade. Sie erfasst die Reihenfolge der Befehle und meldet abweichende CMake-Versionen und unpassende Host-Programme. Die [Bridge](../agy_ide_bridge/pkg/handlers/tool_environment.go) liefert eine eigene Momentaufnahme. Andere exportierte Variablen erscheinen nur mit Namen. Die Abfragen schreiben die Ergebnisse in kein Protokoll.
- [Bestandsvergleich](../app/src/main/java/ai/antigem/data/androiddev/ToolEnvironment.kt) unterscheidet Projektanforderungen, verfügbare und installierte Versionen. [Tests](../app/src/test/java/ai/antigem/data/androiddev) prüfen die Auswahl mit und ohne Katalog, bei Konflikten und nach einem Laufzeitwechsel. Die optionalen Testvariablen `ANTIGEM_TEST_PROJECT` und `ANTIGEM_TEST_REPOSITORY_XML` erlauben den Abgleich mit dem echten Checkout und einer lokalen Kopie des Google-Katalogs.
- Plugin `android-tools-dev` ab `5cf33e1` unterstützt explizite Paketpläne. `ab3be01` hält die gemeinsame Installation der Platform-Tools auch bei anderen ausgewählten Vorschauen im stabilen Kanal. Die Testkopien von NDK r27b und r28c bauten je eine ARM64-Variante von `libtermux.so`. CMake 3.22.1 und 3.31.6 bauten getrennte Ninja-Testprojekte. Das SDK der laufenden App blieb dabei unverändert.

## Was sich heute prüfen lässt

In **Settings → Packages and tools → Lokaler Standard → Build tools → Check the tools** startet [Check](../app/src/main/java/ai/antigem/ui/settings/AndroidDevScreen.kt) den Schritt `doctor`. Er arbeitet im Chroot als Root mit eigens gesetztem Suchpfad. Für die Sicht des Build-Benutzers im zugehörigen Terminal diese Bash-Befehle ausführen. Sie lesen nur ausgewählte Variablen und suchen Programme.

```bash
for name in JAVA_HOME ANDROID_HOME ANDROID_SDK_ROOT ANDROID_NDK_HOME ANDROID_NDK_ROOT NDK_HOME GRADLE_HOME GRADLE_USER_HOME; do
    if [[ -v $name ]]; then
        printf '%s=%s\n' "$name" "${!name:-<leer>}"
    else
        printf '%s=<nicht gesetzt>\n' "$name"
    fi
done
printf '%s\n' "$PATH" | tr ':' '\n' | nl -ba
for tool in java javac sdkmanager adb fastboot aapt2 zipalign apksigner ndk-build cmake ninja gradle adev; do
    type -aP "$tool" 2>/dev/null || printf '%s fehlt im PATH\n' "$tool"
done
```

Im geprüften Ubuntu 26.04 auf ARM64 setzen `/etc/profile.d/antigem-android.sh` und der Starter `adev` die Java- und SDK-Pfade. `ANDROID_HOME` und `ANDROID_SDK_ROOT` zeigen auf `/opt/antigem/android-sdk`, `JAVA_HOME` auf `/usr/lib/jvm/java-21-openjdk-arm64`. Der Suchpfad enthält unter anderem `cmdline-tools/latest/bin` und `platform-tools`. `sdkmanager` und `adb` sind erreichbar. `ndk-build`, `zipalign` und `apksigner` liegen in Versionsordnern außerhalb des Suchpfads. Bei einem Projekt mit `./gradlew` ist ein fehlendes globales `gradle` allein kein Fehler.

### Paketversionen im Terminal anzeigen

Für den Abgleich mit dem Online-Katalog im Ubuntu-Terminal zuerst `ANDROID_HOME` prüfen. Dieser Aufruf lädt Paketinformationen und filtert die Liste auf die vier relevanten Gruppen. Er installiert keine Werkzeuge.

```bash
sdkmanager --sdk_root="${ANDROID_HOME:?ANDROID_HOME fehlt}" --list --channel=0 |
    grep -iE '^(Installed packages|Available packages|Available updates|[[:space:]]*(platforms;android-|build-tools;|ndk;|cmake;))'
```

Die Abschnitte „Installed packages“ und „Available Packages“ getrennt lesen. **„Verfügbar“ kann auch „bereits installiert“ bedeuten.** Bei einem Kommunikationsfehler bleibt offen, ob eine fehlende Version noch angeboten wird. Für ältere Projekte kann `--include_obsolete` die Liste ergänzen.

### Beispiel mit diesem AntiGem-Checkout

| Werkzeug | Vorgabe im Projekt | Befund im aktiven Ubuntu |
| --- | --- | --- |
| SDK-Plattform | [`:app`](../app/build.gradle.kts#L160) benötigt 37.1, [`:termux-am`](../termux-am-build/build.gradle.kts#L15) benötigt 36 | 36 und 37.0 installiert. `platforms;android-37.1` im Katalog verfügbar. 37.0 erfüllt die Minor-Vorgabe von `:app` nicht. |
| SDK Build-Tools | Keine explizite `buildToolsVersion` in `:app`. Das [Android Gradle Plugin (AGP) 9.5.1](../gradle/libs.versions.toml#L2) hat [36.0.0 als Standard](https://developer.android.com/build/releases/agp-9-5-0-release-notes). | 36.0.0 installiert. `aapt2` wird über `android.aapt2FromMavenOverride` auf `/usr/bin/aapt2` umgeleitet. `zipalign` im Paket ist eine x86-64-Datei. |
| NDK | [`:app`](../app/build.gradle.kts#L162) und [`:termux-terminal-emulator`](../termux-terminal-emulator-build/build.gradle.kts#L14) beziehen 27.1.12297006 aus [`libs.versions.toml`](../gradle/libs.versions.toml#L3). | `ndk;27.1.12297006` im Katalog verfügbar. Installiert ist 28.2.13676358. Das globale Gradle-Skript überschreibt standardmäßig die Projektvorgabe mit dieser Version. |
| CMake | [Das Terminalmodul](../termux-terminal-emulator-build/build.gradle.kts#L38) verwendet `ndkBuild`. Daraus folgt kein CMake-Bedarf. | `cmake/3.22.1/bin/cmake` verweist auf `/usr/bin/cmake`. Das Programm meldet **4.2.3**. |
| Java und Gradle | [JVM-Toolchain 21](../app/build.gradle.kts#L281), [Java-Quell- und Zielversion 17](../app/build.gradle.kts#L231), [Gradle Wrapper 9.6.1](../gradle/wrapper/gradle-wrapper.properties) | JDK 21 ist installiert. Die Test-Builds verwenden ein separates Gradle- und SDK-Verzeichnis. |

Die Abfrage mit den Command-Line Tools 21.0 lief in einem temporären SDK- und Benutzerverzeichnis, zuerst leer, dann mit Kopien der fünf lokalen Paketbeschreibungen. Alle fünf installierten IDs standen auch im Online-Katalog. Deshalb die Listen über die vollständige Paket-ID zusammenführen und die Paketrevision separat vergleichen. Beim zweiten Test legte das Werkzeug die Cachedatei `.knownPackages` im temporären SDK an. Diese reine Listenabfrage installierte keine Werkzeuge. Für die späteren Build-Tests wurden die fehlenden Versionen in einem separaten Test-SDK ergänzt.

`sdkmanager --list --channel=0` lieferte am Prüftag 53 Plattform-, 63 Build-Tools-, 32 NDK- und 15 CMake-Einträge. Der direkt eingelesene Google-Index ergab einschließlich Vorschauen und veralteter Pakete 59 Plattformen, 83 Build-Tools-, 69 NDK- und 17 CMake-Einträge. Die Zahlen hängen von Quelle, Zeitpunkt und Filter ab. Auch bei `--channel=0` kamen Namen mit `beta` und `rc` zurück. Diese gesondert kennzeichnen. [Android dokumentiert die Paket-IDs und Listenoptionen](https://developer.android.com/tools/sdkmanager) und kennzeichnet `sdkmanager` inzwischen als veraltet. Den Katalogzugriff austauschbar halten und vor einem Wechsel zu `android sdk list` dessen Lauffähigkeit auf dem jeweiligen Host prüfen.

## Umgebung und PATH im Entwicklungsbuild

1. Im Projektwähler den Ordner der zu bauenden App öffnen. Oben in **Settings → Packages and tools → Ziel → Build tools** auf **Build environment** tippen. Dieselbe Ansicht ist auch über die Servereinstellungen erreichbar. Über die Settings-Suche lässt sie sich beispielsweise mit `ANDROID_HOME` finden.
2. **User shell**, **Termux**, **Ubuntu (PRoot)**, **adev** oder **IDE bridge** wählen, soweit im aktiven System verfügbar. Die Auswahl wechselt nur die abgefragte Prozessumgebung. Über die Settings-Suche führen beispielsweise **PATH order** und **Installed tools** direkt zum jeweiligen Reiter. Die App startet dafür kein gestopptes Chroot. Gespeicherte Servernamen und lokale Installationen stehen unter der Liste. Für ein entferntes Ziel ohne Shellfreigabe sendet die App keine Abfrage. Eine ältere Bridge kennt den neuen Endpunkt noch nicht.
3. In **Environment variables** den Namen `ANDROID_HOME` suchen. `Unset` steht für eine nicht gesetzte Variable, `Empty` für einen leeren Wert, `Missing` für einen fehlenden Ordner. **Value hidden** schützt die Inhalte anderer Variablen. Die Werte der bekannten Entwicklungspfade und eine lokale X11-Anzeige wie `:1.0` sind sichtbar. Die Liste zeigt einen neuen Prozess im gewählten System. Ein manuelles `export` in einem anderen Terminal gilt nur für dieses und dessen Kindprozesse.
4. Unter **PATH order** die Reihenfolge und doppelte oder fehlende Verzeichnisse prüfen. Unter **Commands** steht beim ersten gefundenen Programm **First match**. Ein Tool kann installiert sein und über Gradle oder einen absoluten Pfad funktionieren, obwohl die Shell es über seinen Kurznamen nicht findet.
5. Unter **Installed tools** und **Project and Gradle** den verwalteten SDK-Ordner, gewünschte und vorhandene Revisionen, Wrapper-Cache, Java-Toolchain, ABI-Filter und erkannte Überschreibungen vergleichen. **Inferred from AGP** kennzeichnet den bekannten Standard der getesteten AGP-Version 9.5.1. **Could not resolve statically** bleibt bei dynamischen Namen, nicht lesbaren Modulen oder unbekannten AGP-Vorgaben stehen.

Das [Umgebungsfenster](../app/src/main/java/ai/antigem/ui/settings/BuildEnvironmentDialog.kt) zeigt die sichtbaren Programme und ausgewählte Gradle-Einstellungen. Ob ein Programm eine konkrete Plattform verarbeiten kann, klärt ein echter Test. Beim [Vergleich von zwei aapt2-Versionen für Ubuntu auf ARM64](antigem-ubuntu-arm64-build-tools.md) konnte `2.19-debian` die Plattformen 36, 37.0 und 37.1 nicht verarbeiten. Bei diesem Systemwerkzeug, einem entsprechenden Gradle-Eintrag und `compileSdk` ab 36 erscheint ein Hinweis. AntiGem führt zur Prüfung nur `/usr/bin/aapt2 version` aus. Ein selbst eingetragener Programmdateipfad aus einem Projekt wird dafür nie aufgerufen. Ein passender Pfad kann für genau einen Build angegeben werden.

### PATH und ANDROID_HOME dauerhaft setzen

1. **Build-Umgebung** öffnen. Die lokale Ubuntu-Benutzer-Shell oder den lokalen Container wählen. Unter **PATH** auf **Shell-Vorgaben** tippen. Eine entfernte Bridge und bereits laufende Prozesse behalten ihre Umgebung.
2. Den SDK-Ordner für `ANDROID_HOME` und `ANDROID_SDK_ROOT` auswählen. Die Unterordner für Platform-Tools, Build-Tools und Command-Line Tools bei Bedarf einzeln hinzufügen. Für Java, CMake und NDK jeweils nur die gewünschte Standardversion aktivieren. Mehrere installierte Versionen können nebeneinander liegen.
3. **Shell-Änderungen prüfen** öffnen, Benutzerverzeichnis, Anmeldedatei, Variablen und Pfade prüfen. Erst **Shell-Vorgaben speichern** schreibt die Datei `~/.antigem-build-env.sh` und einen markierten Abschnitt in die angezeigte Login-Datei. Der [Profilhelfer](../app/src/main/assets/android-tools/profile.py) prüft den zuletzt gelesenen Stand und die Werkzeuge erneut. Bei einem Konflikt neu einlesen.
4. Eine neue Anmeldeshell öffnen. Mit `printenv ANDROID_HOME JAVA_HOME`, `command -v javac` und `command -v adb` die Auswahl prüfen. Projektvorgaben wie `ndkVersion` bleiben wirksam. Die Starter von Plugin 1.2.8 berücksichtigen die Benutzervorgaben.
5. Über **Gespeicherte Vorgaben entfernen** die Änderung nach Prüfung rückgängig machen. Eine neue Anmeldeshell verwendet dann wieder die übrigen Einstellungen.

### Wenn ein Eintrag rot ist

Ein optionales Verzeichnis ohne installiertes Werkzeug ist nur ein Hinweis. Bei **Falsche Prozessorarchitektur** hilft ein zusätzlicher PATH-Eintrag nicht. Im getesteten Ubuntu verwies etwa das SDK auf ein x86-64-`zipalign`. Beim NDK fehlten Teile des ARM64-Adapters. Vor dem Reparieren unter **Pakete und Werkzeuge → Standardumgebung → Build-Werkzeuge → Installationsdateien** die **Installationsskripte aus der Dev-App importieren** und die Version 1.2.8 prüfen. Danach nur die betroffenen Versionen auswählen und den Plan kontrollieren.

Ubuntu meldete für `/usr/bin/cmake` die Version **4.2.3**. Im geprüften SDK-Katalog reichte die Auswahl bis **4.1.2**. Das sind zwei unterschiedliche Quellen. Wenn ein SDK-Ordner namens `3.22.1` über einen Link in Wirklichkeit 4.2.3 ausführt, zeigt die App die Abweichung. Für ein Projekt mit fest verlangtem 3.22.1 diesen SDK-Eintrag reparieren. Eine Neuinstallation von AntiGem ist dafür nicht nötig.

## Versionen auswählen

Der Einstieg über eine einzelne Komponente filtert die Liste. **C/C++ (NDK)** öffnet bei eingerichteter Basis nur die NDKs. Wenn Java oder die Command-Line Tools fehlen, kann die Auswahl auch diese Voraussetzungen anbieten. Die SDK-Auswahl zeigt zusammengehörige Plattformen und Werkzeuge. Für die vollständige Übersicht **Build-Werkzeuge** öffnen. Während der Installation bleibt der Fortschritt auf den bestätigten Plan beschränkt. Weitere Einstiege über Projekt, IDE oder Servereinstellungen dienen der Diagnose oder führen zur gemeinsamen Auswahl.


### Die passenden Skripte laden

Die App und die Setup-Skripte haben getrennte Git-Repositories. Ein lokaler Wechsel des Plugin-Branches beeinflusst die installierte Beta nicht. Im Entwicklungsbuild lässt sich der Plugin-Stand ohne Veröffentlichung testen.

1. Im App-Repository `standalone-dev` und im Nachbarordner `antigem_plugins` den Branch `toolchain-dev` verwenden. Beim Bauen die Option `"-PandroidDevScriptsDir=$(realpath ../antigem_plugins/android-dev/skills/android-dev/scripts)"` angeben. Sie übernimmt nur die sechs vorgesehenen Dateien in die Debug-Assets. Der normale Build ohne Option bleibt eigenständig.
2. Im Entwicklungsbuild unter **Settings → Packages and tools → Lokaler Standard → Build tools → Setup files** auf **Import development setup files** tippen. Den Zielnamen vor der Bestätigung kontrollieren. Der Import ersetzt die Setup-Skripte auf dem Gerät und kann bereits vorhandene Starter aktualisieren. Er wird beim Öffnen der Seite nicht ausgeführt.
3. Bei einer veröffentlichten Quelle funktioniert der reguläre Download. Die Versionswahl erfordert `packageApi` 2 mit `android-toolchain.sh`. Eine unvollständige oder ungeeignete Revision darf keine Versionsinstallation beginnen. Für die ARM64-Reparaturen bei diesem Stand Version 1.2.8 verwenden.

### Mehrere Versionen für bestehende Projekte

1. **Build tools and versions** öffnen. Ein frisches PRoot muss zunächst über die angezeigte Vorbereitung eingerichtet werden. Auf Ubuntu läuft die Installation direkt in der ausgewählten Chroot-Installation. Auf einem Server oder verbundenen PC ist die lokale Paketinstallation gesperrt.
2. **Load available versions** ruft den öffentlichen [Google-Paketkatalog](https://dl.google.com/android/repository/repository2-4.xml) ab. Die App speichert die letzte lesbare Fassung mit Zeitpunkt. **Reload inventory** liest den lokalen Bestand erneut und setzt die aktuelle Auswahl zurück. OpenJDK-Angebote stammen aus dem lokalen Ubuntu-Paketindex. Ein leerer Index ist keine Aussage darüber, welche Java-Versionen Ubuntu grundsätzlich anbietet.
3. Die Settings-Suche nach **NDK** öffnet die entsprechende Werkzeuggruppe, ohne ein Paket zu markieren. **Project**, **Installed**, **Available** oder **All** und eine Werkzeuggruppe wählen. Nach Paket-ID oder Modulnamen suchen. Vorschauversionen und veraltete Pakete lassen sich getrennt einblenden. Nur unterstützte Einträge können markiert werden. **Select missing project versions** markiert passende fehlende Versionen, startet aber keinen Download. Bei einer abweichenden `sdk.dir` zuerst den tatsächlichen SDK-Ordner klären.
4. Auf Wunsch mehrere Plattformen, Build-Tools, NDKs, CMake-Versionen und OpenJDK-Hauptversionen ankreuzen. Bei einem neuen SDK müssen die Java-basierten Command-Line Tools 21.0 und ein geeignetes JDK ab 17 ausdrücklich ausgewählt sein. Ein vorhandenes `cmdline-tools/latest` mit einer anderen Revision wird nicht durch 21.0 ersetzt. `platform-tools` ist ein gemeinsames Paket. Der Installer verwendet dafür auch bei anderen ausgewählten Vorschauen den stabilen Kanal.
5. Falls die alte globale NDK-Regel erkannt wird, die Migration separat prüfen. **Back up and remove the old global NDK rule** legt neben `~/.gradle/init.d/antigem-arm64.gradle` eine Sicherung mit dem Suffix `.before-versions` an. Die frühere AntiGem-Regel für ein einziges NDK entfällt. Die ABI-Regel bleibt erhalten. Eine reine Migration benötigt kein weiteres `aapt2`. Bei Ersteinrichtung bleiben ein eigener `aapt2`-Pfad, Speichergrenzen und die Worker-Anzahl in `gradle.properties` erhalten. Die beiden Schalter gegen automatische SDK- und JDK-Downloads werden auf `false` gesetzt. Eine fremde Init-Datei muss manuell geprüft werden. Der Installer ändert keine Gradle-Dateien im Projekt.
6. **Review installation** zeigt Ziel, ausgewählte Paket-IDs, Schritte, Host-Abhängigkeiten, bekannte Archivgrößen und freien Speicher. Die Downloadgröße ist eine Untergrenze. Compiler, entpackte Dateien und temporäre Daten benötigen weiteren Platz. **Read licenses** öffnet die zugehörigen Lizenztexte. Erst mit Zustimmung und **Install selection** beginnt die Installation. Das Plugin verlangt die Freigabe des konkreten Plans. Flutter bestätigt dabei keine pauschalen Android-Lizenzen.
7. Zum Schluss den neu gelesenen Bestand prüfen. Das Plugin lässt bereits installierte Versionen stehen. Bei einem Abbruch bleiben abgeschlossene Pakete erhalten. Die Reparaturoption prüft die markierten Pakete und erneuert deren Host-Anpassungen. `sdkmanager` kann ein Paket mit vorhandenen Metadaten überspringen, auch wenn intern eine Datei beschädigt ist.

**Beispiel mit zwei Projekten.** Der [X11-Fork](antigem-x11-tastatur.md) verwendet Android 34 und `ndk;29.0.14206865`. Seine beiden Module lesen `ext.termuxX11NdkVersion` aus `lorie/version.gradle`. Die Projektanalyse versteht einen direkten, lokalen `apply from:`-Verweis auf `version.gradle` oder `versions.gradle` mit einem eindeutigen Textwert. Sie führt keine Gradle-Befehle aus. Für X11 und AntiGem lassen sich beide NDKs zusammen auswählen. Das [Plugin](https://github.com/antigem/antigem_plugins) seit `03debc2` prüft bei r29 die LLVM-Hauptversion 21 sowie Compiler und Linker. Die Versionswahl erfordert weiterhin die Bestätigung des Paketplans. Die Hilfsprogramme für den X11-Build auf ARM64 sind [separat beschrieben](antigem-x11-tastatur.md).

**Beispiel für dieses Projekt.** Wenn Android 36 und 37.0 sowie Build-Tools 36.0.0 schon vorhanden sind, fehlen auf der untersuchten Ausgangsbasis `platforms;android-37.1` und `ndk;27.1.12297006`. Das vorhandene `ndk;28.2.13676358` darf für ein anderes Projekt bleiben. Die vorhandene globale Regel zuerst prüfen. Das Terminalmodul benötigt `ndkBuild`. Eine zusätzliche CMake-Installation ist allein dafür entbehrlich.

| Auswahl | Was beim Bauen entscheidet |
| --- | --- |
| SDK Platforms | `compileSdk` und gegebenenfalls `compileSdkMinor` je Modul. Die Grundversion 37 kann im Katalog 37.0 heißen. Auch der [erweiterte Gradle-Block](https://developer.android.com/build) mit `release(36)` und `minorApiLevel = 1` verlangt genau 36.1. Die Angaben `compileSdkExtension` oder [`sdkExtension`](https://developer.android.com/reference/tools/gradle-api/9.1/com/android/build/api/dsl/CompileSdkSpec) können zusätzlich eine Plattform wie `android-34-ext8` verlangen. |
| Build-Tools | `buildToolsVersion` oder die Vorgabe des verwendeten Android Gradle Plugins. Ein gesetzter `android.aapt2FromMavenOverride` kann ein anderes Programm auswählen. |
| NDK | [`ndkVersion` oder `ndkPath`](https://developer.android.com/studio/projects/configure-agp-ndk). Ein gesonderter Pfad in einem Modul ändert die Anforderungen der übrigen Module nicht. Die ARM64-Adapter verwenden für r27 LLVM 18, für r28 LLVM 19 und ab Plugin 1.2.6 für r29 LLVM 21. |
| CMake | `externalNativeBuild.cmake.version` und gegebenenfalls `cmake.dir`. Auf ARM64 prüft der Installer die Prüfsumme der entsprechenden [Kitware-Veröffentlichung](https://cmake.org/download/). |
| OpenJDK | `ADEV_JAVA_VERSION=17 adev ./gradlew --version` wählt eine bereits installierte JVM für einen Aufruf. Die Java-Toolchain zum Kompilieren kann davon abweichen. |
| Gradle und AGP | Der projektbezogene Wrapper und die Plugin-Deklaration bleiben erhalten. Die Paketliste überschreibt keine Projektversion. |

### Beim Start aus IDE und Run

Der [Build-Dialog](../app/src/main/java/ai/antigem/ui/run/BuildReview.kt) prüft lokale Standardbefehle mit `adev ./gradlew` sowie `adev flutter build` und `adev flutter run`. Bei einem Versionskonflikt führt **Review Android tools** zur Auswahl. Die Bestätigung eines Installationsplans startet den Build anschließend nicht selbst. Das Projekt nach der Prüfung erneut aufrufen.

Die verwalteten Befehle verwenden [`android.builder.sdkDownload=false`](https://developer.android.com/studio/intro/update) und [`org.gradle.java.installations.auto-download=false`](https://docs.gradle.org/current/userguide/toolchains.html). Das ist wichtig, weil [AGP selbst NDK und CMake beziehen kann](https://developer.android.com/studio/projects/install-ndk). Ein Gradle-Wrapper, Bibliotheken, Plugins, eigene Shellskripte und andere Paketmanager können weiter auf das Netz zugreifen. Ein Start aus einem beliebigen Terminal oder ein eigener Befehl ohne `adev` umgeht den Dialog. Ein Projekt mit eigener `ndkPath`- oder `cmake.dir`-Angabe muss am tatsächlichen Pfad geprüft werden.

## Nachvollziehbare Prüfungen

- Im [App-Testordner](../app/src/test/java/ai/antigem/data/androiddev) prüfen JVM-Tests echte und simulierte Kataloge, Auswahl ohne Netz, Mehrfachauswahl, Lizenz- und Zielwechsel, Ressourcenpfade, Java-Optionen und die Versionsanforderungen dieses Checkouts. `ANTIGEM_TEST_PROJECT` und `ANTIGEM_TEST_REPOSITORY_XML` aktivieren die beiden Prüfungen mit externen Testdaten.
- Im Plugin-Repository führt `bash android-dev/tests/test-packages.sh` die Prüfung mit simulierten Paketquellen und isolierten Startern aus. Sie deckt unter anderem einen abgebrochenen Download und einen Wiederholungsversuch ab.
- `bash android-dev/tests/test-native-tools.sh "$X11_ANDROID_HOME" 29.0.14206865` prüft die Header, den Compilerpfad in `compile_commands.json` und das Linken einer ARM64-Bibliothek im vorbereiteten X11-SDK. Der Test lief erfolgreich.
- `bash android-dev/tests/test-native-tools.sh "$ANDROID_HOME"` benötigt ein **bereits vorbereitetes** Test-SDK. Hier wurden im selben SDK nacheinander r27b, r28c und nochmals r27b geprüft. Die kompilierten Header und die Einträge in `compile_commands.json` wiesen auf die jeweils ausgewählte Version. CMake 3.22.1 und 3.31.6 bauten getrennte Ninja-Testprojekte. Es wurden keine Apps installiert.
- Mit `bash scripts/tests/test_android_multiple_ndks.sh` aus dem App-Ordner prüft [ein Gradle-Test](../scripts/tests/test_android_multiple_ndks.sh) vier Module in einem Projekt. Dafür muss `ANDROID_HOME` auf ein vorbereitetes ARM64-SDK mit den obigen vier Versionen, Android 36 und Build-Tools 36.0.0 zeigen. Zwei Module nutzen CMake, zwei `ndk-build`. Jedes prüft NDK-Header und Clang-Version beim Kompilieren. `readelf` kontrolliert anschließend die ARM64-Bibliotheken. Eine noch aktive globale NDK-Vorgabe kann diesen Test scheitern lassen.
- [Der Gradle-Test](../scripts/tests/test_android_download_guards.sh) erstellt ein kleines Projekt und kopiert Android 36, Build-Tools 36.0.0 und vorhandene Lizenzen in einen temporären SDK-Ordner. Im Projekt sind automatische Downloads absichtlich erlaubt. Die Argumente der Build-Vorlage müssen sie wieder deaktivieren. Android 36 muss funktionieren, Android 35 muss mit einer fehlenden Plattform abbrechen. Die Prüfsummen aller registrierten SDK-Pakete müssen unverändert bleiben. Auf Linux mit eingerichtetem `ANDROID_HOME` aus dem App-Ordner `bash scripts/tests/test_android_download_guards.sh` ausführen. Auf ARM64 den absoluten Pfad zum funktionsfähigen `aapt2` als Argument anhängen. Der Test benötigt den Gradle-Wrapper und die Abhängigkeiten des Android-Plugins.
- Am Gerät noch prüfen, ob alle Dialoge auf kleinen Displays und mit TalkBack nutzbar sind. Für echte Installationen in PRoot und Ubuntu eine separate Testumgebung verwenden. Bei abgebrochener Freigabe, fehlendem Netz oder einem Zielwechsel darf die App keinen Auftrag in einer anderen Umgebung starten.
