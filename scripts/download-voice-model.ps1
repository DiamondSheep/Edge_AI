param(
    [string]$VoiceModelDir = '',
    [string]$ProxyPrefix = ''
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

if (-not $VoiceModelDir) {
    $VoiceModelDir = Join-Path $script:ModelDir 'voice-input'
}
New-Item -ItemType Directory -Force -Path $VoiceModelDir | Out-Null

$curl = Get-Command 'curl.exe' -ErrorAction SilentlyContinue
if (-not $curl) { throw 'curl.exe was not found on PATH.' }

$modelArchiveName = 'sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2'
$modelUrl = 'https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/' + $modelArchiveName
$vadUrl = 'https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx'
if ($ProxyPrefix) {
    $prefix = $ProxyPrefix.TrimEnd('/') + '/'
    $modelUrl = $prefix + $modelUrl
    $vadUrl = $prefix + $vadUrl
}

$modelFile = Join-Path $VoiceModelDir 'model.int8.onnx'
$tokensFile = Join-Path $VoiceModelDir 'tokens.txt'
$vadFile = Join-Path $VoiceModelDir 'silero_vad.onnx'
$archiveFile = Join-Path $VoiceModelDir $modelArchiveName

function Invoke-Download {
    param([string]$Url, [string]$Destination)
    if ((Test-Path -LiteralPath $Destination) -and ((Get-Item -LiteralPath $Destination).Length -gt 0)) {
        Write-Host "[skip] $([IO.Path]::GetFileName($Destination)) already present" -ForegroundColor Green
        return
    }
    Write-Host "[download] $Url" -ForegroundColor Cyan
    & $curl.Source -L --fail --retry 5 --retry-delay 2 --connect-timeout 30 -o $Destination $Url
    if ($LASTEXITCODE -ne 0) { throw "curl failed with exit code $LASTEXITCODE for $Url" }
}

if (-not ((Test-Path -LiteralPath $modelFile) -and (Get-Item -LiteralPath $modelFile).Length -eq 239233841)) {
    Invoke-Download -Url $modelUrl -Destination $archiveFile
    if ((Get-Item -LiteralPath $archiveFile).Length -ne 163002883) {
        throw "Unexpected SenseVoice archive size: $((Get-Item -LiteralPath $archiveFile).Length)"
    }
    $tar = Get-Command 'tar.exe' -ErrorAction SilentlyContinue
    if (-not $tar) { throw 'tar.exe was not found on PATH.' }
    $extractDir = Join-Path $VoiceModelDir '_sensevoice_extract'
    if (Test-Path -LiteralPath $extractDir) {
        Remove-Item -LiteralPath $extractDir -Recurse -Force
    }
    New-Item -ItemType Directory -Force -Path $extractDir | Out-Null
    & $tar.Source -xjf $archiveFile -C $extractDir
    if ($LASTEXITCODE -ne 0) { throw 'Failed to extract SenseVoice archive.' }
    $modelFolder = Join-Path $extractDir 'sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17'
    Copy-Item -LiteralPath (Join-Path $modelFolder 'model.int8.onnx') -Destination $modelFile -Force
    Copy-Item -LiteralPath (Join-Path $modelFolder 'tokens.txt') -Destination $tokensFile -Force
    foreach ($extra in @('LICENSE', 'README.md')) {
        $extraPath = Join-Path $modelFolder $extra
        if (Test-Path -LiteralPath $extraPath) {
            Copy-Item -LiteralPath $extraPath -Destination (Join-Path $VoiceModelDir $extra) -Force
        }
    }
    Remove-Item -LiteralPath $extractDir -Recurse -Force
}

if (-not ((Test-Path -LiteralPath $vadFile) -and (Get-Item -LiteralPath $vadFile).Length -eq 643854)) {
    Invoke-Download -Url $vadUrl -Destination $vadFile
    if ((Get-Item -LiteralPath $vadFile).Length -ne 643854) {
        throw "Unexpected Silero VAD size: $((Get-Item -LiteralPath $vadFile).Length)"
    }
}

foreach ($required in @($modelFile, $tokensFile, $vadFile)) {
    if (-not (Test-Path -LiteralPath $required)) {
        throw "Voice model file missing: $required"
    }
}

Write-Host ''
Write-Host "Voice model ready: $VoiceModelDir" -ForegroundColor Green
Write-Host 'Next: .\scripts\push-voice-model.ps1'
