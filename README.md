# Ouroboros ZRAM Manager

Read-only Diagnose für den Lenovo TB336FU (Android 16, API 36, Kernel 5.15.185).
Die App liest lokale Android- und procfs-Werte, optional über einen isolierten
Shizuku-UserService. Sie enthält keinen Schalter zum Aktivieren oder Deaktivieren
von Swap und keine Laborfunktion im App-Build.

## Umfang und Evidenzgrenzen

- P0: Python-Prüfer, Offline-Bugreport-Leser und POSIX-Tablet-Skript.
- P1: Java-17-Core, Gradle-8.13/AGP-8.13.2-Builddateien und Host-CI.
- P2: lokale Messung, striktes JSON-Schema 1, begrenzter Speicher und SAF-Export.
- P3: Shizuku-Provider, AIDL und generation gebundene, read-only Bridge.
- P4: Runbook für die spätere Abnahme auf genau diesem Tablet; kein Geraeteergebnis
  wird durch diesen Repository-Stand ersetzt.
- P5 bis P7: Swap-Aktivierung, zusätzliche Swapfläche und microSD bleiben gesperrt,
  bis ein ausdrücklicher autorisierter Laborzugang und ein unabhängiger Rueckweg
  vorliegen. Es wird kein Mock, Stub oder erfundener Erfolgspfad eingesetzt.

Statische Code-Prüfungen, Host-Tests, CI-Tests, Emulator-Tests und Messungen auf
dem Tablet sind verschiedene Nachweise. Ein grüner Build allein beweist keine
Laufzeitfunktion, keinen Swap-Effekt und keinen Nutzen im Alltag.

## Build und hostseitige Prüfung

Voraussetzungen: JDK 17, Python 3.11 oder neuer, Android SDK Platform 36 und
Build Tools 35.0.0. Der Wrapper entschluesselt seine mit SHA-256 gepruefte JAR aus
`gradle/wrapper/gradle-wrapper.jar.base64`; die Gradle-8.13-Distribution ist ebenfalls
per SHA-256 festgelegt.

```sh
python3 -B -m unittest discover -s tests -v
sh -n tools/tablet-read.sh
mkdir -p out
javac --release 17 -d out core/src/main/java/org/ouroboroscollective/ozm/core/*.java tests/CoreCheck.java tests/CoreExtendedCheck.java
java -cp out CoreCheck
java -cp out CoreExtendedCheck
sha256sum -c SHA256SUMS
./gradlew --no-daemon :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Dieselben Schritte und die Geraeteinstallation buendelt `./tools/dev-loop.sh`
(`--host`, `--build`, `--instrumented`, `--device`); Details in
[Lokale Entwicklung](docs/LOCAL-DEV.md).

Für die Offline-Reproduktion mit den eigenen Originalarchiven:

```sh
python3 -B tools/ozm_probe.py bugreport "A.zip"
python3 -B tests/replay.py "A.zip" "B.zip"
java -cp out CoreCheck "A.zip" "B.zip"
```

Die Original-Bugreports sind nicht im Repository. Keine rohen Reports,
Seriennummern, MAC-/IP-Adressen, Kopplungscodes, Logcat-Inhalte, App-Listen oder
Swap-Pfade veroeffentlichen. `evidence/` enthaelt nur minimierte historische Werte.

## Android und Shizuku

Das Manifest deklariert keine Internet-, Storage- oder System-Schreibrechte. Der
Shizuku-Provider bleibt durch die Provider-Berechtigung geschuutzt. Der optionale
Lesedienst laeuft nur als Shizuku-UserService mit UID 2000; Root und andere UIDs
werden abgelehnt. Jede AIDL-Antwort wird auf Schema, Feldnamen, Groesse und
Identitaet geprueft. `destroy()` verwendet die im Bauplan festgelegte AIDL-Nummer
16777114; Shizuku bildet den tatsaechlichen Wire-Transaktionscode 16777115 intern ab.

Auf dem Geraet:

1. Shizuku nach der offiziellen Anleitung starten und genau diesen Lesedienst
   freigeben.
2. APK signiert installieren, ohne eine fremde App zu loeschen.
3. Lokal ohne Shizuku messen; danach optional verbinden und bei Dienstverlust
   auf lokale Messung zurueckkehren.
4. Export nur nach Vorschau über `ACTION_CREATE_DOCUMENT` ausfuehren. Readback
   wird separat als verified oder not verified gemeldet.

## Tests

- `tests/`: Python-Parser-, Negativ-, Redaction- und Offline-Tests.
- `tests/CoreCheck.java` und `tests/CoreExtendedCheck.java`: reine Java-Kernpruefungen.
- `app/src/test/`: JSON-, Serien-, Export- und Vergleichstests.
- `app/src/androidTest/`: echte Android-Smoke-Tests fuer lokale Capture, Activity-
  Neuerstellung und SAF-Intent. Sie sind keine Shizuku-, Root- oder Swap-Abnahme.
- `.github/workflows/host.yml`: Python, Shell, Java-Kern und Hashpruefungen.
- `.github/workflows/android-diagnose.yml`: Android-Build, Unit-Tests und Lint
  ohne Emulator; bei Fehlschlag ein sanitiztes Log als Issue.
- `.github/workflows/android.yml`: eigener AVD-/Emulator-Start, Gradle-Build,
  Unit-Tests, Lint, instrumentierte Tests und Start-Smoke-Test auf API 36; bei
  Fehlschlag ein sanitiztes Log als Issue.
- `tools/dev-loop.sh`: lokale Schleife fuer Host-, Build-, Instrumentierungs- und
  Geraeteschritte.
- Stand `14c82bc`: alle drei Workflows gruen, darunter 6 instrumentierte Tests auf
  `emulator-5554`. Das ist Build- und Emulator-Evidenz, kein Geraetenachweis fuer
  das TB336FU.

Geraetespezifische A02 bis A05, A07, A09 und A10 sowie der Laborbereich L01 bis L11
benoetigen einen ausdruecklich ausgewaehlten Zielgeraete- oder Laborlauf und duerfen nicht
als automatisch bestanden gelten.

## Speicher und Export

Gespeicherte Sitzungen liegen ausschließlich unter `getNoBackupFilesDir()/ozm/` und
werden atomar geschrieben. Pro Sitzung sind hoechstens 256 KiB und hoechstens zehn
ausdruecklich gemerkte Sitzungen vorgesehen. Boot-Identitaet wird als SHA-256-
Bindung in Live-/Binder-Daten und separat privat im Session-Umschlag gefuehrt.
Das persistierte Sample-Payload und der Export enthalten kein `boot_hash`;
Live-Vergleich und Live-Export verlangen eine gueltige aktuelle Identität und
ein kontinuierliches Messfenster. Stop, Neustart, Quellenwechsel und manuelle
Messung nach Stop machen den alten Stand historisch; Zeitluecken werden mit
`MEASUREMENT_GAP` abgelehnt. Während der Exportvorschau pausiert die periodische
Abfrage, ohne das Live-Fenster zu schliessen; SAF schreibt nur den validierten Snapshot.
Quellen-, Mess- oder Baseline-Aenderungen invalidieren ihn. Exportdateien enthalten
keine Boot-Hashes, Dateipfade,
Seriennummern, MAC-/IP-Adressen, Kopplungscodes, Logcat-Inhalte oder App-Listen.
Erlaubte Build- und Geraete-Metadaten wie `build_hash`, `device_model` und `device_sdk`
bleiben als identitaetsgebundene Diagnosefelder sichtbar.

## Doku

- [Bauplan](docs/Bauplan.md)
- [Pruefpaket 1.0](docs/Pruefpaket-1.0-README.md)
- [TB336FU-Runbook](docs/runbooks/tb336fu.md)
- [Recovery- und Laborgrenzen](docs/runbooks/recovery.md)
- [Integrationsstatus](docs/INTEGRATION.md)
