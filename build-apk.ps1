$ErrorActionPreference = "Stop"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $scriptDir

$gradle = Get-ChildItem "$env:USERPROFILE\.gradle\wrapper\dists\gradle-8.7-bin" -Recurse -Filter "gradle.bat" | Select-Object -First 1 -ExpandProperty FullName
if (-not $gradle) {
    throw "Gradle 8.7 not found in $env:USERPROFILE\.gradle\wrapper\dists"
}

& $gradle assembleDebug --no-daemon
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

$builtApk = Join-Path $scriptDir "app\build\outputs\apk\debug\app-debug.apk"
$outApk = Join-Path $scriptDir "GlowWrite.apk"
Copy-Item $builtApk $outApk -Force
Write-Host "Built APK ready at: $outApk"
