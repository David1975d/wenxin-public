param([switch]$Build, [switch]$ReviewTests, [switch]$DeviceTests, [switch]$Release)
$ErrorActionPreference = 'Stop'
$workspacePath = Split-Path -Parent $PSScriptRoot
$sourcePath = Join-Path $workspacePath 'wenxin-android'
if ($Build) {
    & python (Join-Path $PSScriptRoot 'prepare-android.py')
    if ($LASTEXITCODE -ne 0) { throw 'Pinned build input preparation failed.' }
}

$javaCandidates = @(
    $env:JAVA_HOME,
    (Get-ChildItem -LiteralPath (Join-Path $workspacePath '.build-cache\jdk') -Directory -ErrorAction SilentlyContinue | Select-Object -ExpandProperty FullName)
)
$javaCandidates = $javaCandidates | ForEach-Object { $_ }
$javaPath = $javaCandidates | Where-Object {
    $_ -and (Test-Path -LiteralPath (Join-Path $_ 'bin\java.exe')) -and
    (Test-Path -LiteralPath (Join-Path $_ 'bin\jlink.exe'))
} | Select-Object -First 1
$sdkCandidates = @(
    $env:ANDROID_HOME,
    $env:ANDROID_SDK_ROOT,
    (Join-Path $workspacePath '.build-cache\android-sdk'),
    (Join-Path $env:LOCALAPPDATA 'Android\Sdk')
)
$sdkPath = $sdkCandidates | Where-Object {
    $_ -and (Test-Path -LiteralPath (Join-Path $_ 'platforms\android-36\android.jar'))
} | Select-Object -First 1

Write-Output "Java: $(if ($javaPath) { $javaPath } else { 'MISSING' })"
Write-Output "Android SDK 36: $(if ($sdkPath) { $sdkPath } else { 'MISSING' })"
if ($sdkPath) {
    foreach ($component in @('build-tools\36.0.0', 'platform-tools')) {
        Write-Output "$component : $(Test-Path -LiteralPath (Join-Path $sdkPath $component))"
    }
}
if (Test-Path -LiteralPath (Join-Path $sourcePath 'app\prebuilt\arm64-v8a\librime_jni.so')) {
    Write-Output 'Native engine: pinned ARM64 prebuilt (NDK/CMake are not required for this build)'
}
if (!$Build) { return }
if (!$javaPath -or !$sdkPath) {
    throw 'Build prerequisites are incomplete. See wenxin-android/WENXIN.md.'
}
$env:JAVA_HOME = $javaPath
$env:ANDROID_HOME = $sdkPath
$env:GRADLE_USER_HOME = Join-Path $workspacePath '.build-cache\gradle'
$env:ANDROID_USER_HOME = Join-Path $workspacePath '.build-cache\android-user'
$env:BUILD_ABI = 'arm64-v8a'
$env:BUILD_VERSION_NAME = 'wenxin-0.3.45'
# Trust only this checked-out source and its two pinned metadata submodules in this process.
# Elevated build processes can have a different Windows owner from the sandbox checkout.
$gitConfigIndex = if ($env:GIT_CONFIG_COUNT) { [int]$env:GIT_CONFIG_COUNT } else { 0 }
foreach ($repoPath in @($sourcePath, (Join-Path $sourcePath 'app\src\main\jni\librime'), (Join-Path $sourcePath 'app\src\main\jni\OpenCC'))) {
    Set-Item -Path "Env:GIT_CONFIG_KEY_$gitConfigIndex" -Value 'safe.directory'
    Set-Item -Path "Env:GIT_CONFIG_VALUE_$gitConfigIndex" -Value ($repoPath -replace '\\', '/')
    $gitConfigIndex++
}
$env:GIT_CONFIG_COUNT = "$gitConfigIndex"
$proxyArguments = @()
if ($env:HTTPS_PROXY) {
    $proxyUri = [Uri]$env:HTTPS_PROXY
    if ($proxyUri.UserInfo) { throw 'Authenticated proxies require separate local configuration.' }
    $proxyArguments = @(
        "-Dhttps.proxyHost=$($proxyUri.Host)", "-Dhttps.proxyPort=$($proxyUri.Port)",
        "-Dhttp.proxyHost=$($proxyUri.Host)", "-Dhttp.proxyPort=$($proxyUri.Port)"
    )
    $env:JAVA_OPTS = $proxyArguments -join ' '
}
Push-Location $sourcePath
try {
    if ($ReviewTests) {
        & .\gradlew.bat @proxyArguments :app:testDebugUnitTest -PwenxinReviewTests=true --tests 'com.osfans.trime.wenxin.ReviewContractTest'
    } elseif ($DeviceTests) {
        & .\gradlew.bat @proxyArguments :app:assembleDebug :app:assembleDebugAndroidTest
    } elseif ($Release) {
        if (-not $env:KEYSTORE_PROPERTIES -or -not (Test-Path -LiteralPath $env:KEYSTORE_PROPERTIES)) {
            throw 'Set KEYSTORE_PROPERTIES to your private release signing properties file.'
        }
        & .\gradlew.bat @proxyArguments :app:assembleRelease
    } else {
        & .\gradlew.bat @proxyArguments :app:assembleDebug
    }
    if ($LASTEXITCODE -ne 0) { throw "Gradle failed with exit code $LASTEXITCODE" }
} finally {
    Pop-Location
}
