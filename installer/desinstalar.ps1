param([string]$Root = (Join-Path $env:LOCALAPPDATA 'Kawaii Animes'))
$ErrorActionPreference = 'Stop'

try {
    $app = Join-Path $Root 'app'
    $cfg = Join-Path $app 'Kawaii Animes.cfg'
    if (-not (Test-Path -LiteralPath $cfg)) { throw 'No encontre app\Kawaii Animes.cfg' }

    $text = [IO.File]::ReadAllText($cfg)
    $out = $text.Replace('app.mainclass=Launcher', 'app.mainclass=com.darkdeveloper.kawaiianimes.MainKt')
    $out = $out -replace 'app\.classpath=\$APPDIR\\presence\.jar\r?\n?', ''
    [IO.File]::WriteAllText($cfg, $out, (New-Object Text.UTF8Encoding $false))

    $jar = Join-Path $app 'presence.jar'
    if (Test-Path -LiteralPath $jar) { Remove-Item -LiteralPath $jar -Force }

    Write-Host 'Listo, la presencia de Discord se desinstalo.'
} catch {
    Write-Host "Error: $($_.Exception.Message). Cierre la app y vuelva a intentarlo"
    exit 1
}
