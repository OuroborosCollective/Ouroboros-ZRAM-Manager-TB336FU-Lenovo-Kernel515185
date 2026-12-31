# Ouroboros ZRAM Manager • Prüfpaket 1.0

**Lenovo TB336FU · Android 16 · 31.12.2026**

Eigenständig nutzbare Lesewerkzeuge und der Java-Kern zum Bauplan. Das Paket ist keine installierbare App. Es aktiviert keinen Swap. Es benötigt keine Adminrechte auf dem Tablet. Keine der Anleitungen verlangt eine Änderung der Lenovo-Properties.

## Tablet ohne PC

1. Shizuku nach der [offiziellen Anleitung](https://shizuku.rikka.app/guide/setup/) über WLAN-Debugging starten.
2. In Shizuku die beiden Dateien für [rish](https://github.com/RikkaApps/Shizuku-API/blob/master/rish/README.md) erzeugen. Diese beiden Dateien und `tools/tablet-read.sh` ins private Arbeitsverzeichnis des gewählten Terminals kopieren.
3. Im Terminal in dieses Verzeichnis wechseln. Die echte Paket-ID verwenden. Für die Standardversion von Termux gilt der folgende Aufruf.

```sh
chmod 400 rish_shizuku.dex
export RISH_APPLICATION_ID=com.termux
sh ./rish -c 'id -u'
sh ./rish -c 'sh -s' < ./tablet-read.sh
```

Die UID muss 2000 sein. Der erste Befehl ändert ausschließlich den Modus der lokalen DEX-Kopie. Das Leseskript verweigert ein anderes Modell, eine andere API oder eine andere UID. Fehlende Werte sind möglich. Eine gemeldete 0 als Rückgabecode ist keine Bestätigung von Schreibrechten. 2 steht für den Abbruch bei Identitätsproblemen, 3 für einen Teilausfall. Die rohen Terminalwerte nur lokal prüfen. Danach den Terminalzugriff bei Bedarf entziehen.

## Rechner mit ADB

Offizielle Platform Tools und Python ab 3.11 bereitstellen. Exakte Gerätekennung aus `adb devices -l` einsetzen. Vorher Modell und Firmware prüfen. Das Python-Werkzeug kann auch unbekannte Builds lesen und markiert diese als UNVERIFIED_BUILD. Es schreibt nichts auf das Zielgerät.

```sh
adb devices -l
adb -s "GERAET" shell getprop ro.product.model
python3 tools/ozm_probe.py adb "GERAET" > messung.json
```

Ergebnis 0 bedeutet vollständig gelesene Befehlsfolge, 2 einen Aufruf- oder Eingabefehler, 3 einen teilweisen Befund. Ein fehlendes CAP_SYS_ADMIN-Bit im beobachteten Kontext schließt die direkte Aktivierung durch diesen Kontext aus. Ein gesetztes Bit liefert noch keinen positiven Nachweis. Die Kommandos sind feste Leseoperationen und werden nacheinander ausgeführt.

## Offline und Reproduktion

Die ZIPs A und B stehen für die eigenen, unveränderten Originalarchive von 15:02:08 und 15:03:31. Sie sind absichtlich nicht enthalten. Die Verweise im Bauplan nennen die vollständigen Dateinamen und SHA-256-Werte. Ausschließlich vertrauenswürdige eigene Bugreports benutzen. Die Auswertung unterstützt diese Android-ZIP-Struktur. Andere Formate können abgelehnt werden.

```sh
python3 -B -m unittest discover -s tests -v
python3 -B tools/ozm_probe.py bugreport "A.zip" > auswertung.json
python3 -B tests/replay.py "A.zip" "B.zip"
mkdir -p out
javac --release 17 -d out core/src/main/java/org/ouroboroscollective/ozm/core/MemoryFacts.java tests/CoreCheck.java
java -cp out CoreCheck
java -cp out CoreCheck "A.zip" "B.zip"
sh -n tools/tablet-read.sh
sha256sum -c SHA256SUMS
```

Das Java-Beispiel setzt ein vollständiges JDK 17 oder ein JDK mit passendem Zielprofil voraus. Die 21 einfachen Java-Prüfungen laufen ohne Originalberichte. Mit zwei passenden Archiven kommen 6 Prüfungen hinzu. Python nutzt nur die Standardbibliothek. Die 15 Parser- und Fehlerprüfungen benötigen keine Hardware.

## Belege und Grenzen

Die Dateien in `evidence/` sind minimierte historische Messwerte und lokale Laufnachweise. Kein ADB-, Shizuku-, APK-, Root-, SD-Karten- oder Writeback-Gerätetest wurde durchgeführt. Einträge mit Zeitstempeln dürfen nicht blind über zwei Archive summiert werden. Die hier verwendeten Aufnahmen überlappen sich. Die drei einzelnen LMKD-Zeitstempel sind kein Kausalbeweis für den Abbruch einer bestimmten App.

Der Code darf als Ausgangspunkt für die in der Anleitung beschriebene App verwendet werden. Alle Änderungen am System sind außerhalb des Umfangs dieses Pakets. Keine vollständigen Bugreports, Gerätekennungen, Authentisierungsdaten oder appbezogene Logs in öffentliche Repositories übernehmen.
