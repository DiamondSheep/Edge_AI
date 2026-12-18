param(
    [string]$Serial = '',
    [switch]$Clear
)

. (Join-Path $PSScriptRoot 'env.ps1')
$adbScript = Join-Path $PSScriptRoot 'adb.ps1'
$common = @()
if ($Serial) { $common = @('-s', $Serial) }
if ($Clear) { & $adbScript @common logcat -c }

& $adbScript @common logcat -v time GenieXDemo:D GenieXSdk:D AndroidRuntime:E '*:S'