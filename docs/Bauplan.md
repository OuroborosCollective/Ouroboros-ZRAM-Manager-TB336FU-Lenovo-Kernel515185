# Ouroboros ZRAM Manager

**Architektur, Programmieranleitung und Geräteprüfung · TB336FU · Android 16 · Revision 1.0 · 31.12.2026**

Diese Fassung enthält den vollständigen Bauplan sowie den ausführbaren Referenzcode des Prüfpakets im Anhang. Die Android-App und der privilegierte Systemversuch sind geplant. Die APK ist noch nicht gebaut.

## Inhalt

- [Machbarkeit](#teil-1) · Rechte, Herstellerwerte und Messgrößen
- [Projektaufbau](#teil-2) · Repository, Versionen, Build und Kernlogik
- [Android-App](#teil-3) · Lebenszyklus, AIDL-Dienst, UI und Daten
- [Bedienung](#teil-4) · Tablet, ADB, Offline-Test und Vergleich
- [Speicherlabor](#teil-5) · Freigabe, Rücknahme, zRAM und microSD
- [Qualität und Abnahme](#teil-6) · Geräteversuch und Regressionstests
- [Übergabe](#teil-7) · Geprüfte Ergebnisse und nächste Schritte
- [Quellen](#teil-8) · Verlinkte technische Referenzen
- [Referenzcode und Tests](#quelltext)

<a id="teil-1"></a>

## 01 · Machbarkeit

### Was sich wirklich erweitern lässt

> Für das Lenovo TB336FU ist ein Manager ohne Root als Diagnosewerkzeug sinnvoll. Zusätzlichen System-Swap kann die normale ADB-Shell nicht selbst aktivieren. Auch ein über ADB gestartetes Shizuku hat dafür keine eigene Berechtigung.

#### Drei getrennte Zielgrößen

| Ziel | Was als Beleg zählt | Stand vom 31.12.2026 |
| --- | --- | --- |
| Lenovo-Auswahl über 4G | Dokumentierter Herstellerweg, neuer Wert, Neustart und wirksame Änderung des zugehörigen Geräts | Kein freigegebener Weg für diesen Build belegt. |
| Über 4 GiB aktiver Swap | `SwapTotal > 4.194.304 KiB` und passende aktive Flächen in `/proc/swaps` | Gemessen wurden 2.872.992 KiB. |
| Weniger App-Neustarts | Wiederholbarer Wechseltest, Rückkehrzeit und protokollierte Prozessverluste | Drei Beendigungen im Bericht. Auswirkung einer Erweiterung offen. |

#### Warum diese Unterscheidung die Architektur ändert

Die Auswahlliste `1_2_4` ist ein konkreter Fund. Daraus folgt weder, dass ein größerer Wert akzeptiert wird, noch dass sich dadurch die logische Größe von zRAM ändert. Eine Menüerweiterung wäre dafür kein Funktionsnachweis. Ein zusätzlicher Linux-Swapbereich könnte die Gesamtkapazität erhöhen, während Lenovos Anzeige 4G bleibt. [Q1–Q7]

#### Entscheidung für die erste Ausbaustufe

Die erste App-Version soll Daten lesen, Grenzen erklären und Messungen vergleichen. Die Referenzwerkzeuge sind im Prüfpaket enthalten. Für die spätere Android-App folgen Bauanleitung und Implementierungsausschnitte. Der privilegierte Teil bleibt ein getrennt zu prüfender Entwurf. Es wurde keine APK installiert und keine Speicherbelegung des Tablets verändert.

> **Hinweis**  
> Die früher vorgeschlagenen 6, 8 oder 60 GB sind Versuchsgrößen. Für keinen dieser Werte gibt es auf diesem Firmwarestand einen positiven Gerätenachweis.

### Was die beiden Berichte belegen

Die Quellen A und B sind die zwei privaten Android-Bugreports des 31. Dezember. Uhrzeiten folgen den Dateinamen. Das Paket enthält nur extrahierte Messwerte. Die SHA-256-Werte erlauben den Abgleich mit den Originalen.

~~~text
A  bugreport-TB336FU_EEA-BP2A.250605.031.A3-2026-12-31-15-02-08.zip
   02a5e4f7e4d512ac925827af95ba6a8089665006e216d84957605a664b085744
B  bugreport-TB336FU_EEA-BP2A.250605.031.A3-2026-12-31-15-03-31.zip
   c7db6b7098acd0b54587d9f32df3cef9267fe8bc4265ff8a19eedc0b478a620a
~~~

| Fundstelle im Archiv | A · 15:02:08 | B · 15:03:31 |
| --- | --- | --- |
| `FS/proc/meminfo` • MemTotal | 3.880.664 KiB | 3.880.664 KiB |
| MemAvailable | 1.168.912 KiB | 1.111.492 KiB |
| SwapTotal | 2.872.992 KiB | 2.872.992 KiB |
| SwapFree | 1.523.672 KiB | 1.436.916 KiB |
| Differenz • SwapUsed | 1.349.320 KiB | 1.436.076 KiB |
| Anteil frei, gerundet | 53,03 % | 50,01 % |
| Modul `zram_ext` • Haupttext | Zeile 66.806 | Zeile 66.388 |
| Stack `ZramWriteback` | Zeile 124.154 | Zeile 125.610 |
| `persist.sys.zram_wb_*` | 155.290–155.292 | 156.556–156.558 |
| `mmd.enabled_aconfig` | 155.101 • false | 156.367 • false |
| Status von `adbd` | 154.763 • stopped | 156.029 • stopped |

#### Identität und Grenzen

Beide Archive nennen Android 16, API 36, Kernel 5.15.185 und denselben Build. Die Zeilennummern beziehen sich auf die LF-getrennte `bugreport-*.txt` im jeweiligen ZIP, beginnend bei 1. Die Felder in `FS/proc/meminfo` stammen aus einer eigenen Erhebung innerhalb des Reports.

~~~text
TB336FU_ROW_OPEN_USER_M1317.3_W_ZUI_17.5.10.271_ST_260616
~~~

Die 3,70 GiB zugänglicher Hauptspeicher lassen allein keinen sicheren Schluss auf die verkaufte RAM-Variante zu. Die App erfasst deshalb zusätzlich `advertisedMem` und `totalMem`. Die konkrete Bestellvariante bleibt bei einer Abweichung separat zu prüfen. [Q8, Q9]

### Welche Rechte die App bekommt

| Ausführung | Was sie leisten kann | Grenze |
| --- | --- | --- |
| Normale App | `ActivityManager.MemoryInfo`, eigener Prozess, erlaubte Dateien, lokale Vergleiche | Kein direkter allgemeiner Zugriff auf andere Apps oder Swap-Steuerung. |
| ADB über USB oder WLAN | Autorisierte Shell, gezielte Lesezugriffe, je nach Firmware zusätzliche Diagnose | Auf dem normalen Produktionsbuild keine allgemeine Systemadministration. |
| Shizuku mit ADB | Startet eigenen Lesedienst mit Shell-Identität, typischerweise UID 2000 | Gleiche grundlegende Rechteklasse. Verfügbare Dateien einzeln prüfen. |
| Shizuku mit Root | Kann Code unter UID 0 ausführen | Separater Betriebsmodus. Die reguläre App lehnt diese Bindung ab. |
| Dienst von Lenovo | Könnte mit eigenen Rechten eine definierte Aktion anbieten | Kein dokumentierter Aufruf für Werte über 4G auf diesem Build gefunden. |
| Separater Systemhelfer | Könnte mit passenden Kernelrechten eine eigene Swapfläche verwalten | Nur bei belegter Berechtigung, zulässigem Ziel und getestetem Rückweg. |

#### Die Beweiskette

1. Beide Archive melden `ro.build.type=user`, `ro.debuggable=0` und `ro.secure=1`. In A stehen sie in den Zeilen 155.657, 155.754 und 155.937, in B in 156.923, 157.020 und 157.203. Der AOSP-Daemon verwirft im regulären Shell-Pfad effektive und erlaubte Fähigkeiten. [Q1]

2. Laut Shizuku läuft der per ADB gestartete UserService als UID 2000. Die Host-App behält ihre eigene UID. `Shizuku.getUid()` und `Os.getuid()` messen unterschiedliche Prozesse. [Q2]

3. `swapon(2)` und `swapoff(2)` benötigen `CAP_SYS_ADMIN`. Zusätzlich gelten SELinux, Zugriff auf das Ziel und mögliche Systemaufruffilter. Ein gesetztes Bit beweist noch keinen erfolgreichen Aufruf. [Q3, Q4]

> **Hinweis**  
> Die Berichte enthalten keinen aktiven Shell-Kontext mit gemessenem CapEff. Die Schlussfolgerung stützt sich auf Build und Plattformregeln. Der tatsächliche Rechtebefund bleibt bis zur Lesemessung offen.

### Warum ein anderer Menüwert nicht reicht

#### Vier Wege, die getrennt geprüft werden müssen

| Schnittstelle | Technische Bewertung |
| --- | --- |
| `settings get global zram_enabled` | In beiden Berichten steht 1. Der AOSP-Code wertet bei unterstützter Umschaltung jeden Wert ungleich 0 als eingeschaltet. Eine eingegebene 8 wäre damit keine Größenangabe. [Q5] |
| `persist.sys.zram_wb_list` und `*_size` | Lenovo meldet `1_2_4` und `4G`, dazu `*_enabled=true`. Diese Properties gehören nicht automatisch zu `Settings.Global`. SELinux regelt Lesen und Schreiben eigener Property-Kontexte. [Q4] |
| AOSP-Speicherdienst `mmd` | Android-16-Quellen enthalten bedingte Initialisierung. In beiden Berichten ist das AConfig-Flag aus. Die aktuelle öffentliche Anleitung beschreibt Android 17 und neuer. Daraus ergibt sich hier kein verlässlicher Einstellweg. [Q6] |
| ZuiTweak, Xposed, LSPosed | Ein verändertes Auswahlfeld könnte weitere Zahlen anzeigen. Ob der Dienst den Wert akzeptiert und der Kernel ihn umsetzt, bliebe offen. Diese Komponenten gehören nicht zum ersten Build. [Q18] |

#### Was an diesem Gerät speziell ist

In `FS/proc/config.gz` stehen `CONFIG_SWAP=y`, `CONFIG_ZRAM=m`, `CONFIG_ARM64_4K_PAGES=y` und `# CONFIG_ZRAM_WRITEBACK is not set`. Gleichzeitig sind ein Herstellermodul `zram_ext` und ein Thread aus `ZramWriteback` sichtbar. Das erklärt, warum die Standardkonfiguration allein keine endgültige Aussage zum Herstellermodul erlaubt. [Q7, Q10]

Der Thread zeigt vorhandenen Code. Ob dieser Speicher auf Flash schreibt, lässt sich erst über einen belegten Geräteknoten, die Zählerdifferenz und die passende Implementierung klären. Der erste Bericht enthält zudem drei Meldungen der Einstellungen, dass der Speicherstatus unter `/sys/block/zram0/` nicht gefunden wurde. Das ist kein Beweis für fehlendes zRAM.

> Erst ein dokumentierter Lenovo-Vertrag für dieses Build oder ein kontrollierter Geräteversuch kann die Bewertung ändern. Ein freies Feld zum Ausführen von Shell-Kommandos ist dafür unnötig.

### Die Anzeigen richtig berechnen

| Anzeige | Quelle, Einheit und Auslegung |
| --- | --- |
| Hauptspeicher | `MemoryInfo.totalMem` in Byte und `MemTotal` in KiB separat aufnehmen. `availMem` und `MemAvailable` haben eigene Erhebungszeitpunkte. `advertisedMem` ist die Herstellerangabe. [Q8] |
| Aktiver Swap | `SwapTotal` und `SwapFree` in KiB. Belegt = Gesamt minus Frei. Bei Gesamt = 0 den Prozentwert weglassen. Pro Fläche `/proc/swaps` mit Größe, Nutzung und Priorität lesen. |
| zRAM, logische Kapazität | `/sys/block/zram0/disksize` in Byte. Der nutzbare Swap kann wegen des Headers kleiner sein. Mehrere zRAM-Geräte unterscheiden. Keine Gesamtsumme aus zRAM plus SwapTotal. |
| Speicheraufwand | `mm_stat`, Felder 1 bis 3 im Standardformat. Originalbytes, komprimierte Nutzbytes und tatsächlich belegte RAM-Bytes. Effektives Verhältnis = Original / tatsächliche Belegung, nur bei Nenner größer null. |
| Writeback | `backing_dev` benennt gegebenenfalls den Hintergrundspeicher. `bd_stat` zählt Bestand sowie Lese- und Schreibvorgänge in 4-KiB-Einheiten nach Linux 5.15. Das Herstellerformat vor Berechnungen bestätigen. [Q7] |
| Speicherstau | `/proc/pressure/memory` mit `some` und `full`. Das Feld `total` ist kumuliert in Mikrosekunden. Fallende Zähler beenden den Vergleich. [Q11] |

#### Rechenprobe aus Bericht B

~~~text
2.872.992 KiB / 1.048.576 = 2,7399 GiB aktiver Swap
2.872.992 KiB - 1.436.916 KiB = 1.436.076 KiB belegt
4 GiB = 4.294.967.296 Byte = 4.194.304 KiB
Abstand bis genau 4 GiB = 1.321.312 KiB
~~~

Um mit unverändertem Bestand insgesamt mehr als 4 GiB Swap zu erreichen, könnte bereits eine zusätzliche 2-GiB-Fläche genügen. Ein Ziel von 4 GiB zusätzlich ist größer. Die Zeichenfolge `4G` von Lenovo bleibt bis zur Klärung ihrer Semantik im Original erhalten.

> **Hinweis**  
> Auch 60 GB genutzter Auslagerungsspeicher würden weder die Leistungssteigerung belegen noch den physischen Arbeits- oder Grafikspeicher um diesen Betrag erhöhen.

<a id="teil-2"></a>

## 02 · Projektaufbau

### Eigenes Repository und klare Zuständigkeiten

> Empfehlung für die Implementierung ist ein privates Repository `OuroborosCollective/ouroboros-zram-manager`. Für die Vorprüfung genügen die Dateien im Paket. Es wurde kein neues Anwendungsrepository angelegt.

Die abgefragte Organisation lieferte keinen sichtbaren Treffer mit „zram“ im Repositorynamen. Vor dem Anlegen die Verfügbarkeit erneut prüfen. Ein eigener Releasezyklus, Android-Signaturen und eine mögliche privilegierte Laborvariante sprechen für die Trennung von Spiel, Engine und VPS-Werkzeugen.

| Bereich | Vorgesehener Pfad | Verantwortung |
| --- | --- | --- |
| Produktion | `app/src/main/` | Aktivität, Ansichten, Eingaben, Android-Lebenszyklus |
| Core | `core/src/main/java/org/ouroboroscollective/ozm/core/` | Einheiten, Parser, unveränderliche Messwerte und Vergleich |
| Runtime | `app/src/main/aidl/` und `app/src/main/java/` | Binder, Identität, erlaubte Messpunkte |
| Persistenz | `app/src/main/res/xml/` und `getNoBackupFilesDir()/ozm/` | Backupausschluss, ausgewählte Sitzungen und Export |
| Effekte | `lab/` außerhalb des App-Builds | Nur zukünftig, eigene autorisierte Testfläche und Rücknahme |
| Tests | `tests/`, `core/src/test/`, `app/src/androidTest/` | Hostprüfung, isolierte Logik und echte Laufzeit getrennt |
| Dokumentation | `Memory.md`, `AGENTS.md`, `docs/adr/`, `docs/runbooks/` | Entscheidungen, Wartung und Freigabegrenzen |

#### Erstes Einchecken

Erst die Gültigkeit der Projektnamen und der späteren App-ID prüfen. `Memory.md` hält Zielgerät, Build und offene Nachweise fest. `AGENTS.md` verlangt eine getrennte Freigabe für Effekte. In `.gitignore` gehören `local.properties`, `.gradle/`, `**/build/`, `*.jks`, `*.keystore`, `bugreport-*.zip` und unbereinigte Messungen.

Ein kurzer Eintrag mit Revision, Erkenntnis, Prüfergebnis und Grenzen gehört ins private Evidenz-Logbuch. Originalberichte bleiben außerhalb von Git. Vor einem Merge den Eintrag unabhängig zurücklesen. Das Android-Werkzeug hat keinerlei Abhängigkeit von der Spielsimulation.

### Werkzeugkette mit festen Versionen

Diese Kombination ist als reproduzierbarer Ausgangspunkt ausgewählt. Der Android-Build muss im künftigen Projekt noch tatsächlich ausgeführt werden. Die App verwendet Java und Android-Ansichten. Dadurch entfallen ein Kotlin-Plugin für den App-Code, Compose und eine native Laufzeit im ersten Schritt. [Q12–Q14]

| Werkzeug | Festlegung | Einsatz |
| --- | --- | --- |
| Java | JDK 17 | Gradle und Quellziel. Das Paket wurde lokal mit JVM 21 und Java-17-Sprachziel geprüft. |
| Gradle und AGP | 8.13 und 8.13.2 | Wrapper einchecken. Versionskatalog optional. Keine dynamischen Versionen. |
| Android SDK | Plattform 36, Build Tools 35.0.0 | Bewusste AGP-Standardversion. `compileSdk`, `targetSdk` und hier `minSdk` auf 36. |
| Platform Tools | Aktuelle kompatible Ausgabe | `adb version` und Paketrevision beim ersten Build protokollieren und CI-Abbild festhalten. |
| Shizuku-Client | API und Provider 13.1.5 | Beide Artefakte aus Maven Central. Für das Basismodul ist die Manager-App auf dem Gerät optional. |
| Shizuku-Manager | Im Versuch genaue Version festhalten | Für die beschriebene Bindung Server-API mindestens 13 vorsehen. Nach Neustart erneut starten. |
| Python | 3.11 oder neuer | Lokaler ZIP-Leser und ADB-Prüfer ohne PyPI-Pakete. `hashlib.file_digest` wird benötigt. |
| Späteres Labor | Separates ARM64-Systemwerkzeug | Nur bei belegtem Zugang. NDK-Version und Compiler erst dort festschreiben. |

#### Entwicklerrechner vorbereiten

~~~sh
java -version
sdkmanager "platform-tools" "platforms;android-36" "build-tools;35.0.0"
adb version
gradle wrapper --gradle-version 8.13 --distribution-type bin
./gradlew --version
~~~

Die Kommandozeilenwerkzeuge des SDK vorher einrichten und Lizenzbedingungen prüfen. Für den Wrapper initial eine verifizierte Gradle-8.13-Installation verwenden. Die veröffentlichte Prüfsumme der Distribution als `distributionSha256Sum` eintragen. Im laufenden Projekt immer den Wrapper verwenden.

### Die ersten vier Build-Dateien

Im neuen Arbeitsverzeichnis die folgenden Dateien anlegen. Die Codeblöcke sind Vorlagen für den Android-Build. `MemoryFacts.java` liegt als bereits geprüfte Datei im Paket. Das Modul `lab` darf in der Liste der eingebundenen Projekte nicht erscheinen.

#### 01 • settings.gradle.kts

~~~kotlin
pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "OuroborosZramManager"
include(":core", ":app")
~~~

#### 02 • build.gradle.kts

~~~kotlin
plugins {
    id("com.android.application") version "8.13.2" apply false
}
~~~

#### 03 • core/build.gradle.kts

~~~kotlin
plugins { `java-library` }
java { toolchain.languageVersion.set(JavaLanguageVersion.of(17)) }
~~~

#### 04 • app/build.gradle.kts

~~~kotlin
plugins { id("com.android.application") }
android {
    namespace = "org.ouroboroscollective.ozm"
    compileSdk = 36
    defaultConfig {
        applicationId = "org.ouroboroscollective.ozm"
        minSdk = 36
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0"
    }
    buildFeatures { aidl = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
dependencies {
    implementation(project(":core"))
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")
}
~~~

In `gradle.properties` die Zeile `android.useAndroidX=true` ergänzen. AIDL ist für den isolierten Lesedienst aktiviert. Die Wahl von API 36 als Mindestversion begrenzt den ersten Test auf Android 16 und höher. Der Modellabgleich folgt zusätzlich zur Laufzeit.

### Manifest und Binder-Vertrag

#### app/src/main/AndroidManifest.xml

~~~xml
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
    <application android:allowBackup="false"
        android:label="Ouroboros ZRAM Manager"
        android:theme="@android:style/Theme.Material.Light.NoActionBar">
        <activity android:name=".MainActivity" android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN"/>
                <category android:name="android.intent.category.LAUNCHER"/>
            </intent-filter>
        </activity>
        <provider
            android:name="rikka.shizuku.ShizukuProvider"
            android:authorities="${applicationId}.shizuku"
            android:enabled="true"
            android:exported="true"
            android:multiprocess="false"
            android:permission="android.permission.INTERACT_ACROSS_USERS_FULL"/>
    </application>
</manifest>
~~~

Die Launcher-Aktivität nimmt keine Steuerbefehle aus Intents an. Der Provider folgt der offiziellen Shizuku-Konfiguration. Der Provider-Baustein ergänzt die Clientberechtigung `moe.shizuku.manager.permission.API_V23` und Metadaten über das zusammengeführte Manifest. Im gebauten APK beide kontrollieren. `INTERACT_ACROSS_USERS_FULL` schützt den Provider. Die App fordert dieses Recht selbst nicht an. [Q2, Q13]

#### app/src/main/aidl/org/ouroboroscollective/ozm/IReadProbe.aidl

~~~java
package org.ouroboroscollective.ozm;
interface IReadProbe {
    String readMemory() = 1;
    String readIdentity() = 2;
    String readZram() = 3;
    void destroy() = 16777114;
}
~~~

Alle Transaktionsnummern sind explizit. Die letzte ist die besondere AIDL-Nummer zum Beenden des Shizuku-UserService. Keine Methode nimmt Pfade, Befehle, fremde Paketnamen oder freie Zahlen entgegen. Der Dienst wird durch Shizuku gebunden und nicht als öffentlich erreichbarer Android-Dienst deklariert.

> **Hinweis**  
> `INTERNET`, `MANAGE_EXTERNAL_STORAGE`, Boot-Empfänger und Schreibrechte für Systemeinstellungen fehlen absichtlich. Der erste Build benötigt keines davon.

### Der prüfbare Java-Kern

#### Datei aus dem Prüfpaket

~~~text
core/src/main/java/org/ouroboroscollective/ozm/core/MemoryFacts.java
~~~

Die Zeilen beziehen sich auf die mitgelieferte Version 1.0. Der Kern liest keine Gerätepfade. Seine Eingaben sind reiner Text oder bereits gewonnene Werte. Dieselben Daten liefern unter Wiederholung die gleiche Entscheidung.

| Zeilen | Symbol | Verhalten |
| --- | --- | --- |
| 7–12 | `GIB` und `FIELDS` | 64-Bit-Konstante und vier erlaubte Schlüssel. Unbekannte Zusatzfelder beeinflussen den Wert nicht. |
| 14–23 | `Snapshot` | Unveränderliche Größen in Byte. Negative Werte, freier Swap über Gesamt und unmögliche RAM-Werte ablehnen. |
| 25–33 | `parseMeminfo` | Eingabe begrenzen, je Zeile am ersten Doppelpunkt trennen. Fremde Felder auslassen. |
| 34–43 | Validierung | Einheit kB, positive Dezimalschreibweise einschließlich 0, genau ein Vorkommen pro Feld. Geprüfte Multiplikation mit 1024. |
| 46–54 | `inspect` | Hexadezimales CapEff lesen und Bit 21 testen. Unbekannt, fehlt oder Bit gesetzt. Keiner dieser Zustände erlaubt einen Schreibvorgang. |
| 56–65 | `compare` | Vergleiche bei fehlender zeitlicher oder sachlicher Bindung ablehnen. Gleiche Summe spricht nur für unveränderte Kapazität. |

#### So ruft die App den Kern auf

~~~java
var s = MemoryFacts.parseMeminfo(rawMeminfo);
long used = s.usedSwapBytes();
double totalGiB = s.swapBytes() / (double) MemoryFacts.GIB;
String share = s.swapBytes() == 0 ? "kein aktiver Swap"
    : String.format(java.util.Locale.GERMANY, "%.1f %%",
                    100.0 * used / s.swapBytes());
~~~

`IllegalArgumentException` und `ArithmeticException` an der Adaptergrenze in `INVALID` übersetzen. Fehler nie durch einen vorherigen Zahlenwert verdecken. Zwei Messungen nach einem Reboot bilden getrennte Sitzungen. Sie werden im Versuchsbericht verglichen, jedoch nicht als fortlaufende Zählerdifferenz verarbeitet.

> `aboveFourGiB()` ist streng größer als 4 GiB. Ein Wert von genau 4 GiB besteht die Prüfung nicht. Die Schwelle bezieht sich allein auf die aktive Gesamtkapazität.

<a id="teil-3"></a>

## 03 · Android-App

### Messung direkt in der App

Für die folgenden Android-Dateien bezeichnet `APP` den Ordner `app/src/main/java/org/ouroboroscollective/ozm/`. Alle Klassen darunter nutzen das Paket `org.ouroboroscollective.ozm`. Die Ausschnitte beschreiben die einzubauenden Methoden. Sie ersetzen keinen Android-Build.

#### APP/DeviceReader.java • erste Messung

~~~java
static android.app.ActivityManager.MemoryInfo local(
        android.content.Context context) {
    var manager = context.getSystemService(android.app.ActivityManager.class);
    if (manager == null) throw new IllegalStateException("NO_MANAGER");
    var info = new android.app.ActivityManager.MemoryInfo();
    manager.getMemoryInfo(info);
    return info;
}
~~~

1. `Build.MODEL`, `Build.VERSION.SDK_INT` und `Build.DISPLAY` zusammen mit der App-Version erfassen. `TB336FU`, 36 und der vollständige bekannte Display-Build sind die erste Referenz. Bei einem OTA den alten Nachweis als historisch markieren.

2. `advertisedMem`, `totalMem`, `availMem`, `threshold` und `lowMemory` in eigene Werte kopieren. `lowMemory` ist ein Plattformhinweis und misst keine Swapgröße.

3. Über `java.nio.file.Files.newInputStream` nur die feste Quelle `/proc/meminfo` lesen. Höchstens 65.537 Byte anfordern. Bei mehr als 65.536 Byte abbrechen. ASCII dekodieren, `MemoryFacts.parseMeminfo` aufrufen. Bei Fehler bleibt die lokale Messung verfügbar.

4. Zugriff auf `/proc/swaps`, `/proc/pressure/memory` und vier zRAM-Knoten einzeln erheben. Der Zugriff auf eine Datei impliziert keinen Zugriff auf die übrigen. Keine private App-Datei eines anderen Programms öffnen.

#### Zeit und Ausführung

`APP/SamplingSession.java` verwaltet einen einzelnen Worker und vergibt streng steigende Sequenzen. Handmessung sofort, im sichtbaren Diagnosefenster frühestens fünf Sekunden nach Abschluss der vorherigen Messung erneut lesen. Drei Sekunden pro Binderantwort als Entwurfsgrenze. Nach Ablauf Ergebnis als veraltet verwerfen. Ein blockierter Binder kann weiterlaufen. Keine zweite Anfrage parallel abschicken.

Start und Ende mit `SystemClock.elapsedRealtimeNanos()` aufnehmen. Die Uhr dient nur der Beobachtung. Ein gestoppter oder neuer Prozess darf nie alte Daten als aktuelle Messung darstellen. Android kann Prozesse außerhalb der App jederzeit beenden.

### Shizuku verbinden und trennen

#### APP/ShizukuBridge.java • Übergänge

| Ereignis | Reaktion |
| --- | --- |
| Aktivität startet | Listener für Empfang, Tod und Berechtigungsantwort genau einmal registrieren. Die lokale Messung sofort erlauben. Einen bereits vorhandenen Binder mit dem Sticky-Listener aufnehmen. |
| Binder verfügbar | `pingBinder()`, Serverversion und `getUid()` prüfen. UID 2000 ist der zugelassene Lesemodus. Bei 0, anderer UID oder nicht lesbarer Identität keine Bindung herstellen. |
| Nutzer tippt auf Verbinden | `checkSelfPermission()` prüfen. Wenn ungewährt und zulässig, `requestPermission(41)` einmal auslösen. Bei Ablehnung lokal weiterarbeiten. Keine Schleife, kein automatisches Wiederanfordern. |
| Antwort 41, gewährt | Binder erneut prüfen, neue Generation vergeben und ServiceConnection für diese Generation anlegen. Bei anderer Kennung oder altem Callback nichts auslösen. |
| Dienst verbunden | `IReadProbe.Stub.asInterface(binder)` übernehmen, Identität lesen und UID 2000 erneut im Dienst bestätigen. Erst danach weitere Messungen starten. |
| Binder-Tod, Widerruf, Timeout | Generation erhöhen, ausstehende Resultate verwerfen, UI auf lokal umstellen. Den letzten Shellwert mit Messzeit als historisch kennzeichnen. |
| Aktivität endet | `unbindUserService(args, conn, true)`, sofern gebunden und erreichbar. Listener mit denselben Objekten entfernen, Worker beenden und keine automatische Wiederbindung planen. |

#### Konstruktion der Bindung

~~~java
var component = new android.content.ComponentName(context, ShellProbe.class);
var args = new rikka.shizuku.Shizuku.UserServiceArgs(component)
    .tag("ozm-read-v1").version(1)
    .processNameSuffix("ozm_probe").daemon(false).debuggable(false);
rikka.shizuku.Shizuku.bindUserService(args, connection);
~~~

`args` und `connection` über die Dauer der Verbindung halten. Bei Typänderungen Version erhöhen und Protokollversion prüfen. `IllegalStateException`, `SecurityException` sowie `RemoteException` in getrennte Zustände abbilden. Bei einem Berechtigungsdialog, der die Aktivität pausiert, nach Rückkehr neu prüfen. [Q2]

> **Hinweis**  
> Keine Verwendung von `newProcess`, frei übergebenen Shell-Strings oder privaten Android-APIs. Für die App ist Shizuku ein optionaler Leseweg.

### Lesedienst mit kleiner Angriffsfläche

#### APP/ShellProbe.java • Klassenvertrag

Die Klasse ist `public final` und erweitert `IReadProbe.Stub`. Für die vereinbarte Server-API den öffentlichen Konstruktor mit `Context` verwenden. Ermittelt der spezielle Shizuku-Kontext die UID der eigenen App nicht zweifelsfrei, verweigert der Dienst die Messung. Den Aufrufer bei jeder AIDL-Anfrage vor einem Wechsel des Binder-Kontexts prüfen.

~~~java
private final int allowedUid;

public ShellProbe(android.content.Context ctx)
        throws android.content.pm.PackageManager.NameNotFoundException {
    allowedUid = ctx.getPackageManager()
        .getPackageUid("org.ouroboroscollective.ozm", 0);
    if (allowedUid < 10000) throw new SecurityException("BAD_OWNER");
}

private void guard() {
    if (android.system.Os.getuid() != 2000 ||
        android.os.Binder.getCallingUid() != allowedUid)
        throw new SecurityException("WRONG_CALLER");
}
~~~

| AIDL-Methode | Genauer Auftrag |
| --- | --- |
| `readIdentity()` | `guard()`. Eigene UID und `CapEff` aus `/proc/self/status`, gegebenenfalls SELinux-Domäne aus `/proc/self/attr/current`. Nur diese Felder zurückgeben. Die App prüft die Antwort erneut. |
| `readMemory()` | `guard()`. Nur die vier Felder aus `meminfo`, anonymisierte Swapzeilen und PSI-Summen liefern. Einzelausfälle getrennt erfassen. |
| `readZram()` | `guard()`. `disksize`, `mm_stat`, `backing_dev` und `bd_stat` lesen. Den Namen des Hintergrundgeräts vor der Übertragung durch eine Zustandskennung ersetzen. |
| `destroy()` | Nur den Eigentümer oder den gebundenen Shizuku-Kontrollprozess zulassen. Ressourcen genau einmal schließen. Nur im separaten Dienstprozess den vorgesehenen Exit ausführen. |

Antworten als versioniertes JSON mit `org.json` begrenzen, je Binder-Aufruf höchstens 32 KiB UTF-8. Die App validiert Schlüsselliste, Zahlengrenzen und Protokollversion erneut. Bei R8 die durch Shizuku geladene Klasse und ihren Konstruktor erhalten. Ein Release-Test mit aktivierter Optimierung prüft diesen Pfad.

### Fehler und Datenformate

#### APP/NodeReader.java • fest zugeordnete Eingaben

Der Aufrufer wählt eine interne Enum-Konstante. Nur der Adapter kennt den absoluten Pfad. Niemals einen Dateinamen aus einem Export oder aus einem Binderparameter übernehmen. Für jeden Knoten denselben Leserahmen mit dem passenden Größenlimit verwenden.

~~~java
static String bounded(java.nio.file.Path fixed) throws java.io.IOException {
    try (var in = java.nio.file.Files.newInputStream(fixed)) {
        byte[] raw = in.readNBytes(65537);
        if (raw.length > 65536) throw new java.io.IOException("OVERSIZE");
        return new String(raw, java.nio.charset.StandardCharsets.US_ASCII);
    }
}
~~~

#### APP/SampleCodec.java • stabile Regeln

| Schlüssel | Regel |
| --- | --- |
| `schema`, `source` | Version 1. Quellen APP, SHIZUKU_SHELL, ADB_READ_ONLY und HISTORICAL_REPORT getrennt führen. Bei unbekannter Version keine automatische Konvertierung. |
| `build`, `session`, `seq` | Modell, SDK und Build lokal binden. Fortlaufende Sitzung je Start und Aufnahmereihe. Keine geräteübergreifende Identität aus der Seriennummer erzeugen. |
| `status`, `value` | Nur `OK` darf einen numerischen Messwert liefern. `EMPTY`, `DENIED`, `NOT_FOUND`, `TIMEOUT`, `OVERSIZE`, `INVALID` oder `IO_ERROR` tragen keinen Ersatzwert. |
| `unit`, `scope` | Bytes, KiB, Mikrosekunden oder Rohzähler explizit kennzeichnen. Gesamt, zram0, einzelne Swapfläche und Werkswert auseinanderhalten. |
| `capability` | Bit des beobachteten Prozesses, berechnet aus dem Hexwert. Ein Root- oder Shell-Befund bleibt an dessen Identität gebunden. |

`AccessDeniedException` und `SecurityException` werden zu `DENIED`, `NoSuchFileException` zu `NOT_FOUND`. Bei unklarer IOException keine Ursache erraten. In `/proc/swaps` Pfade nur zum lokalen Abgleich nutzen. Größe, Belegung und Priorität streng parsen. In der Anzeige unerwartete Typen oder doppelte Zeilen als unklar markieren.

> Ein unbekannter Zähler ist kein gemessener Nullwert. Bei einer Abweichung zwischen zwei Quellen beide Werte mit Zeit und Herkunft zeigen, statt einen davon stillschweigend zu bevorzugen.

### Bedienoberfläche auf dem 11-Zoll-Tablet

#### APP/MainActivity.java • Ablauf beim Start

Die Aktivität erstellt `DeviceReader`, `SamplingSession` und `ShizukuBridge`. `onStart` aktiviert die lokale Erhebung. `onStop` beendet die periodische Abfrage und löst die Bindung. `onDestroy` räumt Listener und Ressourcen idempotent auf. Bei Konfigurationswechseln werden nur gewählte Ansicht und letzter historischer Datensatz wiederhergestellt.

| Ansicht | Wert und zugehöriger Text | Bedienung |
| --- | --- | --- |
| Übersicht | Zugänglicher RAM, aktuell verfügbar, aktiver Swap, davon belegt. Lenovo-Vorgabe in einer eigenen Zeile. | „Jetzt messen“ und „Quelle anzeigen“ |
| Zugriff | App, Shell-UID, Berechtigung und einzelne verfügbare Dateien. Fehlende Berechtigung in Klartext. | „Shizuku verbinden“ und „Trennen“ |
| Vergleich | Zwei Sitzungen nebeneinander, Änderung der Kapazität getrennt von der Nutzung. | „Ausgangswert merken“ und „Vergleichen“ |
| Speicherstau | PSI-Werte über die Messdauer, Erhebungslücken und beobachtete Rückkehrzeiten. | „Messreihe starten“ und „Beenden“ |
| Export | Vorschau der freigegebenen Felder, Zeitpunkt und Quellen. Keine rohen Logdaten. | „Lokal speichern“ und „Sitzung löschen“ |

#### Ressourcen und Layout

`app/src/main/res/layout/activity_main.xml` erhält eine scrollbare Spalte. Ab `res/layout-sw600dp/` können Messung und Erklärung nebeneinander stehen. `res/values/strings.xml` hält alle sichtbaren Texte. Werte bleiben per TalkBack verständlich. Bei doppelter Schriftgröße dürfen Überschriften umbrechen. Status nie ausschließlich durch Farbe vermitteln.

Für API 36 `WindowInsets` für Systemleisten und Displayausschnitt einbeziehen. Am Tablet Hochformat, Querformat, geteiltes Fenster und Größenänderungen überprüfen. Keine starre Orientierung voraussetzen. [Q15]

> **Hinweis**  
> Im Diagnose-Build gibt es keinen aktiven Schalter „8 GB einschalten“. Die Anzeige „4G konfiguriert, 2,74 GiB aktiver Swap“ wäre eine korrekte Darstellung der vorliegenden Berichte. Live-Werte kommen immer aus der aktuellen Messung.

### Speichern, Exportieren und Wiederanlauf

#### APP/SessionStore.java

1. Im Normalbetrieb nur die letzten 120 Samples in einem Speicherpuffer behalten. Bei fünf Sekunden Abstand entspricht das etwa zehn Minuten. Die laufende Messung stoppt, wenn die App nicht sichtbar ist.

2. Erst auf „Ausgangswert merken“ unter `getNoBackupFilesDir()/ozm/` schreiben. `AtomicFile.startWrite()`, UTF-8, Schema und Zahlen validieren, dann `finishWrite`. Bei Fehler `failWrite` aufrufen und den vorherigen gültigen Stand erhalten.

3. Einen einzigen schreibenden Worker benutzen. Die letzten zehn ausdrücklich gemerkten Sitzungen mit jeweils höchstens 256 KiB zulassen. Bei Erreichen der Grenze vor neuer Speicherung eine Auswahl zum Löschen anbieten. Kein stilles Überschreiben.

4. Nach Prozessneustart den gespeicherten Stand als historisch öffnen. Abgebrochene Sitzungen mit `INCOMPLETE` einlesen. Zählerdifferenzen über Reboot, Datenlücke, OTA oder Wechsel des Messprozesses sperren.

#### APP/ExportWriter.java • lokaler Export [Q23]

`ACTION_CREATE_DOCUMENT` für eine vom Nutzer gewählte JSON-Datei benutzen. Vorher Modell, Build, Version, Zeitspanne, erlaubte Messwerte und Fehlzustände anzeigen. Eine abgebrochene Auswahl ändert den internen Stand nicht. Den Erfolg erst nach Schließen des Streams melden. Wenn der Zielanbieter einen Readback erlaubt, Länge und SHA-256 nachlesen. Andernfalls „geschrieben, nicht zurückgelesen“ anzeigen.

| Niemals exportieren | Stattdessen |
| --- | --- |
| Seriennummer, MAC, IP, Kopplungscode, vollständiger Fingerprint | Modell, Betriebssystemversion und von persönlichen Anteilen bereinigte Build-Bezeichnung |
| App-Liste, Prozessnamen und Inhalte aus Logcat | Anzahl relevanter Ereignisse in einem definierten Zeitfenster und bekannte Überlappungen |
| Pfad einer Swapdatei, Datenträgerkennung oder Nutzerverzeichnis | Flächentyp, Größe, Belegung, Priorität und nur lokal zugeordnete Nummer |

#### Bedienung am Ende

„Trennen“ beendet nur die Messverbindung der App. Zum Entfernen der Daten die gespeicherten Sitzungen löschen und exportierte Kopien separat entfernen. Eine Deinstallation der Diagnose-App erfordert keine Swap-Rücknahme. Sie hat kein Systemprofil angewandt.

<a id="teil-4"></a>

## 04 · Bedienung

### Direkt am Lenovo prüfen, ohne PC

> Dieser Weg funktioniert ohne eigene Manager-APK. Benötigt werden die offizielle Shizuku-App, ein mit `rish` kompatibles Terminal und `tools/tablet-read.sh` aus dem Prüfpaket. Der Ablauf wurde hier nicht auf einem verbundenen Tablet ausgeführt.

#### 01 • WLAN-Debugging und Shizuku

1. Unter „Über das Tablet“ die Build-Nummer mehrfach antippen, bis die Entwickleroptionen aktiviert sind. In den Einstellungen nach „WLAN-Debugging“ oder „Drahtloses Debugging“ suchen. Mit einem vertrauenswürdigen WLAN verbunden bleiben.

2. Shizuku über die offizielle Projektseite beziehen. In Shizuku die Kopplung starten und für den Kopplungsdialog Benachrichtigungen zulassen. In den Entwickleroptionen „Gerät mit Kopplungscode koppeln“ wählen. Den Einmalcode in die lokale Shizuku-Benachrichtigung eintragen.

3. Zu Shizuku zurückkehren, Start über WLAN-Debugging auslösen und den laufenden ADB-Modus prüfen. Bei einem Neustart diesen Start wiederholen. Eine erneute Kopplung ist nur bei verlorener Autorisierung erforderlich. [Q2, Q16]

#### 02 • Terminal und Leseskript

Über die Shizuku-Funktion für Terminal-Apps `rish` und `rish_shizuku.dex` exportieren. Beide in das private Arbeitsverzeichnis des gewählten Terminals kopieren. Das Terminal muss auf die selbst ausgewählten Dateien zugreifen können. Die korrekte Paket-ID des Terminals verwenden. Im Beispiel ist dies die Standardausgabe von Termux. [Q17]

~~~sh
# Im privaten Verzeichnis mit rish, rish_shizuku.dex und tablet-read.sh
chmod 400 rish_shizuku.dex
export RISH_APPLICATION_ID=com.termux
sh ./rish -c 'id -u'
sh ./rish -c 'sh -s' < ./tablet-read.sh
~~~

Die erste Ausgabe muss `2000` sein. Den Zugriff für genau dieses Terminal im Shizuku-Dialog zulassen. Die zweite Zeile mit `rish` übergibt den Inhalt über die Standardeingabe. Die DEX-Datei muss ab Android 14 schreibgeschützt ladbar sein. Bei abweichendem Terminal dessen tatsächliche Anwendungs-ID einsetzen.

#### 03 • Abschluss

`UNKNOWN` oder „Permission denied“ für einen einzelnen Knoten als fehlenden Messwert stehen lassen. Die Ausgabe lokal prüfen. Terminalzugriff bei Bedarf in Shizuku widerrufen, Shizuku stoppen und Debugging wieder ausschalten. Der Dateimoduswechsel betrifft ausschließlich die exportierte DEX-Datei im Terminal.

### ADB vom Rechner und Offline-Auswertung

#### USB oder WLAN einrichten

Mit den offiziellen Android Platform Tools auf dem eigenen Rechner arbeiten. Für USB ein Datenkabel verwenden, USB-Debugging zulassen und den Fingerabdruck am Tablet bestätigen. Alternativ koppeln und verbinden. Die Ports für Kopplung und Verbindung stehen in unterschiedlichen Ansichten. Der Kopplungscode gehört ausschließlich in die lokale Eingabe. [Q16]

~~~sh
adb devices -l
# Nur bei WLAN. Adressen in den Anführungszeichen vorab ersetzen.
adb pair "IP:KOPPLUNGSPORT"
adb connect "IP:VERBINDUNGSPORT"
adb devices -l
~~~

#### Vom entpackten Prüfpaket aus starten

`GERAET` durch den genauen Eintrag aus der ersten Spalte ersetzen. Bei mehreren Geräten bleibt die Auswahl verpflichtend. Erst `device`, nicht `offline` oder `unauthorized`, bedeutet eine eingerichtete Verbindung.

~~~sh
adb -s "GERAET" shell getprop ro.product.model
adb -s "GERAET" shell getprop ro.build.display.id
python3 tools/ozm_probe.py adb "GERAET" > messung-a.json
~~~

Der Host-Prüfer speichert nur über die gewählte Ausgabeumleitung. Ein einzelner Fehler darf keine Zahl erzeugen. Status 0 steht für eine vollständig gelesene Befehlsfolge, 2 für einen Aufruf- oder Eingabefehler, 3 für eine teilweise ADB-Messung. Keiner dieser Codes bestätigt eine Systemänderung. Das Feld `build` muss zusätzlich geprüft werden.

#### Bereits vorhandenen Bericht lokal auswerten

~~~sh
python3 tools/ozm_probe.py bugreport "/pfad/zum/Original.zip" > bericht.json
python3 -B -m unittest discover -s tests -v
~~~

Nur eigene unveränderte ZIPs des beschriebenen Typs verwenden. Bei einem Bericht aus einer anderen Android-Version können erwartete Einträge fehlen. Unter Windows statt `python3` etwa `py -3.12` benutzen. Für die Textausgabe ein UTF-8-fähiges Terminal verwenden. Beim WLAN-Test zum Schluss `adb disconnect "IP:VERBINDUNGSPORT"` aufrufen und unbenötigte Autorisierungen am Tablet entfernen.

> **Hinweis**  
> Die Datei `messung-a.json` gehört nicht ins Repository. Der Python-Prüfer läuft auf dem Rechner und startet ADB als Unterprozess. Die Tablet-Alternative benötigt weder Python noch einen lokalen ADB-Server.

### Wo genau der Prüfer was ausführt

#### tools/ozm_probe.py • Python 3.11 oder neuer

| Zeilen | Funktion | Wirkung und Fehlergrenze |
| --- | --- | --- |
| 1–31 | Konstanten und `COMMANDS` | Feste Eigenschaften und Lesebefehle. Keine frei eingegebene Shell-Aktion. `/proc/$$/status` bezeichnet den Shell-Prozess des Aufrufs. |
| 32–56 | `uint` und `mem` | Wertebereich, Schlüssel, Dubletten und KiB prüfen. Speicherbelegung nur bei konsistenten Werten berechnen. |
| 57–88 | `identity` und `areas` | Effektive UID, Bit 21 und anonymisierte Swapzeilen. Pfad wird nach lokaler Einordnung verworfen. |
| 89–135 | `parse` und `field` | Einzelwerte, erste drei Statistikfelder und PSI-Zähler getrennt einlesen. Fehlende und fehlerhafte Felder bleiben unterscheidbar. |
| 137–177 | `profile`, `read_adb`, `adb` | Modell, SDK und Build zuordnen. Sechs Sekunden Frist pro Aufruf. Bei Timeout oder Verbindungsverlust keine automatische Wiederholschleife. |
| 179–234 | `part` und `offline` | ZIP ohne Entpacken lesen, Konfiguration begrenzen, genau einen Haupttext verlangen und nur die erlaubten Eigenschaften und Fundstellen ausgeben. |
| 237–255 | `main` | Zwei Unterbefehle, JSON-Ausgabe, explizite Rückgabecodes. Der Hostversuch führt keine Änderung am Tablet aus. |

#### tools/tablet-read.sh • Lesemessung in der Android-Shell

| Zeilen | Auftrag |
| --- | --- |
| 1–19 | Gerät, API und UID prüfen. Bei abweichendem Modell oder UID 0 abbrechen. SELinux-Kontext und ausgewählte Statusfelder lesen. |
| 20–30 | Festgelegte Build- und Lenovo-Werte, globalen Schalter und vier Speicherwerte anzeigen. |
| 31–43 | Swapflächen nach Typ gruppieren und Quellpfade unterdrücken. |
| 44–57 | zRAM, Hintergrundgerät und PSI ausgeben. Fehlende Knoten erzeugen Teilstatus. Ein Durchlauf gewährt nie eine Schreibfreigabe. |

Die beiden Wege sind Momentaufnahmen. Der ADB-Prüfer startet mehrere getrennte Shell-Aufrufe, der Tablet-Prüfer liest nacheinander. Werte aus verschiedenen Zeitpunkten, Prozessen oder Bootvorgängen sind kein atomarer Systemzustand.

### Die spätere APK bauen und bedienen

#### Nach Umsetzung der beschriebenen Android-Klassen

Erst einen vollständigen Build mit Activity, Ressourcen, AIDL-Dienst und Testcode anlegen. Die Vorlagen enthalten die Kernentscheidungen und die genaue Reihenfolge. Das Prüfpaket allein ist kein vollständiges Gradle-Projekt.

~~~sh
./gradlew --no-daemon :core:test :app:testDebugUnitTest :app:lintDebug
./gradlew --no-daemon :app:assembleDebug
apksigner verify --verbose --print-certs app/build/outputs/apk/debug/app-debug.apk
adb -s "GERAET" install -r app/build/outputs/apk/debug/app-debug.apk
adb -s "GERAET" shell am start -n org.ouroboroscollective.ozm/.MainActivity
~~~

Für `apksigner` den Pfad zum installierten SDK-Build-Tools-Ordner setzen. Bei einer Signaturabweichung abbrechen, Paketidentität prüfen und keine bestehende App automatisch löschen. Für den Tablet-Import kann die signierte APK auch über den lokalen Paketinstaller geöffnet werden. Paketname und Signatur vor der Installation abgleichen.

#### Vom ersten Start bis zur Rückkehr

1. Zunächst ohne laufendes Shizuku öffnen. Modell, Firmware und verfügbare lokale Werte prüfen. „Ausgangswert merken“ speichert nur die tatsächlich verfügbaren Felder.

2. Shizuku über WLAN-Debugging starten. „Verbinden“ antippen und die Berechtigung für genau die Manager-App bestätigen. Fehlt der Dienst, wird der lokale Modus weiter angeboten.

3. „Jetzt messen“ auslösen. Quelle, Messzeit und Beleg für aktiven Swap öffnen. Ein Eintrag „Leserechte fehlen“ ist ein verwertbares Testergebnis. Er darf nicht als 0 GiB interpretiert werden.

4. Eine zweite Messung nach der üblichen App-Nutzung durchführen. In „Vergleich“ die Änderung von Belegung und Gesamtkapazität separat lesen. Das Tablet im normalen Vollbild kann die Mess-App anhalten. Für kontinuierliche Diagnose einen getrennten externen Beobachter verwenden.

5. Exportvorschau prüfen, bei Bedarf speichern, Verbindung trennen. Nach einem Neustart wird keine Erweiterung automatisch angewandt. Gespeicherte Messungen bleiben entsprechend gekennzeichnet.

> Das beste erste Abnahmekriterium ist eine App, die ohne Shizuku funktioniert und nach Verlust der Verbindung keine aktuellen Shellwerte vortäuscht.

### Lenovo-Einstellungen kontrolliert vergleichen

#### Ziel des Versuchs

Feststellen, ob die Lenovo-Auswahl eine logische Swapgröße, einen Writeback-Bereich oder lediglich eine Konfiguration ändert. Für diesen Versuch ausschließlich die angebotenen Einstellungen des Tablets nutzen. Er ist freiwillig und wurde im Rahmen der Planung nicht ausgeführt.

| Durchlauf | Bedienung | Erwarteter Nachweis |
| --- | --- | --- |
| A1 | Aktuelle Einstellung 4G dokumentieren. Gerät nach einem regulären Start stabilisieren. | Build, aktive Swapflächen, disksize, mm_stat, backing_dev, bd_stat, SwapTotal und Zähler erfassen. |
| B | Nur wenn angeboten, auf 2G stellen. Den vom Hersteller verlangten Neustart ausführen. | Nach identischer Wartezeit dieselben Felder neu messen. Shizuku bei Bedarf neu starten. |
| A2 | Den zuvor protokollierten ursprünglichen Wert wiederherstellen. Erneut nach Vorgabe starten. | Bestätigen, ob sich Konfiguration und belegte Wirkung reproduzierbar zurückbewegen. |
| Kontrolle | Pro Zustand drei Messungen im Abstand von 30 Sekunden, danach dieselbe normale Nutzung. | Zeitfenster, Quelle und fehlende Werte dokumentieren. Zählerdifferenzen nur innerhalb eines Boots. |

#### Ergebnisse auslegen

- Ändern sich `SwapTotal` und die zugehörige Größe unter `/proc/swaps` übereinstimmend, ist eine wirksame Kapazitätsänderung belegt. `disksize` hilft bei der Zuordnung zu zRAM.

- Bleibt die aktive Größe gleich, aber ein belegter Hintergrundbereich erhält eine andere Größe, spricht das für eine Änderung der Writeback-Reserve. Aktive Schreibvorgänge erfordern zusätzlich eine positive Differenz der passenden Schreibzähler.

- Ändert sich nur `*_size`, ist ausschließlich die Konfigurationsänderung bestätigt. Gleichbleibende Zähler in einem ruhigen Intervall beweisen kein deaktiviertes Writeback.

- Sind `backing_dev` oder `bd_stat` unlesbar, bleibt die Frage offen. Ein unlesbarer Pfad darf nicht als Beleg für eine funktionslose Lenovo-Option dienen.

> **Hinweis**  
> Wenn die Ausgangseinstellung nicht sicher wiederherstellbar ist, beim reinen Lesen bleiben. Die vorhandenen Berichte A und B haben beide 4G. Sie sind kein Vergleich von 2G mit 4G.

<a id="teil-5"></a>

## 05 · Speicherlabor

### Wann zusätzlicher Swap in Frage kommt

> Das Labor ist ein Entwurf für einen späteren, ausdrücklich autorisierten Systemversuch. Ohne geeigneten Systemzugang endet der Ablauf nach der Diagnose. Der aktuelle Stand enthält keinen Dienst, der Swap verändert.

#### Reihenfolge der technischen Optionen

1. Einen dokumentierten Lenovo-Dienst bevorzugen, falls er eine Größenwahl für normale Apps oder die ADB-Shell anbietet. Exakter Methodenname, zulässige Aufrufer, unterstützte Werte, Neustartverhalten und Rücknahme müssen zum konkreten Build passen. Ein solcher Vertrag ist bislang offen.

2. Wenn eine autorisierte Systemumgebung für dieses Modell existiert, eine separate interne Testfläche betrachten. Das bestehende `zram0` bleibt unverändert. Damit kann die Gesamtgröße unabhängig vom Lenovo-Menü steigen.

3. Erst danach eine eigenständige, vom Hersteller nicht verwaltete zRAM-Instanz untersuchen. Ohne eindeutig getrennten Eigentümer oder nachgewiesene Unterstützung scheidet diese Variante aus.

4. microSD zuletzt als eigenes Speicherexperiment behandeln. Sollte das Medium keine technisch gesicherte Einbindung zulassen, bleibt der Versuch gesperrt.

#### Welche Teile dafür nötig wären

| Datei im künftigen `lab/` | Verantwortung |
| --- | --- |
| `src/identity.cpp` | Build, Geräteprofil, Bootbindung, reale und effektive Identität, SELinux-Kontext, CapEff und erlaubte Aufrufe prüfen. |
| `src/inventory.cpp` | Alle aktiven Swapflächen, Prioritäten, Seitengröße, Gerätezuordnung, Dateisystem und freien Platz erfassen. |
| `src/target.cpp` | Nur die für den Lauf neu angelegte, eigene interne Datei oder ein vorab isoliertes Laborziel verwalten. Keine frei eingegebenen Pfade. |
| `src/transaction.cpp` | Genau eine Operation pro Journalnummer, Sperre und Phasenwechsel. Keine automatische Wiederholung. |
| `src/readback.cpp` | Ergebnis aus Kernelansicht prüfen und Widersprüche melden. |
| `src/recovery.cpp` | Abbruch, Prozessverlust, Neustart und kontrollierte Deaktivierung behandeln. |

`lab` bleibt außerhalb des App-Builds. Der erste Systemversuch soll als lokal bedientes, beaufsichtigtes Werkzeug erfolgen. Erst nach bestandener Rücknahmeprüfung wäre eine separate App-Anbindung sinnvoll. Ein normaler Shizuku-Binder darf diesen Helfer nicht steuern.

### Vorprüfung für ein internes Ziel

#### Vertrauensgrenze und Speicherplatz

Die folgenden Zahlen sind vorgeschlagene Startwerte für den Versuch. Sie stellen weder eine Lenovo-Freigabe noch ein allgemeines Linux-Limit dar. Der erste Versuch verwendet genau eine zusätzliche nominelle 2-GiB-Fläche. Erst nach Rückbau und Vergleich eine andere Größe planen.

| Abbruchbedingung | Prüfung und Umsetzung |
| --- | --- |
| Unbekannter Systemzugang | `CAP_SYS_ADMIN` im tatsächlichen Prozess prüfen. Bei unklarer SELinux-Freigabe, fehlender Dateiberechtigung, gesperrtem Systemaufruf oder unbekannter Systemintegration abbrechen. |
| Ungeeignetes Dateisystem | `/proc/self/mountinfo` und `statfs` auflösen. Dateisystem, Verschlüsselung, Quoten und Swapdatei-Unterstützung am tatsächlichen Ziel verifizieren. UFS beschreibt Hardware und garantiert keinen Dateivertrag. |
| Zu wenig Platz | Verfügbar = `f_bavail × f_frsize` aus `statvfs` mit Überlaufprüfung. Nach vollständiger Reservierung mindestens den größeren Wert aus 8 GiB und 15 % der Zielkapazität frei halten. Nach dem Anlegen erneut messen. |
| Unklares Ziel | Festes, privates Verzeichnis des autorisierten Helfers. Ein Pfad unter `/sdcard`, ein Dokument-URI, ein normaler App-Cache oder eine frei wählbare Partition wird verworfen. |
| Erkennbarer Speicherdruck | Bei aktivem `lowMemory`, kritischen PSI-Ereignissen oder gerade laufender speicherintensiver Nutzung verschieben. Auch die Rücknahme muss Reserve haben. |
| Ungeklärter Datenschutz | Ausgelagerte Seiten können private App-Inhalte tragen. Einen passenden Schutz im tatsächlichen Swap-I/O-Pfad nachweisen. Die bloße Existenz von Android-Dateiverschlüsselung genügt dafür nicht. [Q19] |

#### Erstellung nur im geeigneten Systemlabor

Eine eigene reguläre Datei exklusiv und ohne Symlink-Folgen anlegen. Elternverzeichnis nur für den Dienst beschreibbar halten. Geräte-ID, Inode, Dateityp, Besitzer, Modus 0600 und genau einen Hardlink erfassen. Vor jedem Lebenszyklusschritt abgleichen. Nur im Eigentümerverzeichnis über vertrauenswürdige Dateideskriptoren arbeiten.

Die Datei vollständig und ohne Löcher bereitstellen. Sparse-, Copy-on-Write- oder ungeeignete komprimierte Dateien zurückweisen. `fallocate` allein ist kein Beweis. Keine Garantie für F2FS, ext4 oder fscrypt ohne entsprechende Geräteprüfung. [Q20]

### Aktivieren und unabhängig zurücklesen

#### Ablauf in lab/src/transaction.cpp

Der folgende Pseudocode spezifiziert den Ablauf. Die Platzhalter stehen für noch zu implementierende und real zu testende Funktionen. Es gibt keinen universellen Pfad und kein universell passendes `mkswap`-Programm auf Android.

~~~text
01  acquire_exclusive_lock()
02  reconcile_journal_with_kernel_or_stop()
03  before = read_all_swap_areas_and_meminfo_twice()
04  require_known_build_allowed_identity_and_idle_device()
05  require_fixed_plan_and_one_time_operator_confirmation()
06  persist_and_sync(INTENT, before, plan_id, boot_binding)
07  target = create_exclusive_fully_allocated_owned_file()
08  verify_owner_type_inode_fs_capacity_and_protection(target)
09  persist_and_sync(PREPARED, target.identity)
10  initialize_swap_header_with_verified_tool(target)
11  verify_header_page_size_and_identity_again(target)
12  persist_and_sync(ACTIVATING, target.identity)
13  result = swapon_once(target, verified_lower_priority)
14  after = read_kernel_independently_twice()
15  classify(result, before, after, target)
16  persist_and_sync(VERIFIED_ACTIVE_OR_RECOVERY_REQUIRED)
17  release_lock()
~~~

#### Was die Zeilen garantieren müssen

- 01–06 sichern einen einzigen Schreiber. Gerade nach Absturz zuerst den wirklichen Kernelzustand ermitteln. Eine Freigabe ist an Build, Boot, Ziel, Größe und Operation gebunden.

- 07–11 dürfen nur eine neu angelegte eigene Datei initialisieren. Vorhandene Geräte oder Datenpartitionen werden niemals formatiert. Das geprüfte Hilfsprogramm über einen festen absoluten Pfad und feste Argumente starten. Keinen Shell-String zusammensetzen.

- 12–15 geben eine niedrigere Priorität als dem bestehenden zRAM. Wenn die reale Prioritätsordnung nicht sicher herstellbar ist, abbrechen. Negative Kernelprioritäten lassen sich nicht beliebig als explizite Benutzerpriorität setzen. Die tatsächliche Reihenfolge nachlesen. [Q3]

- 16–17 führen selbst im Fehlerfall zur Freigabe der Sperre. Eine unklare Wirkung bleibt im Journal stehen. Keine Aktivierung nach Timeout wiederholen.

> **Hinweis**  
> Ein erfolgreich zurückgekehrter Systemaufruf ist erst der erste Beleg. Für die Abnahme müssen die neue Fläche, die Delta-Größe und die unveränderten bestehenden Flächen unabhängig bestätigt werden.

### Beweiskette und Rücknahme

#### Abnahme in lab/src/readback.cpp

1. Vor dem Versuch zweimal Größe und Priorität aller Flächen aufnehmen. Veränderungen der Belegung sind zulässig. Änderungen der Flächenliste erfordern eine neue Ausgangsmessung.

2. Nach dem Versuch genau eine neue, zur gespeicherten Zielidentität passende Zeile in `/proc/swaps` verlangen. Bestehende Geräte müssen dieselbe Größe und Priorität behalten. Keine alleinige Zuordnung über einen wiederverwendbaren Gerätenamen.

3. `Delta = SwapTotal_nachher − SwapTotal_vorher` in KiB bilden. Delta muss der vom Kernel gemeldeten Größe der neuen Fläche entsprechen. Bei Inkonsistenz erneut lesen, Fehler danach offenlassen. Nicht blind die Dateilänge vorgeben, weil Headerseiten abgehen können.

4. Für das Kapazitätsziel zusätzlich mehr als 4.194.304 KiB verlangen. Erst wenn die Belegung der neuen Fläche größer als 0 ist, wurde ihre tatsächliche Benutzung beobachtet. Ein schnellerer App-Wechsel braucht einen weiteren Test.

#### Rücknahme in lab/src/recovery.cpp

| Beobachtung | Zulässige Aktion |
| --- | --- |
| Eigene Fläche aktiv, ausreichende Reserve | Neue Aktionen sperren. Niedrige Last und konservative Rückholreserve prüfen. Nur die eigene Fläche mit `swapoff` deaktivieren. Danach zweimal Abwesenheit und Rückkehr zur Ausgangskapazität prüfen. |
| Wenig freier RAM oder `ENOMEM` | Keine Datei löschen. Testlast regulär beenden. Reserve erneut bewerten. Der Helfer bleibt im Zustand „Rücknahme offen“. |
| Systemaufruf lief in Timeout | Laufende Operation als unbestimmt behandeln. Status der Kernelansicht prüfen, bevor eine weitere Aktion zugelassen wird. Keine parallele Deaktivierung. |
| Journal zeigt Aktivierung, Ziel fehlt | Bootbindung und Inventar vergleichen. Keine fremde Datei entfernen. Bei fehlender eindeutiger Zuordnung manuelle Prüfung. |
| Deaktivierung bestätigt | Inode und Besitz erneut überprüfen, eigene inaktive Datei entfernen, Verzeichnis synchronisieren. Journal mit erfolgreichem Rücklesen abschließen. |

Ein pragmatischer Anfangswert für die Reserve ist der belegte Teil der Zielfläche plus mindestens 512 MiB zusätzlicher verfügbarer RAM. Das ist keine Garantie, da der Wert während der Rücknahme sinken kann. Bei Unsicherheit zuerst Last senken und keine weiteren Profile starten.

### Neustart, Unterbrechung und Profilwechsel

#### Dauerhaftes Journal

`lab/src/journal.cpp` hält pro Vorgang eine eindeutige monotone Nummer, Schemaversion, Build, Bootbindung, Zielidentität, Kapazität, Rangfolge, Phase und letzten Fehlercode fest. Journal und Ziel sind getrennt. Temporäre Datei im selben Verzeichnis anlegen, vollständig schreiben, synchronisieren, atomar ersetzen und das Verzeichnis synchronisieren.

| Phase beim Abbruch | Realzustand prüfen | Fortsetzung |
| --- | --- | --- |
| `INTENT` | Neue Datei vorhanden oder nicht | Nur eindeutig eigene Reste untersuchen. Ohne Nachweis keine Löschung. |
| `PREPARED` | Header und Zielidentität kontrollieren | Ohne neue Freigabe nie aktivieren. Sicher inaktives eigenes Ziel kontrolliert entfernen. |
| `ACTIVATING` | Kernel listet die Zielidentität bereits | Bei vorhandenem Ziel in Prüfung gehen. Kein zweiter `swapon`. |
| `VERIFIED_ACTIVE` | Bestand, Größen und Priorität erneut lesen | Nach App-Absturz aktuellen Status rekonstruieren. Keine blinde Wiederherstellung. |
| `DEACTIVATING` | Zielfläche noch aktiv oder unklar | Weder löschen noch erneut starten. Ausstehende Rücknahme sichtbar machen. |
| `INACTIVE_VERIFIED` | Fläche fehlt, eigenes Artefakt stimmt | Eigene Reste bereinigen oder bei Unsicherheit stehen lassen. |
| `RECOVERY_REQUIRED` | Unvollständige oder widersprüchliche Belege | Schreibfunktionen blockieren. Betreuer erhält eine genaue Liste offener Befunde. |

#### Was nach Neustart geschehen darf

Der erste Versuch erhält keinen Autostart, keine Bootskripte und keine automatischen Einträge in Systemtabellen. Ein Neustart wird nicht als erfolgreicher Rückbau verbucht. Erst prüfen, was der Hersteller erneut eingerichtet hat und welche eigenen Reste auf dem Datenträger verblieben sind.

Für eine spätere persistente Version wären ein separater Auftrag, ein nachgewiesener Wiederanlauf nach fehlgeschlagenem Boot, Tests bei OTA und eine unabhängig erreichbare Rücknahmemöglichkeit erforderlich. Das Löschen der Bedien-App darf niemals die einzige Steuerung einer aktiven Fläche beseitigen.

### Größeres zRAM oder microSD

#### Eigenes zRAM als getrennte Variante

`lab/src/zram_target.cpp` darf ausschließlich ein zweifelsfrei neu zugewiesenes, nicht vom Hersteller verwaltetes Gerät verwenden. Die Linux-Schnittstelle `hot_add` kann schon beim Lesen ein Gerät anlegen. Deshalb fehlt sie bewusst in sämtlichen Diagnosewerkzeugen. [Q7]

Vor einer Initialisierung den verfügbaren Kompressor, eine geeignete reale RAM-Obergrenze und die logische Größe festlegen. Falls Writeback vorgesehen und in genau diesem Modul unterstützt ist, seine Hintergrundfläche vor `disksize` konfigurieren. Ein bestehendes `zram0` weder zurücksetzen noch im Betrieb umformatieren. Rücknahme nur nach bestätigter Deaktivierung des eigenen Geräts.

Eine sehr hohe logische zRAM-Kapazität verbraucht Verwaltungsdaten und kann bei schlecht komprimierbarem Inhalt zusätzlichen RAM-Druck verursachen. Die Linux-5.15-Dokumentation betrachtet deutlich mehr als das Doppelte des RAM bei angenommener 2:1-Kompression als wenig sinnvoll. Das ist eine Heuristik und keine feste Kernelgrenze.

#### microSD als separates Experiment

| Frage | Bedingung |
| --- | --- |
| Kann die Karte 1 TB groß sein? | Lenovo spezifiziert bei dieser Modellreihe bis zu 2 TB über exFAT. Das ist eine Kapazitätsangabe für Dateien. Eine Eignung als Swap ist damit nicht bestätigt. [Q9] |
| Lässt sich ein Dokument auswählen? | Ein Android-Dateidialog liefert einen URI. Dieser ersetzt keine zugelassene Swapdatei und kein exklusiv gebundenes Blockgerät. |
| Wie würde man anfangen? | Nur auf einem dafür eingerichteten, isolierten Testmedium mit belegter Zuordnung, verifiziertem Schutz und geregelter Entnahme. Niemals die aktuell genutzte Kartenpartition umformatieren. |
| Wann wäre Schluss? | Bei nicht kontrollierbarer Entnahme, Fehlern, nicht belegter Identität, unsicherer Verschlüsselung oder fehlendem Rückweg. Niemals eine aktive Karte zum Test herausziehen. |

> 60 GB entsprächen rund 55,88 GiB. Ein 60-GiB-Profil wäre größer. Weder Kapazität noch Transferrate belegen genügende Leistung bei zufälligen kleinen Zugriffen. Erst den internen Versuch auswerten, dann über eine Karte entscheiden.

<a id="teil-6"></a>

## 06 · Qualität und Abnahme

### Der praktische Test mit App-Wechseln

#### Was die Berichte zeigen

Im Haupttext B stehen in den Zeilen 27.313, 27.997 und 1.480.486 drei Beendigungen durch `lmkd` mit dem Grund „device is not responding“. Die ersten beiden finden sich auch in A. Sie werden bei gemeinsamer Auswertung nur einmal gezählt. Die zugehörigen Zeitstempel sind 15:02:59.715, 15:03:00.798 und 15:04:40.274.

`lmkd` kann auf Speicherstau und Verzögerung reagieren. Die freien 50 bis 53 Prozent stammen aus zwei anderen Momentaufnahmen. Sie belegen weder den freien Swap im Augenblick einer Beendigung noch deren Ursache für eine bestimmte App. Der Bugreport selbst kann den Ablauf beeinflussen. [Q11, Q21]

#### Standardisierter Ablauf für das Lenovo

| Abschnitt | Bedienung | Erfassung |
| --- | --- | --- |
| Vorher | Gleicher Build, gleiche App-Versionen, Helligkeit, Energieeinstellung und Netzbedingungen. Nach dem Start fünf Minuten warten. | Build, Ladestatus, thermischer Zustand und Messquelle |
| Start | Eine lokale Textseite mit definierter Scrollposition öffnen. Zusätzlich ein reproduzierbares Spielmenü und eine dritte, unkritische App verwenden. | Jeweils sichtbaren Zustand und Reaktionsfähigkeit notieren |
| Wechsel | Seite → Spiel → dritte App → Seite. Jeweils 20 Sekunden aktiv bleiben. Zehn vollständige Zyklen pro Block. | Zeit bis zur Bedienbarkeit, Zustand erhalten, neu geladen oder unklar |
| Weitere Läufe | Mindestens drei Blöcke je Zustand. Für zwei Einstellungen ausgewogene Reihenfolge A–B, B–A, A–B. Bei Neustart Wartezeit wiederholen. | Mindestens 30 Rückkehrproben je Einstellung |
| Nachher | Ausgangsprofil wiederherstellen, Kontrollmessung und erneuter normaler App-Wechsel. | Keine neue Fläche oder unerwartete Änderung übrig |

Ein neu aufgebautes Fenster oder verworfener Browsertab zählt zunächst als sichtbarer Zustandsverlust. Eine Prozessbeendigung separat über geeignete Ereignisse nachweisen. `ApplicationExitInfo` ist für die eigene App hilfreich. Das Auslesen aller fremden Prozesse ist keine zugesicherte Funktion des Managers. [Q21]

### Erfolg definieren, bevor getestet wird

#### Messwerte mit fester Bedeutung

| Kennzahl | Berechnung |
| --- | --- |
| Rückkehrzeit | Zeit von der bestätigten Rückkehraktion bis zur ersten erfolgreich verarbeiteten Eingabe. Über denselben Beobachter messen. Zeitauflösung und abgebrochene Durchläufe dokumentieren. |
| p50 und p95 | Gültige Zeiten aufsteigend sortieren, Rang `ceil(p × n)` ab 1 nehmen. Bei n = 30 ist p95 der 29. Wert. Fehlende Zeiten nicht als 0 einsetzen. |
| Zustandsverluste | Verlorene Zustände pro gültigem Wechsel. Unklare Fälle und Prozessbeendigungen separat zählen. Dieselbe Beendigung aus überlappenden Logs nur einmal zählen. |
| Stau durch Speicherdruck | Innerhalb eines kontinuierlichen Messfensters `100 × Delta(full.total in µs) / Dauer in µs`. `some` separat. Bei Zählerreset, fehlender Quelle oder Zeitlücke unbestimmt. |
| Zusatzfläche genutzt | Belegung der neuen Fläche im selben Lauf mindestens einmal größer null. Das bedeutet noch keine Verbesserung der Rückkehrzeit. |
| Writeback | Bei bestätigtem Standardformat `Delta(bd_writes) × 4096` Byte. Aussage nur über die gemessene zRAM-Instanz, nicht über alle physischen Flash-Schreibvorgänge. |

#### Vorgeschlagene Entscheidung für den ersten Feldversuch

Vor dem Versuch festhalten, ob das Ziel weniger Zustandsverluste oder eine schnellere Rückkehr ist. Für das erste Ziel mindestens 20 % relativ weniger beobachtete Verluste über alle gültigen Durchläufe und eine Verbesserung in mindestens zwei von drei Blockpaaren verlangen. Wenn A keine Verluste hat, ist eine Reduktion nicht messbar. Bei sehr wenigen Ereignissen weitere Blöcke aufnehmen.

Als zusätzliche Grenze p95 höchstens 10 % schlechter, keine neu beobachteten Abstürze, I/O-Fehler, ANRs oder Rücknahmefehler. Bei einem kritischen Fehler den Versuch stoppen. Sind Messfenster unvollständig, Bedingungen verschieden oder weniger als 30 vergleichbare Rückkehren vorhanden, ist die Entscheidung offen.

> Diese vorgeschlagenen Schwellen dienen der Entscheidung im Versuch. Sie belegen für sich weder einen Vorteil noch statistische Signifikanz. Kapazität, Nutzung und Alltagsnutzen erhalten jeweils ein eigenes Ergebnis.

### Regressionstests für Parser und Betrieb

`tests/test_probe.py` und `tests/CoreCheck.java` prüfen isolierte Logik. Die Fallgruppen unten sind der Pflichtumfang für die spätere App. Bereits ausgeführte Prüfungen sind auf der Seite „Stand des Prüfpakets“ gesondert ausgewiesen.

| ID | Eingabe oder Aktion | Erwartung |
| --- | --- | --- |
| C01 | Beide Originalarchive separat lesen | 3.880.664 KiB RAM, 2.872.992 KiB Swap, unterschiedliche Belegung. |
| C02 | Fehlender, doppelter oder negativer Wert, falsche Einheit | `INVALID` ohne Ersatzwert, kein ungeprüfter Vergleich. |
| C03 | 0 Swap, genau 4 GiB, größer 4 GiB, 60 GiB und Überlauf | Keine Division durch 0. Schwelle strikt größer. 64-Bit-Rechnung. Überlauf muss scheitern. |
| C04 | CapEff fehlt, ist null, Bit 21 gesetzt oder nur oberstes Bit gesetzt | `UNKNOWN`, `ABSENT` oder `BIT_PRESENT_ONLY` wie definiert. Nie Autorisierung. |
| C05 | Keine, eine, mehrere oder doppelte Swapzeilen | Größe und Belegung pro Fläche prüfen. Widersprüche ablehnen. Keine Pfade im Export. |
| C06 | Zusätzliche Felder in mm_stat, fehlendes bd_stat, anderes Herstellerformat | Rohwerte kennzeichnen. Keine Byteumrechnung ohne bestätigte Bedeutung. |
| C07 | PSI fällt zurück, Zeitbasis wechselt, Bootwechsel, Datenlücke | Keine negative Differenz berechnen. Neue Fenster beginnen. |
| C08 | Anderes Modell, neues OTA, abweichender SDK-Wert oder inkompatibles Schema | Nur lokale Diagnose, keine alte Freigabe übernehmen. |
| C09 | JSON fehlerhaft, fremde Schlüssel, riesige Daten, abgeschnittene Datei | Keine Aktion. Letzte gültige Sitzung bleibt separat erhalten. |
| C10 | A und B vertauschen, Bericht duplizieren, ZIP-Mitglied mehrfach vorhanden | Reproduktion verweigern. Keine doppelte Beweiszählung. |
| C11 | Identische Daten ein zweites Mal verarbeiten | Dasselbe fachliche Ergebnis, keine erneute Wirkung. |
| C12 | Deutsches Dezimalkomma, andere Sprache, große Schrift | Nur die Anzeige lokalisieren. Maschinenformat und Vergleich bleiben identisch. |

Beispieldaten in Unit-Tests liegen außerhalb der produktiven Messung. Jede Behauptung über Shizuku, Android oder eine tatsächliche Wirkung benötigt zusätzlich die passende Laufzeitprüfung.

### Android und Shizuku im Test

#### Testabhängigkeiten in app/build.gradle.kts ergänzen

~~~kotlin
android.defaultConfig.testInstrumentationRunner =
    "androidx.test.runner.AndroidJUnitRunner"
dependencies {
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
~~~

Unter `app/src/androidTest/java/org/ouroboroscollective/ozm/` je Testklasse einen eigenen Testfall pro Zeile der folgenden Matrix anlegen. `ActivityScenario.recreate()` prüft die Neuerzeugung. Ein tatsächlicher Prozessverlust braucht einen separaten externen Ablauf. [Q22]

| ID | Prüfung | Soll |
| --- | --- | --- |
| A01 | App ohne installierten Manager starten | Lokale Ansicht bedienbar, kein Startabsturz. |
| A02 | Berechtigung verweigern, dauerhaft verweigern, später zulassen | Keine Dialogschleife. Neue Aktion ausdrücklich ausgelöst. |
| A03 | Laufender ADB-Modus, UID 2000 | Erlaubte Werte zeigen. Sperren je Datei als eigenständige Befunde behandeln. |
| A04 | Shizuku während der Anfrage stoppen | Keine alte Antwort wird aktuell. Ein manueller Neuaufbau genügt. |
| A05 | UID 0, abweichende UID, falscher Binder-Aufrufer | Normale Bindung beziehungsweise Messung blockiert. |
| A06 | Orientierung 20-mal wechseln, Fenster teilen, Text verdoppeln | Keine abgeschnittenen Einheiten, doppelten Listener oder parallel laufenden Messschleifen. |
| A07 | Gerät neu starten, WLAN wechseln, Berechtigung entziehen | Lokaler Neustart. Keine automatische Privilegienannahme. |
| A08 | Export abbrechen, Speicher voll, Anbieter verweigert erneutes Lesen | Keine Erfolgsmeldung für fehlgeschlagene Speicherung, Readback separat. |
| A09 | 30 Minuten im Vordergrund, danach 10 Minuten im Hintergrund | Puffer begrenzt, im Hintergrund keine Polling-Schleife oder dauerhafte Sperre. |
| A10 | R8-Release und tatsächliche Signatur prüfen | Dienst lässt sich laden. Keine versehentlich exportierte Befehls- oder Schreibkomponente. |

### Ausfälle im Speicherlabor

Diese Prüfungen erfolgen erst nach Freigabe und auf einer dafür eingerichteten, isolierten Testumgebung. Die Ausnahmefälle dürfen nicht durch Entfernen der aktiven Speicherkarte oder absichtliches Erschöpfen des Hauptgeräts hergestellt werden.

| ID | Bedingung | Vorgeschriebene Reaktion |
| --- | --- | --- |
| L01 | Fehlende Fähigkeit, SELinux-Ablehnung oder unbekannte Gerätebindung | Kein neuer Speicherbereich. Ursache so genau wie belegt anzeigen. |
| L02 | Bereits existierender Pfad, Symlink, mehrere Hardlinks oder fremder Besitzer | Keine Initialisierung, keine Löschung. |
| L03 | Ungeeignetes Dateisystem, Quotenfehler, Platzverlust während der Reservierung | Kein swapon. Nur zweifelsfrei eigene inaktive Reste bereinigen. |
| L04 | Bestehende Fläche hat unerwartete Priorität oder Größe | Versuch abbrechen. Herstellerzustand unangetastet lassen. |
| L05 | Doppeltippen, konkurrierende Prozesse und wiederholte dieselbe Vorgangsnummer | Genau ein autorisierter Versuch. Weitere Anfragen zeigen den Journalstand. |
| L06 | Prozessende vor und nach jedem Journalübergang | Beim neuen Start zuerst Kernelzustand prüfen. Keine doppelte Aktivierung. |
| L07 | Aktivierungsaufruf meldet Erfolg, Readback fehlt oder zeigt falsche Größe | Keine Freigabe. Status „Wirkung ungeklärt“ und Rücknahmeprüfung. |
| L08 | `swapoff` meldet zu wenig Arbeitsspeicher | Fläche behalten. Keine Dateilöschung. Auf beaufsichtigte Rücknahme warten. |
| L09 | Gerät startet neu, Build ändert sich, Medium fehlt oder wird anders benannt | Keine automatische Neuaktivierung. Identität und Ausgangszustand erneut erfassen. |
| L10 | Mehr gemeldeter Swap, aber schlechtere Reaktionszeit oder I/O-Fehler | Kapazität gesondert protokollieren. Kein Nutzennachweis. Zurück zum Ausgangszustand. |
| L11 | Dienst deinstalliert, während ein Laborziel aktiv wäre | Unabhängige Rücknahmemöglichkeit muss vorher existieren. Sonst keine Aktivierung. |

#### Grenzen der Testumgebung

Ein Linux-Labor kann Journal, Fehlercodes und konkurrierende Schreibvorgänge prüfen. Ein Emulator kann einen Android-Lebenszyklus prüfen. Nur die geprüfte Lenovo-Firmware kann den Herstellerpfad, reale SELinux-Regeln, Kartencontroller und tatsächlichen Nutzen auf dem TB336FU belegen.

### Build, Abnahme und Übergabe

#### Vier getrennte Nachweise

| Arbeitsschritt | Durchführung | Dauerhafter Beleg |
| --- | --- | --- |
| 01 • Host | `.github/workflows/host.yml` führt Python-Tests, Java-Kern und Negativfälle auf einem frischen Checkout aus. | Commit, JDK, Python, Exitcodes und echte Fallzahlen |
| 02 • Android | `.github/workflows/android.yml` führt Gradle-Build, Lint, Unit-Tests und Instrumentierung auf API 36 aus. | APK-Hash, Manifest, Test-XML und Emulatorprofil |
| 03 • Lenovo | `docs/runbooks/tb336fu.md` beschreibt den betreuten Test mit deaktiviertem und aktivem Shizuku. | Build, App-Revision, fehlende Rechte, bereinigte Messungen und Rückkehrtests |
| 04 • Labor | `docs/runbooks/recovery.md` beschreibt Freigabe und Rücknahme einer eigenen Testfläche. | Vorher, Nachher, Belegung, Rückbau, Neustart und Fehlerfall |

#### Technische Regeln für die Pipeline

- Testaufgaben ohne Testfälle, `NO-SOURCE` und übersprungene Gerätegruppen separat melden. Für jede verpflichtende Gruppe eine Mindestfallzahl größer 0 prüfen. Keine erfundenen Test- oder Hardwareergebnisse in CI.

- `./gradlew :app:connectedDebugAndroidTest` nur gegen das bewusst ausgewählte Testziel ausführen. Für mehrere verbundene Geräte eine isolierte Umgebung mit genau einem Ziel verwenden. Hardware-Tests nie auf unbekannten öffentlichen Runnern starten.

- Gradle-Wrapper, Dependency-Verifikation und vollständige Action-Revisionen prüfen. Keine Release-Schlüssel im Repository oder im allgemeinen CI-Lauf. Jede APK mit SHA-256 und Zertifikatsfingerabdruck identifizieren.

- Rohberichte niemals als öffentliche CI-Artefakte ablegen. Eintragskennung, Code-Revision, Build, Tests, Grenzen und Hash der bereinigten Belege im privaten Logbuch festhalten. Nach dem Schreiben die Remote-Version wieder einlesen.

- Geänderte Firmware oder ein aktualisierter Shizuku-Server entwertet den zugehörigen Kompatibilitätsnachweis. Hosttests bleiben gültige Aussagen über genau ihren Code-Stand.

#### Was bei einer Störung zurückgegeben wird

Fehlerstatus, letzte bestätigte Phase, verbleibende Messmöglichkeiten und nächster konkreter Prüfschritt. „Nicht geprüft“ bleibt ein eigener Zustand. Die Diagnose darf veröffentlicht werden, wenn ihr eigener Umfang abgenommen und eine Veröffentlichung gesondert freigegeben wurde. Das gibt den Speicherhelfer nicht frei.

<a id="teil-7"></a>

## 07 · Übergabe

### Stand des Prüfpakets

> Stand 1.0 • Der Offline-Prüfer und der reine Java-Kern laufen in der Entwicklungsumgebung. Die Android-App, die Binder-Verbindung und sämtliche Änderungen an Swap sind Entwürfe beziehungsweise noch offene Geräteprüfungen.

| Prüfung | Ergebnis | Beweisgrenze |
| --- | --- | --- |
| `tests/test_probe.py` | 15 Python-Tests bestanden | Parser, Fehlerstatus, Filterung, Eingabeprüfung und begrenzte Befehlsliste |
| `tests/CoreCheck.java` ohne ZIP | 21 Java-Prüfungen bestanden | Rechenregeln, Vergleich, fehlerhafte Felder und Rechtebit |
| Java mit Originalen A und B | 27 Prüfungen bestanden, davon 21 wie zuvor und 6 mit Berichten | RAM, Kapazität und Schwelle aus beiden archivierten meminfo-Dateien |
| `tests/replay.py` | Beide Quellhashes und Inhalte bestätigt | Zwei echte Archive. 3 verschiedene Ereigniszeitpunkte. Umgekehrte Reihenfolge gezielt abgelehnt. |
| `tools/tablet-read.sh` | Syntax mit `sh -n` geprüft | Kein Lauf in der Android-Shell. `rish` und USB-ADB noch offen. |
| App, CI, Lenovo und Labor | Nicht ausgeführt | Kein Android-SDK und kein angeschlossenes Lenovo im Prüfsystem. Kein aktiver Swapversuch. |

#### Reproduktion mit einem vollständigen JDK 17

~~~sh
python3 -B -m unittest discover -s tests -v
python3 -B tests/replay.py "A.zip" "B.zip"
mkdir -p out
javac --release 17 -d out \
  core/src/main/java/org/ouroboroscollective/ozm/core/MemoryFacts.java \
  tests/CoreCheck.java
java -cp out CoreCheck
java -cp out CoreCheck "A.zip" "B.zip"
sh -n tools/tablet-read.sh
~~~

Die Platzhalter A.zip und B.zip sind durch die eigenen Originalpfade zu ersetzen. Die Originale sind nicht im Paket. Lokaler Lauf mit Python 3.12.16 und OpenJDK 21.0.13.1 über den integrierten Java-Compiler mit `-source 17 -target 17`. Das installierte Laufzeitsystem hat kein `ct.sym` für `--release 17`. Der Compiler meldete die fehlende Systemmodulbindung. Eine echte JDK-17- und Android-Kompilierung bleibt als eigener Test bestehen.

### Fehlersuche im laufenden Betrieb

| Sichtbares Problem | Zuerst prüfen | Nächster Schritt |
| --- | --- | --- |
| Shizuku findet keine Kopplung | Netzwerk, Entwickleroptionen und Benachrichtigung, sichtbare Kopplungsansicht | Systemdialog erneut öffnen. Keine Codes exportieren. Bei Bedarf USB-ADB verwenden. |
| Terminal meldet DEX-Fehler | Datei im privaten Terminalverzeichnis, Leserlaubnis und fehlendes Schreibbit | Frisch aus der installierten Shizuku-Version exportieren. Die App-ID des Terminals prüfen. |
| `uid=0` oder andere UID | Startmethode und Prozess | Test beenden. Für diese Prüfung ADB-Start mit UID 2000 verwenden. |
| `unauthorized`, `offline` | Status unter `adb devices -l`, richtiger Port und lokale Autorisierung | Verbindung neu bestätigen. Keine Berechtigungen erzwingen. |
| Nur RAM sichtbar | Ist der App-Modus aktiv oder der Binder abgerissen? | Quelle öffnen. Nur einmal neu verbinden. Eine Dateisperre als solche protokollieren. |
| `4G` bleibt, Swap ist kleiner | Konfiguration, aktive Flächen und Hintergrundgerät getrennt lesen | Den beschriebenen A–B–A-Vergleich verwenden. Keine Größe aus der Anzeige ableiten. |
| `bd_stat` fehlt oder bleibt 0 | Knoten sichtbar, Herstellerformat bekannt, gleiches Bootfenster? | Fehlend und gemessen 0 getrennt behandeln. Keine Behauptung über ungemessene Zeit. |
| Apps starten trotzdem neu | Rückkehrzeit, Ereignisgrund und Speicherstau im selben Fenster | Prozessverlust, Tab-Neuladen, Aktivitätsneustart und echten Crash voneinander trennen. |
| APK-Update abgewiesen | Paketkennung, Zertifikat, Versionscode und Gerätestand | Passend signierte Ausgabe herstellen. Keine automatisierte Deinstallation. |
| Aktive Laborfläche unklar | Journal und Kernelinventar erneut auslesen | Nichts löschen und keine neue Aktivierung. Rücknahme betreut klären. |

#### Minimaler Fehlerbericht

Die Feldnamen `schema`, `source`, `model`, `sdk`, `build`, `appRevision`, `phase`, `fieldStatus` und `observedEffect` genügen für die erste Meldung. Ergänzend nur die benötigten Speicherwerte, den relativen Ablauf und die erwartete Wirkung aufnehmen. Keine vollständigen Android-Bugreports für eine öffentliche Meldung verwenden.

### Arbeitsauftrag für die Implementierung

Dieser Ablauf ist für einen Entwickler oder ein nachfolgendes Sprachmodell bestimmt. Alle Pakete, Modulnamen und Grenzwerte in diesem Entwurf sind Entscheidungen für das Projekt. Sie können vor dem ersten Build geändert werden, sofern der neue Stand mit seinen Nachweisen dokumentiert wird.

| Schritt | Änderung | Erst weiter, wenn |
| --- | --- | --- |
| P0 | Prüfpaket kontrollieren, beide Originale lokal auswerten, Shellmessung auf dem Lenovo aufnehmen. | Archiv und Live-Messung getrennt dokumentiert sind. Ohne Shell bleibt der lokale App-Bau möglich. |
| P1 | Eigenes privates Repository anlegen, Gradle-Basis erstellen, Kern übernehmen, Hosttests in CI einhängen. | Prüfzahlen sichtbar sind und ein echter Build gegen API 36 läuft. |
| P2 | Lokale Ansicht, Datenformat, Fehleranzeige und Speichergrenzen implementieren. Keine Laborimporte. | Ohne Shizuku eine sinnvolle Anzeige, Export und Abbruch funktionieren. |
| P3 | Shizuku-Provider, AIDL, Bridge und isolierten Dienst ergänzen. Rechte pro Quelle nachlesen. | Ablehnung, Dienstverlust, Neustart und UID-Wechsel am Gerät geprüft sind. |
| P4 | Abnahme auf genau dem TB336FU, freigegebene Werksprofile vergleichen, App-Wechsel messen. | Größe, Wirkung und offene Felder eindeutig auseinandergehalten sind. |
| P5 | Nur bei legitimem Systemzugang den Laborhelfer separat entwickeln. Zuerst Rücknahme und Fehlerpfade. | Testziel eindeutig, Speicherreserve ausreichend und unabhängiger Rückweg nachgewiesen sind. |
| P6 | Zusätzlichen internen Swap betreut prüfen. Anschließend wieder deaktivieren und zurücklesen. | Kapazität, Nutzung, Alltagsnutzen und Rücknahme einzeln bewertet wurden. |
| P7 | Option microSD nur nach positiver Vorprüfung des Mediums und der Entnahmebedingungen neu bewerten. | Eine isolierte, betreute Testumgebung existiert. Andernfalls bleibt die Option offen. |

#### Übergabe nach jedem Schritt

Änderung, genaue Revision, betroffene Dateien, ausgeführte Befehle, Zahl der bestandenen, fehlgeschlagenen und ausgelassenen Fälle, tatsächlicher Gerätestand und nächster offener Nachweis gehören zusammen. Erst nach unabhängiger Rücklesung den Stand als bestätigt melden.

> Das nächste entscheidende Messergebnis ist die Kombination aus UID, CapEff, aktiven Swapflächen, zram0-Größe und lesbaren Writeback-Zählern. Die App kann schon vor dem Nachweis eines Schreibwegs einen praktischen Nutzen liefern.

<a id="teil-8"></a>

## 08 · Quellen

### Systemrechte und zRAM

**Q1 · ADB und Identitätswechsel**  
AOSP erklärt den Unterschied zwischen Root und Shell. Der Quelltext zeigt den Rechteverlust. [ADB root und unroot](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/docs/dev/root.md) · [adbd main.cpp](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/daemon/main.cpp)

**Q2 · Shizuku-API und Startverfahren**  
UID 2000, Binder-Lebenszyklus, UserService, Berechtigung und Neustart. [Offizielle API](https://github.com/RikkaApps/Shizuku-API) · [Start ohne Root](https://shizuku.rikka.app/guide/setup/)

**Q3 · Aktivieren und Deaktivieren von Swap**  
Erforderliche Fähigkeit, Prioritätsordnung und Fehlercodes. Der Kernel definiert CAP_SYS_ADMIN als Bit 21. [swapon(2)](https://man7.org/linux/man-pages/man2/swapon.2.html) · [capability.h](https://android.googlesource.com/kernel/common/+/66efff515a6500d4b4976fbab3bee8b92a1137fb/include/uapi/linux/capability.h)

**Q4 · Systemeigenschaften und Zugriff**  
Die Freigabe einer Property und der Zugriff auf Gerätepfade folgen eigenen Berechtigungen. [System properties](https://source.android.com/docs/core/architecture/configuration/add-system-properties) · [SELinux](https://source.android.com/docs/security/features/selinux)

**Q5 · Android 16 und der globale Schalter**  
StorageManagerService.refreshZramSettings behandelt ungleich 0 als eingeschaltet. Das ist keine Größenangabe. [Android 16 • Quelltext](https://android.googlesource.com/platform/frameworks/base/+/android16-release/services/core/java/com/android/server/StorageManagerService.java)

**Q6 · Androids Memory Management Daemon**  
Dokumentation, Versionsbezug und bedingter Start im Android-16-Quellstand. [Android mmd](https://source.android.com/docs/core/perf/mmd) · [Android 16 • mmd.rc](https://android.googlesource.com/platform/system/memory/mmd/+/refs/tags/android-16.0.0_r1/mmd.rc)

**Q7 · Linux 5.15 und zRAM**  
Logische Größe, optionale Writeback-Funktion, Reihenfolge, Statistiken und Hot-Add-Semantik. [Linux 5.15 • zRAM](https://docs.kernel.org/5.15/admin-guide/blockdev/zram.html) · [Sysfs-ABI](https://www.kernel.org/doc/Documentation/ABI/testing/sysfs-block-zram)

**Q8 · Hauptspeicher und Betriebssystem**  
advertisedMem, totalMem, verfügbare Bytes sowie die Bedeutung von MemTotal und SwapTotal. [MemoryInfo](https://developer.android.com/reference/android/app/ActivityManager.MemoryInfo) · [Linux proc](https://docs.kernel.org/filesystems/proc.html)

### Gerät, Messung und Android-Build

**Q9 · Gerätefamilie und technische Varianten**  
TB336FU, RAM-Varianten, UFS 2.2 und microSD-Kapazität. Keine Freigabe für eine Swap-Erweiterung. [Lenovo • Upgrade-Matrix](https://smartsupport.lenovo.com/de/de/solutions/ht501098) · [Lenovo • PSREF S. 2](https://psref.lenovo.com/syspool/Sys/PDF/Lenovo_Tablets/Tab_K11_Gen_2/Tab_K11_Gen_2_Spec.PDF?v=2b901680-22dd-4d50-92f0-100b4bfc5459#page=2)

**Q10 · Kernel und Herstellermodule**  
Allgemeines Kernel-Abbild, austauschbare Module und Grenzen der Ableitung aus einer Konfiguration. [AOSP • Module](https://source.android.com/docs/core/architecture/kernel/modules)

**Q11 · Speicherdruck und PSI**  
Bedeutung von some, full, Zeitfenstern und kumulativen Zählern. Androids Reaktion bei Speicherdruck. [Linux 5.15 • PSI](https://docs.kernel.org/5.15/accounting/psi.html) · [Android • lmkd](https://source.android.com/docs/core/perf/lmkd)

**Q12 · Build-Kompatibilität**  
AGP 8.13.2, Gradle 8.13, JDK 17, Build Tools und Android-16-Zielplattform. [AGP 8.13](https://developer.android.com/build/releases/agp-8-13-0-release-notes) · [SDK 36](https://developer.android.com/about/versions/16/setup-sdk)

**Q13 · Shizuku-Artefakte**  
Beide Versionen aus Maven Central. Manifest und AIDL-Transaktionsnummer zusätzlich mit dem offiziellen Beispiel aus Q2 abgeglichen. [API 13.1.5](https://central.sonatype.com/artifact/dev.rikka.shizuku/api/13.1.5) · [Provider](https://central.sonatype.com/artifact/dev.rikka.shizuku/provider)

**Q14 · Build-Verifikation**  
Wrapper-Prüfsummen und Signaturprüfung des tatsächlich erzeugten APK-Artefakts. [Gradle Wrapper](https://docs.gradle.org/current/userguide/gradle_wrapper.html) · [apksigner](https://developer.android.com/tools/apksigner)

**Q15 · Android-16-Oberfläche und AIDL**  
Anforderungen an Displayränder, flexible Fenstergrößen und Prozessschnittstellen. [Android 16](https://developer.android.com/about/versions/16/behavior-changes-16) · [AIDL](https://developer.android.com/guide/components/aidl)

**Q16 · ADB und WLAN-Debugging**  
Kopplung, Geräteauswahl und Plattformwerkzeuge für den Rechner. [ADB-Anleitung](https://developer.android.com/tools/adb) · [Platform Tools](https://developer.android.com/tools/releases/platform-tools)

### Betrieb, Speicher und Tests

**Q17 · Terminal ohne PC**  
Rish übergibt die Argumente an die entfernte Shell. Das Startskript erläutert die DEX-Anforderungen und die Paket-ID. [Rish-Anleitung](https://github.com/RikkaApps/Shizuku-API/blob/master/rish/README.md) · [Rish-Startskript](https://github.com/RikkaApps/Shizuku/blob/master/manager/src/main/assets/rish)

**Q18 · Vorbild ZuiTweak-Xposed**  
Dokumentierte ZUI-Modifikationen und Installationsmodell. Kein Nachweis einer ZRAM-Erweiterung auf dem TB336FU. [Projektbeschreibung](https://github.com/forumi0721/ZuiTweak-Xposed/blob/main/README_en.md)

**Q19 · Datenschutz auf dem Speicherpfad**  
Dateiverschlüsselung und ihr Geltungsbereich. Eine für Swap geeignete Laufzeitintegration bleibt separat nachzuweisen. [Android • FBE](https://source.android.com/docs/security/features/encryption/file-based) · [Linux • fscrypt](https://www.kernel.org/doc/html/latest/filesystems/fscrypt.html)

**Q20 · Auslagerungsdateien und Header**  
Unterstützte Dateien, Lücken, Format, Header und Prioritäten. Die Linux-Werkzeuge sind auf dem Android-Gerät nicht zugesichert. [swapon(8)](https://man7.org/linux/man-pages/man8/swapon.8.html) · [mkswap(8)](https://man7.org/linux/man-pages/man8/mkswap.8.html)

**Q21 · Prozessende und Anwendungszustand**  
Gründe für Prozessbeendigungen, Reichweite von getHistoricalProcessExitReasons und Abgrenzung zu UI-Neuaufbauten. [ApplicationExitInfo](https://developer.android.com/reference/android/app/ApplicationExitInfo) · [ActivityManager](https://developer.android.com/reference/android/app/ActivityManager)

**Q22 · Instrumentierung und Versionswahl**  
AndroidX-Testbibliotheken, JUnit-Erweiterung und echte Geräteausführung. [AndroidX Test](https://developer.android.com/jetpack/androidx/releases/test) · [Test Runner](https://developer.android.com/training/testing/instrumented-tests/androidx-test-libraries/runner)

**Q23 · Atomare Speicherung und lokaler Export**  
Schreibabschluss, Fehlerfall und Dokumentauswahl durch den Nutzer. [AtomicFile](https://developer.android.com/reference/android/util/AtomicFile) · [Dokumente speichern](https://developer.android.com/training/data-storage/shared/documents-files)

<a id="quelltext"></a>

## Referenzcode und Tests

Die folgenden sechs Dateien entsprechen dem Prüfpaket 1.0. Die ersten drei bilden den Java-Kern und die Lesewerkzeuge. Die anderen drei führen die Prüfungen aus. Der Android- und der Laborcode in den vorherigen Abschnitten ist als Implementierungsanleitung gekennzeichnet. Die JSON-Referenzen für den Vergleich der beiden Archive sind im ZIP enthalten.

### core/src/main/java/org/ouroboroscollective/ozm/core/MemoryFacts.java

SHA-256 · 797b681959457ec4db6dc331ff197881d385ae235563803f03d0390cdc30f4cb

~~~java
package org.ouroboroscollective.ozm.core;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

public final class MemoryFacts {
    public static final long GIB = 1L << 30;
    private static final Set<String> FIELDS = Set.of(
            "MemTotal", "MemAvailable", "SwapTotal", "SwapFree");

    private MemoryFacts() {}

    public record Snapshot(long ramBytes, long availableBytes,
                           long swapBytes, long freeSwapBytes) {
        public Snapshot {
            if (ramBytes <= 0 || availableBytes < 0 || availableBytes > ramBytes
                    || swapBytes < 0 || freeSwapBytes < 0 || freeSwapBytes > swapBytes)
                throw new IllegalArgumentException("Invalid snapshot");
        }
        public long usedSwapBytes() { return swapBytes - freeSwapBytes; }
        public boolean aboveFourGiB() { return swapBytes > 4L * GIB; }
    }

    public static Snapshot parseMeminfo(String raw) {
        if (raw == null || raw.length() > 65536)
            throw new IllegalArgumentException("No bounded sample");
        Map<String, Long> data = new HashMap<>();
        for (String line : raw.split("\n")) {
            int p = line.indexOf(':');
            if (p <= 0) continue;
            String name = line.substring(0, p);
            if (!FIELDS.contains(name)) continue;
            String[] v = line.substring(p + 1).trim().split("\\s+");
            if (data.containsKey(name) || v.length != 2 || !"kB".equals(v[1])
                    || !v[0].matches("[0-9]{1,19}"))
                throw new IllegalArgumentException("Bad key " + name);
            data.put(name, Math.multiplyExact(Long.parseLong(v[0]), 1024L));
        }
        if (!data.keySet().equals(FIELDS))
            throw new IllegalArgumentException("Incomplete");
        return new Snapshot(data.get("MemTotal"), data.get("MemAvailable"),
                data.get("SwapTotal"), data.get("SwapFree"));
    }

    public enum Capability { UNKNOWN, ABSENT, BIT_PRESENT_ONLY }

    public static Capability inspect(String capEffHex) {
        if (capEffHex == null || !capEffHex.matches("[A-Fa-f0-9]{1,16}"))
            return Capability.UNKNOWN;
        long caps = Long.parseUnsignedLong(capEffHex, 16);
        return (caps & (1L << 21)) == 0 ? Capability.ABSENT
                                      : Capability.BIT_PRESENT_ONLY;
    }

    public enum Readback { UNKNOWN, UNCHANGED, REDUCED, INCREASED }

    public static Readback compare(Snapshot a, Snapshot b,
                                   boolean sameBuildBootAndSource) {
        if (!sameBuildBootAndSource || a == null || b == null
                || a.ramBytes() != b.ramBytes()) return Readback.UNKNOWN;
        if (a.swapBytes() == b.swapBytes()) return Readback.UNCHANGED;
        return b.swapBytes() > a.swapBytes() ? Readback.INCREASED
                                            : Readback.REDUCED;
    }
}
~~~

### tools/ozm_probe.py

SHA-256 · 96e30d66e4b3af7a2f275002f447f34ffa6cf9349b9053d91a2edc0bc777cc8e

~~~python
"""OZM 1.0: offline bugreport reader or strictly read-only ADB assessment."""
import argparse
import gzip
import hashlib
import io
import json
import re
import subprocess
import sys
import zipfile

BUILD = "TB336FU_ROW_OPEN_USER_M1317.3_W_ZUI_17.5.10.271_ST_260616"
PROPS = ("ro.product.model", "ro.build.display.id", "ro.build.version.sdk",
         "ro.build.type", "ro.debuggable", "ro.secure", "init.svc.adbd",
         "ro.boot.flash.locked", "ro.boot.verifiedbootstate", "mmd.enabled_aconfig",
         "persist.sys.zram_wb_enabled", "persist.sys.zram_wb_list",
         "persist.sys.zram_wb_size")
KEYS = ("MemTotal", "MemAvailable", "SwapTotal", "SwapFree")
FILES = ("disksize", "mm_stat", "backing_dev", "bd_stat")
MAX = 2**63 - 1
COMMANDS = {
    "identity": "grep -E '^(Uid|CapEff|Seccomp|NoNewPrivs):' /proc/$$/status; "
                "rc=$?; exit $rc",
    "domain": "id -Z", "mem": "cat /proc/meminfo", "areas": "cat /proc/swaps",
    "psi": "cat /proc/pressure/memory", "pagesize": "getconf PAGESIZE",
    "toggle": "settings get global zram_enabled",
    **{p: "getprop " + p for p in PROPS},
    **{f: "cat /sys/block/zram0/" + f for f in FILES},
}


def uint(src):
    if not re.fullmatch(r"[0-9]{1,19}", src) or int(src) > MAX:
        raise ValueError("number")
    return int(src)


def mem(raw):
    out = {}
    for line in raw.splitlines():
        key, sep, rest = line.partition(":")
        if sep and key in KEYS:
            val, unit = rest.split()
            if key in out or unit != "kB":
                raise ValueError("duplicate or unit")
            out[key] = uint(val)
            if out[key] > MAX // 1024:
                raise ValueError("overflow")
    if (out.keys() != set(KEYS) or out["MemTotal"] == 0
            or out["SwapFree"] > out["SwapTotal"]
            or out["MemAvailable"] > out["MemTotal"]):
        raise ValueError("inconsistent meminfo")
    out["SwapUsed"] = out["SwapTotal"] - out["SwapFree"]
    return out


def identity(src):
    def item(name):
        values = re.findall("^" + name + r":[ \t]+(.+)$", src, re.M)
        if len(values) != 1:
            raise ValueError("missing or duplicate field")
        return values[0].strip()
    uids = [uint(x) for x in item("Uid").split()]
    cap = item("CapEff")
    if len(uids) != 4 or not re.fullmatch("[0-9a-fA-F]{1,16}", cap):
        raise ValueError("identity")
    return {"effectiveUid": uids[1], "sysAdminBit": bool(int(cap, 16) & (1 << 21))}


def areas(src):
    rows = src.splitlines()
    if not rows or rows[0].split() != "Filename Type Size Used Priority".split():
        raise ValueError("swap header")
    out, seen = [], set()
    for row in rows[1:]:
        path, kind, size, used, priority = row.split()
        if path in seen or kind not in ("file", "partition"):
            raise ValueError("area")
        seen.add(path)
        if (uint(used) > uint(size) or uint(size) == 0
                or not re.fullmatch("-?[0-9]{1,6}", priority)):
            raise ValueError("swap fields")
        out.append({"zram": bool(re.fullmatch(r"/dev/(block/)?zram[0-9]+", path)),
                    "kind": kind, "sizeKiB": int(size), "usedKiB": int(used),
                    "priority": int(priority)})
    return out


def parse(name, src):
    if name == "mem":
        return mem(src)
    if name == "identity":
        return identity(src)
    if name == "areas":
        return areas(src)
    if name == "backing_dev":
        if src in ("none", "null", "(none)"):
            return "NONE_REPORTED"
        if not re.fullmatch(r"/dev/[-A-Za-z0-9_./]+", src):
            raise ValueError("backing device")
        return "DEVICE_REPORTED_PATH_REDACTED"
    if name in ("mm_stat", "bd_stat"):
        values = [uint(x) for x in src.split()]
        if not 3 <= len(values) <= 64:
            raise ValueError("stat")
        return values[:3]
    if name in ("disksize", "pagesize"):
        return uint(src)
    if name == "psi":
        result = {}
        for line in src.splitlines():
            parts = line.split()
            if not parts or parts[0] not in ("some", "full") or parts[0] in result:
                raise ValueError("PSI")
            if not parts[-1].startswith("total="):
                raise ValueError("PSI total")
            result[parts[0]] = uint(parts[-1][6:])
        if not result:
            raise ValueError("empty PSI")
        return result
    if name == "toggle" and src == "null":
        return "UNSET"
    if not re.fullmatch(r"[-a-zA-Z0-9._:]{1,150}", src):
        raise ValueError("unsupported text")
    return src


def field(name, src):
    try:
        if not src.strip():
            return {"status": "EMPTY"}
        return {"status": "OK", "value": parse(name, src.strip())}
    except (ValueError, IndexError):
        return {"status": "INVALID"}


def profile(props):
    return ("KNOWN_BUILD" if props.get("ro.product.model") == "TB336FU"
            and props.get("ro.build.version.sdk") == "36"
            and props.get("ro.build.display.id") == BUILD else "UNVERIFIED_BUILD")


def read_adb(serial, name):
    if not re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9.:_-]{0,199}", serial):
        raise ValueError("serial")
    try:
        cp = subprocess.run(["adb", "-s", serial, "shell", "-T", COMMANDS[name]],
                            capture_output=True, timeout=6, check=False)
    except subprocess.TimeoutExpired:
        return {"status": "TIMEOUT"}
    err = cp.stderr.lower()
    if cp.returncode or err.strip():
        state = "COMMAND_ERROR"
        for text, value in ((b"permission denied", "DENIED"),
                            (b"no such file", "NOT_FOUND"),
                            (b"unauthorized", "UNAUTHORIZED"),
                            (b"offline", "OFFLINE")):
            if text in err:
                state = value
        return {"status": state}
    if len(cp.stdout) > 65536:
        return {"status": "OVERSIZE"}
    return field(name, cp.stdout.decode("utf-8", "replace"))


def adb(serial):
    data = {}
    for key in COMMANDS:
        data[key] = read_adb(serial, key)
        if data[key]["status"] in ("UNAUTHORIZED", "OFFLINE", "TIMEOUT"):
            break
    props = {k: v.get("value") for k, v in data.items()}
    active = (props.get("identity") or {}).get("sysAdminBit")
    return {"schema": 1, "source": "ADB_READ_ONLY", "build": profile(props),
            "swapAction": "NO_SYS_ADMIN" if active is False else "UNVERIFIED",
            "readCount": len(data), "fields": data, "writes": False}


def part(z, item, limit):
    if item.file_size > limit:
        raise ValueError("oversized member")
    with z.open(item) as f:
        data = f.read(limit + 1)
    if len(data) > limit:
        raise ValueError("oversized read")
    return data


def offline(path):
    with open(path, "rb") as f:
        digest = hashlib.file_digest(f, "sha256").hexdigest()
    with zipfile.ZipFile(path) as z:
        def unique(pattern):
            match = [i for i in z.infolist() if re.fullmatch(pattern, i.filename)]
            if len(match) != 1:
                raise ValueError("missing or ambiguous member")
            return match[0]
        memory = mem(part(z, unique("FS/proc/meminfo"), 32768).decode("ascii"))
        buf = part(z, unique(r"FS/proc/config\.gz"), 1024 * 1024)
        with gzip.GzipFile(fileobj=io.BytesIO(buf)) as fp:
            raw = fp.read(2097153)
        if len(raw) > 2097152:
            raise ValueError("config too large")
        cfg = raw.decode("ascii").splitlines()
        item = unique(r"bugreport-[^/]+\.txt")
        if item.file_size > 256 * 1024**2:
            raise ValueError("report too large")
        props, markers, kills = {}, {}, set()
        with z.open(item) as f:
            for n, line in enumerate(f, 1):
                if len(line) > 4096:
                    continue
                if line.startswith(b"["):
                    k, sep, v = line.rstrip().partition(b"]: [")
                    key = k[1:].decode("ascii", "ignore")
                    if sep and key in PROPS and v.endswith(b"]"):
                        if key in props:
                            raise ValueError("ambiguous property")
                        props[key] = parse(key, v[:-1].decode("ascii"))
                        markers[key] = n
                if line.startswith(b"zram_ext "):
                    markers["module"] = n
                if b"at com.android.server.ZramWriteback$" in line:
                    markers["stack"] = n
                if b"lowmemorykiller: Kill " in line and (
                        b"reason: device is not responding" in line):
                    kills.add(line[:18].decode("ascii"))
        return {"schema": 1, "source": "HISTORICAL_REPORT", "sha256": digest,
                "build": profile(props), "memKiB": memory, "properties": props,
                "lines": markers, "kernelFlags": [x for x in cfg if x in (
                    "CONFIG_SWAP=y", "CONFIG_ZRAM=m", "CONFIG_ARM64_4K_PAGES=y",
                    "# CONFIG_ZRAM_WRITEBACK is not set", "CONFIG_ZRAM_WRITEBACK=y")],
                "lmkEventTimes": sorted(kills), "swapAction": "UNVERIFIED",
                "writes": False}


def main():
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("mode", choices=("bugreport", "adb"))
    cli.add_argument("input", help="trusted local ZIP or exact adb serial")
    args = cli.parse_args()
    try:
        result = (adb if args.mode == "adb" else offline)(args.input)
    except (OSError, EOFError, ValueError, zipfile.BadZipFile, RuntimeError) as err:
        print(json.dumps({"error": type(err).__name__, "writes": False}))
        return 2
    print(json.dumps(result, indent=2, sort_keys=True))
    if args.mode == "adb" and (len(result["fields"]) != len(COMMANDS)
            or any(v["status"] != "OK" for v in result["fields"].values())):
        return 3
    return 0


if __name__ == "__main__":
    sys.exit(main())
~~~

### tools/tablet-read.sh

SHA-256 · 3e95ccc5b81549e709fde4c3ec10266f677ae517d34af713c8ad914126956f54

~~~sh
#!/system/bin/sh
# Read-only diagnostic for one TB336FU. Run through adb shell or Shizuku/rish.
# No su, no settings changes, no writes. No paths from the command line.
PATH=/system/bin:/system/xbin
export PATH
set -f
printf '%s\n' 'OZM 1.0 / read only'
model=$(getprop ro.product.model) || exit 2
sdk=$(getprop ro.build.version.sdk) || exit 2
[ "$model" = TB336FU ] && [ "$sdk" = 36 ] || {
    echo 'Wrong model, API or unavailable identity'
    exit 2
}
uid=$(id -u) || exit 2
printf 'model=%s sdk=%s uid=%s\n' "$model" "$sdk" "$uid"
[ "$uid" = 2000 ] || { echo 'ADB shell UID required'; exit 2; }
partial=0
id -Z || partial=1
grep -E '^(Uid|CapEff|Seccomp|NoNewPrivs):' /proc/$$/status || partial=1
for key in ro.build.display.id ro.build.type ro.debuggable ro.secure \
    mmd.enabled_aconfig persist.sys.zram_wb_enabled \
    persist.sys.zram_wb_list persist.sys.zram_wb_size
do
    value=$(getprop "$key") || partial=1
    [ -n "$value" ] || { value=UNKNOWN; partial=1; }
    printf '%s=%s\n' "$key" "$value"
done
printf 'zram_enabled='
settings get global zram_enabled || partial=1
grep -E '^(MemTotal|MemAvailable|SwapTotal|SwapFree):' /proc/meminfo || partial=1
printf '%s\n' 'Swap rows (redacted): type sizeKiB usedKiB priority'
if rows=$(cat /proc/swaps); then
    printf '%s\n' "$rows" | while read -r path kind size used pri; do
        case "$path" in
            Filename) continue ;;
            /dev/block/zram[0-9]*|/dev/zram[0-9]*) label=zram ;;
            *) label=other ;;
        esac
        printf '%s %s %s %s %s\n' "$label" "$kind" "$size" "$used" "$pri"
    done
else
    partial=1
fi
for field in disksize mm_stat bd_stat; do
    printf '%s=' "$field"
    cat /sys/block/zram0/"$field" || { echo UNKNOWN; partial=1; }
done
device=$(cat /sys/block/zram0/backing_dev) || partial=1
case "$device" in
    /dev/*) echo 'backing_dev=DEVICE_REPORTED_PATH_REDACTED' ;;
    none|'(none)') echo 'backing_dev=NONE_REPORTED' ;;
    *) echo 'backing_dev=UNKNOWN'; partial=1 ;;
esac
cat /proc/pressure/memory || partial=1
echo 'swapAction=UNVERIFIED writes=false'
[ "$partial" = 0 ] || exit 3
exit 0
~~~

### tests/CoreCheck.java

SHA-256 · eec24fda3acb76ad4646a76bd1eb67f0eda138ed85909db282c46935b4f4cc79

~~~java
import org.ouroboroscollective.ozm.core.MemoryFacts;
import static org.ouroboroscollective.ozm.core.MemoryFacts.*;
import java.nio.file.*;
import java.util.zip.ZipFile;

public final class CoreCheck {
    private static int checked;
    static void require(boolean ok) {
        if (!ok) throw new AssertionError("case " + (checked + 1));
        checked++;
    }
    static void rejects(String s) {
        try {
            parseMeminfo(s);
            throw new AssertionError("invalid input accepted");
        } catch (IllegalArgumentException | ArithmeticException expected) {
            checked++;
        }
    }
    public static void main(String[] args) throws Exception {
        String dec = "MemTotal: 10 kB\nMemAvailable: 4 kB\n"
                   + "SwapTotal: 5 kB\nSwapFree: 1 kB\n";
        Snapshot s = parseMeminfo(dec);
        require(s.usedSwapBytes() == 4096L);
        require(!s.aboveFourGiB());
        require(!new Snapshot(1,0,4*GIB,0).aboveFourGiB());
        require(new Snapshot(1,0,60*GIB,0).aboveFourGiB());
        require(inspect(null) == Capability.UNKNOWN);
        require(inspect("xyz") == Capability.UNKNOWN);
        require(inspect("00000000") == Capability.ABSENT);
        require(inspect("0000000000200000") == Capability.BIT_PRESENT_ONLY);
        require(inspect("8000000000000000") == Capability.ABSENT);
        require(compare(s, s, false) == Readback.UNKNOWN);
        require(compare(null, s, true) == Readback.UNKNOWN);
        require(compare(s, s, true) == Readback.UNCHANGED);
        Snapshot big = new Snapshot(s.ramBytes(), 0, 8*GIB, 0);
        require(compare(s, big, true) == Readback.INCREASED);
        require(compare(big, s, true) == Readback.REDUCED);
        rejects(dec + "SwapFree: 1 kB\n");
        rejects(dec.replace("5 kB", "5 MB"));
        rejects(dec.replace("5 kB", "0 kB"));
        rejects(dec.replace("4 kB", "40 kB"));
        rejects(dec.replace("10 kB", "9999999999999999 kB"));
        rejects(dec.replace("4 kB", "-4 kB"));
        rejects("");
        for (String file : args) {
            try (ZipFile z = new ZipFile(file)) {
                var in = z.getInputStream(z.getEntry("FS/proc/meminfo"));
                try (in) {
                    var r = MemoryFacts.parseMeminfo(
                            new String(in.readNBytes(65537),
                                java.nio.charset.StandardCharsets.US_ASCII));
                    require(r.ramBytes() == 3880664L * 1024);
                    require(r.swapBytes() == 2872992L * 1024);
                    require(!r.aboveFourGiB());
                    System.out.println("report: usedKiB=" + r.usedSwapBytes()/1024);
                }
            }
        }
        System.out.println("PASS: " + checked + " checks, reports=" + args.length);
    }
}
~~~

### tests/test_probe.py

SHA-256 · 977ee120b0349209350b4b9e62492fe22e17d7a9d61b7e9d7ed21f073ee762db

~~~python
"""Pure parser and negative tests. None of these tests call an Android device."""
import sys
import unittest
from pathlib import Path
sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "tools"))
import ozm_probe as p

MEM = "MemTotal: 10 kB\nMemAvailable: 2 kB\nSwapTotal: 8 kB\nSwapFree: 1 kB"
ID = "Uid:\t2000 2000 2000 2000\nCapEff: "
HEADER = "Filename Type Size Used Priority\n"


class Parsing(unittest.TestCase):
    def test_used(self):
        self.assertEqual(p.mem(MEM)["SwapUsed"], 7)

    def test_no_swap(self):
        self.assertEqual(p.mem(MEM.replace("8 kB", "0 kB").replace(
            "1 kB", "0 kB"))["SwapTotal"], 0)

    def test_invalid_memory(self):
        for s in (MEM + "\nSwapFree: 2 kB", MEM.replace("8 kB","0 kB"),
                  MEM.replace("10 kB","0 kB"), "MemTotal: 42 kB",
                  MEM.replace("8 kB","8 MB"), MEM.replace("2 kB","-1 kB"),
                  MEM.replace("8 kB","9223372036854775807 kB")):
            with self.subTest(s=s):
                self.assertEqual(p.field("mem", s)["status"], "INVALID")

    def test_absence(self):
        self.assertFalse(p.identity(ID+"0000000000000000")["sysAdminBit"])

    def test_bit_not_a_grant(self):
        self.assertEqual(p.identity(ID+"00200000"),
                         {"effectiveUid": 2000, "sysAdminBit": True})

    def test_bad_cap(self):
        for x in ("", "-", "20000000000000000", "01\nCapEff: 02"):
            self.assertEqual(p.field("identity", ID+x)["status"], "INVALID")

    def test_empty_areas(self):
        self.assertEqual(p.areas(HEADER), [])

    def test_swap_paths_removed(self):
        out = p.areas(HEADER+"/dev/block/zram0 partition 8 6 300\n"
                      +"/secret/name file 7 3 -2")
        self.assertEqual(len(out), 2)
        self.assertNotIn("secret", str(out))
        self.assertTrue(out[0]["zram"])
        self.assertEqual(out[1]["priority"], -2)

    def test_duplicate_swap(self):
        self.assertEqual(p.field("areas", HEADER+"/x file 7 0 1\n"*2)["status"],
                         "INVALID")

    def test_unknown_stats(self):
        self.assertEqual(p.field("bd_stat", "")["status"], "EMPTY")
        self.assertEqual(p.field("mm_stat", "1 2")["status"], "INVALID")
        self.assertEqual(p.parse("mm_stat", "1 2 3 4"), [1,2,3])

    def test_backing(self):
        self.assertEqual(p.parse("backing_dev", "none"), "NONE_REPORTED")
        self.assertNotIn("/dev", p.parse("backing_dev", "/dev/block/loop42"))

    def test_psi(self):
        self.assertEqual(p.parse("psi", "full avg10=0.1 total=45"), {"full":45})

    def test_wrong_device(self):
        self.assertEqual(p.profile({"ro.product.model":"TB336FU"}),
                         "UNVERIFIED_BUILD")

    def test_serial(self):
        with self.assertRaises(ValueError):
            p.read_adb("x && other", "mem")

    def test_read_only(self):
        for command in p.COMMANDS.values():
            self.assertIn(command.split()[0], {"getprop", "cat", "id", "getconf",
                                                "grep", "settings"})
            self.assertNotRegex(command, r"put |setprop|swapon|swapoff|>| reset|su ")


if __name__ == "__main__":
    unittest.main()
~~~

### tests/replay.py

SHA-256 · 9d57ddf06683e56e8858efcb0542bf7b694dcfe6e4e502d1f8fe4d7109ee0316

~~~python
"""Compare two local originals against the included minimized historical readings."""
import json
import sys
from pathlib import Path
ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / "tools"))
from ozm_probe import offline


def main(paths):
    if len(paths) != 2:
        raise SystemExit("Pass both original ZIPs, in order A B")
    events = set()
    for i, original in enumerate(paths, 1):
        expected = json.loads((ROOT / "evidence" / f"report-{i}.json").read_bytes())
        actual = offline(original)
        if actual != expected:
            raise SystemExit(f"report {i}: mismatch, verify source and revision")
        if (actual["build"] != "KNOWN_BUILD" or actual["writes"] is not False
                or actual["memKiB"]["SwapTotal"] != 2872992):
            raise SystemExit("unexpected profile")
        events.update(actual["lmkEventTimes"])
        print(f"report {i}: content and source SHA-256 match")
    if len(events) != 3:
        raise SystemExit("overlap mismatch")
    print("3 distinct LMKD timestamps across overlapping reports")
    print("No ADB, Shizuku or kernel change tested.")


if __name__ == "__main__":
    main(sys.argv[1:])
~~~
