# Warum auf dem Handy ein anderes aapt2 nötig ist

[Zur Werkzeugauswahl in AntiGem](antigem-build-tools.md) · [Zur Integrationsübersicht](antigem-integration.md)

**Kurz gesagt** – das GitHub-Projekt [kaspersigi/android-sdk-linux-aarch64](https://github.com/kaspersigi/android-sdk-linux-aarch64) enthält unter anderem den Quellcode für Android-Bauwerkzeuge, die direkt im Ubuntu auf deinem ARM64-Handy laufen. Wir brauchen daraus für diesen Test genau zwei Programme. Dein bestehendes Android SDK, deine Projekte und die SDK- und NDK-Versionen können bleiben.

**Muss ich das forken?** Für das Nachbauen reicht der öffentliche Quellstand. Ein eigener Fork wäre sinnvoll, wenn du die Werkzeuge dauerhaft selbst pflegen oder bereitstellen möchtest. Das Projekt ist unabhängig von Google und AntiGem. Das Plugin lädt es bisher nicht herunter. Wir haben die beiden Programme in einem getrennten Testordner gebaut.

## Wie die Teile zusammenarbeiten

Wenn du in AntiGem auf Play drückst, startet die App einen Befehl für dein Projekt. Bei einem Android-Projekt startet typischerweise `adev ./gradlew assembleDebug` den Gradle-Wrapper im gewählten Linux-System. Dort muss das Android Gradle Plugin mehrere Programme ausführen.

| Teil | Wofür du ihn brauchst | Beispiel auf deinem Gerät |
| --- | --- | --- |
| Ubuntu als Build-System | Hier laufen Java, Gradle und die Werkzeuge. Die Programme müssen zur CPU und zu Linux passen. | Ubuntu 26.04, `uname -m` meldet `aarch64`. Das ist ARM64. |
| SDK-Plattform | Die Android-APIs und Systemressourcen, gegen die ein Modul gebaut wird. | Das App-Modul braucht `platforms;android-37.1`. |
| [aapt2](https://developer.android.com/tools/aapt2) | Übersetzt Texte, Layouts, Bilder und weitere Ressourcen. Verknüpft sie mit Manifest und Android-Systemressourcen. | Ein altes `aapt2` scheitert beim Lesen von `android.jar`. Der Schritt heißt oft `processDebugResources`. |
| [zipalign](https://developer.android.com/tools/zipalign) | Prüft oder ändert die Position von Dateien innerhalb des APK-Archivs. | Wir nutzen nur die Prüfung `-c` am fertigen Debug-APK. |
| NDK | Übersetzt etwa C und C++ in native Bibliotheken für das Gerät, auf dem die App später läuft. | AntiGem fordert `27.1.12297006` an. Ein Wechsel zu 28.2 behebt keinen Fehler in `aapt2`. |

**Zwei verschiedene Fragen sind wichtig.** Auf welcher CPU läuft das Werkzeug jetzt? Für welche CPU wird die App gebaut? Ein normaler x86-64-Laptop kann eine ARM64-App erzeugen. Das Werkzeug auf diesem Laptop muss dafür als x86-64-Programm laufen. Im Ubuntu auf deinem Handy muss dieses Werkzeug selbst als Linux-ARM64-Programm laufen. Androids Bezeichnung `arm64-v8a` betrifft die native Bibliothek in der fertigen App. Die Programme aus dieser Anleitung sind für Ubuntu auf ARM64 vorgesehen.

## Was konkret schiefging

Im aktiven Ubuntu zeigt `ANDROID_HOME` auf `/opt/antigem/android-sdk`. Unter `build-tools/36.0.0` verweist `aapt2` auf das ausführbare Ubuntu-Programm `/usr/bin/aapt2`. Das dortige `zipalign` ist hingegen ein x86-64-Programm. Zusätzlich wählt Gradle sein `aapt2` über eigene Einstellungen aus. Ein Eintrag in `PATH` oder die bloße Installation der Build-Tools garantiert daher noch keine passende Auswahl. Der [Hinweis zur Gradle-Konfiguration im Quellprojekt](https://github.com/kaspersigi/android-sdk-linux-aarch64#readme) beschreibt die Einstellung `android.aapt2FromMavenOverride`.

Im Test waren drei Plattformen bereits vollständig installiert. Dasselbe kleine Ressourcenprojekt lieferte mit jedem Werkzeug folgendes Ergebnis.

| Programm im Test | Android 36 | Android 37.0 | Android 37.1 |
| --- | --- | --- | --- |
| `/usr/bin/aapt2`, meldet `2.19-debian` | Fehler | Fehler | Fehler |
| Selbst gebautes `aapt2`, meldet `2.20-13193326` | OK | OK | OK |

Die alte Version meldete unter anderem `RES_TABLE_TYPE_TYPE entry offsets overlap actual entry data` und `failed to load include path .../android.jar`. Nur das Programm wurde ausgetauscht. Dieselben drei `android.jar`-Dateien ließen sich anschließend fehlerfrei verknüpfen. Ein erneuter Download der Plattform hätte hier nichts gebracht.

### Speicher und /dev/shm

`/dev/shm` ist ein temporäres Dateisystem für gemeinsam genutzte Daten. Die eingestellten 256 MiB sind eine Obergrenze. Linux belegt dafür Speicher nach Bedarf. Im laufenden Build zeigte `df -h /dev/shm` **0 MiB belegt**. Eine Erhöhung gibt Gradle keinen zusätzlichen Arbeitsspeicher. Für diesen Fehler kann die Einstellung bei 256 MiB bleiben. [Linux-Dokumentation zu tmpfs](https://docs.kernel.org/filesystems/tmpfs.html)

Mit diesen rein lesenden Befehlen kannst du die Werte im Ubuntu-Terminal prüfen.

```bash
uname -m
free -h
df -h /dev/shm "$HOME"
printf 'ANDROID_HOME=%s\n' "${ANDROID_HOME:-nicht gesetzt}"
if [ -n "${ANDROID_HOME:-}" ]; then
    file -L "$ANDROID_HOME"/build-tools/*/{aapt2,zipalign}
fi
/usr/bin/aapt2 version
grep '^android\.aapt2FromMavenOverride' "${GRADLE_USER_HOME:-$HOME/.gradle}/gradle.properties" 2>/dev/null || true
```

## Optional selbst nachbauen

Im **Ubuntu-Chroot auf ARM64** als normaler Benutzer arbeiten. Die folgenden Blöcke nacheinander in derselben Bash ausführen. Für einen üblichen x86-64-Laptop entfällt dieser Abschnitt. Für AntiGem selbst bleiben das passende JDK, Go, SDK und NDK erforderlich.

Der Test verwendet nur das Unterverzeichnis `build-tools` aus [Quellstand 629c12fa](https://github.com/kaspersigi/android-sdk-linux-aarch64/tree/629c12fa00b02a6e0bc0fdf5b310b98bc4fb84e7/build-tools). Das gesamte SDK-Paket des Projekts enthält weitere Komponenten mit eigenen Versionen. Diese werden hier weder bezogen noch installiert. Die Archivprüfsumme unten wurde beim Test ermittelt. Sie dient zum Vergleich mit dem geprüften Download und ist keine Signatur des Herausgebers. Bei einer Abweichung anhalten und die Quelle prüfen.

### 1. Voraussetzungen prüfen und Quellen in einen eigenen Ordner laden

Benötigt werden Bash, `curl`, `tar`, `sha256sum`, GCC/G++ mit C++20, CMake, Ninja, `apt-get` und `dpkg-deb`. Die Zlib-Entwicklungsdateien werden nur im Arbeitsordner entpackt. Der Test benutzte Ubuntu 26.04, GCC 15 und zwei parallele Compilerprozesse. Für ein knappes RAM-Budget `-j2` durch `-j1` ersetzen. Der erste Test belegte für Archiv, Quellbaum und Ninja-Build insgesamt rund 350 MiB. Gradle, SDK, NDK und die App kommen gesondert hinzu.

```bash
ARM_WORK=$(mktemp -d "$HOME/antigem-armtools.XXXXXXXX")
export ARM_WORK
printf 'Arbeitsordner für die nächsten Schritte: %s\n' "$ARM_WORK"
(
    set -eu
    test "$(uname -m)" = aarch64
    cd "${ARM_WORK:?}"
    for tool in curl tar sha256sum gcc g++ cmake ninja apt-get dpkg-deb; do
        command -v "$tool"
    done
    rev=629c12fa00b02a6e0bc0fdf5b310b98bc4fb84e7
    curl -fsSL --retry 2 -o arm-source.tar.gz \
        "https://codeload.github.com/kaspersigi/android-sdk-linux-aarch64/tar.gz/$rev"
    echo '6a942afaf543e0b8e678a223ece31f6da5958c0f6be2f7f1a64d68426bf1c53a  arm-source.tar.gz' | sha256sum -c -
    tar xzf arm-source.tar.gz --strip-components=1 --no-same-owner \
        "android-sdk-linux-aarch64-$rev/build-tools"
    apt-get download zlib1g-dev
    dpkg-deb -x zlib1g-dev*.deb sys
)
```

### 2. Nur aapt2 und zipalign kompilieren

```bash
(
    set -eu
    cd "${ARM_WORK:?}"
    export CPATH="$ARM_WORK/sys/usr/include"
    zlib="$ARM_WORK/sys/usr/lib/aarch64-linux-gnu/libz.a"
    cmake -S build-tools -B out -G Ninja \
        -DCMAKE_POLICY_VERSION_MINIMUM=3.5 -Dprotobuf_BUILD_TESTS=OFF \
        -DCMAKE_BUILD_TYPE=Release -DCMAKE_C_FLAGS_RELEASE='-O1 -DNDEBUG' \
        -DCMAKE_CXX_FLAGS_RELEASE='-O1 -DNDEBUG' -DSDK_STATIC_ZLIB="$zlib" \
        -DCMAKE_PREFIX_PATH="$ARM_WORK/sys/usr" -DZLIB_INCLUDE_DIR="$CPATH" -DZLIB_LIBRARY="$zlib"
    nice -n 10 ninja -C out -j2 aapt2 zipalign
    file out/bin/aapt2 out/bin/zipalign
    out/bin/aapt2 version
)
```

Beide Dateien sollen `ARM aarch64` melden. CMake ab 4 benötigt für einige ältere Abhängigkeiten die Option `CMAKE_POLICY_VERSION_MINIMUM`. Die Protobuf-Tests des externen Projekts würden ein zusätzliches GoogleTest-Verzeichnis benötigen. Der Schalter betrifft nur diesen Werkzeugbau.

### 3. Die installierten Plattformen ohne App-Build prüfen

Dieser kleine Test kompiliert einen Text und verknüpft das Manifest mit jeder **bereits installierten** Plattform der Liste. Er startet kein Android-Gerät und installiert nichts. Fehlende Plattformen werden separat gemeldet. Die resultierenden Testarchive sind keine ausführbaren Apps.

```bash
(
    set -eu
    sdk=${ANDROID_HOME:?ANDROID_HOME fehlt}
    aapt=${ARM_WORK:?}/out/bin/aapt2
    test -x "$aapt"
    probe=$(mktemp -d "$ARM_WORK/probe.XXXXXXXX")
    cd "$probe"
    mkdir -p res/values
    echo '<resources><string name="name">Local smoke</string></resources>' > res/values/strings.xml
    echo '<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="dev.antigem.verify"><application android:label="@string/name"/></manifest>' > AndroidManifest.xml
    "$aapt" compile --dir res -o compiled.zip
    for api in 36 37.0 37.1; do
        jar="$sdk/platforms/android-$api/android.jar"
        if [ ! -f "$jar" ]; then echo "Android $api fehlt"; continue; fi
        "$aapt" link -I "$jar" --manifest AndroidManifest.xml -o "test-$api.apk" compiled.zip
        echo "Android $api OK"
    done
)
```

### 4. Für einen einzelnen Build auswählen

Dieser Aufruf baut die **einzelne Dev-App** ohne gemeinsame X11-UID. Für XFCE oder LXQt direkt die [Anleitung für beide APKs](antigem-x11-tastatur.md#beide-apks-mit-einem-befehl-bauen) mit den soeben erzeugten Werkzeugen verwenden. Aus dem AntiGem-Projektordner ausführen, sobald die benötigten Projektwerkzeuge eingerichtet sind. `ARM_WORK` muss auf den Ordner aus Schritt 1 zeigen. Hier wird der neue Pfad nur für diesen Aufruf gesetzt. Die globale Gradle-Konfiguration bleibt bestehen. Der Wrapper sowie Projektbibliotheken und Plugins können beim ersten Aufruf Netzwerkzugriff benötigen.

```bash
./gradlew --no-daemon --max-workers=1 \
    "-Pandroid.aapt2FromMavenOverride=${ARM_WORK:?}/out/bin/aapt2" \
    -Pandroid.builder.sdkDownload=false -Dorg.gradle.java.installations.auto-download=false \
    "-PandroidDevScriptsDir=$(realpath ../antigem_plugins/android-dev/skills/android-dev/scripts)" \
    :app:testDebugUnitTest \
    --tests 'ai.antigem.data.androiddev.*' \
    --tests 'ai.antigem.data.ide.*' \
    --tests 'ai.antigem.data.x11.*' \
    --tests 'ai.antigem.data.local.chroot.ChrootShareTest' \
    :app:assembleDebug
```

Dieser Aufruf prüft die geänderten Bereiche und baut die Debug-APK. Für die optionalen Tests an den echten Projektdateien vorher die [Testvariablen setzen](antigem-teststand.md#auf-einem-linux-laptop-nachbauen). Die Option `androidDevScriptsDir` bindet die Skripte des benachbarten Plugin-Forks in die Debug-App ein. Den Ordner für Beta 5 auf `toolchain-dev` prüfen. Wenn du die APK ohne lokale Plugin-Skripte bauen möchtest, diese Zeile weglassen. Für die vollständige Testsuite die vier Zeilen mit `--tests` weglassen und die Aufgabe `:app:assembleDebug` bei Bedarf separat ausführen. [Teststand und bekannte Einschränkungen](antigem-teststand.md).

### 5. APK prüfen und zurück zum bisherigen Zustand

```bash
for apk in app/build/outputs/apk/debug/*.apk; do
    [ -f "$apk" ] || continue
    "${ARM_WORK:?}/out/bin/zipalign" -c -P 16 4 "$apk"
    "${ANDROID_HOME:?}/build-tools/36.0.0/apksigner" verify --verbose "$apk"
done
```

`zipalign -c` liest das Archiv. Die Prüfung deckt die Ausrichtung im ZIP-Container ab. Zur [Prüfung der 16-KiB-Unterstützung](https://developer.android.com/guide/practices/page-sizes) gehören zusätzlich die ELF-Segmente der nativen Bibliotheken und ein Laufzeittest. Die App-Signatur wird separat mit `apksigner verify` geprüft.

Beim nächsten Build einfach `-Pandroid.aapt2FromMavenOverride=…` weglassen. Der selbst angelegte Arbeitsordner kann nach Ende aller Builds entfernt oder für spätere Aufrufe aufbewahrt werden. Weder `/usr/bin/aapt2` noch Dateien in `/opt/antigem/android-sdk` müssen dafür ersetzt werden.
