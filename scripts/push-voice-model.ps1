param(
    [string]$VoiceModelDir = '',
    [string]$Serial = ''
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

if (-not $VoiceModelDir) {
    $VoiceModelDir = Join-Path $script:ModelDir 'voice-input'
}
if (-not (Test-Path -LiteralPath $VoiceModelDir)) {
    throw "Voice model directory does not exist: $VoiceModelDir"
}

$modelFile = Join-Path $VoiceModelDir 'model.int8.onnx'
$tokensFile = Join-Path $VoiceModelDir 'tokens.txt'
$vadFile = Join-Path $VoiceModelDir 'silero_vad.onnx'
$required = @(
    @{ Path = $modelFile; MinBytes = 200L * 1024L * 1024L; Name = 'model.int8.onnx' },
    @{ Path = $tokensFile; MinBytes = 1L; Name = 'tokens.txt' },
    @{ Path = $vadFile; MinBytes = 1L; Name = 'silero_vad.onnx' }
)
foreach ($item in $required) {
    if (-not (Test-Path -LiteralPath $item.Path) -or (Get-Item -LiteralPath $item.Path).Length -lt $item.MinBytes) {
        throw "Required voice model file missing or incomplete: $($item.Path). Run scripts/download-voice-model.ps1 first."
    }
}

$remoteDir = '/sdcard/Android/data/com.modelforphone.qwen35/files/models/voice-input'
$adbScript = Join-Path $PSScriptRoot 'adb.ps1'
$common = @()
if ($Serial) { $common = @('-s', $Serial) }

$previousErrorAction = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
try {
    & $adbScript @common shell mkdir -p $remoteDir *> $null
    if ($LASTEXITCODE -ne 0) {
        throw 'adb mkdir failed. Make sure the app is installed and the device is authorized.'
    }
    foreach ($item in $required) {
        $file = Get-Item -LiteralPath $item.Path
        Write-Host ("[push] " + $file.Name + " (" + [math]::Round($file.Length / 1MB, 1) + " MiB)")
        & $adbScript @common push $file.FullName ($remoteDir + '/' + $file.Name) *> $null
        if ($LASTEXITCODE -ne 0) {
            throw "adb push failed for $($file.Name). Make sure the app is installed and the device is authorized."
        }
    }
    & $adbScript @common shell am start -n 'com.modelforphone.qwen35/.MainActivity' *> $null
    if ($LASTEXITCODE -ne 0) {
        throw 'adb am start failed.'
    }
} finally {
    $ErrorActionPreference = $previousErrorAction
}
Write-Host ''
Write-Host "Voice model push complete: $remoteDir" -ForegroundColor Green
Write-Host 'In the app, tap the microphone button to enter voice input mode.'
