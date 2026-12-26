# FileHub 桌面客户端（Windows / Linux）

与安卓客户端功能对齐的桌面客户端，使用 Kotlin + Compose Multiplatform Desktop 编写，复用后端现有 `/api/admin/**` 接口，不修改后端与安卓端代码。

## 功能

- **服务器连接**：填写基础地址（支持单端口反向代理路径前缀，如 `http://192.168.1.10:22222/file-hub`），测试连接、保存并连接；自动记录最近服务器历史（去重、最近使用在前、最多 8 条），历史地址可点击填入、点「连接」直接切换或删除
- **共享目录与虚拟根目录**：以虚拟根目录 `/` 列出全部静态/动态共享目录，点击进入；面包屑从 `根目录 /` 开始逐级导航，支持返回上级
- **文件浏览**：分页加载 + 触底自动加载更多、自然排序（名称 / 文件类型 / 大小 / 修改时间，升降序）、文件类型筛选（全部类型 / 文件夹 / 图片 / 视频 / 音频 / 文档 / 压缩包 / 其他，进入共享目录后可用）、搜索（当前目录 / 含子目录 / 全部共享目录；在 `/` 下固定搜索全部共享目录）、列表与网格视图切换（持久化）、列表显示「类型」列（如 `PNG 图片`、`文件夹`，网格卡片在元信息中显示）、图片/视频/文件夹缩略图（失败自动回退类型图标，文件夹仅服务端开启文件夹缩略图时请求）
- **文件操作**：新建文件夹、删除文件/空目录（确认弹窗；文件夹可勾选「强制递归删除」删除全部内容）、多选批量删除（顶栏进入多选模式，支持全选、已选计数、批量删除确认弹窗；所选含文件夹时可勾选强制递归删除；部分失败时仅保留失败项选中）、下载到本机下载目录
- **上传**：选择文件 / 选择文件夹（自动保持相对目录结构），按服务端分片大小分片断点上传；支持暂停、继续、取消、失败重试、409 冲突「覆盖并重试」；上传任务持久化到本地 `settings.json`，重启后中断任务恢复为暂停状态可继续；同名文件冲突与失败任务在传输面板优先展示
- **下载**：基于 `Range` 的断点续传（`.part` 临时分片保存在配置目录 `download-parts/`），完成后移动到下载目录，重名自动编号（`name (1).ext`）；支持失败重试与取消
- **传输面板**：上传/下载两个标签页，展示进度与状态、异常任务优先置顶、清空已结束任务、以及“自动清理已完成任务”开关
- **图片查看器**：全屏查看当前目录图片，滚轮缩放（最高 6x）、拖动平移、单击切换控制栏、双击放大/还原；上一张/下一张循环切换（`InfinitePages` 逻辑与 Android 相同）；自动轮播可开关，间隔 2/3/5/10 秒，手动切换自动暂停
- **视频播放器**：使用 VLCJ + 本机/指定目录的 libVLC 直接通过 `/api/admin/files/content` 播放；进度条拖动、播放/暂停、±10 秒、上一个/下一个（当前目录视频列表循环）、音量/静音、倍速（0.5x–2x）；按住画面左右拖动快进/快退（映射 15–120 秒，显示目标时间）；全屏切换；「设为封面」把当前播放秒数提交到封面重抽接口并刷新缩略图缓存版本；播放失败可重试
- **共享目录管理**：查看静态/动态目录、路径、缺失策略与动态开关状态；动态开启时可新增、编辑、删除，静态目录只读；操作后提示失效链接数与清理上传任务数
- **外观与背景**：默认渐变、纯色（预设色板 + 色相/饱和度/亮度滑杆）、本地图片背景（选择/更换/移除 + 透明度滑块），实时生效并持久化
- **程序图标**：窗口、任务栏和 app-image 入口使用统一定制的 FileHub 图标（`icons/file-hub.ico` 与 `src/main/resources/icons/file-hub.png`，由根目录 `branding/generate_icons.py` 生成）
- **跨页面保留**：关闭图片/视频查看器后保留原目录、搜索条件与滚动位置

## 与安卓客户端的差异说明

| 项目 | 安卓客户端 | 桌面客户端 |
|---|---|---|
| 上传来源 | 系统文件选择器（SAF） | AWT 文件 / 文件夹选择框，直接读取本机文件分片 |
| 下载位置 | 系统公共下载目录 | 默认 `~/Downloads`（配置文件目录可通过 `settings.json` 的 `downloadDirectory` 修改），重名自动编号 |
| 缩略图缓存 | Coil 内存/磁盘缓存 | Coil 3（OkHttp 网络层） |
| 视频播放 | Media3 ExoPlayer | VLCJ（libVLC，需本机安装 VLC 或指定 VLC 目录） |
| 图片缩放/切换 | 双指缩放、横向滑动翻页 | 滚轮缩放、鼠标拖动平移、左右按钮 / 方向键翻页 |
| 视频快进/快退 | 左右滑动屏幕 | 按住画面左右拖动 + `←` / `→`（±5 秒） |
| 下载任务持久化 | 仅当前进程 | 仅当前进程（上传任务会持久化） |

## 环境要求

| 项目 | 要求 |
|---|---|
| JDK | 17 及以上（已用 JDK 21 验证编译、测试与运行） |
| Gradle | 使用自带 Wrapper（Gradle 8.9），首次构建自动下载 |
| VLC | 播放视频需要本机有可用的 libVLC（VLC 3.x，已用 VLC 3.0.21 win64 验证）；只浏览/图片/传输不需要 VLC |
| 系统 | Windows 10/11 x64 或主流 Linux 桌面发行版（X11/XWayland，带 `libX11`、`libXext` 等 Swing/AWT 运行库） |

## 构建与运行

Windows（PowerShell / cmd）：

```powershell
cd desktop-client
$env:JAVA_HOME = "D:\env\java\21"
.\gradlew.bat run                       # 直接运行
.\gradlew.bat test                      # 运行单元测试
.\gradlew.bat packageUberJarForCurrentOS # 生成可执行的单文件 JAR（不依赖 jpackage）
```

Linux：

```bash
cd desktop-client
export JAVA_HOME=/path/to/jdk-21
./gradlew run
./gradlew test
./gradlew createDistributable
```

打包发布（只产出 app-image，不做 exe/msi/deb 安装包，`jpackage` 不能跨平台，需在目标系统上执行）：

```powershell
.\gradlew.bat createDistributable   # 生成独立可运行的 app-image 目录：build\compose\binaries\main\app\FileHub Desktop\
```

```bash
./gradlew createDistributable       # Linux 下同样生成 app-image 目录
# 可选：通用 Linux AppImage 单文件
./gradlew packageAppImage
```

app-image 目录可直接整体复制到其他同平台机器运行，入口为目录内的 `FileHub Desktop.exe`（Windows）或 `bin/FileHub Desktop`（Linux）。

## VLC 配置（视频播放）

桌面客户端按以下顺序查找包含 `libvlc.dll` / `libvlc.so*` / `libvlc.dylib` 的目录：

1. JVM 系统属性 `-Dfilehub.vlc.home=<目录>`
2. 环境变量 `FILE_HUB_VLC_HOME`
3. 环境变量 `VLC_HOME`
4. `jna.library.path`
5. 系统默认安装位置（Windows：`C:\Program Files\VideoLAN\VLC`、`C:\Program Files (x86)\VideoLAN\VLC`；Linux：`/usr/lib/x86_64-linux-gnu`、`/usr/lib/aarch64-linux-gnu`、`/usr/lib64`、`/usr/lib`）
6. 程序运行目录下的 `vlc/`、上一级的 `vlc/`、用户目录 `~/.filehub/vlc`

示例（便携 VLC 目录，无需写注册表）：

```powershell
$env:FILE_HUB_VLC_HOME = "D:\env\vlc\vlc-3.0.21\vlc-3.0.21"
.\gradlew.bat run
```

Linux 也可直接通过系统包安装（Debian/Ubuntu）：

```bash
sudo apt-get install -y vlc
```

未找到 VLC 时，视频播放页会显示中文错误提示与「重试」按钮，不影响其他功能；可设置好环境变量后重启应用，或点击重试重新创建播放器。

## 配置与数据目录

- 配置目录：
  - Windows：`%APPDATA%\file-hub-client\`
  - Linux：`$XDG_CONFIG_HOME/file-hub-client/` 或 `~/.config/file-hub-client/`
  - 可用环境变量 `FILE_HUB_CLIENT_HOME` 或系统属性 `-Dfilehub.config.dir` 覆盖
- `settings.json`：服务器地址、服务器历史、外观设置、传输面板开关、浏览视图模式、上传任务、下载目录；采用“写临时文件 + 原子替换”保存，文件损坏时备份为 `settings.json.bak` 并回退默认设置
- `download-parts/`：下载断点续传临时分片
- 默认下载目录：`~/Downloads`（可在 `settings.json` 中设置 `downloadDirectory` 修改）

## 键盘快捷键

| 页面 | 按键 | 功能 |
|---|---|---|
| 图片查看器 | `Esc` | 关闭查看器 |
| 图片查看器 | `←` / `→` | 上一张 / 下一张 |
| 图片查看器 | `空格` | 暂停 / 继续自动播放 |
| 视频播放器 | `Esc` | 退出全屏，否则关闭播放器 |
| 视频播放器 | `空格` | 播放 / 暂停（结束后重播） |
| 视频播放器 | `←` / `→` | 后退 / 前进 5 秒 |
| 视频播放器 | `↑` / `↓` | 音量 +5% / -5% |
| 视频播放器 | `F` | 切换全屏 |
| 视频播放器 | `PageUp` / `PageDown` | 上一个 / 下一个视频 |
| 视频播放器 | 鼠标按住画面左右拖动 | 快进 / 快退，松开跳转 |
| 视频播放器 | 双击画面 | 播放 / 暂停 |

## 测试

单元测试覆盖：

- 工具逻辑：`NaturalOrder`、`ServerUrls`、`ServerHistory`、`Formats`（路径/大小/时长/媒体类型）、`InfinitePages`
- `SettingsStore`：读写与重新加载、异常中断上传恢复为暂停、损坏文件回退与备份、下载目录解析、原子写入不残留临时文件
- `AppStateIntegrationTest`：用内置 `com.sun.net.httpserver.HttpServer` 模拟后端，验证虚拟根目录与目录导航、跨目录搜索、新建/删除、动态共享目录增删改、封面刷新版本、分片上传完成、文件夹上传保持相对路径、409 冲突覆盖、断点续传下载（Range 续传）、下载任务去重、服务器历史保存等

```powershell
.\gradlew.bat test
```
