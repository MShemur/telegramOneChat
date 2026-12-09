# Build OneChat locally. Usage: .\build.ps1 [gradle tasks...]   (default: assembleRelease)
# Toolchain: D:\Tools\Android\env.ps1 (JDK/SDK/Gradle in C:\OneChatBuild).
# Build output and Gradle caches go to local C:\OneChatBuild (the project folder is on a network share).
# Signing: app/signing/release.p12 + ANDROID_KEYSTORE_PASSWORD.txt (not in git, same key as the GitHub secret).
# TDLib: app/src/main/jniLibs/arm64-v8a/libtdjni.so (not in git, CI takes it from the "tdlib" release).
param([Parameter(ValueFromRemainingArguments = $true)] [string[]] $Tasks)
$ErrorActionPreference = "Stop"
. D:\Tools\Android\env.ps1
if (-not $Tasks) { $Tasks = @("assembleRelease") }
Set-Location $PSScriptRoot
$pw = Join-Path $PSScriptRoot "app\signing\ANDROID_KEYSTORE_PASSWORD.txt"
if (Test-Path $pw) { $env:SIGNING_PASSWORD = (Get-Content $pw -Raw).Trim() }
else { Write-Warning "No app\signing\ANDROID_KEYSTORE_PASSWORD.txt: debug build will use the debug key, release will fail" }
if (-not (Test-Path (Join-Path $PSScriptRoot "app\src\main\jniLibs\arm64-v8a\libtdjni.so"))) {
    Write-Warning "libtdjni.so missing: copy it from D:\Tools\Android\tdlib-build\libs\arm64-v8a"
}
$ErrorActionPreference = "Continue"   # Gradle writes warnings to stderr; judge by the exit code
& gradle.bat --project-cache-dir "C:\OneChatBuild\projcache" --console=plain @Tasks
exit $LASTEXITCODE
