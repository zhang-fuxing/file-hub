<#
.SYNOPSIS
    使用项目内置的 WinSW 将 download-service 注册为 Windows 服务。

.DESCRIPTION
    必须在 Windows x64 上运行；WinSW 已随项目放在 packaging/windows-service/WinSW.exe，
    不需要联网下载，也不依赖目标机器预先安装 .NET 或 JDK（app-image 启动器已内置 Java 运行时）。

    常用流程:
      1. .\packaging\package-windows.ps1 --type app-image ... 生成 app-image
      2. 将 app-image 目录复制到部署目录，例如 D:\apps\download-service
      3. 以管理员身份运行本脚本 --action install --app-dir D:\apps\download-service ...

    动作:
      install     生成 WinSW 配置并注册服务，默认随后启动服务
      prepare     只复制 WinSW.exe 并生成 XML 配置，不注册服务（无需管理员）
      start       启动已安装的服务
      stop        停止已安装的服务
      restart     重启已安装的服务
      uninstall   停止并卸载服务（保留配置、日志和程序文件）
      status      查看服务状态

.EXAMPLE
    .\packaging\windows-service\service-windows.ps1 --action prepare --app-dir D:\apps\download-service

.EXAMPLE
    .\packaging\windows-service\service-windows.ps1 `
      --action install `
      --app-dir D:\apps\download-service `
      --env DOWNLOAD_STORE_TYPE=sqlite `
      --env DOWNLOAD_SQLITE_PATH=D:\data\download.db `
      --env DOWNLOAD_ROOT_PATH=D:\data\files
#>

$ErrorActionPreference = 'Stop'

$ProjectDir = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)

$Action = ''
$AppDirArg = ''
$InstallDirArg = ''
$ServiceName = 'download-service'
$DisplayName = 'Download Service'
$Description = 'File download service'
$WinSwArg = ''
$EnvEntries = @()
$NoStart = $false
$ShowHelp = $false

function Show-Usage {
    @'
用法: .\packaging\windows-service\service-windows.ps1 --action <动作> [选项]

动作:
  install      生成 WinSW 配置并注册为 Windows 服务（需要管理员），默认立即启动
  prepare      只复制 WinSW.exe 并生成 XML 配置，不注册服务（无需管理员）
  start        启动服务（需要管理员）
  stop         停止服务（需要管理员）
  restart      重启服务（需要管理员）
  uninstall    停止并卸载服务（需要管理员，保留程序文件、配置与日志）
  status       查看服务状态

选项:
  --action <动作>        必填，见上方动作列表
  --app-dir <dir>        app-image 目录，需包含 jpackage 生成的启动器 .exe 与 app\ 目录
                         默认: <项目目录>\build\jpackage\dist\download-service
  --install-dir <dir>    WinSW.exe 与 XML 配置的存放目录，默认与 --app-dir 相同
  --service-name <name>  Windows 服务 ID，默认 download-service
  --display-name <name>  服务显示名称，默认 Download Service
  --description <text>   服务描述，默认 File download service
  --winsw <path>         可选，覆盖默认的 packaging\windows-service\WinSW.exe
  --env <KEY=VALUE>      可重复，为服务设置环境变量（如数据库、共享目录、端口配置）
  --no-start             仅 install 有效：注册后不立即启动服务
  --help, -h             显示帮助

说明:
  - 服务使用 app-image 根目录的 jpackage 启动器 exe（已内置 Java 运行时）。
  - 应用日志由 logback-spring.xml 写入 <app-dir>\logs\download-service.log；
    WinSW 输出日志已关闭（XML 中 <log mode="none" />），不再生成 .out.log / .err.log。
  - 服务工作目录设置为 --app-dir，因此配置中的 ./data、./logs 等相对路径会落在该目录下；
    生产部署建议用绝对路径，例如 --env DOWNLOAD_ROOT_PATH=D:\data\files；
    应用日志可用 --env DOWNLOAD_LOG_PATH=D:\data\logs 指定到独立目录。
  - 配置写入 <install-dir>\<service-name>-service.xml，可手工调整后重启服务。
  - WinSW 命令行与 XML 配置详见 packaging\windows-service\WinSW-guide.md。
'@ | Write-Host
}

function Fail([string]$Message) {
    [Console]::Error.WriteLine("错误: $Message")
    exit 1
}

function Parse-Args {
    param([object[]]$ArgList)

    $argv = @($ArgList)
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
        elseif ($arg -in @('--no-start', '--help', '-h')) {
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
            '--action' { $script:Action = $value }
            '--app-dir' { $script:AppDirArg = $value }
            '--install-dir' { $script:InstallDirArg = $value }
            '--service-name' { $script:ServiceName = $value }
            '--display-name' { $script:DisplayName = $value }
            '--description' { $script:Description = $value }
            '--winsw' { $script:WinSwArg = $value }
            '--env' { $script:EnvEntries += $value }
            '--no-start' { $script:NoStart = $true }
            '--help' { $script:ShowHelp = $true }
            '-h' { $script:ShowHelp = $true }
            default { Fail "未知参数: $name" }
        }
    }
}

function Resolve-NormalizedPath {
    param([string]$Path, [string]$BaseDir)
    if ([string]::IsNullOrWhiteSpace($Path)) {
        return ''
    }
    if ([System.IO.Path]::IsPathRooted($Path)) {
        return [System.IO.Path]::GetFullPath($Path)
    }
    return [System.IO.Path]::GetFullPath((Join-Path $BaseDir $Path))
}

function ConvertTo-XmlText {
    param([string]$Value)
    return [System.Security.SecurityElement]::Escape($Value)
}

function Test-IsAdministrator {
    $identity = [System.Security.Principal.WindowsIdentity]::GetCurrent()
    $principal = New-Object System.Security.Principal.WindowsPrincipal($identity)
    return $principal.IsInRole([System.Security.Principal.WindowsBuiltInRole]::Administrator)
}

function Assert-Administrator {
    param([string]$ActionName)
    if (-not (Test-IsAdministrator)) {
        Fail "执行 $ActionName 需要管理员权限，请右键以管理员身份打开 PowerShell 或终端后重试"
    }
}

function Get-ServiceOrNull {
    param([string]$Name)
    return Get-Service -Name $Name -ErrorAction SilentlyContinue
}

function Get-ServiceWrapperPath {
    param([string]$Name)
    try {
        $filter = "Name='{0}'" -f $Name.Replace("'", "''")
        $svc = Get-CimInstance -ClassName Win32_Service -Filter $filter -ErrorAction Stop
    }
    catch {
        return $null
    }
    if (-not $svc -or [string]::IsNullOrWhiteSpace($svc.PathName)) {
        return $null
    }
    $raw = $svc.PathName.Trim()
    if ($raw.StartsWith('"')) {
        $end = $raw.IndexOf('"', 1)
        if ($end -gt 1) {
            return $raw.Substring(1, $end - 1)
        }
    }
    if ($raw -match '^(.*?\.exe)(\s|$)') {
        return $Matches[1]
    }
    return $raw
}

function Resolve-WrapperPath {
    param([string]$Name, [string]$FallbackDir)
    $path = Get-ServiceWrapperPath -Name $Name
    if (-not [string]::IsNullOrWhiteSpace($path)) {
        return $path
    }
    return (Join-Path $FallbackDir ($Name + '-service.exe'))
}

function Invoke-ServiceWrapper {
    param([string]$WrapperExe, [string[]]$WrapperArgs)
    $previousErrorAction = $ErrorActionPreference
    $ErrorActionPreference = 'Continue'
    try {
        & $WrapperExe @WrapperArgs 2>&1 | ForEach-Object { Write-Host $_ }
        $code = $LASTEXITCODE
    }
    finally {
        $ErrorActionPreference = $previousErrorAction
    }
    return $code
}

function Parse-ServiceEnv {
    $envMap = [ordered]@{}
    foreach ($entry in $script:EnvEntries) {
        $idx = $entry.IndexOf('=')
        if ($idx -le 0) {
            Fail "--env 格式应为 KEY=VALUE，当前值: $entry"
        }
        $key = $entry.Substring(0, $idx).Trim()
        $value = $entry.Substring($idx + 1)
        if ([string]::IsNullOrWhiteSpace($key)) {
            Fail "--env 的变量名不能为空"
        }
        if ($key.Contains('=') -or $key -match '[\x00-\x1f]') {
            Fail "--env 的变量名非法: $key"
        }
        $envMap[$key] = $value
    }
    return $envMap
}

function Find-AppLauncher {
    param([string]$AppDir)
    $appSubDir = Join-Path $AppDir 'app'
    if (-not (Test-Path -LiteralPath $appSubDir -PathType Container)) {
        Fail "app-image 目录不完整，未找到: $appSubDir"
    }
    $launchers = @(Get-ChildItem -LiteralPath $AppDir -Filter '*.exe' -File -ErrorAction SilentlyContinue)
    if ($launchers.Count -eq 0) {
        Fail "未在 $AppDir 找到 jpackage 启动器 exe，请先执行 package-windows.ps1 --type app-image"
    }
    foreach ($launcher in $launchers) {
        $cfg = Join-Path $appSubDir ($launcher.BaseName + '.cfg')
        if (Test-Path -LiteralPath $cfg -PathType Leaf) {
            return $launcher.FullName
        }
    }
    if ($launchers.Count -eq 1) {
        return $launchers[0].FullName
    }
    Fail "在 $AppDir 找到多个 exe，无法确定 jpackage 启动器，请清理无关 exe 后重试"
}

function New-WinSwXml {
    param(
        [string]$ServiceId,
        [string]$ServiceDisplayName,
        [string]$ServiceDescription,
        [string]$Executable,
        [string]$WorkingDir,
        [System.Collections.IDictionary]$EnvMap
    )

    $lines = New-Object System.Collections.Generic.List[string]
    [void]$lines.Add('<service>')
    [void]$lines.Add(('  <id>{0}</id>' -f (ConvertTo-XmlText $ServiceId)))
    [void]$lines.Add(('  <name>{0}</name>' -f (ConvertTo-XmlText $ServiceDisplayName)))
    [void]$lines.Add(('  <description>{0}</description>' -f (ConvertTo-XmlText $ServiceDescription)))
    [void]$lines.Add(('  <executable>{0}</executable>' -f (ConvertTo-XmlText $Executable)))
    [void]$lines.Add(('  <workingdirectory>{0}</workingdirectory>' -f (ConvertTo-XmlText $WorkingDir)))
    [void]$lines.Add('  <startmode>Automatic</startmode>')
    [void]$lines.Add('  <stoptimeout>15 sec</stoptimeout>')
    [void]$lines.Add('  <onfailure action="restart" delay="10 sec"/>')
    [void]$lines.Add('  <resetfailure>1 hour</resetfailure>')
    [void]$lines.Add('  <!-- 应用日志由 logback-spring.xml 记录，关闭 WinSW 对标准输出/错误的捕获 -->')
    [void]$lines.Add('  <log mode="none" />')
    if ($EnvMap) {
        foreach ($key in $EnvMap.Keys) {
            [void]$lines.Add(('  <env name="{0}" value="{1}" />' -f (ConvertTo-XmlText ([string]$key)), (ConvertTo-XmlText ([string]$EnvMap[$key]))))
        }
    }
    [void]$lines.Add('</service>')
    return ($lines -join [Environment]::NewLine) + [Environment]::NewLine
}

function Prepare-ServiceFiles {
    param([System.Collections.IDictionary]$EnvMap)

    if (-not (Test-Path -LiteralPath $script:AppDir -PathType Container)) {
        Fail "app-image 目录不存在: $($script:AppDir)。请先执行 package-windows.ps1 --type app-image，或通过 --app-dir 指定正确目录"
    }
    if (-not (Test-Path -LiteralPath $script:WinSwPath -PathType Leaf)) {
        Fail "未找到 WinSW 可执行文件: $($script:WinSwPath)"
    }

    $launcherExe = Find-AppLauncher -AppDir $script:AppDir
    New-Item -ItemType Directory -Force -Path $script:InstallDir | Out-Null

    $wrapperExe = Join-Path $script:InstallDir ($script:ServiceName + '-service.exe')
    $wrapperXml = Join-Path $script:InstallDir ($script:ServiceName + '-service.xml')

    $sourceWinSw = [System.IO.Path]::GetFullPath($script:WinSwPath)
    $targetWrapper = [System.IO.Path]::GetFullPath($wrapperExe)
    if ($sourceWinSw -ne $targetWrapper) {
        Copy-Item -LiteralPath $script:WinSwPath -Destination $wrapperExe -Force
    }

    $xml = New-WinSwXml -ServiceId $script:ServiceName -ServiceDisplayName $script:DisplayName `
        -ServiceDescription $script:Description -Executable $launcherExe `
        -WorkingDir $script:AppDir -EnvMap $EnvMap
    $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText($wrapperXml, $xml, $utf8NoBom)

    $script:WrapperExePath = $wrapperExe
    $script:WrapperXmlPath = $wrapperXml
    $script:LauncherExePath = $launcherExe
}

function Show-ServiceStatus {
    $svc = Get-ServiceOrNull -Name $script:ServiceName
    if (-not $svc) {
        Write-Host "服务不存在: $($script:ServiceName)"
        return $false
    }
    $wrapper = Get-ServiceWrapperPath -Name $script:ServiceName
    Write-Host ("服务名称: {0}" -f $svc.Name)
    Write-Host ("显示名称: {0}" -f $svc.DisplayName)
    Write-Host ("运行状态: {0}" -f $svc.Status)
    if (-not [string]::IsNullOrWhiteSpace($wrapper)) {
        Write-Host ("包装器:   {0}" -f $wrapper)
    }
    return $true
}

function Start-ServiceByWrapper {
    $wrapper = Resolve-WrapperPath -Name $script:ServiceName -FallbackDir $script:InstallDir
    if (Test-Path -LiteralPath $wrapper -PathType Leaf) {
        $code = Invoke-ServiceWrapper -WrapperExe $wrapper -WrapperArgs @('start')
        if ($code -ne 0) {
            Fail "启动服务失败，退出码 $code。请检查 Windows 事件查看器、应用日志（默认 $script:AppDir\logs）以及包装器日志 $script:InstallDir\$script:ServiceName-service.wrapper.log"
        }
    }
    else {
        Start-Service -Name $script:ServiceName
    }
}

function Stop-ServiceByWrapper {
    $svc = Get-ServiceOrNull -Name $script:ServiceName
    if (-not $svc) {
        Fail "服务不存在: $($script:ServiceName)"
    }
    if ($svc.Status -eq 'Stopped') {
        return
    }
    $wrapper = Resolve-WrapperPath -Name $script:ServiceName -FallbackDir $script:InstallDir
    if (Test-Path -LiteralPath $wrapper -PathType Leaf) {
        $code = Invoke-ServiceWrapper -WrapperExe $wrapper -WrapperArgs @('stop')
        if ($code -ne 0) {
            Fail "停止服务失败，退出码 $code"
        }
    }
    else {
        Stop-Service -Name $script:ServiceName -Force
    }
}

Parse-Args -ArgList $args

if ($ShowHelp) {
    Show-Usage
    exit 0
}

if ([string]::IsNullOrWhiteSpace($Action)) {
    Fail '必须通过 --action 指定动作: install、prepare、uninstall、start、stop、restart、status'
}
$Action = $Action.ToLowerInvariant()
if ($Action -notin @('install', 'prepare', 'uninstall', 'start', 'stop', 'restart', 'status')) {
    Fail "--action 仅支持 install、prepare、uninstall、start、stop、restart、status，当前值: $Action"
}
if ($ServiceName -notmatch '^[A-Za-z0-9][A-Za-z0-9_.-]*$') {
    Fail '--service-name 只能包含字母、数字、点、下划线和连字符，且以字母或数字开头'
}
if ([string]::IsNullOrWhiteSpace($DisplayName)) {
    Fail '--display-name 不能为空'
}
if ([string]::IsNullOrWhiteSpace($Description)) {
    Fail '--description 不能为空'
}

$currentDir = (Get-Location).ProviderPath
if ([string]::IsNullOrWhiteSpace($AppDirArg)) {
    $AppDir = Join-Path $ProjectDir 'build\jpackage\dist\download-service'
}
else {
    $AppDir = Resolve-NormalizedPath -Path $AppDirArg -BaseDir $currentDir
}
if ([string]::IsNullOrWhiteSpace($InstallDirArg)) {
    $InstallDir = $AppDir
}
else {
    $InstallDir = Resolve-NormalizedPath -Path $InstallDirArg -BaseDir $currentDir
}
if ([string]::IsNullOrWhiteSpace($WinSwArg)) {
    $WinSwPath = Join-Path $PSScriptRoot 'WinSW.exe'
}
else {
    $WinSwPath = Resolve-NormalizedPath -Path $WinSwArg -BaseDir $currentDir
}
$AppDir = [System.IO.Path]::GetFullPath($AppDir)
$InstallDir = [System.IO.Path]::GetFullPath($InstallDir)
$WinSwPath = [System.IO.Path]::GetFullPath($WinSwPath)

switch ($Action) {
    'prepare' {
        $envMap = Parse-ServiceEnv
        Prepare-ServiceFiles -EnvMap $envMap
        $appLogDir = if ($envMap.Contains('DOWNLOAD_LOG_PATH') -and -not [string]::IsNullOrWhiteSpace([string]$envMap['DOWNLOAD_LOG_PATH'])) {
            [string]$envMap['DOWNLOAD_LOG_PATH']
        }
        else {
            Join-Path $script:AppDir 'logs'
        }
        Write-Host "WinSW 配置已生成（未注册服务）"
        Write-Host "  包装器:   $($script:WrapperExePath)"
        Write-Host "  配置文件: $($script:WrapperXmlPath)"
        Write-Host "  应用日志: $appLogDir（WinSW 输出日志已关闭）"
        Write-Host "  启动程序: $($script:LauncherExePath)"
        Write-Host "  工作目录: $($script:AppDir)"
        Write-Host "部署到目标机器后，以管理员身份执行:"
        Write-Host "  `"$($script:WrapperExePath)`" install"
        Write-Host "  `"$($script:WrapperExePath)`" start"
        Write-Host "也可以把整个 packaging 目录一起带上，执行 service-windows.ps1 --action install --app-dir ..."
    }

    'install' {
        Assert-Administrator -ActionName 'install'
        if (Get-ServiceOrNull -Name $ServiceName) {
            Fail "服务已存在: $ServiceName。请先执行 --action uninstall，或使用 --service-name 指定其他名称"
        }
        $envMap = Parse-ServiceEnv
        Prepare-ServiceFiles -EnvMap $envMap
        Write-Host "正在注册 Windows 服务: $ServiceName"
        $code = Invoke-ServiceWrapper -WrapperExe $script:WrapperExePath -WrapperArgs @('install')
        if ($code -ne 0 -or -not (Get-ServiceOrNull -Name $ServiceName)) {
            Fail "注册服务失败，退出码 $code。配置文件位于 $script:WrapperXmlPath"
        }
        Write-Host "服务已注册: $ServiceName"
        Write-Host "  配置文件: $($script:WrapperXmlPath)"
        $appLogDir = if ($envMap.Contains('DOWNLOAD_LOG_PATH') -and -not [string]::IsNullOrWhiteSpace([string]$envMap['DOWNLOAD_LOG_PATH'])) {
            [string]$envMap['DOWNLOAD_LOG_PATH']
        }
        else {
            Join-Path $script:AppDir 'logs'
        }
        Write-Host "  应用日志: $appLogDir（WinSW 输出日志已关闭）"
        if (-not $NoStart) {
            $startCode = Invoke-ServiceWrapper -WrapperExe $script:WrapperExePath -WrapperArgs @('start')
            if ($startCode -ne 0) {
                Write-Host "服务已安装但启动失败，请检查应用日志（默认 $($script:AppDir)\logs）和 Windows 事件查看器"
                Fail "启动服务失败，退出码 $startCode"
            }
        }
        Show-ServiceStatus | Out-Null
    }

    'uninstall' {
        Assert-Administrator -ActionName 'uninstall'
        $svc = Get-ServiceOrNull -Name $ServiceName
        if (-not $svc) {
            Fail "服务不存在: $ServiceName"
        }
        $wrapper = Resolve-WrapperPath -Name $ServiceName -FallbackDir $InstallDir
        if (Test-Path -LiteralPath $wrapper -PathType Leaf) {
            if ($svc.Status -ne 'Stopped') {
                Invoke-ServiceWrapper -WrapperExe $wrapper -WrapperArgs @('stop') | Out-Null
            }
            $code = Invoke-ServiceWrapper -WrapperExe $wrapper -WrapperArgs @('uninstall')
            if ($code -ne 0 -and (Get-ServiceOrNull -Name $ServiceName)) {
                Fail "卸载服务失败，退出码 $code"
            }
        }
        else {
            $previousErrorAction = $ErrorActionPreference
            $ErrorActionPreference = 'Continue'
            try {
                & sc.exe delete $ServiceName | ForEach-Object { Write-Host $_ }
                $code = $LASTEXITCODE
            }
            finally {
                $ErrorActionPreference = $previousErrorAction
            }
            if ($code -ne 0 -and (Get-ServiceOrNull -Name $ServiceName)) {
                Fail "卸载服务失败，退出码 $code"
            }
        }
        Write-Host "服务已卸载: $ServiceName（程序文件、配置和日志仍保留）"
    }

    'start' {
        Assert-Administrator -ActionName 'start'
        if (-not (Get-ServiceOrNull -Name $ServiceName)) {
            Fail "服务不存在: $ServiceName，请先执行 --action install"
        }
        Start-ServiceByWrapper
        Show-ServiceStatus | Out-Null
    }

    'stop' {
        Assert-Administrator -ActionName 'stop'
        if (-not (Get-ServiceOrNull -Name $ServiceName)) {
            Fail "服务不存在: $ServiceName"
        }
        Stop-ServiceByWrapper
        Show-ServiceStatus | Out-Null
    }

    'restart' {
        Assert-Administrator -ActionName 'restart'
        if (-not (Get-ServiceOrNull -Name $ServiceName)) {
            Fail "服务不存在: $ServiceName"
        }
        Stop-ServiceByWrapper
        Start-ServiceByWrapper
        Show-ServiceStatus | Out-Null
    }

    'status' {
        $exists = Show-ServiceStatus
        if (-not $exists) {
            exit 1
        }
    }
}