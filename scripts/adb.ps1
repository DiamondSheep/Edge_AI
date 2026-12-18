# Thin ADB wrapper. It normally invokes platform-tools\adb.exe directly.
# If Windows cannot resolve the current user's .android profile directory
# (for example inside a restricted sandbox), it falls back to a temporary
# workspace drive mapping.

. (Join-Path $PSScriptRoot 'env.ps1')

$adbExe = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
if (-not (Test-Path -LiteralPath $adbExe)) {
    Write-Error "adb.exe not found under $env:ANDROID_HOME\platform-tools"
    exit 1
}

$previousErrorAction = $ErrorActionPreference
$ErrorActionPreference = 'SilentlyContinue'
$directOutput = & $adbExe @args 2>$null
$directExit = $LASTEXITCODE
$ErrorActionPreference = $previousErrorAction
if ($directExit -eq 0) {
    $directOutput
    exit 0
}

$proxy = Join-Path $script:ProjectRoot '.adb-proxy'
New-Item -ItemType Directory -Force -Path $proxy | Out-Null

$usedDrives = @()
$ErrorActionPreference = 'SilentlyContinue'
$substLines = & subst 2>$null
$ErrorActionPreference = $previousErrorAction
foreach ($line in $substLines) {
    $textLine = $line.ToString().Trim()
    if ($textLine.Length -ge 2 -and $textLine[1] -eq ':') {
        $usedDrives += $textLine.Substring(0, 1).ToUpperInvariant()
    }
}

$driveLetter = $null
foreach ($letter in @('Z', 'Y', 'W', 'V', 'U', 'T', 'S', 'R', 'Q', 'P', 'O', 'N', 'M')) {
    if ($letter -notin $usedDrives) {
        $driveLetter = $letter
        break
    }
}
if (-not $driveLetter) {
    $directOutput
    exit $directExit
}

& subst ($driveLetter + ':') $proxy | Out-Null
$substExit = $LASTEXITCODE
if ($substExit -ne 0) {
    $directOutput
    exit $directExit
}

$mappedRoot = $driveLetter + ':\'
Push-Location -LiteralPath $mappedRoot
try {
    & $adbExe @args 2>&1
    $code = $LASTEXITCODE
} finally {
    Pop-Location
    & subst ($driveLetter + ':') /D | Out-Null
}
exit $code