param(
    [ValidateSet("test", "build", "install-emu", "test-kahoot", "inspect-live", "logs")]
    [string]$Action = "build",
    [string]$Mode = "ROBOT_RUN_SAFE_ZONE",
    [int]$TargetPct = 80,
    [string]$Device = "emulator-5554"
)

$ErrorActionPreference = "Stop"
$ProjectRoot = Split-Path -Parent $PSScriptRoot

# Auto-detect JDK 17/21 without hardcoded user paths
if (-not $env:JAVA_HOME -or -not (Test-Path (Join-Path $env:JAVA_HOME "bin\java.exe"))) {
    $jdkCandidates = @(
        (Get-ChildItem "$env:USERPROFILE\.jdks" -Directory -ErrorAction SilentlyContinue | Sort-Object Name -Descending | Select-Object -ExpandProperty FullName),
        (Get-ChildItem "C:\Program Files\Java" -Directory -Filter "jdk-2*" -ErrorAction SilentlyContinue | Select-Object -ExpandProperty FullName),
        (Get-ChildItem "C:\Program Files\Java" -Directory -Filter "jdk-17*" -ErrorAction SilentlyContinue | Select-Object -ExpandProperty FullName),
        (Get-ChildItem "C:\Program Files\Eclipse Adoptium" -Directory -ErrorAction SilentlyContinue | Sort-Object Name -Descending | Select-Object -ExpandProperty FullName)
    ) | Where-Object { $_ -and (Test-Path (Join-Path $_ "bin\java.exe")) }
    if ($jdkCandidates.Count -gt 0) {
        $env:JAVA_HOME = $jdkCandidates[0]
    }
}

# Auto-detect adb without hardcoded user paths
$adbCmd = Get-Command adb -ErrorAction SilentlyContinue
$Adb = if ($adbCmd) {
    $adbCmd.Source
} elseif ($env:ANDROID_HOME -and (Test-Path "$env:ANDROID_HOME\platform-tools\adb.exe")) {
    "$env:ANDROID_HOME\platform-tools\adb.exe"
} elseif (Test-Path "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe") {
    "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
} else {
    "adb"
}

Set-Location $ProjectRoot

switch ($Action) {
    "test" {
        .\gradlew.bat testDebugUnitTest --no-daemon
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    }
    "build" {
        .\gradlew.bat testDebugUnitTest assembleRelease --no-daemon
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
        $verLine = Select-String -Path "app\build.gradle.kts" -Pattern 'versionName\s*=\s*"([^"]+)"' | Select-Object -First 1
        $ver = if ($verLine) { $verLine.Matches[0].Groups[1].Value } else { "dev" }
        $outApk = Join-Path $ProjectRoot "KorectAsistent-v$ver.apk"
        Copy-Item "app\build\outputs\apk\release\app-release.apk" $outApk -Force
        Write-Host "Hotovo: $outApk" -ForegroundColor Green
    }
    "install-emu" {
        $apk = Get-ChildItem -Path $ProjectRoot -Filter "KorectAsistent-v*.apk" | Sort-Object LastWriteTime -Descending | Select-Object -First 1
        if (-not $apk) { throw "Nejprve spusť .\dev.bat build" }
        & $Adb -s $Device install -r $apk.FullName
        & $Adb -s $Device shell am start -n cz.korectasistent.app/.MainActivity
    }
    "test-kahoot" {
        Write-Host "Spouštím E2E test módu $Mode (cíl $TargetPct %) na $Device..." -ForegroundColor Cyan
        & $Adb -s $Device shell am force-stop cz.korectasistent.app
        & $Adb -s $Device shell am start -n cz.korectasistent.app/.MainActivity --es test_mode $Mode --ei target_pct $TargetPct
    }
    "inspect-live" {
        Write-Host "Otevírám DOM inspektor na $Device..." -ForegroundColor Cyan
        & $Adb -s $Device shell am force-stop cz.korectasistent.app
        & $Adb -s $Device shell am start -n cz.korectasistent.app/.MainActivity --es inspect_url "https://kahoot.it/"
    }
    "logs" {
        & $Adb -s $Device logcat -s KorectAsistentDOM:I KorectAsistentTest:I AndroidRuntime:E
    }
}
