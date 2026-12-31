@echo off
setlocal
set "APP_HOME=%~dp0"
set "JAR=%APP_HOME%gradle\wrapper\gradle-wrapper.jar"
powershell -NoProfile -ExecutionPolicy Bypass -Command "$source = Join-Path $env:APP_HOME 'gradle/wrapper/gradle-wrapper.jar.base64'; $target = $env:JAR; $expected = '81a82aaea5abcc8ff68b3dfcb58b3c3c429378efd98e7433460610fecd7ae45f'; if (Test-Path $target) { $data = [IO.File]::ReadAllBytes($target) } else { $data = [Convert]::FromBase64String((Get-Content $source -Raw)) }; $sha = [BitConverter]::ToString([Security.Cryptography.SHA256]::Create().ComputeHash($data)).Replace('-', '').ToLowerInvariant(); if ($sha -ne $expected) { throw 'Gradle wrapper JAR checksum mismatch' }; if (-not (Test-Path $target)) { $tmp = $target + '.tmp'; [IO.File]::WriteAllBytes($tmp, $data); Move-Item $tmp $target -Force }"
if errorlevel 1 exit /b 1
java -classpath "%JAR%" org.gradle.wrapper.GradleWrapperMain %*
