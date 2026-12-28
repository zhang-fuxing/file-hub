# Windows 后台运行与注册为服务

本目录包含随项目一起分发的 [WinSW](https://github.com/winsw/winsw) 可执行文件和管理脚本，用来把 `file-hub` 注册为 Windows 服务，避免双击窗口被误关闭。WinSW 本身的命令、XML 字段与手工管理方式见 [WinSW-guide.md](WinSW-guide.md)。

## 目录内容

| 文件 | 说明 |
|---|---|
| `WinSW.exe` | WinSW v2.15.0 `WinSW-x64.exe`，x64 自包含版本，不依赖目标机器的 .NET 运行时 |
| `WinSW.exe.sha256` | 官方二进制 SHA-256 校验值 |
| `WinSW-LICENSE.txt` | WinSW MIT 许可证 |
| `service-windows.ps1` | 生成配置、安装、启停、查看状态和卸载服务的统一脚本 |
| `WinSW-guide.md` | WinSW 原理、XML 配置、命令行与手工管理用法说明 |

> `WinSW.exe` 已放在项目目录中，换机器构建/部署时**不需要联网下载 WinSW**。
> 当前内置的是 x64 版本；如目标机器是 Windows ARM64，可从 WinSW v2.15.0 Release 下载 `WinSW-arm64.exe` 替换它（或用 `--winsw` 指定）。

## 1. 打包不再弹命令行窗口

`packaging/package-windows.ps1` 默认生成 GUI 启动器（不传 `--win-console`），双击 `file-hub.exe` 不会再打开黑框：

```powershell
.\packaging\package-windows.ps1 `
  --java-home D:\env\java\21 `
  --skip-build `
  --type app-image
```

输出目录为 `build\jpackage\dist\file-hub`。调试时如果需要看控制台输出，可以显式加 `--console`：

```powershell
.\packaging\package-windows.ps1 --java-home D:\env\java\21 --skip-build --console
```

> 不带 `--console` 只是后台无窗口运行，进程仍在当前用户会话里，注销/误操作仍可能退出。
> 需要长期稳定运行请注册为 Windows 服务（见下文）。

## 2. 部署到目标机器

推荐把整个项目（或至少 `packaging\windows-service\` 目录）和 app-image 一起拷贝到目标机器。目标机器有两种方式：

- **目标机器有 JDK 21**：直接执行打包脚本（`--jar` 可复用已有 jar，无需重新编译）：

  ```powershell
  .\packaging\package-windows.ps1 `
    --java-home D:\env\java\21 `
    --jar .\target\file-hub-0.1.2.jar `
    --type app-image
  ```

- **目标机器没有 JDK**：在有 JDK 的机器上先生成 `build\jpackage\dist\file-hub`，把该目录复制到目标机器的固定位置，例如 `D:\apps\file-hub`。

建议把 app-image 和 WinSW 服务目录分开，升级程序时不会覆盖服务配置和日志：

| 路径 | 用途 |
|---|---|
| `D:\apps\file-hub` | app-image 程序目录（`file-hub.exe`、`app\`、`runtime\`），应用日志在 `logs\` |
| `D:\apps\file-hub-service` | WinSW 包装器、XML 配置（WinSW 输出日志已关闭） |
| `D:\data\files` | 共享文件目录，通过 `FILE_HUB_ROOT_PATH` 指定 |

服务启动的目录是 app-image 目录（`--app-dir`），所以配置中的 `./data/...`、`./logs/` 等相对路径会落在该目录下；生产环境建议全部用绝对路径环境变量，应用日志可通过 `FILE_HUB_LOG_PATH` 指定到独立目录。

## 3. 注册为 Windows 服务

在目标机器上以**管理员身份**打开 PowerShell：

```powershell
cd <项目目录>

.\packaging\windows-service\service-windows.ps1 `
  --action install `
  --app-dir D:\apps\file-hub `
  --install-dir D:\apps\file-hub-service `
  --service-name file-hub `
  --env FILE_HUB_STORE_TYPE=sqlite `
  --env FILE_HUB_SQLITE_PATH=D:\data\file-hub.db `
  --env FILE_HUB_ROOT_PATH=D:\data\files `
  --env FILE_HUB_API_TOKEN=change-me `
  --env SERVER_PORT=22222
```

执行后：

- 复制 `WinSW.exe` 为 `D:\apps\file-hub-service\file-hub-service.exe`；
- 生成同名的 `file-hub-service.xml`（使用 `<log mode="none" />` 关闭 WinSW 输出日志）；
- 注册服务 `file-hub`（开机自动启动，失败后 10 秒自动重启）；
- 默认立即启动服务；加 `--no-start` 可只注册不启动。

如果只想生成配置、不注册服务（不需要管理员），把 `--action install` 换成：

```powershell
.\packaging\windows-service\service-windows.ps1 `
  --action prepare `
  --app-dir D:\apps\file-hub `
  --install-dir D:\apps\file-hub-service `
  --env FILE_HUB_ROOT_PATH=D:\data\files
```

之后也可以直接在目标机器以管理员身份执行：

```powershell
& 'D:\apps\file-hub-service\file-hub-service.exe' install
& 'D:\apps\file-hub-service\file-hub-service.exe' start
```

## 4. 日常管理

```powershell
# 查看状态（不需要管理员）
.\packaging\windows-service\service-windows.ps1 --action status

# 启动、停止、重启（需要管理员）
.\packaging\windows-service\service-windows.ps1 --action start
.\packaging\windows-service\service-windows.ps1 --action stop
.\packaging\windows-service\service-windows.ps1 --action restart

# 卸载服务（需要管理员，保留程序文件、XML 配置与日志）
.\packaging\windows-service\service-windows.ps1 --action uninstall

# 如果安装了多个不同名称的服务
.\packaging\windows-service\service-windows.ps1 --action status --service-name my-file-hub
```

默认情况下服务和脚本操作的服务名都是 `file-hub`，所以非 `install` 命令不需要再传 `--app-dir` / `--install-dir`。

## 5. 日志与配置

- 应用自身通过 `logback-spring.xml` 把日志写入 `<app-dir>\logs\file-hub.log`（默认 `logging.file.path=./logs`），按天和 10MB 滚动，保留 7 天且总大小不超过 1GB；安装时可用 `--env FILE_HUB_LOG_PATH=D:\data\logs` 改到独立目录。服务升级建议只替换 app-image 中 `app\`、`runtime\` 等程序文件，保留 `logs\`。
- WinSW 输出日志已关闭：XML 使用 `<log mode="none" />`，不再捕获目标程序的标准输出/错误，也不会生成 `<install-dir>\logs\*.out.log` 和 `*.err.log`。WinSW 仍会在 XML 同目录生成一个很小的 `<service-name>-service.wrapper.log`，仅记录包装器自身启动信息或目标程序启动失败错误。
- 如果机器上已有旧版服务，需要按 [WinSW-guide.md](WinSW-guide.md) 的“已有服务如何关闭 WinSW 输出日志”章节更新已有 XML 或重新生成配置后重启。
- 配置文件为 `<install-dir>\<service-name>-service.xml`，修改后执行 `--action restart` 生效。
- XML 中的 `<env>` 会原样保存环境变量；如果包含 `FILE_HUB_API_TOKEN` 等敏感值，请限制安装目录的访问权限（ACL）。
- 服务默认以 `LocalSystem` 运行。如需指定账号，可在 XML 中配置 `<serviceaccount>` 后重新安装服务；共享目录、数据库文件必须对该账号可读写。
- 升级程序：先 `--action stop`，备份并替换 `D:\apps\file-hub` 下的程序文件，再 `--action start`。由于服务目录和程序目录分开，服务配置和日志不会被覆盖。
- 版本与升级流程：服务端版本以项目根目录 `pom.xml` 的 `<version>` 为唯一来源，`packaging\package-windows.ps1` 不传 `--app-version` 时会自动读取该版本号；`target\file-hub-<版本>.jar` 与打包生成的 app-image 版本保持一致。启动后用 `GET http://127.0.0.1:22222/api/server-info` 核对外部可见版本号（返回 `version`/`buildTime`/可选 `gitCommit`），Web 会在登录页与主页面底部、桌面客户端会在登录页与主窗口底部状态栏、Android 客户端会在登录页与设置「关于」自动展示该版本。升级时保留 `config\`、`data\`、`metadata\`、`logs\`，只替换 app-image 的 `app\`、`runtime\` 与启动器文件；完整升级命令示例见根目录 `README.md` 的「版本管理与升级部署」一节。

## 6. 常见问题

- **提示需要管理员权限**：`install`、`uninstall`、`start`、`stop`、`restart` 需要管理员 PowerShell；`prepare` 和 `status` 不需要。
- **找不到 app-image 启动器**：`--app-dir` 必须指向 `package-windows.ps1 --type app-image` 生成的目录（里面有 `file-hub.exe`、`app\file-hub-*.cfg`、`runtime\`）。
- **系统提示无法验证发布者/被拦截**：确认 `WinSW.exe` 校验值匹配 `WinSW.exe.sha256`；从项目复制时保留文件即可，若被 Windows 标记来自网络，可在文件属性中解除锁定。
- **服务启动失败**：先查看应用日志 `<app-dir>\logs\file-hub.log`，再查看 XML 同目录的 `<service-name>-service.wrapper.log` 和 Windows 事件查看器（“Windows 日志 → 应用程序”，来源为服务 ID）。WinSW 输出日志已关闭，不会再生成 `*.err.log` / `*.out.log`；常见原因是端口占用、共享目录无权限或配置路径不可访问。