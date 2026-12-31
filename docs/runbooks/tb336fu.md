# TB336FU-Abnahme (read-only)

Ziel: genau Lenovo TB336FU, Android 16/API 36, Kernel 5.15.185,
Build `TB336FU_ROW_OPEN_USER_M1317.3_W_ZUI_17.5.10.271_ST_260616`.
Dieser Runbook ist ein Pruefplan, kein bereits ausgefuehrter Geraetenachweis.

## Vor dem Start

- APK-Revision, Signatur und SHA-256 protokollieren.
- `adb devices -l` und den exakten Geraeteeintrag pruefen; keine Seriennummer in
  oeffentliche Notizen oder Issues kopieren.
- Zuerst ohne Shizuku starten. Lokale Werte und einzelne DENIED/NOT_FOUND-Zustaende
  sind gueltige Befunde, keine Nullwerte.
- Kein `swapon`, `swapoff`, `setprop`, `settings put`, `su` oder Loeschen von
  Systemdateien in diesem Runbook.

## A-Matrix

| Fall | Durchfuehrung | Zu dokumentierender Beweis |
| --- | --- | --- |
| A01 | App ohne Shizuku-Manager oeffnen | lokale Anzeige und Bedienbarkeit |
| A02 | Berechtigung ablehnen, spaeter erteilen | keine Dialogschleife, lokale Messung bleibt |
| A03 | ADB-Shell UID 2000 | UID, CapEff und einzelne Dateizugaenge getrennt |
| A04 | Shizuku waehrend Anfrage stoppen | veraltete Antwort wird verworfen |
| A05 | UID 0, andere UID, falscher Binder-Aufrufer | Bindung/Messung wird blockiert |
| A06 | 20x Orientierung, geteilt, doppelte Schrift | keine abgeschnittenen Einheiten oder doppelten Schleifen |
| A07 | Neustart, WLAN/Berechtigungwechsel | neuer lokaler Start, keine automatische Privilegienannahme |
| A08 | Export abbrechen, voll, Readback verweigert | kein Erfolg ohne geschlossenen Stream; Readback separat |
| A09 | 30 min Vordergrund, 10 min Hintergrund | 120-Sample-Grenze, keine Hintergrund-Polling-Schleife |
| A10 | Release/R8 und echte Signatur | Dienstlaedt, keine exportierte Schreibkomponente |

Pro Fall: Datum/Uhrzeit, App-Revision, Build/Boot-Bindung, Quelle, gueltige und
fehlende Felder, Exitcode und Rueckbau notieren. Keine rohen Logs oder Geraete-
kennungen in das oeffentliche Repository aufnehmen.

## Kontrollierter Lenovo-A-B-A-Vergleich

Nur die vom Hersteller angebotene Einstellung verwenden. A1 den Ausgangszustand
messen, B nur nach ausdruecklicher Geraetefreigabe und Hersteller-Neustart, A2 den
urspruenglichen Wert wiederherstellen. Pro Zustand drei Messungen im Abstand von
30 Sekunden. Kapazitaet, Nutzung und Writeback-Reserve werden getrennt bewertet.
Fehlt `backing_dev` oder `bd_stat`, bleibt die Writeback-Frage offen.

## App-Wechsel-Feldversuch

Der Protokollplan folgt dem Messmuster des Bauplans: 20 Sekunden je App,
10 Zyklen je Block, mindestens 3 Bloecke je Zustand und mindestens 30
vergleichbare Rueckkehren je Einstellung. Ziel vorher festlegen: weniger
Zustandsverluste ODER schnellere Rueckkehr. Fehlende Zeiten nie als 0 zaehlen. Ohne vollstaendige, vergleichbare Fenster bleibt die Entscheidung offen.

## Abschluss

Shizuku trennen, lokale Kontrollmessung durchführen, gespeicherte Sitzungen prüfen
und exportierte Kopien separat behandeln. Ein Neustart oder das Deinstallieren der
Diagnose-App gilt nicht als Rueckbau einer aktiven Laborflaeche.
