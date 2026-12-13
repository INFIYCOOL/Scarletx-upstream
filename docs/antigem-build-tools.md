# Android-Werkzeuge prüfen und Versionen für ein Projekt auswählen

[Zurück zur Integrationsanalyse](antigem-integration.md) · [Warum im Ubuntu-Chroot ein anderes aapt2 nötig ist](antigem-ubuntu-arm64-build-tools.md) · Stand 13.12.2026

**Ziel für bestehende Apps** ist, deren Build-Vorgaben beizubehalten. AntiGem soll je Modul zeigen, welche Version es verlangt, was vor Ort installiert ist und was tatsächlich zum Einsatz kommt. Die folgenden Befunde dokumentieren den Ausgangszustand. Die neuen Bestandteile werden in `standalone-dev` und `android-tools-dev` umgesetzt.

## Bereits implementierte Prüfungen

- [Projektanalyse](../app/src/main/java/ai/antigem/data/androiddev/AndroidProjectInspector.kt) liest Gradle-Dateien, `projectDir`, Versionen, Wrapper und ausgewählte Properties. Sie startet kein Projekt. Noch unbekannte oder dynamische Angaben bleiben offen. Bei diesem Checkout ergeben sich drei Plattformen und zweimal NDK 27.1.12297006.
- [Paketkatalog](../app/src/main/java/ai/antigem/data/androiddev/AndroidPackages.kt) liest auf Anforderung den [Google-Index](https://dl.google.com/android/repository/repository2-4.xml) und trennt Kanal, Vorschau, veraltete Pakete und Linux-Archivgröße. Die letzte gültige Fassung bleibt für den Offline-Betrieb im App-Cache.
- [Shellprüfung](../app/src/main/assets/android-tools/inspect.sh) trennt fehlende, leere und vorhandene Entwicklungspfade. Sie erfasst die Reihenfolge der Befehle und meldet abweichende CMake-Versionen und unpassende Host-Programme. Die [Bridge](../agy_ide_bridge/pkg/handlers/tool_environment.go) liefert eine eigene Momentaufnahme. Andere exportierte Variablen erscheinen nur mit Namen. Die Abfragen schreiben die Ergebnisse in kein Protokoll.
- [Bestandsvergleich](../app/src/main/java/ai/antigem/data/androiddev/ToolEnvironment.kt) unterscheidet Projektanforderungen, verfügbare und installierte Versionen. [Tests](../app/src/test/java/ai/antigem/data/androiddev) prüfen die Auswahl mit und ohne Katalog, bei Konflikten und nach einem Laufzeitwechsel. Die optionalen Testvariablen `ANTIGEM_TEST_PROJECT` und `ANTIGEM_TEST_REPOSITORY_XML` erlauben den Abgleich mit dem echten Checkout und einer lokalen Kopie des Google-Katalogs.
- Plugin `android-tools-dev` ab `5cf33e1` unterstützt explizite Paketpläne. `ab3be01` hält die gemeinsame Installation der Platform-Tools auch bei anderen ausgewählten Vorschauen im stabilen Kanal. Die Testkopien von NDK r27b und r28c bauten je eine ARM64-Variante von `libtermux.so`. CMake 3.22.1 und 3.31.6 bauten getrennte Ninja-Testprojekte. Das SDK der laufenden App blieb dabei unverändert.

## Was sich heute prüfen lässt

In **Settings → Android Development → Check the tools** startet [Check](../app/src/main/java/ai/antigem/ui/settings/AndroidDevScreen.kt#L176) den Schritt `doctor`. Er arbeitet im Chroot als Root mit eigens gesetztem Suchpfad. Für die Sicht des Build-Benutzers im zugehörigen Terminal diese Bash-Befehle ausführen. Sie lesen nur ausgewählte Variablen und suchen Programme.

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
| Java und Gradle | [JVM-Toolchain 21](../app/build.gradle.kts#L281), [Java-Quell- und Zielversion 17](../app/build.gradle.kts#L231), [Gradle Wrapper 9.6.1](../gradle/wrapper/gradle-wrapper.properties) | JDK 21 ist installiert. Ein Build wurde nicht gestartet. |

Die Abfrage mit den Command-Line Tools 21.0 lief in einem temporären SDK- und Benutzerverzeichnis, zuerst leer, dann mit Kopien der fünf lokalen Paketbeschreibungen. Alle fünf installierten IDs standen auch im Online-Katalog. Deshalb die Listen über die vollständige Paket-ID zusammenführen und die Paketrevision separat vergleichen. Beim zweiten Test legte das Werkzeug die Cachedatei `.knownPackages` im temporären SDK an. Es wurden keine Build-Werkzeuge installiert.

Der Katalog enthielt am Prüftag 53 Plattform-, 63 Build-Tools-, 32 NDK- und 15 CMake-Einträge. Auch bei `--channel=0` kamen Namen mit `beta` und `rc` zurück. Diese gesondert kennzeichnen. [Android dokumentiert die Paket-IDs und Listenoptionen](https://developer.android.com/tools/sdkmanager) und kennzeichnet `sdkmanager` inzwischen als veraltet. Den Katalogzugriff austauschbar halten und vor einem Wechsel zu `android sdk list` dessen Lauffähigkeit auf dem jeweiligen Host prüfen.

## Geplante Ansicht unter „Check the tools“

| Bereich | Was angezeigt werden soll |
| --- | --- |
| **Runtime** | Aktives Projekt, Arbeitsordner, Laufzeit, Benutzer, Architektur und Zeitpunkt der Abfrage. Lokales AntiGem mit PRoot, Ubuntu-Chroot und Remote-Ziel getrennt behandeln. Inaktive Ziele nicht starten. Ohne Shellzugriff „nicht geprüft“ melden. |
| **Environment Variables** | Durchsuchbare Variablennamen. Nur freigegebene Entwicklungspfade mit Wert und Existenz anzeigen. „Nicht gesetzt“, „leer“ und „Pfad fehlt“ unterscheiden. Vertrauliche Werte weder abrufen noch protokollieren. |
| **PATH Manager** | Verzeichnisse in Suchreihenfolge, fehlende Ordner, Duplikate und alle Treffer eines Befehls. Den ersten Treffer hervorheben. Benutzer-Shell, `adev`, Bridge und Setup getrennt ausweisen. Keine Versionsordner pauschal in `PATH` aufnehmen. |
| **Build Tools** | Je Version Paket-ID, Installationsort, aufgelöster Programmpfad, gemeldete Version und Eignung für den Host. „Installiert“, „über PATH erreichbar“, „ausführbar“ und „vom Projekt verwendet“ separat ausweisen. |
| **Gradle Settings** | Wrapper, AGP, Gradle-JVM, Java-Toolchain, SDK-Pfad, NDK, ABI-Filter und relevante Überschreibungen samt Herkunft. Vermutete Werte als solche kennzeichnen. Nur bekannte Schlüssel auslesen, keine vollständigen `gradle.properties` anzeigen. |

Die Laufzeitansicht auch von **Where agents run** aus erreichbar machen. Beim Wechsel des Ziels oder SDK-Verzeichnisses die Bestandsliste neu ermitteln. Eine fehlende Variable wie `ANDROID_NDK_HOME` ist bei über Gradle konfigurierten NDK-Versionen allein kein Fehler.

## Geplanter Ablauf unter „Install → All parts“

Die [Komponentenliste](../app/src/main/java/ai/antigem/ui/settings/AndroidDevScreen.kt#L319) heißt „All parts (install, repair or update one)“. Auf dem Screenshot ist sie bereits geöffnet und zeigt „Hide the parts“. Künftig sollen **Android SDK** und **C/C++ (NDK)** eine Versionsliste öffnen. Es gibt keine vorausgewählte Downloadversion. Eine Empfehlung bleibt ein Hinweis, bis der Nutzer sie auswählt.

1. **Projekt lesen.** Module über `settings.gradle(.kts)` und ihre tatsächlichen Projektordner finden. `build.gradle(.kts)`, Versionskataloge, relevante Properties und Wrapper auswerten. `sdk.dir` aus `local.properties` mit der aktiven Umgebung abgleichen. Für die Plattform zählt `compileSdk` einschließlich Minor-Version. `minSdk` und `targetSdk` lösen keine zusätzlichen Plattform-Downloads aus. Dynamische Angaben als „ungeklärt“ anzeigen. Beim Öffnen weder Projektskripte ausführen noch eine Gradle-Synchronisierung starten.
2. **Versionen vergleichen.** Installierte Pakete und ihre Metadaten je SDK lesen. Über „Verfügbare Versionen laden“ den Katalog abrufen. Nach „Vom Projekt benötigt“, „Installiert“ und „Verfügbar“ filtern. Vorschauen und veraltete Pakete separat einblendbar machen. Offline den lokalen Bestand und gegebenenfalls den letzten Katalog mit Zeitstempel zeigen. Ohne Katalog die Verfügbarkeit offenlassen.
3. **Gezielt auswählen.** Checkboxen gelten nur für die Installation. Bei jedem Treffer die anfordernden Module anzeigen. „Fehlende Projektversionen auswählen“ markiert nur eindeutig ermittelte, verfügbare und unterstützte Versionen. Bei fehlender Vorgabe, unbekannter Kompatibilität oder fehlendem Paket die Entscheidung offenlassen und den Grund nennen. Ohne geöffnetes Projekt ist eine manuelle Auswahl möglich.
4. **Plan bestätigen.** Exakte Paket-IDs, Abhängigkeiten einschließlich benötigter ARM64-Werkzeuge, Zielordner, Downloadgröße, freien Speicher und anstehende Lizenzen anzeigen. Unbekannte Größen kennzeichnen. Erst „Auswahl installieren“ nach Prüfung des Plans startet die bestätigten Downloads. Änderungen am Plan erneut bestätigen lassen. Dies gilt auch für Schnellinstallation, Reparatur und optionale Komponenten.
5. **Ergebnis prüfen.** Je Paket Erfolg, Fehler und ausstehende Anpassungen anzeigen. Nach einem Abbruch den Bestand erneut lesen und nur fehlgeschlagene oder ausstehende Schritte anbieten. Abwählen deinstalliert nichts. Vorhandene Versionen, andere Projekte und deren Einstellungen bleiben erhalten.

| Gruppe | Auswahl zum Installieren | Auswahl für den Build |
| --- | --- | --- |
| SDK Platforms | Mehrere Plattformen einschließlich benötigter Minor-Versionen | Je Modul die angeforderte Plattform verwenden. |
| SDK Build-Tools | Mehrere Revisionen parallel | Explizite `buildToolsVersion` bzw. die ermittelte AGP-Auswahl anzeigen. Abweichungen melden. |
| NDK (Side by side) | Mehrere vollständige Revisionen unter `ndk/<Version>` | [`ndkVersion` oder `ndkPath` des Moduls](https://developer.android.com/studio/projects/configure-agp-ndk) beachten. Bei fehlender Angabe die AGP-Vorgabe ermitteln. |
| CMake | Mehrere Versionen, sofern die jeweiligen Programme auf dem Host laufen | `externalNativeBuild.cmake.version` und den tatsächlich aufgelösten Pfad prüfen. |
| JDK | Mehrere Installationen, soweit die Laufzeit dies unterstützt | Pro Gradle-Aufruf eine passende JVM wählen. Die Java-Toolchain des Projekts separat berücksichtigen. |
| Gradle und AGP | Versionen aus Wrapper und Projekt anzeigen | Bestehende Projektvorgaben erhalten. Eine fehlende Wrapper-Distribution vor dem Start melden. |
| Platform-Tools | Ein gemeinsames Paket `platform-tools` pro SDK | Änderungen an `adb` und `fastboot` mit Auswirkungen auf andere Projekte ausweisen. |

**Beispiel für das Telefon nach Auswahl der fehlenden Plattform**

```text
AntiGem · Ubuntu 26.04 · ARM64
SDK Platforms
  [x] 37.1   fehlt · benötigt von :app
      37.0   installiert
      36     installiert · benötigt von :termux-am
SDK Build-Tools
      36.0.0          installiert · AGP-Vorgabe
NDK (Side by side)
      27.1.12297006   benötigt · ARM64-Prüfung offen
      28.2.13676358   installiert · global erzwungen

1 Paket ausgewählt · NDK-Konflikt offen
[Installationsplan prüfen]
```

Sobald die ARM64-Unterstützung geklärt ist, lässt sich das passende NDK zusätzlich markieren. Eine weitere App darf weiter 28.2 nutzen. Das zuletzt installierte NDK wird kein globaler Standard.

## Was App und Plugin dafür ändern müssten

- **Oberfläche.** [InstallStep und PartRow](../app/src/main/java/ai/antigem/ui/settings/AndroidDevScreen.kt#L267) gruppieren heute Komponenten. Die Versionen darunter aufklappen und von [Check the tools](../app/src/main/java/ai/antigem/ui/settings/AndroidDevScreen.kt#L176) zur passenden Gruppe springen. Statische Einstellungszeilen gemäß [AGENTS.md](../AGENTS.md) mit `SettingsSection.ANDROID_DEV` und dem jeweiligen `L.…`-Titel erfassen. Dynamische Paketzeilen auslassen.
- **Bestand und Installationsplan.** [AndroidDevManager.plan](../app/src/main/java/ai/antigem/data/androiddev/AndroidDevManager.kt#L416) überspringt bereits vorhandene Komponenten. Künftig pro Laufzeit, SDK-Verzeichnis und Paket-ID prüfen. [PRoot](../app/src/main/java/ai/antigem/data/androiddev/AndroidDevManager.kt#L300) prüft heute speziell `android-36`, [Chroot](../app/src/main/java/ai/antigem/data/androiddev/AndroidDevManager.kt#L233) liest den Skriptstatus. Die [heutige Statusabfrage](../app/src/main/java/ai/antigem/data/androiddev/AndroidDevManager.kt#L221) kann fehlende Setup-Dateien ins Chroot kopieren. Für die reine Anzeige einen lesenden Zugriff vorsehen. Ein grünes „SDK“ darf eine fehlende zweite Plattform nicht verdecken.
- **Setup-Schnittstelle.** Im Nachbarprojekt `../antigem_plugins/android-dev/skills/android-dev/scripts/` bei `35ebc354` sind `android-setup.sh` und `adev-chroot` maßgeblich. `ADEV_PLATFORMS` erlaubt schon mehrere Plattformen (Vorgabe 37.0 und 36). `ADEV_BUILD_TOOLS` (36.0.0) und `ADEV_NDK_VERSION` (28.2.13676358) nehmen jeweils eine Version an, `SDK_CMAKE` ist fest auf 3.22.1 gesetzt. Die Schritte `status`, `sdk` und `ndk` um Versionslisten und explizite Paket-IDs erweitern. Eine leere Auswahl darf keine Vorgabewerte aktivieren. Nur validierte IDs übergeben. Die App bezieht die Skripte aus der [konfigurierten Quelle](../app/src/main/java/ai/antigem/data/androiddev/AndroidDevManager.kt#L361). Bei älteren Skripten die fehlende Unterstützung melden und die Installation anhalten.
- **ARM64.** `step_ndk` passt LLVM, CMake und Ninja an. Pro NDK die passende LLVM-Version, den Sysroot und die ausführbaren Werkzeuge prüfen. Für r27 nennt das Skript LLVM 18. Der lokale APT-Katalog bietet `clang-18`, `lld-18` und `llvm-18` an. Installiert ist hier die Reihe 19. Die Verfügbarkeit der Pakete belegt noch keinen erfolgreichen nativen Build. `step_sdk` verlinkt heute `aapt2` in allen Build-Tools-Ordnern. Künftig Änderungen auf die bestätigten Pakete begrenzen.
- **Gradle-Vorgaben.** Das von `step_sdk` erzeugte `~/.gradle/init.d/antigem-arm64.gradle` setzt bei `ADEV_ALL_ABIS != 1` für Android-Apps und Bibliotheken `arm64-v8a` und übernimmt eine einzige Version aus `ndk-arm64.txt`. Der Ersatz für reine Strip-Aufgaben enthält keinen vollständigen Compiler. Die ABI-Anpassung von der Versionswahl trennen. Bestehende globale Regeln erkennen und vor einer Migration anzeigen. Auch die gesonderte NDK-Suche der [x86-64-Bridge](../app/build.gradle.kts#L419) und von [netcap](../app/build.gradle.kts#L493) berücksichtigen.
- **Downloads beim Bauen.** [AGP kann NDK und CMake bei akzeptierten Lizenzen selbst beziehen](https://developer.android.com/studio/projects/install-ndk). `step_sdk` akzeptiert Lizenzen heute pauschal. Vor einem von AntiGem gestarteten Sync oder Build fehlende Pakete melden und zum Plan zurückführen. Die von Android dokumentierte Option [`android.builder.sdkDownload=false`](https://developer.android.com/studio/intro/update) für die unterstützten AGP-Versionen prüfen. Keine Projektdateien still umschreiben. Wrapper, Java-Toolchains und eigene Download-Skripte separat betrachten. „Build a test app“ ruft heute schon vor dem Build `step_gradle_dist` auf. Deshalb auch dort vor dem ersten Download prüfen.

## Prüffälle für die spätere Umsetzung

- **Zwei Projekte.** Projekt A verlangt NDK 27.1, B verlangt 28.2. Beide auswählen und in beiden Reihenfolgen installieren. Nach einem Neustart für A, B und nochmals A prüfen, welchen Compiler das jeweilige Modul verwendet. Die Projektdateien bleiben unverändert.
- **Bestehendes SDK.** Beim obigen AntiGem-Beispiel bleibt 36 erhalten. 37.0 verdeckt die fehlende 37.1 nicht. Dieselbe Auswahl ein zweites Mal führt zu keinem erneuten Download.
- **Keine stillen Downloads.** Bei bereits akzeptierten Lizenzen eine fehlende Version simulieren. Öffnen, Prüfung, Abbrechen und der Versuch eines verwalteten Builds dürfen keinen Paketdownload auslösen. Ein anderes NDK darf den Fehler nicht kaschieren.
- **Fehlerfälle.** Offline, voller Speicher, unterbrochener Download, fehlendes ARM64-Werkzeug und veraltetes Plugin ergeben jeweils einen konkreten Hinweis. Bei einem Wechsel von PRoot zu Ubuntu oder Remote dürfen weder Auswahlliste noch Auftrag im falschen Ziel landen.
