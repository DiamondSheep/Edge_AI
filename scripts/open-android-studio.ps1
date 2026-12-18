$ErrorActionPreference = 'Stop'
. (Join-Path $PSScriptRoot 'env.ps1')

$candidates = @(
    'D:\software\Android\android-studio\bin\studio64.exe',
    'C:\Program Files\Android\Android Studio\bin\studio64.exe'
)
$studio = $candidates | Where-Object { Test-Path -LiteralPath $_ } | Select-Object -First 1
if (-not $studio) {
    throw 'Android Studio studio64.exe was not found.'
}

Start-Process -FilePath $studio -ArgumentList ('"' + $script:ProjectRoot + '"') -WindowStyle Normal
Write-Host "Opened Android Studio for $script:ProjectRoot"