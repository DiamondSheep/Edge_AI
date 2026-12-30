param(
    [string]$Apk = '',
    [string]$Serial = ''
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

if (-not $Apk) {
    $Apk = Join-Path $script:ProjectRoot 'dist\edge_ai-debug.apk'
}
if (-not (Test-Path -LiteralPath $Apk)) {
    throw "APK not found: $Apk. Run scripts\build-apk.ps1 first."
}
$Apk = (Resolve-Path -LiteralPath $Apk).Path

$adbScript = Join-Path $PSScriptRoot 'adb.ps1'
$common = @()
if ($Serial) { $common = @('-s', $Serial) }

Write-Host "Installing $Apk ..."
& $adbScript @common install --no-incremental -r -t $Apk
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Write-Host 'Launching com.modelforphone.qwen35/.MainActivity ...'
& $adbScript @common shell am start -n 'com.modelforphone.qwen35/.MainActivity'
exit $LASTEXITCODE
