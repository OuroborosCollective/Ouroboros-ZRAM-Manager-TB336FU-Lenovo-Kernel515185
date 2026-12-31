#!/bin/sh
set -eu
APP_HOME=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
JAR="$APP_HOME/gradle/wrapper/gradle-wrapper.jar"
PYTHON=${PYTHON:-python3}
"$PYTHON" - "$APP_HOME/gradle/wrapper/gradle-wrapper.jar.base64" "$JAR" <<'PY'
import base64
import hashlib
from pathlib import Path
import sys

source = Path(sys.argv[1])
target = Path(sys.argv[2])
expected = "81a82aaea5abcc8ff68b3dfcb58b3c3c429378efd98e7433460610fecd7ae45f"
if target.exists():
    data = target.read_bytes()
else:
    data = base64.b64decode(b"".join(source.read_bytes().split()), validate=True)
if hashlib.sha256(data).hexdigest() != expected:
    raise SystemExit("Gradle wrapper JAR checksum mismatch")
if not target.exists():
    temporary = target.with_name(target.name + ".tmp")
    temporary.write_bytes(data)
    temporary.replace(target)
PY
exec java -classpath "$JAR" org.gradle.wrapper.GradleWrapperMain "$@"
