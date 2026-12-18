param(
    [switch]$Release,
    [Parameter(ValueFromRemainingArguments = $true)]
    [string[]]$GradleArgs
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

$task = if ($Release) { ':app:assembleRelease' } else { ':app:assembleDebug' }
$gradle = Join-Path $script:ProjectRoot 'gradlew.bat'
$allArgs = @($task) + $GradleArgs

Push-Location -LiteralPath $script:ProjectRoot
try {
    & $gradle @allArgs
    $code = $LASTEXITCODE
} finally {
    Pop-Location
}
if ($code -ne 0) {
    Write-Error "Gradle build failed with exit code $code"
    exit $code
}

$variant = if ($Release) { 'release' } else { 'debug' }
$builtApk = Join-Path $script:ProjectRoot "app\build\outputs\apk\$variant\edge_ai-$variant.apk"
if (-not (Test-Path -LiteralPath $builtApk)) {
    Write-Error "Expected APK not found: $builtApk"
    exit 1
}
$distDir = Join-Path $script:ProjectRoot 'dist'
New-Item -ItemType Directory -Force -Path $distDir | Out-Null
$apk = Join-Path $distDir "edge_ai-$variant.apk"
Copy-Item -LiteralPath $builtApk -Destination $apk -Force
Write-Host "APK: $apk"
Get-Item -LiteralPath $apk | Select-Object FullName, Length, LastWriteTime
