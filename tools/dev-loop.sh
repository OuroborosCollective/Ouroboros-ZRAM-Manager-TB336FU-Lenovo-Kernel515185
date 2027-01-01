#!/bin/sh
# Lokale Entwicklungs- und Pruefschleife fuer den Ouroboros ZRAM Manager.
#
# Das Skript ist strikt lesend: es baut, testet und installiert die App, ruft
# aber weder swapon/swapoff noch setprop/settings put auf und loescht keine
# fremden Dateien. Geraeteaktionen laufen ausschliesslich ueber adb auf einem
# ausdruecklich angeschlossenen Testgeraet.
#
# Modi:
#   --host         Parser-, Shell- und Hash-Pruefungen (ohne JDK)
#   --build        Host-Pruefungen plus Gradle-Build, Unit-Tests und Lint
#   --instrumented Instrumentierte Tests auf Emulator oder Testgeraet
#   --device       Debug-APK auf genau ein angeschlossenes Geraet installieren
#                  und Start-Smoke-Test ausfuehren
#
# Ohne Argument gilt --build.

set -eu

APK_DEBUG="app/build/outputs/apk/debug/app-debug.apk"
APK_RELEASE="app/build/outputs/apk/release/app-release-unsigned.apk"
PACKAGE="org.ouroboroscollective.ozm"
ACTIVITY="$PACKAGE/.MainActivity"

fail() {
    printf 'FEHLER: %s\n' "$*" >&2
    exit 1
}

usage() {
    awk 'NR > 1 && /^#/ { sub(/^# ?/, ""); print; next } NR > 1 { exit }' "$0"
}

MODE="build"
for arg in "$@"; do
    case "$arg" in
        --host) MODE="host" ;;
        --build) MODE="build" ;;
        --instrumented) MODE="instrumented" ;;
        --device) MODE="device" ;;
        -h|--help) usage; exit 0 ;;
        *) printf 'Unbekannte Option: %s\n' "$arg" >&2; usage; exit 2 ;;
    esac
done

repo_root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
cd "$repo_root"
printf 'Arbeitsverzeichnis: %s\n' "$repo_root"

run_host_checks() {
    command -v python3 >/dev/null 2>&1 || fail "python3 fehlt"
    python3 -B -m unittest discover -s tests -v
    sh -n tools/tablet-read.sh
    sh -n tools/dev-loop.sh
    sha256sum -c SHA256SUMS
    if command -v javac >/dev/null 2>&1; then
        rm -rf out
        mkdir -p out
        javac --release 17 -d out \
            core/src/main/java/org/ouroboroscollective/ozm/core/*.java \
            tests/CoreCheck.java tests/CoreExtendedCheck.java
        java -cp out CoreCheck
        java -cp out CoreExtendedCheck
    else
        printf 'Hinweis: javac fehlt, reine Java-Core-Pruefung uebersprungen.\n'
    fi
}

require_jdk() {
    command -v java >/dev/null 2>&1 || fail "java fehlt (JDK 17 installieren)"
    version=$(java -version 2>&1 | sed -n 's/.*version "\([0-9][0-9]*\).*/\1/p' | head -1)
    [ -n "$version" ] || fail "Java-Version nicht lesbar"
    [ "$version" -ge 17 ] || fail "JDK 17 oder neuer erforderlich, gefunden: $version"
    printf 'Java: %s\n' "$version"
}

require_sdk() {
    [ -n "${ANDROID_HOME:-}${ANDROID_SDK_ROOT:-}" ] \
        || fail "ANDROID_HOME oder ANDROID_SDK_ROOT auf ein Android-SDK setzen"
    printf 'Android SDK: %s\n' "${ANDROID_HOME:-$ANDROID_SDK_ROOT}"
}

print_hashes() {
    for apk in "$APK_DEBUG" "$APK_RELEASE"; do
        if [ -f "$apk" ]; then
            sha256sum "$apk"
        fi
    done
}

run_gradle_checks() {
    require_jdk
    require_sdk
    chmod +x ./gradlew 2>/dev/null || true
    ./gradlew --no-daemon --console=plain \
        :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
    ./gradlew --no-daemon --console=plain \
        :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease
    print_hashes
    printf 'Debug-APK: %s\n' "$APK_DEBUG"
}

require_single_device() {
    command -v adb >/dev/null 2>&1 || fail "adb fehlt (platform-tools installieren)"
    count=$(adb devices | awk 'NR>1 && $2=="device"' | wc -l | tr -d ' ')
    [ "$count" = "1" ] || fail "genau ein angeschlossenes Geraet erwartet, gefunden: $count"
    serial=$(adb devices | awk 'NR>1 && $2=="device"{print $1}')
    printf 'Geraet: %s\n' "$serial"
}

run_instrumented() {
    require_jdk
    require_sdk
    chmod +x ./gradlew 2>/dev/null || true
    ./gradlew --no-daemon --console=plain :app:connectedDebugAndroidTest
}

run_device() {
    require_single_device
    [ -f "$APK_DEBUG" ] || fail "Debug-APK fehlt: zuerst --build ausfuehren"
    adb install -r "$APK_DEBUG"
    adb shell am start -W -n "$ACTIVITY"
    sleep 5
    pid=$(adb shell pidof "$PACKAGE" | tr -d '\r')
    [ -n "$pid" ] || fail "App-Prozess nach dem Start nicht vorhanden"
    printf 'App-Prozess laeuft.\n'
    adb shell dumpsys package "$PACKAGE" | grep -E 'versionName|firstInstallTime' | head -3
}

case "$MODE" in
    host) run_host_checks ;;
    build) run_host_checks; run_gradle_checks ;;
    instrumented) run_instrumented ;;
    device) run_device ;;
esac

printf 'Fertig: %s\n' "$MODE"
