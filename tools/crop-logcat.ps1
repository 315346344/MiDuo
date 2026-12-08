# Capture Douyin crop-fill diagnostics. Requires USB debugging + authorized PC.
$ErrorActionPreference = "Stop"
$adb = Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"
if (-not (Test-Path $adb)) { throw "adb not found: $adb" }

Write-Host "Devices:"
& $adb devices -l
$out = Join-Path $PSScriptRoot "..\crop-logcat.txt"
& $adb logcat -c
Write-Host "Cleared logcat. Open Douyin, enable crop-fill, play one video ~15s..."
Write-Host "Press Ctrl+C when done; logs will be in $out"
& $adb logcat -v time MiDuo-Crop:W MyHyperModifier:W SoftGlassNav:W *:S | Tee-Object -FilePath $out
