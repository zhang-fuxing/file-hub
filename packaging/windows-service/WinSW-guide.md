# WinSW 使用说明

本文介绍项目内置的 [WinSW](https://github.com/winsw/winsw)（Windows Service Wrapper）的配置、命令行用法以及与 `service-windows.ps1` 的关系。

## 1. WinSW 是什么

WinSW 是一个轻量的 Windows 服务包装器：它把普通可执行程序包装成标准的 Windows 服务，交给 Windows 服务控制管理器（SCM）管理，从而支持开机自启动、后台运行、失败重启以及通过“服务”管理器或 `sc.exe` 启停。

WinSW 本身只做三件事：

1. 作为服务入口运行，并向 Windows 报告服务状态；
2. 读取与自身同名的 XML 配置文件；
3. 按 XML 启动目标程序、设置工作目录和环境变量、在停止服务时结束进程树。

本项目内置的文件：

| 文件 | 说明 |
|---|---|
| `WinSW.exe` | WinSW v2.15.0 x64 自包含版本，不依赖目标机器预装 .NET |
| `WinSW.exe.sha256` | 官方二进制 SHA-256 校验值 |
| `WinSW-LICENSE.txt` | WinSW MIT 许可证 |
| `service-windows.ps1` | 本项目封装的管理脚本（推荐使用） |
| `WinSW-guide.md` | 本文档 |

> `WinSW.exe` 随项目一起分发，换机器构建或部署时不需要联网下载。

## 2. 文件组成与命名规则

WinSW 要求**包装器可执行文件与 XML 配置文件放在同一目录，且文件名（不含扩展名）完全相同**。

本项目生成的部署文件示例：

```text
D:\apps\download-service-service\
├── download-service-service.exe     # 由 WinSW.exe 复制并重命名
├── download-service-service.xml     # 服务配置
└── download-service-service.wrapper.log  # WinSW 自身生成的少量包装器日志
```

服务 ID（`<id>`）是 `download-service`，与包装器文件名无关；但包装器文件名必须与 XML 文件名一致。

推荐把程序目录和服务目录分开：

| 路径 | 用途 |
|---|---|
| `D:\apps\download-service` | jpackage app-image 程序目录（`download-service.exe`、`app\`、`runtime\`），应用日志默认在 `logs\` |
| `D:\apps\download-service-service` | WinSW 包装器、XML 配置与包装器日志 |
| `D:\data\files` | 共享文件目录（通过 `DOWNLOAD_ROOT_PATH` 指定） |

这样做的好处是升级下载服务程序时，只需替换 `D:\apps\download-service` 下的程序文件，不会覆盖服务 XML 配置。

## 3. WinSW 如何启动本服务

`service-windows.ps1` 生成的 XML 大致如下：

```xml
<service>
  <id>download-service</id>
  <name>Download Service</name>
  <description>File download service</description>
  <executable>D:\apps\download-service\download-service.exe</executable>
  <workingdirectory>D:\apps\download-service</workingdirectory>
  <startmode>Automatic</startmode>
  <stoptimeout>15 sec</stoptimeout>
  <onfailure action="restart" delay="10 sec"/>
  <resetfailure>1 hour</resetfailure>
  <!-- 应用日志由 logback-spring.xml 记录，关闭 WinSW 对标准输出/错误的捕获 -->
  <log mode="none" />
  <env name="DOWNLOAD_STORE_TYPE" value="sqlite" />
  <env name="DOWNLOAD_SQLITE_PATH" value="D:\data\download.db" />
  <env name="DOWNLOAD_ROOT_PATH" value="D:\data\files" />
</service>
```

主要字段说明：

| 字段 | 说明 |
|---|---|
| `<id>` | Windows 服务 ID（服务管理器中的“服务名称”），同一台机器必须唯一 |
| `<name>` / `<description>` | 服务管理器里显示的名称与描述 |
| `<executable>` | 要运行的程序。jpackage app-image 的 `runtime\bin` 中没有 `java.exe`，因此这里指向 app-image 根目录的启动器 `download-service.exe` |
| `<workingdirectory>` | 服务工作目录，设为 app-image 目录。配置中的 `./data`、`./logs` 等相对路径都以该目录为基准 |
| `<startmode>` | 服务启动类型，`Automatic` 表示开机自动启动 |
| `<stoptimeout>` | 停止服务时等待进程正常退出的时间，超时后 WinSW 会结束进程树 |
| `<onfailure>` | 失败后的动作；这里是 10 秒后自动重启服务 |
| `<resetfailure>` | 失败计数重置时间；服务稳定运行 1 小时后重新计算失败次数 |
| `<log mode="none" />` | 关闭 WinSW 对目标程序标准输出/错误的捕获，不生成 `.out.log` 和 `.err.log` |
| `<env name="..." value="..." />` | 注入服务进程的环境变量，用于覆盖 `application.yml` 中的配置 |

### 关于日志

当前配置使用 `<log mode="none" />`：

- WinSW **不再记录**目标程序的 `*.out.log` / `*.err.log`；
- 应用自身由 `logback-spring.xml` 写日志，默认文件为 `<app-dir>\logs\download-service.log`，按天和 10MB 滚动，保留 7 天且总大小不超过 1GB；
- 安装服务时可通过 `--env DOWNLOAD_LOG_PATH=D:\data\logs` 把应用日志改到独立目录；
- WinSW 仍会在 XML 同目录生成一个很小的 `<服务文件名>.wrapper.log`，只记录包装器自身启动信息或无法启动目标程序时的错误，不记录应用业务日志；该文件由 WinSW 内部固定生成，目前不能通过 XML 完全关闭。

如果临时排查问题需要让 WinSW 重新捕获控制台输出，可停止服务后手工把 `<log mode="none" />` 改为：

```xml
<logpath>D:\apps\download-service-service\logs</logpath>
<log mode="roll-by-size">
  <sizeThreshold>10240</sizeThreshold>
  <keepFiles>8</keepFiles>
</log>
```

修改 XML 后重启服务生效。

## 4. WinSW 命令

WinSW 2.15.0 支持的命令可通过包装器自身的帮助查看：

```powershell
& 'D:\apps\download-service-service\download-service-service.exe' --help
```

常用命令：

| 命令 | 说明 | 是否需要管理员 |
|---|---|---|
| `install` | 将 XML 描述的服务注册到 Windows 服务控制器 | 是 |
| `uninstall` | 停止并卸载服务，不删除程序、XML 和日志文件 | 是 |
| `start` | 启动已注册的服务 | 是 |
| `stop` | 停止服务 | 是 |
| `stopwait` | 停止服务并等待服务真正停止 | 是 |
| `restart` | 重启服务 | 是 |
| `status` | 查看服务状态，输出类似 `NonExistent`、`Stopped`、`Running` | 否 |
| `test` | 检查服务能否启动后停止 | 通常需要管理员 |
| `testwait` | 启动服务，按任意键后停止 | 通常需要管理员 |
| `version` | 打印 WinSW 版本 | 否 |
| `help` | 打印命令帮助，别名 `--help`、`-h`、`-?`、`/?` | 否 |

`restart!` 是供包装器子进程调用的内部自重启命令，日常运维使用 `restart` 即可。

### 手动管理服务

使用脚本 `--action prepare` 生成配置后，也可以在目标机器上直接用 WinSW 包装器操作。**修改服务的命令请以管理员身份打开 PowerShell**：

```powershell
$w = 'D:\apps\download-service-service\download-service-service.exe'

# 注册服务（读取 XML 中的 id、名称、描述、启动类型等）
& $w install

# 启动并查看状态
& $w start
& $w status

# 重启 / 停止
& $w restart
& $w stop

# 卸载服务（保留 XML、程序文件和已有日志）
& $w uninstall
```

说明：

- `install` 只注册服务，不会自动启动；需要再执行 `start`（项目脚本的 `--action install` 默认会自动启动，除非传了 `--no-start`）。
- 修改 XML 后，运行中的服务不会自动重新加载配置；执行 `stop` 再 `start`，或者执行 `restart`。
- 服务 ID、显示名称、描述、启动类型等注册信息通常在 `install` 时写入服务控制器；修改这些字段后需要 `uninstall` 再 `install`，仅修改 `<env>`、`<workingdirectory>` 等运行配置则重启服务即可生效。
- `uninstall` 不会删除目录文件；确认服务卸载后可手工清理 `D:\apps\download-service-service` 和不再需要的日志。

## 5. 与 `service-windows.ps1` 的对应关系

推荐优先使用项目脚本，它会自动完成检查、复制、生成 XML 和调用 WinSW：

| 脚本动作 | 实际行为 |
|---|---|
| `--action prepare` | 检查 app-image 与 `WinSW.exe`，复制包装器并生成 XML；不注册服务、不需要管理员 |
| `--action install` | 执行 `prepare`，调用包装器 `install`，默认再调用 `start`；需要管理员 |
| `--action start` | 调用包装器 `start` |
| `--action stop` | 调用包装器 `stop` |
| `--action restart` | 调用包装器 `stop` 再 `start` |
| `--action uninstall` | 停止并调用包装器 `uninstall`；保留程序、配置和已有日志 |
| `--action status` | 读取 Windows 服务状态（不依赖包装器命令） |

脚本参数、部署步骤和常见问题见同目录的 [README.md](README.md)。

### 已有服务如何关闭 WinSW 输出日志

如果机器上已经用旧版脚本安装过服务，更新代码后不会自动修改已有 XML。选择以下任一方式：

1. 先用管理员执行 `--action stop`，手工编辑已有的 `<install-dir>\<service-name>-service.xml`：删除 `<logpath>` 和原来的 `<log mode="roll-by-size">...</log>` 块，替换为 `<log mode="none" />`，保存后 `--action start`；
2. 或者用新脚本以相同 `--action prepare --app-dir ... --install-dir ...` 重新生成 XML（注意：重新生成会覆盖 XML，原来通过 `--env` 写入的环境变量需要再次传入），然后重启服务。

确认服务已不再写入 `<install-dir>\logs\` 后，可以手工删除该目录释放空间；应用日志仍然在 `<app-dir>\logs\download-service.log`。

## 6. 常见问题

- **执行 `install` 报权限错误**：请用管理员 PowerShell 或管理员终端运行；`status` 和 `version` 不需要管理员。
- **提示 `Unable to locate WinSW.[xml|yml] file within executable directory`**：包装器 exe 和 XML 不在同一目录，或文件名不一致。检查两者的基础名称是否完全相同。
- **服务启动失败**：先看应用日志 `<app-dir>\logs\download-service.log`，再看 `<install-dir>\<service-name>-service.wrapper.log` 和 Windows 事件查看器（“Windows 日志 → 应用程序”，来源为服务 ID）。因为 WinSW 输出日志已关闭，目标程序启动前失败时不会再有 `*.err.log`。
- **需要看控制台输出调试**：使用 `packaging/package-windows.ps1 --console` 生成命令行版 app-image，直接运行其中的 `download-service.exe` 查看输出；服务部署仍使用无 `--console` 的 GUI 启动器。
- **需要更换运行账号**：服务默认以 `LocalSystem` 运行。可在 XML 中配置 `<serviceaccount>` 后重新安装服务，并确保该账号对共享目录、SQLite/H2 数据库目录和应用日志目录有读写权限。
- **安全提示**：XML 中的 `<env>` 会以明文保存 `DOWNLOAD_API_TOKEN` 等配置，请通过 ACL 限制服务目录和 XML 的访问权限。
- **升级程序**：先停止服务，替换 app-image 目录中的程序文件（保留应用日志目录），再启动服务。