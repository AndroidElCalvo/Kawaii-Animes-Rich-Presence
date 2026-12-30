param([string]$Root = (Join-Path $env:LOCALAPPDATA 'Kawaii Animes'))
$ErrorActionPreference = 'Stop'

try {
    $app = Join-Path $Root 'app'
    $cfg = Join-Path $app 'Kawaii Animes.cfg'
    $jar = Join-Path $PSScriptRoot 'presence.jar'
    if (-not (Test-Path -LiteralPath $cfg)) { throw 'No encontre app\Kawaii Animes.cfg' }
    if (-not (Test-Path -LiteralPath $jar)) { throw 'No encontre presence.jar. Extraiga todo el zip primero' }

    $text = [IO.File]::ReadAllText($cfg)
    $newline = if ($text.Contains("`r`n")) { "`r`n" } else { "`n" }
    $original = 'app.mainclass=com.darkdeveloper.kawaiianimes.MainKt'
    $first = $text.Contains($original)

    $out = $text.Replace($original, 'app.mainclass=Launcher').Replace('app.mainclass=Arrancador', 'app.mainclass=Launcher')
    $out = $out -replace 'app\.classpath=\$APPDIR\\(presence|presencia)\.jar\r?\n?', ''
    if (-not $out.Contains('app.mainclass=Launcher')) { throw 'No reconozco el archivo de configuracion' }

    $at = $out.IndexOf('app.classpath=')
    if ($at -lt 0) { $at = $out.IndexOf('app.mainclass=') }
    $out = $out.Insert($at, 'app.classpath=$APPDIR\presence.jar' + $newline)

    Copy-Item -LiteralPath $jar -Destination (Join-Path $app 'presence.jar') -Force
    if ($first) { Copy-Item -LiteralPath $cfg -Destination "$cfg.bak" -Force }
    [IO.File]::WriteAllText($cfg, $out, (New-Object Text.UTF8Encoding $false))

    foreach ($name in 'presence.dll', 'presencia.dll', 'presencia.jar') {
        $old = Join-Path $app $name
        if (Test-Path -LiteralPath $old) { Remove-Item -LiteralPath $old -Force }
    }

    $data = Join-Path $env:APPDATA 'KawaiiAnimes'
    New-Item -ItemType Directory -Path $data -Force | Out-Null
    $history = Join-Path $app 'presencia\historial.db'
    $target = Join-Path $data 'historial.db'
    if ((Test-Path -LiteralPath $history) -and -not (Test-Path -LiteralPath $target)) {
        Copy-Item -LiteralPath $history -Destination $target
    }

    Write-Host 'Listo, ya puede abrir Kawaii Animes.'
} catch {
    Write-Host "Error: $($_.Exception.Message). Cierre la app y vuelva a intentarlo"
    exit 1
}
