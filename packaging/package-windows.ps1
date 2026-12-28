<#
.SYNOPSIS
    使用 jpackage 为 file-hub 生成 Windows 应用镜像或安装包。

.DESCRIPTION
    必须在 Windows 上运行，且使用 JDK 21+（jpackage 随 JDK 提供）。
    参数采用与 Linux/macOS 脚本一致的 --xxx 形式，不读取 APP_JAR/SKIP_BUILD 等自定义环境变量。

    常用参数:
      --java-home <dir>      JDK 21+ 目录；不传时使用 PATH 中的 java/jpackage，不读取 JAVA_HOME
      --jar <path>           预先构建好的可执行 jar；指定后自动跳过 Maven 编译
      --type <type>          app-image（默认）、exe、msi
      --skip-build           跳过 Maven，使用 target/file-hub-*.jar
      --console              生成命令行窗口启动器（默认不弹黑框，适合后台/服务运行）
      --app-version <ver>    应用版本，默认读取 pom.xml 的 version（Windows 建议纯数字）
      --name <name>          应用名称，默认 file-hub
      --modules <list>       jlink 模块列表，默认 java.se,jdk.unsupported,jdk.crypto.ec
      --icon <path>          可选，Windows 图标（.ico）
      --mvn <path>           可选，Maven 可执行文件；默认优先 mvn，其次项目 mvnw.cmd
      --upgrade-uuid <uuid>  可选，exe/msi 升级 UUID
      --help, -h             显示帮助

.EXAMPLE
    .\packaging\package-windows.ps1 --java-home D:\env\java\21 --jar D:\artifacts\file-hub-0.1.0.jar

.EXAMPLE
    .\packaging\package-windows.ps1 --java-home D:\env\java\21 --type exe --skip-build
#>

$ErrorActionPreference = 'Stop'

$AppName = 'file-hub'
$AppVersion = ''
$AppVersionExplicit = $false
$Modules = 'java.se,jdk.unsupported,jdk.crypto.ec'
$Type = 'app-image'
$JavaHomeArg = ''
$JarArg = ''
$MvnArg = ''
$IconArg = ''
$UpgradeUuid = ''
$SkipBuild = $false
$WinConsole = $false
$ShowHelp = $false

function Show-Usage {
    @'
用法: .\packaging\package-windows.ps1 [选项]

选项:
  --java-home <dir>      JDK 21+ 目录；不传时使用 PATH 中的 java/jpackage，不读取 JAVA_HOME
  --jar <path>           预先构建好的可执行 jar；指定后自动跳过 Maven 编译
  --type <type>          app-image（默认）、exe、msi
  --skip-build           跳过 Maven，使用 target/file-hub-*.jar
  --console              生成命令行窗口启动器（默认 GUI 启动器，不弹命令行窗口）
  --app-version <ver>    应用版本，默认读取 pom.xml 的 version
  --name <name>          应用名称，默认 file-hub
  --modules <list>       jlink 模块列表，默认 java.se,jdk.unsupported,jdk.crypto.ec
  --icon <path>          可选，Windows 图标（.ico）
  --mvn <path>           可选，Maven 可执行文件
  --upgrade-uuid <uuid>  可选，exe/msi 升级 UUID
  --help, -h             显示帮助

示例:
  .\packaging\package-windows.ps1 --java-home D:\env\java\21 --jar D:\artifacts\file-hub-0.1.0.jar
  .\packaging\package-windows.ps1 --java-home D:\env\java\21 --type exe --skip-build
'@ | Write-Host
}

function Fail([string]$Message) {
    [Console]::Error.WriteLine("错误: $Message")
    Show-Usage
    exit 1
}

function Parse-Args {
    $argv = @($args)
    $i = 0
    while ($i -lt $argv.Count) {
        $arg = [string]$argv[$i]
        $name = $arg
        $value = $null

        if ($arg -match '^(--[a-z0-9-]+)=(.*)$') {
            $name = $Matches[1]
            $value = $Matches[2]
            $i += 1
        }
        elseif ($arg -in @('--skip-build', '--console', '--help', '-h')) {
            $i += 1
        }
        else {
            if ($i + 1 -ge $argv.Count) {
                Fail "参数 $arg 缺少参数值"
            }
            $value = [string]$argv[$i + 1]
            $i += 2
        }

        if ($null -ne $value -and $name -notin @('--help', '-h') -and [string]::IsNullOrWhiteSpace($value)) {
            Fail "参数 $name 缺少参数值"
        }

        switch ($name) {
            '--java-home' { $script:JavaHomeArg = $value }
            '--jar' { $script:JarArg = $value }
            '--type' { $script:Type = $value }
            '--app-version' { $script:AppVersion = $value; $script:AppVersionExplicit = $true }
            '--name' { $script:AppName = $value }
            '--modules' { $script:Modules = $value }
            '--icon' { $script:IconArg = $value }
            '--mvn' { $script:MvnArg = $value }
            '--upgrade-uuid' { $script:UpgradeUuid = $value }
            '--skip-build' { $script:SkipBuild = $true }
            '--console' { $script:WinConsole = $true }
            '--help' { $script:ShowHelp = $true }
            '-h' { $script:ShowHelp = $true }
            default { Fail "未知参数: $name" }
        }
    }
}

Parse-Args @args

if ($ShowHelp) {
    Show-Usage
    exit 0
}

if ($Type -notin @('app-image', 'exe', 'msi')) {
    Fail "--type 仅支持 app-image、exe、msi，当前值: $Type"
}
if ([string]::IsNullOrWhiteSpace($AppName)) {
    Fail '--name 不能为空'
}
if ([string]::IsNullOrWhiteSpace($Modules)) {
    Fail '--modules 不能为空'
}

if ($Type -in @('exe', 'msi')) {
    $hasWix = (Get-Command candle.exe -ErrorAction SilentlyContinue) -and (Get-Command light.exe -ErrorAction SilentlyContinue)
    if (-not $hasWix -and -not (Get-Command wix.exe -ErrorAction SilentlyContinue)) {
        Fail "生成 $Type 需要安装 WiX Toolset 并加入 PATH，当前未检测到 candle.exe/light.exe。可先使用 --type app-image 生成免安装目录"
    }
}

$ProjectDir = Split-Path -Parent $PSScriptRoot

if (-not $AppVersionExplicit) {
    $pomPath = Join-Path $ProjectDir 'pom.xml'
    if (Test-Path -LiteralPath $pomPath -PathType Leaf) {
        $pomContent = Get-Content -LiteralPath $pomPath -Raw
        if ($pomContent -match '(?s)<artifactId>file-hub</artifactId>\s*<version>([^<]+)</version>') {
            $AppVersion = $Matches[1].Trim()
        }
    }
    if ([string]::IsNullOrWhiteSpace($AppVersion)) {
        Fail '无法从 pom.xml 读取服务端版本，请通过 --app-version 指定'
    }
}
if ([string]::IsNullOrWhiteSpace($AppVersion)) {
    Fail '--app-version 不能为空'
}

function Resolve-Jdk {
    if (-not [string]::IsNullOrWhiteSpace($JavaHomeArg)) {
        if (-not (Test-Path -LiteralPath $JavaHomeArg)) {
            Fail "JDK 目录不存在: $JavaHomeArg"
        }
        $javaExe = Join-Path $JavaHomeArg 'bin\java.exe'
        $jpackageExe = Join-Path $JavaHomeArg 'bin\jpackage.exe'
        if (-not (Test-Path -LiteralPath $javaExe) -or -not (Test-Path -LiteralPath $jpackageExe)) {
            Fail "未在 JDK 目录找到 java.exe 或 jpackage.exe: $JavaHomeArg"
        }
        # 仅影响本脚本启动的子进程，确保 Maven/jpackage 使用指定的 JDK
        $env:JAVA_HOME = $JavaHomeArg
        return @{ Java = $javaExe; JPackage = $jpackageExe }
    }

    $javaCmd = Get-Command java -ErrorAction SilentlyContinue
    $jpackageCmd = Get-Command jpackage -ErrorAction SilentlyContinue
    if (-not $javaCmd -or -not $jpackageCmd) {
        Fail '未找到 java/jpackage，请通过 --java-home 指定 JDK 21+ 目录'
    }
    return @{ Java = $javaCmd.Source; JPackage = $jpackageCmd.Source }
}

$jdk = Resolve-Jdk
# Windows PowerShell 5.1 在 ErrorActionPreference=Stop 时会把原生命令 stderr 当作终止错误，这里临时放宽
$previousErrorAction = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
try {
    $versionOutput = & $jdk.Java -version 2>&1
} finally {
    $ErrorActionPreference = $previousErrorAction
}
$versionLine = (@($versionOutput | ForEach-Object { "$_" }) | Select-Object -First 1) -join ''
if ($versionLine -notmatch '"(\d+)') {
    Fail "无法识别 Java 版本: $versionLine"
}
$javaMajor = [int]$Matches[1]
if ($javaMajor -lt 21) {
    Fail "需要 JDK 21+ 才能启用虚拟线程并打包，当前 Java: $versionLine。可通过 --java-home 指定 JDK 目录"
}

$jarFile = $null
if (-not [string]::IsNullOrWhiteSpace($JarArg)) {
    if (-not (Test-Path -LiteralPath $JarArg -PathType Leaf)) {
        Fail "指定的 jar 不存在: $JarArg"
    }
    $jarFile = Get-Item -LiteralPath $JarArg
    $SkipBuild = $true
}

if (-not $SkipBuild) {
    if (-not [string]::IsNullOrWhiteSpace($MvnArg)) {
        if (-not (Test-Path -LiteralPath $MvnArg)) {
            Fail "指定的 Maven 不存在: $MvnArg"
        }
        $mvnExe = $MvnArg
    }
    elseif (Get-Command mvn.cmd -ErrorAction SilentlyContinue) {
        $mvnExe = (Get-Command mvn.cmd).Source
    }
    elseif (Get-Command mvn -ErrorAction SilentlyContinue) {
        $mvnExe = (Get-Command mvn).Source
    }
    elseif (Test-Path -LiteralPath (Join-Path $ProjectDir 'mvnw.cmd')) {
        $mvnExe = Join-Path $ProjectDir 'mvnw.cmd'
    }
    else {
        Fail '未找到 Maven，请安装 mvn、通过 --mvn 指定，或直接通过 --jar 指定预构建 jar'
    }

    Write-Host "使用 Maven 打包: $mvnExe"
    $previousErrorAction = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        & $mvnExe -B -DskipTests package
        $mvnExitCode = $LASTEXITCODE
    } finally {
        $ErrorActionPreference = $previousErrorAction
    }
    if ($mvnExitCode -ne 0) {
        Fail "Maven 打包失败，退出码 $mvnExitCode"
    }
}

if (-not $jarFile) {
    $targetDir = Join-Path $ProjectDir 'target'
    $jarFile = Get-ChildItem -LiteralPath $targetDir -Filter 'file-hub-*.jar' -File -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notlike '*.original' } |
        Sort-Object LastWriteTime -Descending |
        Select-Object -First 1
}

if (-not $jarFile) {
    Fail "未找到 $targetDir\file-hub-*.jar，请先执行 Maven package，或通过 --jar 指定 jar 路径"
}

$outRoot = Join-Path $ProjectDir 'build\jpackage'
$stageDir = Join-Path $outRoot 'stage'
$distDir = Join-Path $outRoot 'dist'
if (Test-Path -LiteralPath $outRoot) {
    Remove-Item -LiteralPath $outRoot -Recurse -Force
}
New-Item -ItemType Directory -Force -Path $stageDir, $distDir | Out-Null
Copy-Item -LiteralPath $jarFile.FullName -Destination (Join-Path $stageDir $jarFile.Name) -Force

$jpackageArgs = @(
    '--type', $Type,
    '--name', $AppName,
    '--app-version', $AppVersion,
    '--input', $stageDir,
    '--main-jar', $jarFile.Name,
    '--dest', $distDir,
    '--description', 'FileHub file management service',
    '--vendor', 'kingshine',
    '--add-modules', $Modules,
    '--java-options', '-Dfile.encoding=UTF-8'
)

if ($WinConsole) {
    $jpackageArgs += '--win-console'
}

if ($Type -in @('exe', 'msi')) {
    $jpackageArgs += @(
        '--win-dir-chooser',
        '--win-menu',
        '--win-shortcut',
        '--win-per-user-install'
    )
    if (-not [string]::IsNullOrWhiteSpace($UpgradeUuid)) {
        $jpackageArgs += @('--win-upgrade-uuid', $UpgradeUuid)
    }
}

if (-not [string]::IsNullOrWhiteSpace($IconArg)) {
    if (-not (Test-Path -LiteralPath $IconArg -PathType Leaf)) {
        Fail "指定的图标不存在: $IconArg"
    }
    $jpackageArgs += @('--icon', $IconArg)
}

Write-Host "开始 jpackage（$Type）..."
$previousErrorAction = $ErrorActionPreference
$ErrorActionPreference = 'Continue'
try {
    & $jdk.JPackage @jpackageArgs
    $jpackageExitCode = $LASTEXITCODE
} finally {
    $ErrorActionPreference = $previousErrorAction
}
if ($jpackageExitCode -ne 0) {
    Fail "jpackage 执行失败，退出码 $jpackageExitCode"
}

Write-Host "打包完成，输出目录: $distDir"
Get-ChildItem -LiteralPath $distDir | Select-Object Name, Length, Mode