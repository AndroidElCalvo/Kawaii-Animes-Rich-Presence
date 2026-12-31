# Presencia de Discord para Kawaii Animes

Muestra en Discord lo que estás viendo en la app de escritorio Kawaii Animes (Windows). Es un complemento no oficial, sin relación con los autores de la app.

## Funciones

- Título, temporada, episodio, póster y progreso en tu estado de Discord.
- Botón en los controles del reproductor para activar o desactivar la presencia.
- Historial local del tiempo visto.
- La presencia se quita al salir del reproductor o tras 5 minutos en pausa.

## Preview

<p align="center">
  <img src="preview.png" width="500" alt="Kawaii Animes Discord Rich Presence Preview">
</p>

## Cómo funciona (sin DLL)

Esta versión no usa ninguna DLL ni ningún gancho nativo. `presence.jar` es
java puro y lee el estado del reproductor llamando directo al mismo
`PlatformPlayer` (el singleton de Koin) que usa Kawaii Animes por dentro, el
cual ya expone `getState()` con posición, duración y si está reproduciendo.
Todo lo demás (Discord, AniList, el historial) también es Java/JDBC puro.

Esto depende de que `com.darkdeveloper.kawaiianimes.ui.player.platform.PlatformPlayer`
siga existiendo con esa forma en la versión de la app que tengas instalada.
Si una actualización de Kawaii Animes cambia esas clases, `compilar.bat`
puede fallar o `PresenceWorker` puede no encontrar nunca el reproductor (verás
"Presence conectada a PlatformPlayer" solo si lo logró, revisa `latest.log`).

## Requisitos

- Windows de 64 bits, con la app Kawaii Animes instalada
- JDK 26 o más nuevo (`javac` y `jar` en el PATH)

Ya no hace falta Rust ni Zig.

## Compilar

```
compilar.bat
```

Si la app no está en `%LOCALAPPDATA%\Kawaii Animes`, pasa la ruta de su carpeta `app`:

```
compilar.bat "D:\ruta\Kawaii Animes\app"
```

Esto genera `dist\presence_instalador.zip` con `presence.jar`, `instalar.bat` e `instalar.ps1`.

## Instalar

Comparte `dist\presence_instalador.zip`. El usuario lo extrae en cualquier
carpeta, cierra la app y ejecuta `instalar.bat`. Si la app está en otra
carpeta, se le puede pasar como argumento la carpeta raíz (la que contiene
`app`): `instalar.bat "D:\ruta\Kawaii Animes"`.

No hay ningún `.exe`: `instalar.bat` solo llama a `instalar.ps1`
(PowerShell), que copia `presence.jar` a la app y modifica
`Kawaii Animes.cfg`. La primera vez guarda el original como
`Kawaii Animes.cfg.bak`. Para desinstalar, restaura ese archivo y borra
`presence.jar`. Una actualización de la app puede requerir reinstalar o
romper el parche.

## Estructura

| Ruta | Contenido |
| --- | --- |
| `launcher/src/` | Arranque, lectura del reproductor, Discord, AniList, historial — todo Java |
| `installer/` | Instalador en lotes/PowerShell |

El botón se agrega al arrancar: `PlayerPatcher` modifica en memoria los controles de la versión instalada, sin incluir clases de Kawaii Animes. Si una actualización cambia la barra superior, el reproductor sigue funcionando y solo falta el botón (ver `latest.log`). `compilar.bat` avisa si ya no encaja.

## Datos y privacidad

Todo se guarda en `%APPDATA%\KawaiiAnimes`: `historial.db`, `resumen.txt`, `latest.log` y `presence.off`. El log incluye los títulos que ves.

Se hacen consultas a Discord y AniList (se envía el nombre del anime). La imagen del póster se sirve a través de wsrv.nl.

## Créditos

Kawaii Animes
