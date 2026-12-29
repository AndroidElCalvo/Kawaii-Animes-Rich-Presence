@echo off
setlocal
cd /d "%~dp0"
set "APP=%LOCALAPPDATA%\Kawaii Animes\app"
if not "%~1"=="" set "APP=%~1"
cargo build --release -p presence || exit /b 1
if exist build rmdir /s /q build
mkdir build\classes
javac --release 17 -encoding UTF-8 -cp "%APP%\*" -d build\classes launcher\src\AppLog.java launcher\src\Launcher.java launcher\src\DiscordToggle.java || exit /b 1
jar cf installer\presence.jar -C build\classes . -C launcher\patched . -C launcher\res discord_on.png -C launcher\res discord_off.png -C target\release presence.dll || exit /b 1
cd installer
zig rc res.rc res.res || exit /b 1
zig cc -target x86_64-windows-gnu -Os -s -municode inst.c res.res -o instalar_presencia.exe || exit /b 1
echo Listo: installer\instalar_presencia.exe
