# Downloads a portable JDK and the minimal Android SDK pieces used by build.cmd.
# Nothing is registered in the system: no PATH change, no registry write.
# Re-running is safe; packages already installed are skipped.
param(
    [string]$Dest = ''
)
$ErrorActionPreference = 'Stop'
$ProgressPreference = 'SilentlyContinue'

if (-not $Dest) {
    $Dest = if ($env:ANDROID_BUILD_TOOLS) { $env:ANDROID_BUILD_TOOLS } else { 'F:\Programs\android-build-tools' }
}

$baseUrl = 'https://dl.google.com/android/repository/'
$packages = @(
    @{
        Name   = 'jdk'
        Url    = 'https://aka.ms/download-jdk/microsoft-jdk-17.0.21.1-windows-x64.zip'
        Hash   = 'SHA256:a07e270f86aec056d9c2acf981eb64a38e30814dacfadbc5f80f31c55d5a4427'
        Target = "$Dest\jdk"
    },
    @{
        Name   = 'build-tools'
        Url    = "$($baseUrl)build-tools_r35_windows.zip"
        Hash   = 'SHA1:af059bb67cf7786f45ee0db85e2d24985df1b4b6'
        Target = "$Dest\android-sdk\build-tools\35.0.0"
    },
    @{
        Name   = 'platform'
        Url    = "$($baseUrl)platform-36_r02.zip"
        Hash   = 'SHA1:2c1a80dd4d9f7d0e6dd336ec603d9b5c55a6f576'
        Target = "$Dest\android-sdk\platforms\android-36"
    },
    @{
        Name   = 'platform-tools'
        Url    = "$($baseUrl)platform-tools_r37.0.3-win.zip"
        Hash   = 'SHA1:7fea85bc18d0480bc81d3603952d666f49496e5a'
        Target = "$Dest\android-sdk\platform-tools"
    }
)

function Test-Hash([string]$Path, [string]$Expected) {
    $algo, $value = $Expected -split ':', 2
    $actual = (Get-FileHash -Path $Path -Algorithm $algo).Hash
    return $actual -ieq $value
}

# The JDK comes from the Microsoft CDN because GitHub release downloads are
# unreliable from mainland China; the hash is the one published by Microsoft.
# Both tools are pinned to System32 so a Git Bash PATH cannot swap in MSYS builds.
$curl = Join-Path $env:SystemRoot 'System32\curl.exe'
$tar = Join-Path $env:SystemRoot 'System32\tar.exe'
Write-Host "[info] toolchain root: $Dest"
New-Item -ItemType Directory -Force -Path $Dest | Out-Null

foreach ($pkg in $packages) {
    $marker = Join-Path $pkg.Target '.installed'
    if (Test-Path $marker) {
        Write-Host "[skip] $($pkg.Name) is already installed"
        continue
    }
    # Never overwrite a folder this script did not create.
    if (Test-Path $pkg.Target) {
        throw "target exists but was not installed by this script: $($pkg.Target)"
    }

    $downloadDir = Join-Path $Dest "_downloads\$($pkg.Name)"
    New-Item -ItemType Directory -Force -Path $downloadDir | Out-Null
    $zip = Join-Path $downloadDir 'archive.zip'

    if ((Test-Path $zip) -and -not (Test-Hash $zip $pkg.Hash)) {
        Remove-Item -Force $zip
    }
    if (-not (Test-Path $zip)) {
        Write-Host "[download] $($pkg.Name)"
        & $curl -L --fail --silent --show-error --retry 3 --retry-delay 3 -o $zip $pkg.Url
        if ($LASTEXITCODE -ne 0) {
            throw "download failed: $($pkg.Name)"
        }
    }
    if (-not (Test-Hash $zip $pkg.Hash)) {
        throw "checksum mismatch: $($pkg.Name)"
    }
    Write-Host "[verify] $($pkg.Name) checksum ok"

    $extractDir = Join-Path $downloadDir 'extracted'
    New-Item -ItemType Directory -Force -Path $extractDir | Out-Null
    & $tar -xf $zip -C $extractDir
    if ($LASTEXITCODE -ne 0) {
        throw "extract failed: $($pkg.Name)"
    }

    # Each archive wraps its content in a single top-level folder; unwrap it.
    $children = @(Get-ChildItem -Force $extractDir)
    $content = if ($children.Count -eq 1 -and $children[0].PSIsContainer) { $children[0].FullName } else { $extractDir }
    New-Item -ItemType Directory -Force -Path (Split-Path $pkg.Target -Parent) | Out-Null
    Move-Item $content $pkg.Target
    New-Item -ItemType File -Force -Path $marker | Out-Null
    Remove-Item -Recurse -Force $extractDir
    Write-Host "[ok] $($pkg.Name) -> $($pkg.Target)"
}

Write-Host ''
Write-Host '[check] toolchain self-test'
& "$Dest\jdk\bin\java.exe" -version
& "$Dest\android-sdk\platform-tools\adb.exe" version
& "$Dest\android-sdk\build-tools\35.0.0\aapt2.exe" version
Write-Host '[done] toolchain is ready'
