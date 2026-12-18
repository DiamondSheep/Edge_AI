param(
    [ValidateSet('ModelScope', 'HuggingFace')]
    [string]$Source = 'ModelScope',
    [ValidateSet('0.8B', '2B', '4B', 'All')]
    [string]$Model = '0.8B',
    [ValidateSet('Q4_0', 'Q4_K_M', 'Q8_0', 'All')]
    [string]$Quant = 'Q4_0',
    [string]$ModelDir = '',
    [switch]$WithVision,
    [switch]$SkipHashCheck
)

$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

if (-not $ModelDir) { $ModelDir = $script:ModelDir }
if (-not (Test-Path -LiteralPath $ModelDir)) {
    New-Item -ItemType Directory -Force -Path $ModelDir | Out-Null
}

$curl = Get-Command 'curl.exe' -ErrorAction SilentlyContinue
if (-not $curl) { throw 'curl.exe was not found on PATH.' }

$catalog = @{
    '0.8B' = @{
        Repo = 'unsloth/Qwen3.5-0.8B-GGUF'
        Quants = @{
            'Q4_0' = [pscustomobject]@{
                File   = 'Qwen3.5-0.8B-Q4_0.gguf'
                Size   = [int64]507154688
                Sha256 = '444406ddd926550c724ec18d5120a9d40ded44908a063b0e66e9a7e5464c652c'
            }
            'Q4_K_M' = [pscustomobject]@{
                File   = 'Qwen3.5-0.8B-Q4_K_M.gguf'
                Size   = [int64]532517120
                Sha256 = 'bd258782e35f7f458f8aced1adc053e6e92e89bc735ba3be89d38a06121dc517'
            }
            'Q8_0' = [pscustomobject]@{
                File   = 'Qwen3.5-0.8B-Q8_0.gguf'
                Size   = [int64]811843840
                Sha256 = '0ad885ffd4bb022fc4f0d33a3308fa108ef8613159d3b3a67e23abca056b7a6c'
            }
        }
        Vision = [pscustomobject]@{
            RemoteName = 'mmproj-F16.gguf'
            LocalName  = 'mmproj-F16.gguf'
            Size       = [int64]204987232
            Sha256     = '56e4c6cfe73b0c82e3e82bc518d7591997e61d81f723fc41a586f4fa69ea2453'
        }
    }
    '2B' = @{
        Repo = 'unsloth/Qwen3.5-2B-GGUF'
        Quants = @{
            'Q4_0' = [pscustomobject]@{
                File   = 'Qwen3.5-2B-Q4_0.gguf'
                Size   = [int64]0
                Sha256 = ''
            }
            'Q4_K_M' = [pscustomobject]@{
                File   = 'Qwen3.5-2B-Q4_K_M.gguf'
                Size   = [int64]1280835840
                Sha256 = 'aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223'
            }
            'Q8_0' = [pscustomobject]@{
                File   = 'Qwen3.5-2B-Q8_0.gguf'
                Size   = [int64]2012012800
                Sha256 = '1b04acba824817554f4ce23639bc8495ff70453b8fcb047900c731521021f2c1'
            }
        }
        Vision = [pscustomobject]@{
            RemoteName = 'mmproj-F16.gguf'
            LocalName  = 'mmproj-F16-2B.gguf'
            Size       = [int64]0
            Sha256     = ''
        }
    }
    '4B' = @{
        Repo = 'unsloth/Qwen3.5-4B-GGUF'
        Quants = @{
            'Q4_0' = [pscustomobject]@{
                File   = 'Qwen3.5-4B-Q4_0.gguf'
                Size   = [int64]2583221408
                Sha256 = '298fcb5fe7a77ccc79745ae24751560c5ac56874caff4bb39b1f2055bd72b8bb'
            }
            'Q4_K_M' = [pscustomobject]@{
                File   = 'Qwen3.5-4B-Q4_K_M.gguf'
                Size   = [int64]2740937888
                Sha256 = '00fe7986ff5f6b463e62455821146049db6f9313603938a70800d1fb69ef11a4'
            }
            'Q8_0' = [pscustomobject]@{
                File   = 'Qwen3.5-4B-Q8_0.gguf'
                Size   = [int64]4482403488
                Sha256 = '10cc391b403021dd11c614679d2fd92f611c3681d29e29651b717316965d61e1'
            }
        }
        Vision = [pscustomobject]@{
            RemoteName = 'mmproj-F16.gguf'
            LocalName  = 'mmproj-F16-4B.gguf'
            Size       = [int64]672423616
            Sha256     = 'cd88edcf8d031894960bb0c9c5b9b7e1fea6ebee02b9f7ce925a00d12891f864'
        }
    }
}

$selectedModels = if ($Model -eq 'All') { @('0.8B', '2B', '4B') } else { @($Model) }
$selectedQuants = if ($Quant -eq 'All') { @('Q4_0', 'Q4_K_M', 'Q8_0') } else { @($Quant) }

Write-Host "Source   : $Source" -ForegroundColor Cyan
Write-Host "ModelDir : $ModelDir" -ForegroundColor Cyan
Write-Host "Models   : $($selectedModels -join ', ')" -ForegroundColor Cyan
Write-Host "Quants   : $($selectedQuants -join ', ')" -ForegroundColor Cyan

foreach ($modelKey in $selectedModels) {
    $entry = $catalog[$modelKey]
    $baseUrl = if ($Source -eq 'HuggingFace') {
        "https://huggingface.co/$($entry.Repo)/resolve/main"
    } else {
        "https://modelscope.cn/models/$($entry.Repo)/resolve/master"
    }

    $targets = @()
    foreach ($quantKey in $selectedQuants) {
        $q = $entry.Quants[$quantKey]
        $targets += [pscustomobject]@{
            Label      = "$modelKey / $quantKey"
            RemoteName = $q.File
            LocalName  = $q.File
            Size       = $q.Size
            Sha256     = $q.Sha256
        }
    }
    if ($WithVision) {
        $targets += [pscustomobject]@{
            Label      = "$modelKey / vision"
            RemoteName = $entry.Vision.RemoteName
            LocalName  = $entry.Vision.LocalName
            Size       = $entry.Vision.Size
            Sha256     = $entry.Vision.Sha256
        }
    }

    Write-Host ''
    Write-Host "[$modelKey] Repository: $($entry.Repo)" -ForegroundColor Cyan

    foreach ($target in $targets) {
        $dest = Join-Path $ModelDir $target.LocalName
        if (Test-Path -LiteralPath $dest) {
            $existing = Get-Item -LiteralPath $dest
            if ($target.Size -eq 0 -or $existing.Length -eq $target.Size) {
                Write-Host "[skip] $($target.LocalName) already present ($([math]::Round($existing.Length / 1MB, 1)) MiB)" -ForegroundColor Green
                continue
            }
            Write-Host "[resume] $($target.LocalName) existing size $($existing.Length) bytes" -ForegroundColor Yellow
        }

        $url = $baseUrl + '/' + $target.RemoteName
        $resume = (Test-Path -LiteralPath $dest) -and ((Get-Item -LiteralPath $dest).Length -gt 0)
        $curlArgs = @('-L', '--fail', '--retry', '5', '--retry-delay', '2', '--connect-timeout', '20', '-o', $dest)
        if ($resume) { $curlArgs += @('-C', '-') }
        $curlArgs += $url

        Write-Host "[$($target.Label)] $($target.LocalName) <- $url"
        & $curl.Source @curlArgs
        if ($LASTEXITCODE -ne 0 -and $resume) {
            Write-Warning "Resume failed for $($target.LocalName); retrying from byte 0."
            $plainArgs = @('-L', '--fail', '--retry', '5', '--retry-delay', '2', '--connect-timeout', '20', '-o', $dest, $url)
            & $curl.Source @plainArgs
        }
        if ($LASTEXITCODE -ne 0) {
            throw "curl failed with exit code $LASTEXITCODE for $url"
        }

        $download = Get-Item -LiteralPath $dest
        if ($target.Size -gt 0 -and $download.Length -ne $target.Size) {
            throw "Size mismatch for $($target.LocalName): got $($download.Length), expected $($target.Size)."
        }
        if ($target.Sha256) {
            if (-not $SkipHashCheck) {
                Write-Host "[verify] SHA-256 $($target.LocalName)"
                $hash = (Get-FileHash -LiteralPath $dest -Algorithm SHA256).Hash.ToLowerInvariant()
                if ($hash -ne $target.Sha256) {
                    throw "SHA-256 mismatch for $($target.LocalName). Got $hash; expected $($target.Sha256)."
                }
            }
        } else {
            Write-Warning "No pinned SHA-256 for $($target.LocalName); size/hash verification skipped."
        }
        Write-Host "[ok] $($target.LocalName) ($([math]::Round($download.Length / 1MB, 1)) MiB)" -ForegroundColor Green
    }
}

Write-Host ''
Write-Host 'Model files are ready on D drive. Next steps:' -ForegroundColor Cyan
Write-Host "  1) .\scripts\push-model.ps1 -Model $Model -Quant $Quant"
Write-Host '  2) In the phone app, choose the same model and quantization.'
Write-Host '  3) Tap 下载模型 to prepare local GGUF, then tap 加载模型.'