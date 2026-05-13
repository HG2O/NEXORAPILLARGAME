@echo off
setlocal enabledelayedexpansion
set "SCRIPT_DIR=%~dp0"
set "BOOT_DIR=%SCRIPT_DIR%.gradle-bootstrap"
set "GRADLE_VERSION=8.10.2"
set "DIST_DIR=%BOOT_DIR%\gradle-%GRADLE_VERSION%"
set "ZIP_PATH=%BOOT_DIR%\gradle-%GRADLE_VERSION%-bin.zip"
set "DEFAULT_JAVA_21=%USERPROFILE%\.jdks\corretto-21.0.10"

if defined ORICUBE_GRADLE_JAVA_HOME (
  set "JAVA_HOME=%ORICUBE_GRADLE_JAVA_HOME%"
) else if exist "%DEFAULT_JAVA_21%\bin\java.exe" (
  set "JAVA_HOME=%DEFAULT_JAVA_21%"
)

if defined JAVA_HOME (
  set "PATH=%JAVA_HOME%\bin;%PATH%"
)

echo %GRADLE_OPTS% | findstr /C:"--enable-native-access" >nul
if errorlevel 1 (
  if defined GRADLE_OPTS (
    set "GRADLE_OPTS=%GRADLE_OPTS% --enable-native-access=ALL-UNNAMED"
  ) else (
    set "GRADLE_OPTS=--enable-native-access=ALL-UNNAMED"
  )
)

if exist "%DIST_DIR%\bin\gradle.bat" goto run

echo [ORICUBE] Gradle %GRADLE_VERSION% not found, downloading...
if not exist "%BOOT_DIR%" mkdir "%BOOT_DIR%"

powershell -NoProfile -ExecutionPolicy Bypass -Command "Invoke-WebRequest -Uri 'https://services.gradle.org/distributions/gradle-%GRADLE_VERSION%-bin.zip' -OutFile '%ZIP_PATH%'"
if errorlevel 1 (
  echo Failed to download Gradle.
  exit /b 1
)

powershell -NoProfile -ExecutionPolicy Bypass -Command "Expand-Archive -Path '%ZIP_PATH%' -DestinationPath '%BOOT_DIR%' -Force"
if errorlevel 1 (
  echo Failed to extract Gradle.
  exit /b 1
)

:run
call "%DIST_DIR%\bin\gradle.bat" %*
