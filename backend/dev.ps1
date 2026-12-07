# Arranca el backend en desarrollo cargando las variables de ../.env (PowerShell).
# Uso, desde la carpeta backend:  .\dev.ps1
Get-Content "$PSScriptRoot\..\.env" | ForEach-Object {
    $line = $_.Trim()
    if ($line -eq '' -or $line.StartsWith('#')) { return }
    $name, $value = $line -split '=', 2
    # Quita comentarios al final de la línea y espacios
    $value = ($value -replace '\s+#.*$', '').Trim()
    [Environment]::SetEnvironmentVariable($name.Trim(), $value, 'Process')
}
$env:COOKIE_SECURE = 'false'
& "$PSScriptRoot\gradlew.bat" bootRun
