# Dot-source this file before running project tools:
#   . .\scripts\env.ps1

$script:ProjectRoot = Split-Path -Parent $PSScriptRoot
$script:ModelDir = if ($env:QWEN_MODEL_DIR) { $env:QWEN_MODEL_DIR } else { 'D:\Code\_model_path' }

$javaCandidates = @(
    $env:JAVA_HOME,
    'D:\software\Android\android-studio\jbr',
    'C:\Program Files\Android\Android Studio\jbr'
) | Where-Object { $_ -and (Test-Path -LiteralPath (Join-Path $_ 'bin\java.exe')) }

$sdkCandidates = @(
    $env:ANDROID_HOME,
    $env:ANDROID_SDK_ROOT,
    'C:\Users\63016\AppData\Local\Android\Sdk',
    (Join-Path $env:LOCALAPPDATA 'Android\Sdk')
) | Where-Object { $_ -and (Test-Path -LiteralPath (Join-Path $_ 'platforms')) }

if ($javaCandidates) {
    $env:JAVA_HOME = @($javaCandidates)[0]
    $env:Path = (Join-Path $env:JAVA_HOME 'bin') + ';' + $env:Path
}

if ($sdkCandidates) {
    $env:ANDROID_HOME = @($sdkCandidates)[0]
    $env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
    $env:Path = (Join-Path $env:ANDROID_HOME 'platform-tools') + ';' + (Join-Path $env:ANDROID_HOME 'emulator') + ';' + $env:Path
}

$env:QWEN_MODEL_DIR = $script:ModelDir
$env:Path = $script:ProjectRoot + ';' + $env:Path