# Integrationsstatus und Nachweise

Stand: Implementierung P0 bis P3 im Repository, P4 als Runbook. Die Arbeit wird
evidenzgetrennt ausgewiesen; keine Aussage wird durch einen Text- oder Statuswert
allein erzeugt.

## Vorhandene lokale Pruefungen

- `python3 -B -m unittest discover -s tests -v`: 25 Tests bestanden im
  aktuellen Host-Stand.
- `sh -n tools/tablet-read.sh`: bestanden.
- `sha256sum -c SHA256SUMS`: bestanden; XML-, Ressourcen- und Java-
  Lexical-Balance-Pruefungen sowie die Phone/Tablet-ID-Paritaet (22/22) bestanden.
- Java-/Android-Build: in dieser Umgebung nicht ausgefuehrt, weil JDK, Gradle,
  Android SDK und ADB nicht verfuegbar sind. CI ist als naechster echter Nachweis
  vorgesehen, nicht als bereits bestandenes Ergebnis.
- Geraet, Shizuku, ADB, Swap-Aktivierung und Labor: nicht ausgefuehrt.

## CI- und Export-Stand

Stand: alle drei GitHub-Workflows sind auf Commit
`14c82bc53935de0a606532a7207971c8eb9bebe8` erfolgreich gelaufen.

| Workflow | Lauf | Dauer | Belegt |
| --- | --- | --- | --- |
| `host-checks` | #14 | 12 s | Python-Tests, `sh -n` fuer beide Skripte, Java-Core-Pruefung, SHA256SUMS |
| `android-build-diagnose` | #11 | 2 m 9 s | `:core:test`, `:app:testDebugUnitTest`, `:app:testReleaseUnitTest`, `lintDebug`, `lintRelease`, Debug- und Release-APK |
| `android-build-and-emulator` | #14 | 5 m 46 s | AVD `ozm-api36` (API 36, google_apis, x86_64), Boot bis `sys.boot_completed`, Build, Unit-Tests, Lint, 6 instrumentierte Tests auf `emulator-5554`, Start-Smoke-Test der Debug-APK |

Alle drei Laeufe laden Artefakte hoch (APKs, Berichte, Testergebnisse,
Screenshot, CI-Log). Der Emulator-Workflow startet Emulator und Tests in eigenen
Schritten, weil die Logs der zuvor genutzten Fremd-Action nicht lesbar waren; bei
Fehlschlag veroeffentlicht er ein sanitiztes Issue mit Emulator-Log und
Test-XML. Derselbe Mechanismus hat die Fehlerkette bis zum gruenen Lauf
aufgeklaert.

Der Build hat vier echte Portabilitaets- und Konfigurationsfehler sichtbar
gemacht, die statische Pruefungen nicht finden konnten:

1. `JSONObject.keySet()` existiert im Android-SDK nicht (nur im JVM-Testartefakt
   `org.json:json`); ersetzt durch `JsonKeys.keys(...)`.
2. `Os.getuid()` wirft keine `ErrnoException`; die catch-Bloecke in
   `DeviceReader` und `ShellProbe` waren nicht kompilierbar.
3. Lint `StringFormatMatches`: `psi_state` erwartet `%s`, erhielt `Long`.
4. R8 im Test-APK brauchte `-dontwarn` fuer Error-Prone- und
   `javax.lang.model`-Metadaten.

Diese Nachweise sind Build-, Test- und Emulator-Evidenz. Sie ersetzen keinen
Geraetenachweis: der Emulator ist x86_64 mit API 36, das Zielgeraet ist ein
TB336FU mit arm64 und Kernel 5.15.185; Shizuku, `/proc/pressure/memory` und
Swap-Verhalten sind damit nicht abgenommen.

Der Export pausiert periodische Callbacks waehrend der Vorschau, ohne das
Live-Fenster zu schliessen. SAF verwendet ausschliesslich den vorher validierten
Payload. Sample-, Baseline- und Boot-Bindung werden erneut geprueft; echte
Quellen-, Mess- oder Baseline-Aenderungen invalidieren den Export. Abbruch,
Fehler und Ergebniswege raeumen Snapshot und Picker-Flag auf. Ein neuer
Live-Fensterstart erfolgt nach der Rueckkehr. Diese Lebenszyklus-Aenderung ist
durch Build und Lint gedeckt; ein Geraete- oder UI-Lauf auf dem TB336FU steht
weiterhin aus.

## Implementierte Integrationsgrenzen

- Feste Node- und Kommando-Allow-Lists, bounded reads und kein caller-supplied Pfad.
- Striktes Sample-Schema 1 mit Feld-Allowlist, Error-Status ohne Ersatzwert und
  32-KiB-Grenze pro Binder-Antwort.
- Boot-ID wird nur als SHA-256-Bindung gefuehrt. `toJson(false)` entfernt `boot_hash`
  vor privater Sample-Speicherung und vor Export. Live-Vergleich und Live-Export
  verlangen zusaetzlich `hasLiveIdentity`; ein ausdrueckliches Binding ergaenzt nur
  historisches, redacted Speichergut. Der Boot-Hash wird nicht in der Detailansicht
  angezeigt.
- Baseline und zusätzliche Samples sind getrennt; Dubletten und gemischte Serien
  werden abgelehnt.
- SessionStore sperrt Schreiben, Listen und Löschen instanzuebergreifend. Die
  uncommittete Readback-Datei wird ueber den dokumentierten `.new`-Pfad geprueft;
  ein fehlgeschlagener Post-Commit-Readback bleibt als sichtbares INVALID-Artefakt erhalten.
- SamplingSession hat einen Worker, steigende Sequenzen, Timeouts,
  Generationspruefung und Abbruch bei Stop/Close.
- Live-Messungen sind auf ein kontinuierliches Fenster begrenzt. Stop, Neustart,
  Quellenwechsel und manuelle Messung nach Stop schließen das alte Fenster;
  der letzte Stand bleibt als historischer Stand sichtbar. Baseline, Vergleich
  und Live-Export lehnen Messzeitluecken mit `MEASUREMENT_GAP` ab. Asynchrone
  Baseline-Speicherzugriffe sind an die Fenster-Generation gebunden und koennen
  einen neueren Historien- oder Live-Stand nicht ueberschreiben.
- ShizukuBridge validiert UID 2000 und Server-API, validiert die Dienstidentitaet
  ausserhalb des Main-Threads und verwirft veraltete Generation-Ergebnisse.
- SessionStore verwendet AtomicFile, einen Writer, Limits und Readback; ExportWriter
  verwendet SAF, SHA-256 und einen ausdruecklichen Not-readback-Status.

## Offene Nachweise

1. Echter JDK-17-/Gradle-/API-36-Build und Unit-Tests.
2. Emulator-Instrumentierung und Release/R8-Prüfung.
3. Geraeteabnahme A01 bis A10 auf genau dem TB336FU.
4. Separater autorisierter Laborauftrag für P5 bis P7 mit Recovery-Nachweis.

## Hash-Hinweis

`SHA256SUMS` beschreibt den integrierten Stand der sechs Referenzdateien. Die
urspruengliche Pruefpakethash von `tools/ozm_probe.py` war
`96e30d66e4b3af7a2f275002f447f34ffa6cf9349b9053d91a2edc0bc777cc8e`; die
integrierte, speichersicherere ADB-Leseroutine hat einen anderen Hash. Der
urspruengliche Wert bleibt als historischer Referenzhinweis dokumentiert und wird
nicht als Hash des aktuellen Files ausgegeben.
