param(
    [Parameter(Mandatory = $true)][string]$RustRoot,
    [string]$AndroidSdk = $env:ANDROID_HOME
)
$ErrorActionPreference = 'Stop'
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
if (-not $AndroidSdk) { throw 'Set ANDROID_HOME or pass -AndroidSdk.' }
$toolchain = Join-Path $AndroidSdk 'ndk/26.1.10909125/toolchains/llvm/prebuilt/windows-x86_64/bin'
$env:RUSTUP_HOME = Join-Path $RustRoot 'rustup'
$env:CARGO_HOME = Join-Path $RustRoot 'cargo'
$cargo = Join-Path $env:CARGO_HOME 'bin/cargo.exe'
$env:PATH = (Join-Path $env:CARGO_HOME 'bin') + ';' + $env:PATH
$manifest = Join-Path $repo 'third_party/tg-ws-proxy/Cargo.toml'
$pages = '-C link-arg=-Wl,-z,max-page-size=16384 -C link-arg=-Wl,-z,common-page-size=16384'
$env:CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER = Join-Path $toolchain 'clang.exe'
$env:CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_LINKER = Join-Path $toolchain 'clang.exe'
$env:CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS = "-C link-arg=--target=aarch64-linux-android21 $pages"
$env:CARGO_TARGET_ARMV7_LINUX_ANDROIDEABI_RUSTFLAGS = "-C link-arg=--target=armv7a-linux-androideabi21 $pages"
$env:CC_aarch64_linux_android = Join-Path $toolchain 'clang.exe'
$env:CFLAGS_aarch64_linux_android = '--target=aarch64-linux-android21'
$env:CC_armv7_linux_androideabi = Join-Path $toolchain 'clang.exe'
$env:CFLAGS_armv7_linux_androideabi = '--target=armv7a-linux-androideabi21'
$env:AR_aarch64_linux_android = Join-Path $toolchain 'llvm-ar.exe'
$env:AR_armv7_linux_androideabi = Join-Path $toolchain 'llvm-ar.exe'
foreach ($entry in @(
    @{ Target = 'aarch64-linux-android'; Abi = 'arm64-v8a' },
    @{ Target = 'armv7-linux-androideabi'; Abi = 'armeabi-v7a' }
)) {
    & $cargo build --locked --release --manifest-path $manifest --target $entry.Target
    if ($LASTEXITCODE -ne 0) { throw "Rust build failed: $($entry.Target)" }
    $built = Join-Path $repo "third_party/tg-ws-proxy/target/$($entry.Target)/release/libtgwsproxy.so"
    $headers = & (Join-Path $toolchain 'llvm-readelf.exe') -lW $built
    if ($LASTEXITCODE -ne 0) { throw 'ELF read failed.' }
    $loads = @($headers | Where-Object { $_ -match '^\s*LOAD\s' })
    if ($loads.Count -eq 0) { throw 'ELF has no LOAD segments.' }
    foreach ($load in $loads) {
        $alignment = ($load -split '\s+')[-1]
        if ([Convert]::ToInt64($alignment, 16) -lt 16384) { throw 'ELF is not 16 KiB aligned.' }
    }
    $dynamic = & (Join-Path $toolchain 'llvm-readelf.exe') -d $built
    if ($LASTEXITCODE -ne 0 -or ($dynamic | Where-Object { $_ -match 'NEEDED.*\[[^\]]*[/\\]' })) {
        throw 'ELF contains a nonportable runtime dependency.'
    }
    $destination = Join-Path $repo "app/src/main/tgwsLibs/$($entry.Abi)/libtgwsproxy.so"
    Copy-Item -LiteralPath $built -Destination $destination -Force
    Get-FileHash -LiteralPath $destination -Algorithm SHA256
}
