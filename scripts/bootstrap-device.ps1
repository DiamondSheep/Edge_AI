param(
    [ValidateSet('ModelScope', 'HuggingFace')]
    [string]$Source = 'ModelScope',
    [ValidateSet('0.8B', '2B', '4B', 'All')]
    [string]$Model = '0.8B',
    [ValidateSet('Q4_0', 'Q4_K_M', 'Q8_0', 'All')]
    [string]$Quant = 'Q4_0',
    [switch]$WithVision,
    [switch]$SkipBuild
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

if (-not $SkipBuild) {
    & (Join-Path $PSScriptRoot 'build-apk.ps1')
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}

& (Join-Path $PSScriptRoot 'deploy-apk.ps1')
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

& (Join-Path $PSScriptRoot 'download-model.ps1') -Source $Source -Model $Model -Quant $Quant -ModelDir $script:ModelDir -WithVision:$WithVision
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

& (Join-Path $PSScriptRoot 'push-model.ps1') -Model $Model -Quant $Quant -ModelDir $script:ModelDir
exit $LASTEXITCODE