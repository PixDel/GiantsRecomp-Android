<#
.SYNOPSIS
Builds the game's package for Core of Light for Android, which is how the game is played on Android
(https://github.com/PixDel/SkylandersCoreOfLight-Android): copies the native libraries of the CMake
build (out/build/android-arm64) into android/app/src/main/jniLibs/arm64-v8a and writes
dist/<Repo>-<Version>-android-arm64.zip, the asset of this repository's releases that Core of Light
downloads and installs.

For developers only, -Apk builds the old stand-alone APK instead: it adds the Turnip driver
(libvulkan_turnip.so) and runs Gradle's assembleDebug, or assembleRelease with -Release (signed
with the key named in C:/dev/keys/ssarecomp-release.properties, see android/app/build.gradle).

.USAGE
    tools\android\build.ps1 -Version <x.y.z>
    tools\android\build.ps1 -Apk [-Release] [-Install]
Build the native side first (see docs/android.md). -Install also installs the APK with adb.
#>
param(
    [string]$Ndk = "$env:USERPROFILE\Android\sdk\ndk\30.0.16248370",
    [string]$Sdk = "$env:USERPROFILE\Android\sdk",
    [string]$Gradle = "$env:USERPROFILE\Android\gradle-8.9\bin\gradle.bat",
    [string]$JavaHome = "",
    [string]$RenderDocLayer = "C:\dev\tools\rdlayer\lib\arm64-v8a\libVkLayer_GLES_RenderDoc.so",
    [string]$Driver = "C:\dev\tools\turnip\T30\vulkan.purple.so",
    [string]$Version = "0.0.0-dev",
    [switch]$Apk,
    [switch]$RenderDoc,
    [switch]$Release,
    [switch]$Install
)
$ErrorActionPreference = "Stop"
$Root = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$BuildDir = Join-Path $Root "out\build\android-arm64"
$JniDir = Join-Path $Root "android\app\src\main\jniLibs\arm64-v8a"
if (-not (Test-Path $Ndk)) { $Ndk = Join-Path $Sdk "ndk\30.0.16248370" }

New-Item -ItemType Directory -Force $JniDir | Out-Null
Get-ChildItem $JniDir -Filter *.so | Remove-Item -Force

# Every shared library of the build (the game is libmain.so), except test programs' helpers.
$libs = Get-ChildItem $BuildDir -Recurse -Filter *.so | Where-Object { $_.FullName -notmatch '\\(CMakeFiles|_deps\\.*-subbuild)\\' }
if (-not ($libs | Where-Object Name -eq 'libmain.so')) { throw "libmain.so not found in ${BuildDir}: build the native side first" }
foreach ($l in $libs) { Copy-Item $l.FullName (Join-Path $JniDir $l.Name) -Force }
$cxx = Join-Path $Ndk "toolchains\llvm\prebuilt\windows-x86_64\sysroot\usr\lib\aarch64-linux-android\libc++_shared.so"
Copy-Item $cxx $JniDir -Force
# The Turnip driver (Mesa, MIT): SSAActivity uses it on Adreno GPUs unless files/drivers has one.
if (Test-Path $Driver) { Copy-Item $Driver (Join-Path $JniDir "libvulkan_turnip.so") -Force }
else { Write-Warning "Turnip driver not found ($Driver): the APK uses the system driver" }
# -RenderDoc: ship RenderDoc's capture layer (debug builds only; start with --vulkan_renderdoc_layer=true).
if ($RenderDoc) {
    if (-not (Test-Path $RenderDocLayer)) { throw "RenderDoc layer not found: $RenderDocLayer" }
    Copy-Item $RenderDocLayer $JniDir -Force
}

# Release builds would be stripped by Gradle; debug keeps symbols for tombstones.
Get-ChildItem $JniDir -Filter *.so | ForEach-Object { "{0,-32} {1,8:N1} MB" -f $_.Name, ($_.Length / 1MB) }

if (-not $Apk) {
    # The game package Core of Light for Android installs (its releases' <Repo>-<version>-android-arm64.zip): the
    # libraries without Turnip (Core of Light brings it once), the version, and the settings pages from the PC build
    # when there is one (Core of Light asks the game itself on the device too).
    $Repo = (Split-Path $Root -Leaf) -replace '-Android$', ''
    $Dist = Join-Path $Root "dist"
    New-Item -ItemType Directory -Force $Dist | Out-Null
    $Zip = Join-Path $Dist "$Repo-$Version-android-arm64.zip"
    if (Test-Path $Zip) { Remove-Item $Zip -Force }
    $Stage = Join-Path $env:TEMP "$Repo-package"
    if (Test-Path $Stage) { Remove-Item $Stage -Recurse -Force }
    New-Item -ItemType Directory -Force $Stage | Out-Null
    Get-ChildItem $JniDir -Filter *.so | Where-Object Name -ne 'libvulkan_turnip.so' | Copy-Item -Destination $Stage
    [System.IO.File]::WriteAllText((Join-Path $Stage "version.txt"), "$Version`n")
    # The licenses of the code inside: the port's own, the shared list of the PC setups and what only Android has.
    Copy-Item (Join-Path $Root "LICENSE") (Join-Path $Stage "LICENSE.txt")
    $Third = [System.IO.File]::ReadAllText((Join-Path $Root "thirdparty\skylanders-portal\installer\THIRD-PARTY-LICENSES.txt")) +
             [System.IO.File]::ReadAllText((Join-Path $PSScriptRoot "ANDROID-LICENSES.txt"))
    [System.IO.File]::WriteAllText((Join-Path $Stage "THIRD-PARTY-LICENSES.txt"), $Third)
    $PcExe = Get-ChildItem (Join-Path $Root "out\build\win-amd64-release") -Filter '*recompiled.exe' -ErrorAction SilentlyContinue |
             Select-Object -First 1
    # Not from a PC build older than the settings: it would list rows this package doesn't have.
    if ($PcExe -and $PcExe.LastWriteTime -lt (Get-Item (Join-Path $Root "src\settings_pages.cpp")).LastWriteTime) { $PcExe = $null }
    if ($PcExe) {
        $Schema = Join-Path $Stage "settings_schema.json"
        $p = Start-Process $PcExe.FullName -ArgumentList "--settings_schema=$Schema" -WorkingDirectory $Stage -PassThru -WindowStyle Hidden
        if (-not $p.WaitForExit(60000)) { $p.Kill() }
        if (-not (Test-Path $Schema)) { Write-Warning "the PC build wrote no settings schema" }
    }
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    [System.IO.Compression.ZipFile]::CreateFromDirectory($Stage, $Zip, [System.IO.Compression.CompressionLevel]::Optimal, $false)
    Remove-Item $Stage -Recurse -Force
    "Package: $Zip ({0:N0} MB)" -f ((Get-Item $Zip).Length / 1MB)
    return
}

if (-not $JavaHome) {
    $JavaHome = (Get-ChildItem "$env:USERPROFILE\Android" -Directory -Filter 'jdk-17*' -ErrorAction SilentlyContinue | Select-Object -First 1).FullName
    if (-not $JavaHome) { $JavaHome = (Get-ChildItem 'C:\Program Files\Microsoft' -Directory -Filter 'jdk-17*' | Select-Object -First 1).FullName }
}
$env:JAVA_HOME = $JavaHome
Push-Location (Join-Path $Root "android")
try {
    # Gradle writes notes to stderr; PowerShell 5.1 would treat them as errors under "Stop".
    $ErrorActionPreference = "Continue"
    $task = if ($Release) { "assembleRelease" } else { "assembleDebug" }
    & $Gradle --quiet $task 2>&1 | ForEach-Object { "$_" }
    $code = $LASTEXITCODE
    $ErrorActionPreference = "Stop"
    if ($code -ne 0) { throw "gradle failed" }
} finally { Pop-Location }
$apk = if ($Release) { Join-Path $Root "android\app\build\outputs\apk\release\app-release.apk" }
       else { Join-Path $Root "android\app\build\outputs\apk\debug\app-debug.apk" }
"APK: $apk ({0:N0} MB)" -f ((Get-Item $apk).Length / 1MB)

if ($Install) {
    & "C:\platform-tools\adb.exe" install -r $apk
}
