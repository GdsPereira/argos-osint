param(
    [switch]$Install,
    [string]$Device = ""
)

$ErrorActionPreference = "Stop"

$RepoRoot = Split-Path -Parent $PSScriptRoot
$MobileDir = Join-Path $RepoRoot "mobile"

if (-not $env:JAVA_HOME -or -not (Test-Path $env:JAVA_HOME)) {
    $candidates = @(
        "C:\Users\GP\.jdks\jbr-21.0.11",
        "C:\Program Files\Eclipse Adoptium\jdk-21",
        "C:\Program Files\Java\jdk-21"
    )
    foreach ($c in $candidates) {
        if (Test-Path $c) { $env:JAVA_HOME = $c; break }
    }
}

if (-not $env:ANDROID_HOME -or -not (Test-Path $env:ANDROID_HOME)) {
    $sdkCandidates = @(
        "$env:LOCALAPPDATA\Android\Sdk",
        "C:\Android\Sdk"
    )
    foreach ($s in $sdkCandidates) {
        if (Test-Path $s) { $env:ANDROID_HOME = $s; break }
    }
}

Write-Host "[Argos] JAVA_HOME=$($env:JAVA_HOME)" -ForegroundColor Cyan
Write-Host "[Argos] ANDROID_HOME=$($env:ANDROID_HOME)" -ForegroundColor Cyan

Push-Location $MobileDir
try {
    Write-Host "[Argos] Running JVM Unit Tests..." -ForegroundColor Yellow
    & .\gradlew.bat testDebugUnitTest
    if ($LASTEXITCODE -ne 0) { throw "Unit tests failed with exit code $LASTEXITCODE" }

    Write-Host "[Argos] Building Debug APK..." -ForegroundColor Yellow
    & .\gradlew.bat assembleDebug
    if ($LASTEXITCODE -ne 0) { throw "APK build failed with exit code $LASTEXITCODE" }
} finally {
    Pop-Location
}

$ApkPath = Join-Path $MobileDir "app\build\outputs\apk\debug\app-debug.apk"
if (-not (Test-Path $ApkPath)) {
    throw "APK not found at $ApkPath"
}

$ApkSizeMb = [math]::Round((Get-Item $ApkPath).Length / 1MB, 2)
Write-Host "[Argos] APK built: $ApkPath ($ApkSizeMb MB)" -ForegroundColor Green

if ($Install) {
    $AdbPath = Join-Path $env:ANDROID_HOME "platform-tools\adb.exe"
    if (-not (Test-Path $AdbPath)) { throw "adb.exe not found at $AdbPath" }

    $argsPrefix = @()
    if ($Device) { $argsPrefix = @("-s", $Device) }

    Write-Host "[Argos] Installing APK via ADB..." -ForegroundColor Yellow
    & $AdbPath @argsPrefix install -r $ApkPath
    if ($LASTEXITCODE -ne 0) { throw "ADB install failed with exit code $LASTEXITCODE" }

    Write-Host "[Argos] Launching MainActivity..." -ForegroundColor Yellow
    & $AdbPath @argsPrefix shell am start -n "com.argos.netlite/.MainActivity"
}
