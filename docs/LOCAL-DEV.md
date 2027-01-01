# Lokal und auf GitHub-Runnern testen

Dieses Dokument beschreibt die zwei Wege, den Stand echt zu pruefen, und was
jeder Weg belegt. Es ersetzt keine Geraeteabnahme: Emulator, Runner und das
TB336FU sind drei getrennte Nachweisklassen.

## Nachweisklassen

| Klasse | Werkzeug | Belegt | Belegt nicht |
| --- | --- | --- | --- |
| Host | `python3 -B -m unittest discover -s tests -v`, `javac`/`java` fuer `core` | Parser, Allow-Lists, Hash- und Schema-Logik | Android-Laufzeit, UI, Shizuku |
| Android-Build | Gradle auf Runner (`android-build-diagnose`) | `:app` kompiliert gegen API 36, Unit-Tests, Lint, APK entsteht | Geraet, Emulator, Shizuku |
| Emulator | `:app:connectedDebugAndroidTest` plus Start-Smoke-Test | Instrumentierte Tests und App-Start auf API 36 x86_64 | ARM-Geraet, Kernel 5.15, Shizuku-Dienst |
| Geraet | `adb install` und Start auf dem TB336FU | echtes Geraet, echter Kernel, echte Nodes | Laboraenderungen, Swap-Aktivierung (bleibt gesperrt) |

## Weg 1: lokal

Voraussetzungen:

- JDK 17 (`java -version`), `python3` ab 3.11
- Android SDK mit `platforms;android-36`, `build-tools;35.0.0`, `platform-tools`
- `ANDROID_HOME` oder `ANDROID_SDK_ROOT` gesetzt
- optional `adb` und ein ausdruecklich angeschlossenes Testgeraet

Befehle:

```sh
./tools/dev-loop.sh --host          # ohne JDK: Parser, Shell, Hashes, Core-Java
./tools/dev-loop.sh --build         # zusaetzlich Gradle-Build, Unit-Tests, Lint, APKs
./tools/dev-loop.sh --instrumented  # instrumentierte Tests auf Emulator/Geraet
./tools/dev-loop.sh --device        # Debug-APK installieren und Start pruefen
```

Die Debug-APK liegt danach unter `app/build/outputs/apk/debug/app-debug.apk`,
die Release-APK unter `app/build/outputs/apk/release/app-release-unsigned.apk`.
Beide Hashes werden ausgegeben; sie sind der einzige belastbare Bezug zwischen
einem Bericht und einem Artefakt.

Das Skript ist lesend. Es ruft kein `swapon`, `swapoff`, `setprop` oder
`settings put` auf und loescht keine fremden Dateien.

### Geraet vorbereiten (TB336FU)

1. Entwickleroptionen und USB-Debugging aktivieren.
2. Geraet anschliessen, `adb devices` muss genau einen Eintrag mit `device` zeigen.
3. `./tools/dev-loop.sh --build` und danach `./tools/dev-loop.sh --device`.
4. Shizuku nur starten, wenn die App ohne Shizuku bereits korrekt misst; die
   Shell-Sicht ist eine zweite Quelle, kein Ersatz.

## Weg 2: GitHub-Runner

Zwei Workflows teilen sich die Nachweise:

- `host-checks` (`.github/workflows/host.yml`): Parser-, Shell-, Hash- und
  Core-Java-Pruefung ohne Android-SDK.
- `android-build-diagnose` (`.github/workflows/android-diagnose.yml`): Build,
  Unit-Tests, Lint und APKs ohne Emulator. Bei Fehlschlag wird ein sanitiztes
  Log als Issue veroeffentlicht, inklusive Lint-Textbericht.
- `android-build-and-emulator` (`.github/workflows/android.yml`): eigener
  Emulator-Start (AVD, KVM, `sys.boot_completed`), Build, Unit-Tests, Lint,
  instrumentierte Tests und ein Start-Smoke-Test mit Screenshot. Bei Fehlschlag
  erscheint ebenfalls ein sanitiztes Issue mit Emulator-Log und Test-XML.

Alle drei Workflows laden Artefakte hoch (APKs, Berichte, Testergebnisse,
Screenshot, CI-Log). Artefakte sind der eigentliche Nachweis; die gruene
Statusfarbe allein ist keiner.

Eigene Emulator-Schritte statt einer fertigen Action: deren Logs sind fuer
dieses Projekt nicht zugaenglich. Eigene Schritte schreiben in ein Log, das im
Fehlerfall als Issue lesbar ist.

## Bekannte Compile- und Lint-Fallen

- `org.json.JSONObject` im Android-SDK hat kein `keySet()`. Nur das
  JVM-Testartefakt `org.json:json` bietet es. Iteration laeuft ueber
  `JsonKeys.keys(...)`.
- `android.system.Os.getuid()` ist ein native Getter ohne `ErrnoException`.
  Ein `catch (ErrnoException e)` darum ist ein Compilefehler.
- Lint `StringFormatMatches` schlaegt zu, wenn ein `%s`-Formatstring mit
  `Long`-Argumenten gefuellt wird. Zahlen vorher in `String` wandeln.

## Grenzen

- Ein gruener Emulator-Lauf ist kein Geraetenachweis fuer das TB336FU.
- Ein gruener Build ist kein Nachweis fuer Shizuku, `/proc/pressure/memory`
  oder Kernel 5.15-Verhalten.
- P5 bis P7 bleiben ohne autorisierten Laborzugang und unabhaengigen
  Recovery-Weg gesperrt.
