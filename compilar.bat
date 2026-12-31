@echo off
setlocal
cd /d "%~dp0"
set "APP=%LOCALAPPDATA%\Kawaii Animes\app"
if not "%~1"=="" set "APP=%~1"
if not exist "%APP%\composeApp-desktop.jar" (
    echo No encontre "%APP%\composeApp-desktop.jar". Pasa la ruta de la carpeta app como argumento.
    exit /b 1
)
if exist build rmdir /s /q build
mkdir build\classes
javac --release 25 -encoding UTF-8 -cp "%APP%\*" -d build\classes launcher\src\AppLog.java launcher\src\Launcher.java launcher\src\DiscordToggle.java launcher\src\Discord.java launcher\src\Json.java launcher\src\AppCatalog.java launcher\src\Metadata.java launcher\src\PresenceDatabase.java launcher\src\PresenceWorker.java launcher\src\PlayerPatcher.java launcher\src\com\darkdeveloper\kawaiianimes\ui\player\screen\PresenceAnchor.java || exit /b 1
java -cp "build\classes;%APP%\*" PlayerPatcher || exit /b 1
if exist dist rmdir /s /q dist
mkdir dist
jar cf dist\presence.jar -C build\classes . -C launcher\res discord_on.png -C launcher\res discord_off.png || exit /b 1
copy /y installer\instalar.bat dist >nul || exit /b 1
copy /y installer\instalar.ps1 dist >nul || exit /b 1
powershell -NoProfile -Command "Compress-Archive -Path dist\* -DestinationPath dist\presence_instalador.zip -Force" || exit /b 1
echo Listo: dist\presence_instalador.zip
