# Compiles, unit-tests, packages, signs and releases the APK without Gradle.
# Needs the toolchain installed by setup_toolchain.ps1.
param(
    [string]$Tools = ''
)
$ErrorActionPreference = 'Stop'

if (-not $Tools) {
    $Tools = if ($env:ANDROID_BUILD_TOOLS) { $env:ANDROID_BUILD_TOOLS } else { 'F:\Programs\android-build-tools' }
}
$jdk = "$Tools\jdk"
$buildTools = "$Tools\android-sdk\build-tools\35.0.0"
$androidJar = "$Tools\android-sdk\platforms\android-36\android.jar"
$root = Split-Path $PSScriptRoot -Parent
$src = "$root\src"
$out = "$PSScriptRoot\out"
$release = "$root\release"
$keystoreDir = "$PSScriptRoot\keystore"
$keystore = "$keystoreDir\release.jks"
$passwordFile = "$keystoreDir\password.txt"
$keyAlias = 'hongguo'

function Invoke-Tool {
    param([string]$What, [string]$Exe, [string[]]$Arguments)
    Write-Host "[build] $What"
    # Native tools report warnings on stderr; only the exit code decides success.
    $ErrorActionPreference = 'Continue'
    & $Exe @Arguments
    $code = $LASTEXITCODE
    if ($code -ne 0) {
        throw "$What failed with exit code $code"
    }
}

foreach ($required in "$jdk\bin\javac.exe", "$buildTools\aapt2.exe", "$buildTools\d8.bat",
        "$buildTools\zipalign.exe", "$buildTools\apksigner.bat", $androidJar) {
    if (-not (Test-Path $required)) {
        throw "missing toolchain file: $required (run setup_toolchain.cmd first)"
    }
}
$manifest = Get-Content -Raw "$src\AndroidManifest.xml"
$version = [regex]::Match($manifest, 'android:versionName="([^"]+)"').Groups[1].Value
if (-not $version) {
    throw 'android:versionName is missing from AndroidManifest.xml'
}

# d8.bat and apksigner.bat look up java through JAVA_HOME and PATH.
$env:JAVA_HOME = $jdk
$env:Path = "$jdk\bin;$env:Path"

if (Test-Path $out) {
    Remove-Item -Recurse -Force $out
}
foreach ($dir in 'test-classes', 'gen', 'classes', 'dex') {
    New-Item -ItemType Directory -Force -Path "$out\$dir" | Out-Null
}

$coreSources = @(Get-ChildItem "$src\java\local\hongguo\adskip\core" -Filter *.java |
    ForEach-Object { $_.FullName })
$testSources = @(Get-ChildItem "$src\test" -Recurse -Filter *.java | ForEach-Object { $_.FullName })
Invoke-Tool 'compile logic tests' "$jdk\bin\javac.exe" (
    @('-J-Duser.language=en', '-encoding', 'UTF-8', '--release', '8', '-d', "$out\test-classes") + $coreSources + $testSources)
foreach ($test in 'AdDetectorTest', 'SwipeGateTest') {
    Invoke-Tool "run $test" "$jdk\bin\java.exe" @('-ea', '-cp', "$out\test-classes", "local.hongguo.adskip.core.$test")
}

Invoke-Tool 'compile resources' "$buildTools\aapt2.exe" @('compile', '--dir', "$src\res", '-o', "$out\res.zip")
Invoke-Tool 'link resources' "$buildTools\aapt2.exe" @('link', '-o', "$out\base.apk", '-I', $androidJar,
    '--manifest', "$src\AndroidManifest.xml", '--java', "$out\gen", "$out\res.zip")
$appSources = @(Get-ChildItem "$src\java" -Recurse -Filter *.java | ForEach-Object { $_.FullName }) +
    @(Get-ChildItem "$out\gen" -Recurse -Filter *.java | ForEach-Object { $_.FullName })
Invoke-Tool 'compile app' "$jdk\bin\javac.exe" (
    @('-J-Duser.language=en', '-encoding', 'UTF-8', '--release', '8', '-classpath', $androidJar, '-d', "$out\classes") + $appSources)
Invoke-Tool 'package classes' "$jdk\bin\jar.exe" @('cf', "$out\classes.jar", '-C', "$out\classes", '.')
Invoke-Tool 'convert to dex' "$buildTools\d8.bat" (
    @('--release', '--min-api', '26', '--lib', $androidJar, '--output', "$out\dex", "$out\classes.jar"))
if (-not (Test-Path "$out\dex\classes.dex")) {
    throw 'd8 produced no classes.dex'
}

Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::Open("$out\base.apk", 'Update')
try {
    [void][System.IO.Compression.ZipFileExtensions]::CreateEntryFromFile(
        $zip, "$out\dex\classes.dex", 'classes.dex', [System.IO.Compression.CompressionLevel]::Optimal)
} finally {
    $zip.Dispose()
}
Invoke-Tool 'align' "$buildTools\zipalign.exe" @('-f', '4', "$out\base.apk", "$out\aligned.apk")

New-Item -ItemType Directory -Force -Path $keystoreDir | Out-Null
if (-not (Test-Path $passwordFile)) {
    # Random, generated once and kept next to the key.
    [System.IO.File]::WriteAllText($passwordFile, [Guid]::NewGuid().ToString('N'))
}
$password = [System.IO.File]::ReadAllText($passwordFile).Trim()
if (-not $password) {
    throw "empty signing password in $passwordFile"
}
if (-not (Test-Path $keystore)) {
    Invoke-Tool 'create signing key' "$jdk\bin\keytool.exe" @(
        '-J-Duser.language=en', '-genkeypair', '-keystore', $keystore, '-storetype', 'PKCS12', '-alias', $keyAlias,
        '-storepass', $password, '-keypass', $password,
        '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10950', '-dname', 'CN=Hongguo Ad Skip')
    Write-Warning 'build\keystore\ holds the signing key: back it up, since an APK signed with another key cannot be installed over this one.'
}

$apkName = "hongguo-ad-skip-v$version.apk"
$apk = "$out\$apkName"
Invoke-Tool 'sign' "$buildTools\apksigner.bat" @(
    'sign', '--ks', $keystore, '--ks-key-alias', $keyAlias,
    '--ks-pass', "pass:$password", '--key-pass', "pass:$password",
    '--out', $apk, "$out\aligned.apk")
Invoke-Tool 'verify signature' "$buildTools\apksigner.bat" @('verify', '--print-certs', $apk)

New-Item -ItemType Directory -Force -Path $release | Out-Null
Copy-Item $apk "$release\$apkName" -Force
$hash = (Get-FileHash "$release\$apkName" -Algorithm SHA256).Hash.ToLower()
[System.IO.File]::WriteAllText("$release\$apkName.sha256", "$hash  $apkName`n")
Write-Host "[done] $release\$apkName"
Write-Host "[done] sha256 $hash"
