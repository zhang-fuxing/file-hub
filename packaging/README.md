# jpackage 打包脚本

三个平台的 `jpackage` 打包脚本使用**统一的 `--xxx` 参数形式**（Windows PowerShell 脚本也使用 `--java-home`、`--jar` 等参数），不读取 `JAVA_HOME`、`APP_JAR`、`SKIP_BUILD` 等环境变量来决定打包行为，避免环境变量污染。

`jpackage` 不能跨平台打包，必须在目标操作系统上运行对应脚本，并使用 JDK 21+（脚本会校验 Java 版本）。

| 平台 | 脚本 | 默认输出 |
|---|---|---|
| Windows | `package-windows.ps1` | `build/jpackage/dist/download-service/download-service.exe` |
| Linux | `package-linux.sh` | `build/jpackage/dist/download-service/bin/download-service` |
| macOS | `package-macos.sh` | `build/jpackage/dist/download-service.app` |

## 通用参数

| 参数 | 说明 | 默认值 |
|---|---|---|
| `--java-home <dir>` | JDK 21+ 目录；不传时使用 PATH 中的 `java`/`jpackage`，不读取 `JAVA_HOME` | 无 |
| `--jar <path>` | 指定预先构建好的可执行 jar；指定后自动跳过 Maven 编译 | 无 |
| `--type <type>` | 打包类型：Windows `app-image`/`exe`/`msi`；Linux `app-image`/`deb`/`rpm`；macOS `app-image`/`dmg`/`pkg` | `app-image` |
| `--skip-build` | 跳过 Maven，直接使用 `target/download-service-*.jar` | 不跳过 |
| `--app-version <ver>` | 应用版本（Windows 建议纯数字） | `1.0.0` |
| `--name <name>` | 应用名称 | `download-service` |
| `--modules <list>` | jlink 模块列表 | `java.se,jdk.unsupported,jdk.crypto.ec` |
| `--icon <path>` | 应用图标：Windows `.ico`、Linux `.png`、macOS `.icns` | 无 |
| `--mvn <path>` | 指定 Maven 可执行文件；默认优先 `mvn`，其次项目 `mvnw` | 自动查找 |
| `--help`, `-h` | 显示帮助 | - |

平台专属参数：

| 平台 | 参数 | 说明 | 默认值 |
|---|---|---|---|
| Windows | `--console` | 生成命令行窗口启动器（用于调试）；不加时生成 GUI 启动器，后台运行/注册服务不弹黑框 | 不加 |
| Windows | `--upgrade-uuid <uuid>` | `exe`/`msi` 升级 UUID | 无 |
| Linux | `--deb-maintainer <string>` | deb 维护者 | `download-service <maintainer@example.com>` |
| Linux | `--rpm-license-type <type>` | rpm license 类型 | `Proprietary` |
| macOS | `--bundle-id <id>` | 应用包标识 | `com.kingshine.download-service` |

## 示例

### Windows

```powershell
# 直接使用预先构建好的 jar，不执行 Maven 编译
.\packaging\package-windows.ps1 `
  --java-home D:\env\java\21 `
  --jar D:\artifacts\download-service-0.0.1.jar

# 跳过 Maven，使用 target 下已有 jar（默认生成 GUI 启动器，双击不弹黑框）
.\packaging\package-windows.ps1 --java-home D:\env\java\21 --skip-build

# 需要看控制台输出时，显式生成命令行窗口启动器（仅调试用）
.\packaging\package-windows.ps1 --java-home D:\env\java\21 --skip-build --console

# 生成 exe 安装包（需要安装 WiX Toolset 并加入 PATH）
.\packaging\package-windows.ps1 `
  --java-home D:\env\java\21 `
  --jar D:\artifacts\download-service-0.0.1.jar `
  --type exe `
  --upgrade-uuid 3f0e6d1a-8d6c-4f55-9a66-2f6e8a9b7c01
```

### Windows 后台运行与注册为服务

默认打包产物已是 GUI 启动器，双击不会打开命令行窗口；要长期稳定运行，推荐结合项目内置的 WinSW 注册为 Windows 服务（无需联网下载，换机器也可直接使用）：

```powershell
.\packaging\package-windows.ps1 --java-home D:\env\java\21 --skip-build --type app-image

# 将 app-image 复制到部署目录后，以管理员身份注册服务
.\packaging\windows-service\service-windows.ps1 `
  --action install `
  --app-dir D:\apps\download-service `
  --install-dir D:\apps\download-service-service `
  --env DOWNLOAD_STORE_TYPE=sqlite `
  --env DOWNLOAD_SQLITE_PATH=D:\data\download.db `
  --env DOWNLOAD_ROOT_PATH=D:\data\files
```

详细步骤、启停/卸载命令、日志位置和常见问题见 [windows-service/README.md](windows-service/README.md)；WinSW 原理、XML 配置与命令行用法见 [windows-service/WinSW-guide.md](windows-service/WinSW-guide.md)。

### Linux

```bash
chmod +x packaging/package-linux.sh

# 直接使用预构建 jar
./packaging/package-linux.sh \
  --java-home /opt/jdk-21 \
  --jar /opt/artifacts/download-service-0.0.1.jar

# deb 安装包（需要 dpkg-deb、fakeroot）
./packaging/package-linux.sh \
  --java-home /opt/jdk-21 \
  --jar /opt/artifacts/download-service-0.0.1.jar \
  --type deb \
  --deb-maintainer "kingshine <ops@example.com>"

# rpm 安装包（需要 rpm-build）
./packaging/package-linux.sh \
  --java-home /opt/jdk-21 \
  --jar /opt/artifacts/download-service-0.0.1.jar \
  --type rpm \
  --rpm-license-type Proprietary
```

### macOS

```bash
chmod +x packaging/package-macos.sh

# app-image（架构与当前 JDK 一致，arm64/x64 不能跨架构打包）
./packaging/package-macos.sh \
  --java-home /Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home \
  --jar /opt/artifacts/download-service-0.0.1.jar

# dmg / pkg
./packaging/package-macos.sh \
  --java-home /Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home \
  --jar /opt/artifacts/download-service-0.0.1.jar \
  --type dmg \
  --bundle-id com.kingshine.download-service
```

## 执行流程

1. 通过 `--java-home`（或 PATH）定位 JDK 21+，校验 Java 版本；
2. 如果指定 `--jar` 则直接使用并跳过 Maven；否则在未传 `--skip-build` 时执行 `mvn -B -DskipTests package`，再查找 `target/download-service-*.jar`（排除 `.original`）；
3. 只把该 jar 复制到 `build/jpackage/stage`，再调用 `jpackage` 输出到 `build/jpackage/dist`；
4. 打包后的应用已内置裁剪后的 Java 运行时，目标机器无需安装 JDK。

## 说明

- jar 与平台无关：可以在开发机或 CI 用 JDK 21 构建一次，拷贝到目标平台后用 `--jar` 直接打包；目标机器不需要源码和 Maven，只需要目标平台的 JDK 21+（提供 `jpackage` 和 `jmods`）。
- `--java-home` 仅在本脚本启动子进程时设置 `JAVA_HOME`，确保 Maven 和 `jpackage` 使用指定的 JDK；不传时不会读取环境变量 `JAVA_HOME`，只使用 PATH 中的 `java`/`jpackage`，版本不满足 21 会直接报错。
- 打包后的进程仍会继承启动时的环境变量，`DOWNLOAD_STORE_TYPE`、`DOWNLOAD_ROOT_PATH`、`DOWNLOAD_SQLITE_PATH`、`DOWNLOAD_API_TOKEN` 等业务配置仍可按原方式覆盖。
- 配置里 `./data/...` 是相对**进程工作目录**的路径；服务器部署建议使用绝对路径环境变量，或在 systemd / Windows 服务配置中设置工作目录。
- Windows 生成 `exe` / `msi` 需要 WiX Toolset 3.x 及以上并在 PATH 中；只生成 `app-image` 不需要 WiX。
- Windows 后台/服务部署使用项目内置的 `packaging/windows-service/WinSW.exe`（v2.15.0 x64，自包含），不需要联网；服务脚本的 `install`/`uninstall`/`start`/`stop`/`restart` 需要管理员权限，`prepare`/`status` 不需要。
- Linux 的 `deb` 需要 `dpkg-deb`、`fakeroot`，`rpm` 需要 `rpm-build`；`app-image` 不需要这些工具。
- 如启动报 `ClassNotFoundException` / `NoClassDefFoundError`，通过 `--modules` 补充对应 JDK 模块后重新打包。