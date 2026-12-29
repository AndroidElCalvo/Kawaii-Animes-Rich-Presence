# Presencia de Discord para Kawaii Animes

Muestra en Discord lo que estás viendo en la app de escritorio Kawaii Animes (Windows). Es un complemento no oficial, sin relación con los autores de la app.

## Funciones

- Título, temporada, episodio, póster y progreso en tu estado de Discord.
- Botón en los controles del reproductor para activar o desactivar la presencia.
- Historial local del tiempo visto.
- La presencia se quita al cerrar el reproductor o tras 5 minutos en pausa.

## Preview

<p align="center">
  <img src="preview.png" width="500" alt="Kawaii Animes Discord Rich Presence Preview">
</p>

## Requisitos

- Windows de 64 bits, con la app Kawaii Animes instalada
- [Rust](https://rustup.rs)
- JDK 17 o más nuevo (`javac` y `jar` en el PATH)
- [Zig](https://ziglang.org) (`winget install -e --id zig.zig`)

## Compilar

```
compilar.bat
```

Si la app no está en `%LOCALAPPDATA%\Kawaii Animes`, pasa la ruta de su carpeta `app`:

```
compilar.bat "D:\ruta\Kawaii Animes\app"
```

## Instalar

Cierra la app y ejecuta `installer\instalar_presencia.exe`. Si la app está en otra carpeta, pasa como argumento la carpeta raíz (la que contiene `app`).

El instalador copia `presence.jar` a la app y modifica `Kawaii Animes.cfg`. La primera vez guarda el original como `Kawaii Animes.cfg.bak`. Para desinstalar, restaura ese archivo y borra `presence.jar`. Una actualización de la app puede requerir reinstalar o romper el parche.

## Estructura

| Ruta | Contenido |
| --- | --- |
| `presence/` | DLL en Rust: lee mpv y la base de datos, y habla con Discord |
| `launcher/src/` | Arranque en Java y botón de Discord |
| `launcher/patched/` | Clase de la app con el botón insertado (solo binario) |
| `installer/` | Instalador en C |
| `probar_mpv.py` | Diagnóstico de llamadas a libmpv (`pip install frida`) |

`launcher/patched/.../CommonPlayerControlsKt.class` es una clase de Kawaii Animes modificada para llamar a `DiscordToggle.render`. No hay código fuente de ese archivo.

## Datos y privacidad

Todo se guarda en `%APPDATA%\KawaiiAnimes`: `historial.db`, `resumen.txt`, `latest.log` y `presence.off`. El log incluye los títulos que ves y actualmente escribe una línea de diagnóstico por segundo.

Se hacen consultas a Discord y AniList (se envía el nombre del anime). La imagen del póster se sirve a través de wsrv.nl.

## Créditos

La licencia de los iconos está en `launcher/res/ICONS_LICENSE`.
