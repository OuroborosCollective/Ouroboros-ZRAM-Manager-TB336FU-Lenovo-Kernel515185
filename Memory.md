# Projektgedaechtnis

- Zielgeraet: Lenovo TB336FU, Android 16/API 36, Kernel 5.15.185.
- Bekannter Build: `TB336FU_ROW_OPEN_USER_M1317.3_W_ZUI_17.5.10.271_ST_260616`.
- Diagnose ist read-only. Kein Swap-Eingriff gehört in App, Shizuku-Dienst oder CI.
- Evidenzgrenzen getrennt halten: statischer Code, Host-Test, CI, Emulator,
  Geraet und Labor sind unterschiedliche Beweise.
- Keine rohen Bugreports, Secrets, Seriennummern, MAC/IP-Adressen, Kopplungscodes,
  Logcat-Inhalte, App-Listen oder Swap-Pfade in oeffentliche Artefakte aufnehmen.
- Fehlerstatus traegt keinen Ersatz-Messwert. Unknown ist nicht null.
- P5 bis P7 bleiben ohne autorisierten Laborzugang und unabhängigen Rueckweg gesperrt.
- Vor jedem oeffentlichen Push: Sensitive-Content-Audit und ausdrueckliche Freigabe.
- 2026-12-31 Integration: Live-Identity-Gate fuer Compare/Export, private Boot-Hash-
  Anzeige entfernt, AtomicFile-.new-Readback ohne nicht oeffentliche API und
  instanzuebergreifende Storage-Sperre korrigiert. Kontinuierliche Live-Fenster,
  historischer Stop-Stand, generation-gebundene Baseline-Schreibzugriffe und der
  Export-Guard `MEASUREMENT_GAP` sind ergaenzt. Evidenz: 25 Python-Tests,
  `sh -n`, SHA256SUMS, XML/Ressourcen und Java-Lexical-Balance bestanden;
  Sensitive-Content-Audit ohne bestaetigte sensible Werte und keine rohen Archive.
  Kein JDK-/Gradle-/Android-/ADB-/Geraetenachweis; P5-P7 bleiben gesperrt.
- 2026-12-31 Export-Härtung im lokalen Arbeitsstand nach `c3e34f1`: SAF verwendet
  einen validierten Snapshot mit Sample-, Baseline- und Boot-Bindung. Die periodische
  Messung pausiert während der Vorschau, ohne das Live-Fenster zu schließen. Eine
  echte Quellen-, Mess- oder Baseline-Änderung invalidiert den Snapshot; Abbruch und
  alle Ergebniswege räumen ihn auf. Der Android-Workflow setzt `gradlew` vor dem
  Build ausdrücklich ausführbar. Host: 25 Python-Tests, `sh -n`, SHA256SUMS,
  XML/Ressourcen, 22/22 IDs und Java-Lexical-Balance bestanden. Lokal stehen ein
  echter Java-/Android-/Emulator-/Geraetenachweis noch aus; CI wird separat ausgewiesen.
- 2027-01-01 CI- und Emulatornachweis: Alle drei Workflows sind auf
  `14c82bc53935de0a606532a7207971c8eb9bebe8` gruen (host-checks #14 12 s,
  android-build-diagnose #11 2 m 9 s, android-build-and-emulator #14 5 m 46 s mit
  6 instrumentierten Tests auf `emulator-5554` und Start-Smoke-Test). Der Weg
  dorthin brauchte echte Fixes: `keySet()` im Android-JSON, `ErrnoException` um
  `Os.getuid()`, Lint-`StringFormatMatches` in `psi_state`, R8-`-dontwarn` fuer
  Error-Prone- und `javax.lang.model`-Metadaten sowie ein eigener Emulator-Start
  (PATH, libpulse0, LD_LIBRARY_PATH). Der Fehlerweg lief ueber
  Workflow-Issues, weil fremde Action-Logs nicht lesbar sind. Offen bleiben
  Geraeteabnahme auf dem TB336FU, Shizuku, PSI und P5 bis P7.
