# 捡漏雷达 一键构建脚本（Windows / PowerShell）
# 用法： .\build.ps1            -> 构建 debug APK
#        .\build.ps1 -Release   -> 构建 release APK（需自备签名）
param(
    [switch]$Release
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Definition
Set-Location $root

function Test-Cmd($name) {
    return [bool](Get-Command $name -ErrorAction SilentlyContinue)
}

Write-Host "== 1/4 检查 JDK ==" -ForegroundColor Cyan
$jdkOk = $false
if ($env:JAVA_HOME -and (Test-Path "$env:JAVA_HOME\bin\java.exe")) { $jdkOk = $true }
if (-not $jdkOk -and (Test-Cmd "java")) { $jdkOk = $true }
if (-not $jdkOk) {
    $studioJbr = "C:\Program Files\Android\Android Studio\jbr"
    if (Test-Path "$studioJbr\bin\java.exe") {
        $env:JAVA_HOME = $studioJbr
        $jdkOk = $true
        Write-Host "  使用 Android Studio 自带 JBR: $studioJbr" -ForegroundColor Yellow
    }
}
if (-not $jdkOk) {
    Write-Host "  未找到 JDK 17。请安装 JDK 17 或 Android Studio 后重试。" -ForegroundColor Red
    exit 1
}
Write-Host "  OK" -ForegroundColor Green

Write-Host "== 2/4 检查 Android SDK ==" -ForegroundColor Cyan
if (-not $env:ANDROID_HOME) {
    $guess = "$env:LOCALAPPDATA\Android\Sdk"
    if (Test-Path $guess) {
        $env:ANDROID_HOME = $guess
        Write-Host "  ANDROID_HOME = $guess" -ForegroundColor Yellow
    }
}
if (-not $env:ANDROID_HOME -or -not (Test-Path $env:ANDROID_HOME)) {
    Write-Host "  未找到 Android SDK。装 Android Studio 或在 local.properties 写 sdk.dir。" -ForegroundColor Red
    exit 1
}
if (-not (Test-Path "local.properties")) {
    $sdk = $env:ANDROID_HOME -replace '\\', '\\'
    "sdk.dir=$sdk" | Out-File -FilePath "local.properties" -Encoding ascii
    Write-Host "  已生成 local.properties" -ForegroundColor Green
}
Write-Host "  OK" -ForegroundColor Green

Write-Host "== 3/4 检查 Gradle Wrapper ==" -ForegroundColor Cyan
if (-not (Test-Path "gradlew.bat")) {
    if (Test-Cmd "gradle") {
        Write-Host "  生成 wrapper..." -ForegroundColor Yellow
        gradle wrapper --gradle-version 8.7
    } else {
        Write-Host "  没有 gradlew.bat 也没有 gradle。用 Android Studio 打开本目录会自动同步。" -ForegroundColor Red
        exit 1
    }
}
Write-Host "  OK" -ForegroundColor Green

Write-Host "== 4/4 构建 ==" -ForegroundColor Cyan
if ($Release) {
    .\gradlew.bat assembleRelease
    $apk = "app\build\outputs\apk\release\app-release-unsigned.apk"
} else {
    .\gradlew.bat assembleDebug
    $apk = "app\build\outputs\apk\debug\app-debug.apk"
}

if (Test-Path $apk) {
    $full = (Resolve-Path $apk).Path
    Write-Host ""
    Write-Host "构建成功： $full" -ForegroundColor Green
    Write-Host ("大小： {0:N1} MB" -f ((Get-Item $full).Length / 1MB)) -ForegroundColor Green
} else {
    Write-Host "构建结束但没找到 APK，请检查上面的 Gradle 输出。" -ForegroundColor Yellow
}
