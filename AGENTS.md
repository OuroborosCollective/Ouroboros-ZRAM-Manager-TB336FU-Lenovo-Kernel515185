# Arbeitsregeln für dieses Repository

1. Zuerst `docs/Bauplan.md`, `docs/INTEGRATION.md` und die read-only-Invarianten lesen.
2. Nur feste Pfade, Properties, Befehle und AIDL-Methoden aus internen Allow-Lists verwenden.
3. Keine Systemänderung durch Diagnosecode. Laborcode ist nicht Teil des App-Builds.
4. Parsers und Adapter auf Dubletten, Einheiten, 64-Bit-Grenzen und bounded reads pruefen.
5. Nur `OK` trägt einen Wert. Fehler nie durch einen früheren oder erfundenen Wert verdecken.
6. Build, Boot, Quelle und Sitzung vor Vergleichen binden; fehlende Bindung bedeutet UNKNOWN.
7. Tests mit tatsächlichen Fallzahlen ausführen. Kein Green aus nicht ausgeführten Tests ableiten.
8. Vor einem Push auf oeffentliches Repository Sensitive-Content-Audit und Freigabe einholen.
