param(
    [ValidateSet('All', '0.8B', '2B', '4B')]
    [string]$Model = 'All',
    [ValidateSet('All', 'Q4_0', 'Q4_K_M', 'Q8_0')]
    [string]$Quant = 'Q4_0',
    [string]$ModelDir = '',
    [string]$Serial = ''
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

if (-not $ModelDir) { $ModelDir = $script:ModelDir }
if (-not (Test-Path -LiteralPath $ModelDir)) {
    throw "Model directory does not exist: $ModelDir"
}

$baseRemoteDir = '/sdcard/Android/data/com.modelforphone.qwen35/files/models'
$models = @{
    '0.8B' = @{
        Prefix    = 'Qwen3.5-0.8B'
        Auxiliary = 'mmproj-F16.gguf'
        Dirs      = @{
            'Q4_0'   = "$baseRemoteDir/qwen35-local"
            'Q4_K_M' = "$baseRemoteDir/qwen35-0.8b-q4_k_m"
            'Q8_0'   = "$baseRemoteDir/qwen35-0.8b-q8_0"
        }
    }
    '2B' = @{
        Prefix    = 'Qwen3.5-2B'
        Auxiliary = 'mmproj-F16-2B.gguf'
        Dirs      = @{
            'Q4_0'   = "$baseRemoteDir/qwen35-2b-q4_0"
            'Q4_K_M' = "$baseRemoteDir/qwen35-2b-q4_k_m"
            'Q8_0'   = "$baseRemoteDir/qwen35-2b-q8_0"
        }
    }
    '4B' = @{
        Prefix    = 'Qwen3.5-4B'
        Auxiliary = 'mmproj-F16-4B.gguf'
        Dirs      = @{
            'Q4_0'   = "$baseRemoteDir/qwen35-4b-local"
            'Q4_K_M' = "$baseRemoteDir/qwen35-4b-q4_k_m"
            'Q8_0'   = "$baseRemoteDir/qwen35-4b-q8_0"
        }
    }
}

$selectedModels = if ($Model -eq 'All') { @('0.8B', '2B', '4B') } else { @($Model) }
$selectedQuants = if ($Quant -eq 'All') { @('Q4_0', 'Q4_K_M', 'Q8_0') } else { @($Quant) }
$adbScript = Join-Path $PSScriptRoot 'adb.ps1'
$common = @()
if ($Serial) { $common = @('-s', $Serial) }

$pushedModels = @()
foreach ($modelKey in $selectedModels) {
    $entry = $models[$modelKey]
    foreach ($quantKey in $selectedQuants) {
        $mainName = "$($entry.Prefix)-$quantKey.gguf"
        $mainPath = Join-Path $ModelDir $mainName
        if (-not (Test-Path -LiteralPath $mainPath)) {
            if ($Model -ne 'All' -or $Quant -ne 'All') {
                throw "Required model file not found: $mainPath. Run scripts/download-model.ps1 -Model $modelKey -Quant $quantKey first."
            }
            Write-Warning "Skipping $modelKey / $quantKey because $mainName was not found in $ModelDir."
            continue
        }

        $remoteDir = $entry.Dirs[$quantKey]
        $files = @(Get-Item -LiteralPath $mainPath)
        $auxPath = Join-Path $ModelDir $entry.Auxiliary
        if (Test-Path -LiteralPath $auxPath) {
            $files += Get-Item -LiteralPath $auxPath
        }

        & $adbScript @common shell mkdir -p $remoteDir | Out-Null
        Write-Host "[$modelKey / $quantKey] Pushing $($files.Count) GGUF file(s) to $remoteDir" -ForegroundColor Cyan
        foreach ($file in $files) {
            Write-Host ("[push] " + $file.Name + " (" + [math]::Round($file.Length / 1MB, 1) + " MiB)")
            & $adbScript @common push $file.FullName ($remoteDir + '/' + $file.Name)
            if ($LASTEXITCODE -ne 0) {
                throw "adb push failed for $($file.Name). Make sure the app is installed and the device is authorized."
            }
        }
        $pushedModels += "$modelKey / $quantKey"
    }
}

if ($pushedModels.Count -eq 0) {
    throw "No matching model files found in $ModelDir. Run scripts/download-model.ps1 first."
}

& $adbScript @common shell am start -n 'com.modelforphone.qwen35/.MainActivity' | Out-Null
Write-Host ''
Write-Host ("Push complete: " + ($pushedModels -join ', ')) -ForegroundColor Green
Write-Host 'In the app:'
Write-Host '  1) Select the same model and quantization in the model dropdown.'
Write-Host '  2) Tap 下载模型 once; the app prepares the pushed local GGUF and shows progress.'
Write-Host '  3) After the button changes to 加载模型, tap it.'