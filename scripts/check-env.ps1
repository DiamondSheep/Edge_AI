$ErrorActionPreference = 'Continue'
. (Join-Path $PSScriptRoot 'env.ps1')

Write-Host '=== Project & Tools ===' -ForegroundColor Cyan
Write-Host "Project root : $script:ProjectRoot"
Write-Host "JAVA_HOME    : $env:JAVA_HOME"
Write-Host "ANDROID_HOME : $env:ANDROID_HOME"
Write-Host "Model dir    : $script:ModelDir"

$problems = New-Object System.Collections.Generic.List[string]

if ($env:JAVA_HOME -and (Test-Path -LiteralPath (Join-Path $env:JAVA_HOME 'bin\java.exe'))) {
    $javaLine = cmd /c ('"' + (Join-Path $env:JAVA_HOME 'bin\java.exe') + '" -version 2>&1') | Select-Object -First 1
    Write-Host "Java         : $javaLine"
} else {
    $problems.Add('JDK 21 / Android Studio JBR not found')
}

if ($env:ANDROID_HOME -and (Test-Path -LiteralPath (Join-Path $env:ANDROID_HOME 'platforms\android-36\android.jar'))) {
    Write-Host 'Android SDK  : API 36 platform present' -ForegroundColor Green
} else {
    $problems.Add('Android SDK platform android-36 not found')
}

$aapt2 = Join-Path $env:ANDROID_HOME 'build-tools\36.0.0\aapt2.exe'
if (Test-Path -LiteralPath $aapt2) {
    Write-Host "aapt2        : $aapt2"
} else {
    $problems.Add('Android build-tools 36.0.0 not found')
}

if (Test-Path -LiteralPath (Join-Path $script:ProjectRoot 'gradlew.bat')) {
    Write-Host 'Gradle       : gradlew.bat present'
} else {
    $problems.Add('gradlew.bat missing')
}

if (Test-Path -LiteralPath $script:ModelDir) {
    $driveRoot = [System.IO.Path]::GetPathRoot($script:ModelDir)
    $drive = [System.IO.DriveInfo]::new($driveRoot)
    $ggufs = @(Get-ChildItem -LiteralPath $script:ModelDir -Filter '*.gguf' -File -ErrorAction SilentlyContinue)
    Write-Host ('Model folder : ' + $script:ModelDir + ' | free ' + [math]::Round($drive.AvailableFreeSpace / 1GB, 1) + ' GB | GGUF files ' + $ggufs.Count)
    foreach ($file in $ggufs) {
        Write-Host ('  - ' + $file.Name + '  ' + [math]::Round($file.Length / 1MB, 1) + ' MiB')
    }
} else {
    Write-Host "Model folder : $script:ModelDir (not created yet)"
}

Write-Host ''
Write-Host '=== Connected Android Device ===' -ForegroundColor Cyan
$adbScript = Join-Path $PSScriptRoot 'adb.ps1'
$devicesOutput = (& $adbScript devices -l | Out-String)
$devicesOutput.Trim()
$match = [regex]::Match($devicesOutput, '(?m)^([A-Za-z0-9._:-]+)\s+device(?:\s|$)')
if (-not $match.Success) {
    $problems.Add('No authorized ADB device found. Enable USB debugging and accept the RSA prompt.')
} else {
    $serial = $match.Groups[1].Value
    $manufacturer = (& $adbScript -s $serial shell getprop ro.product.manufacturer | Out-String).Trim()
    $model = (& $adbScript -s $serial shell getprop ro.product.model | Out-String).Trim()
    $marketName = (& $adbScript -s $serial shell getprop ro.product.marketname | Out-String).Trim()
    $codename = (& $adbScript -s $serial shell getprop ro.product.device | Out-String).Trim()
    $socModel = (& $adbScript -s $serial shell getprop ro.soc.model | Out-String).Trim()
    $socManufacturer = (& $adbScript -s $serial shell getprop ro.soc.manufacturer | Out-String).Trim()
    $hardware = (& $adbScript -s $serial shell getprop ro.hardware | Out-String).Trim()
    $sdk = (& $adbScript -s $serial shell getprop ro.build.version.sdk | Out-String).Trim()
    $release = (& $adbScript -s $serial shell getprop ro.build.version.release | Out-String).Trim()
    $abi = (& $adbScript -s $serial shell getprop ro.product.cpu.abi | Out-String).Trim()

    $deviceName = if ($marketName) {
        $marketName
    } elseif ($model) {
        if ($manufacturer -and -not $model.StartsWith($manufacturer, [System.StringComparison]::OrdinalIgnoreCase)) {
            "$manufacturer $model"
        } else {
            $model
        }
    } else {
        'unknown'
    }

    $soc = if ($socModel) {
        if ($socManufacturer -and -not $socModel.StartsWith($socManufacturer, [System.StringComparison]::OrdinalIgnoreCase)) {
            "$socManufacturer $socModel"
        } else {
            $socModel
        }
    } elseif ($hardware) {
        $hardware
    } else {
        'unknown'
    }

    Write-Host "Serial       : $serial"
    Write-Host "Device       : $deviceName"
    Write-Host "Model        : $model"
    Write-Host "Codename     : $codename"
    Write-Host "Manufacturer : $manufacturer"
    Write-Host "SoC          : $soc"
    Write-Host "Android      : $release (API $sdk)"
    Write-Host "ABI          : $abi"
    if ($abi -and -not $abi.Contains('arm64-v8a')) {
        Write-Host 'Note: GenieX AAR bundles arm64-v8a native libraries; the connected device may be incompatible.' -ForegroundColor Yellow
    }
}

Write-Host ''
if ($problems.Count -eq 0) {
    Write-Host 'Environment check passed.' -ForegroundColor Green
    exit 0
}
Write-Host 'Environment check reported items:' -ForegroundColor Yellow
foreach ($item in $problems) { Write-Host ('  - ' + $item) -ForegroundColor Yellow }
exit 1