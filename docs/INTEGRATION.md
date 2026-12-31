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
