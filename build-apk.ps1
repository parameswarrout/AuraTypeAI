param(
    [switch]$Install,
    [switch]$Launch
)

$ErrorActionPreference = "Stop"
$scriptDir = Split-Path -Parent $MyInvocation.MyCommand.Path
Set-Location $scriptDir

if (-not $env:ANDROID_HOME -and -not $env:ANDROID_SDK_ROOT) {
    $defaultSdk = "$env:LOCALAPPDATA\Android\Sdk"
    if (Test-Path $defaultSdk) {
        $env:ANDROID_HOME = $defaultSdk
    }
}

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

if ($Install -or $Launch) {
    $adb = Get-Command adb -ErrorAction SilentlyContinue | Select-Object -ExpandProperty Source
    if (-not $adb) {
        $candidates = @(
            "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe",
            "$env:ANDROID_HOME\platform-tools\adb.exe",
            "$env:ANDROID_SDK_ROOT\platform-tools\adb.exe"
        )
        $adb = $candidates | Where-Object { $_ -and (Test-Path $_) } | Select-Object -First 1
    }
    if (-not $adb) {
        throw "adb.exe not found. Add Android SDK platform-tools to PATH or set ANDROID_HOME."
    }

    Write-Host "Installing APK onto connected device..."
    & $adb install -r $outApk
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

    if ($Launch) {
        Write-Host "Launching AuraType AI..."
        & $adb shell am start -n com.glowwrite.app/.MainActivity
    }
}
