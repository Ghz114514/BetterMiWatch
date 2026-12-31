#requires -Version 7.0
# Reproduce the audited ARM32 PIE helper; no device access, signing, or root commands.
param([Parameter(Mandatory = $true)][string]$NdkRoot)
$ErrorActionPreference = 'Stop'
$ndk = (Resolve-Path -LiteralPath $NdkRoot).Path
$revision = Get-Content -LiteralPath (Join-Path $ndk 'source.properties') | Where-Object { $_ -match '^Pkg\.Revision\s*=\s*27\.3\.13750724\s*$' }
if (!$revision) { throw 'Android NDK r27d (27.3.13750724) is required.' }
$hostDir = if ($IsWindows) {'windows-x86_64'} elseif ($IsLinux) {'linux-x86_64'} elseif ($IsMacOS) {'darwin-x86_64'} else {throw 'Unsupported build host'}
$exe = if ($IsWindows) {'armv7a-linux-androideabi35-clang.cmd'} else {'armv7a-linux-androideabi35-clang'}
$clang = Join-Path $ndk "toolchains/llvm/prebuilt/$hostDir/bin/$exe"
if (!(Test-Path -LiteralPath $clang -PathType Leaf)) { throw 'Expected NDK clang not found.' }
$source = Join-Path $PSScriptRoot 'app/src/probe/native'
$out = Join-Path $PSScriptRoot '../.buildenv/root-helper'
[void][IO.Directory]::CreateDirectory($out)
$tmp = Join-Path $out 'libbmw_scope_root.so'
# Keep input order: parser before main. This reproduces the original, fixed binary SHA.
$flags = @('-O2','-fPIE','-pie','-s','-fstack-protector-strong','-D_FORTIFY_SOURCE=2','-Wl,-z,relro,-z,now,--build-id=sha1', (Join-Path $source 'scope_parse.c'), (Join-Path $source 'scope_root.c'), '-o', $tmp)
& $clang @flags
if ($LASTEXITCODE -ne 0) { throw 'Native build failed.' }
$hash = (Get-FileHash -LiteralPath $tmp -Algorithm SHA256).Hash
if ((Get-Item -LiteralPath $tmp).Length -ne 26448 -or $hash -ne 'FC4E5705574D48788FFF8B94B834D24A5235350AD1B87181B3EE979A94D6952A') { throw "Original helper verification failed ($hash). Stop; do not relax the digest gate." }
$destination = Join-Path $PSScriptRoot 'app/src/probe/jniLibs/armeabi-v7a/libbmw_scope_root.so'
[void][IO.Directory]::CreateDirectory((Split-Path $destination -Parent))
Copy-Item -LiteralPath $tmp -Destination $destination -Force
Get-FileHash -LiteralPath $destination -Algorithm SHA256
