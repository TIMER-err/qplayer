$ErrorActionPreference = 'Stop'

$cargoBin = Join-Path $env:USERPROFILE '.cargo\bin'
if (Test-Path $cargoBin) {
    $env:PATH = "$cargoBin;$env:PATH"
}

if (-not (Get-Command cargo -ErrorAction SilentlyContinue)) {
    $toolchainBin = Get-ChildItem (Join-Path $env:USERPROFILE '.rustup\toolchains') -Directory -ErrorAction SilentlyContinue |
        Select-Object -First 1 -ExpandProperty FullName
    if ($toolchainBin) {
        $binDir = Join-Path $toolchainBin 'bin'
        if (Test-Path $binDir) {
            $env:PATH = "$binDir;$env:PATH"
        }
    }
}

$sdkRoot = if ($env:ANDROID_HOME) {
    $env:ANDROID_HOME
} elseif ($env:ANDROID_SDK_ROOT) {
    $env:ANDROID_SDK_ROOT
} elseif ($env:LOCALAPPDATA) {
    Join-Path $env:LOCALAPPDATA 'Android\Sdk'
} else {
    $null
}

$ndkDir = if ($env:ANDROID_NDK_HOME -and (Test-Path $env:ANDROID_NDK_HOME)) {
    Get-Item $env:ANDROID_NDK_HOME
} elseif ($sdkRoot) {
    Get-ChildItem -Path (Join-Path $sdkRoot 'ndk') -Directory -ErrorAction SilentlyContinue |
        Sort-Object Name -Descending |
        Select-Object -First 1
} else {
    $null
}

if (-not $ndkDir) {
    throw 'Android NDK not found. Set ANDROID_NDK_HOME or install NDK under $ANDROID_HOME\ndk.'
}

$llvmBin = Join-Path $ndkDir.FullName 'toolchains\llvm\prebuilt\windows-x86_64\bin'
$linker = Join-Path $llvmBin 'aarch64-linux-android26-clang.cmd'
$ar = Join-Path $llvmBin 'llvm-ar.exe'
if (-not (Test-Path $linker)) {
    throw "NDK clang linker not found at $linker"
}

$env:CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER = $linker
$env:CC_aarch64_linux_android = $linker
$env:AR_aarch64_linux_android = $ar

$crateDir = Join-Path $PSScriptRoot 'qplayer_native'
Push-Location $crateDir
try {
    cargo build --release --target aarch64-linux-android
    if ($LASTEXITCODE -ne 0) {
        exit $LASTEXITCODE
    }
} finally {
    Pop-Location
}

$soSrc = Join-Path $crateDir 'target\aarch64-linux-android\release\libqplayer_native.so'
$jniOutDir = Join-Path $PSScriptRoot '..\androidApp\src\main\jniLibs\arm64-v8a'
New-Item -ItemType Directory -Force -Path $jniOutDir | Out-Null
$soDst = Join-Path $jniOutDir 'libqplayer_native.so'
Copy-Item -Force $soSrc $soDst
Get-Item $soDst | Select-Object FullName, Length
