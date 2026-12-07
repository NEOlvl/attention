param(
    [switch]$SkipBuild
)

$ErrorActionPreference = "Stop"
$root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$jdkHome = Join-Path $root ".tooling\jdk\jdk-17.0.21.1+2"
$jdkZip = Join-Path $root ".tooling\downloads\jdk17.zip"
$downloadUrl = "https://github.com/adoptium/temurin17-binaries/releases/download/jdk-17.0.21.1%2B2/OpenJDK17U-jdk_x64_windows_hotspot_17.0.21.1_2.zip"

function Write-PropertiesFile {
    param([string]$Path, [string[]]$Lines)
    $encoding = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllLines($Path, $Lines, $encoding)
}

if (-not (Test-Path (Join-Path $jdkHome "bin\java.exe"))) {
    Write-Host "JDK 17 not found in .tooling. Downloading Temurin 17..."
    New-Item -ItemType Directory -Force -Path (Split-Path $jdkZip) | Out-Null
    New-Item -ItemType Directory -Force -Path (Join-Path $root ".tooling\jdk") | Out-Null
    curl.exe -L --fail --retry 3 $downloadUrl -o $jdkZip
    if ($LASTEXITCODE -ne 0) { throw "Failed to download JDK 17." }
    Expand-Archive -Path $jdkZip -DestinationPath (Join-Path $root ".tooling\jdk") -Force
}

$sdkCandidates = @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT, (Join-Path $env:LOCALAPPDATA "Android\Sdk")) | Where-Object { $_ }
$sdk = $sdkCandidates | Where-Object { Test-Path (Join-Path $_ "platforms\android-36") } | Select-Object -First 1
if (-not $sdk) {
    throw "Android SDK with platforms/android-36 not found. Set ANDROID_HOME and install Android SDK Platform 36 through Android Studio."
}

$javaExe = Join-Path $jdkHome "bin\java.exe"
& $javaExe -version
if ($LASTEXITCODE -ne 0) { throw "JDK 17 at $jdkHome is not runnable." }

$gradleJdk = ($jdkHome -replace "\\", "/") -replace "^([A-Za-z]):", '$1\:'
$gradleSdk = ($sdk -replace "\\", "/") -replace "^([A-Za-z]):", '$1\:'
Write-PropertiesFile -Path (Join-Path $root "local.properties") -Lines @(
    "org.gradle.java.home=$gradleJdk",
    "sdk.dir=$gradleSdk"
)

Write-Host "Project: $root"
Write-Host "JDK: $jdkHome"
Write-Host "Android SDK: $sdk"

if (-not $SkipBuild) {
    Push-Location $root
    try {
        & (Join-Path $root "gradlew.bat") "-version"
        if ($LASTEXITCODE -ne 0) { throw "Gradle Wrapper failed." }
    } finally {
        Pop-Location
    }
}