# FileHub

FileHub 是一个文件管理与传输服务：上游服务登记共享目录中的文件路径并拿到短链，外部用户通过短链下载；同时提供基于 Vue 3 的响应式管理页面，支持文件浏览、下载、新建/删除目录，以及超大文件分片断点上传（适配电脑、平板和手机）。支持：

- 映射记录存储可配置切换：default（统一元数据库）/ Redis
- HTTP Range 断点续传（206 / 416 / If-Range / HEAD）
- 过期时间可配置：全局默认 TTL、上限 TTL、单次登记 `ttlSeconds`
- 多个共享目录（`file-hub.roots`），登记时按 `root + 相对路径` 定位文件；共享目录不存在时可配置为阻止启动、自动创建或忽略，且支持每个目录单独覆盖策略
- 动态共享目录管理（可选开关）：`application.yml` 中的静态目录只读；开启后可在管理页面新增、修改、删除动态共享目录，配置持久化到本地 YAML，修改/删除时旧下载短链立即失效并清理未完成上传临时文件
- 同步流式输出（JDK 21 虚拟线程）+ 可选单连接限速
- 管理页面 `/admin/`：以虚拟根目录 `/` 统一浏览所有共享目录（共享目录像文件夹一样挂在 `/` 下，根目录本身不可上传或新建文件夹），面包屑浏览、新建文件夹、删除文件/空目录、多选批量删除与强制递归删除文件夹、文件直接下载（支持 Range）；支持列表/卡片视图切换，图片与视频在列表和卡片中显示缩略图/封面（加载中显示骨架占位、失败回退文件/视频图标），视频支持通过管理页面重新抽帧并指定抽帧时间；大目录支持分页加载、虚拟滚动、搜索（当前目录 / 当前目录及子目录 / 所有共享目录及子目录；位于 `/` 时固定搜索所有共享目录）、排序（名称 / 文件类型 / 大小 / 修改时间，升降序；名称使用自然排序，`c1,c2,c3,c12,c23,c33` 而非字典序）与按文件类型筛选；列表新增“类型”列（如 `PNG 图片`、`MP4 视频`、`ZIP 压缩包`、`文件夹`）
- 分片断点上传：原始请求体分片 PUT，不经过 multipart，支持乱序/重复分片、暂停、续传、失败重试、同名覆盖；单个文件上限默认 1TB（几百 GB 场景按需调整）
- 压缩包解压：Web、Android、桌面端均可把 zip/jar/war、tar、tar.gz/tgz（内置 Java 实现）以及 rar/7z、带密码压缩包（7-Zip CLI）解压到同目录同名子文件夹，支持密码、防路径穿越/符号链接、条目数与解压总大小限制
- 安卓客户端（`android-client/`）：Kotlin + Jetpack Compose + Material 3 原生客户端，支持虚拟根目录 `/` 统一浏览共享目录、文件搜索/排序/下拉刷新、分片断点上传与下载、图片查看/幻灯片播放、视频流式播放、动态共享目录管理、外观与自定义背景等；关闭图片/视频查看器后保留原目录与滚动位置
- Flutter 跨平台客户端（独立仓库 [zhang-fuxing/file-hub-flutter](https://github.com/zhang-fuxing/file-hub-flutter)）：Flutter 一套代码同时构建 Android 与 Windows 桌面端，支持文件浏览/搜索/排序、缩略图与文件夹封面、图片与视频播放、分片上传下载、收藏/回收站/移动复制、共享目录管理、应用内更新与外观设置

> **Flutter 客户端链接**：客户端另有一个基于 Flutter 的跨平台实现，仓库地址 <https://github.com/zhang-fuxing/file-hub-flutter>（Android + Windows 桌面端，共用本服务端接口，详见下文「Flutter 跨平台客户端」）。

> **AI 接手开发**：请先阅读根目录的 [AGENTS.md](AGENTS.md)，其中汇总了技术栈、环境要求、核心不变量、按任务定位文件、测试命令和常见坑，无需先全项目扫描。

> **安全提示**：按当前需求，管理页面与 `/api/admin/**` 管理接口**未启用用户认证**，仅适合内网/受信任环境或由上层网关限制访问来源；生产环境暴露到公网前请增加认证与访问控制。下载登记接口 `/api/download-links` 的 `X-API-Key` 鉴权保持不变。

> **从 download-service 重命名**：项目根目录、Maven artifactId / JAR（`file-hub-0.1.2.jar`）、Java 包（`cn.com.zhangfuxing.filehub`）、配置前缀（`file-hub.*`）、环境变量（`FILE_HUB_*`）、日志文件（`logs/file-hub.log`）、共享目录内部临时目录（`.file-hub`）、jpackage 与 WinSW 默认名称（`file-hub`）均已更新。已有部署升级时请注意：
> - 环境变量前缀由 `DOWNLOAD_*` 改为 `FILE_HUB_*`；
> - Redis 默认 key 前缀改为 `file-hub:link:`，如需继续读取旧短链请设置 `FILE_HUB_REDIS_KEY_PREFIX=download:link:`；
> - SQLite 默认库文件改为 `./data/file-hub.db`，如需沿用旧库请设置 `FILE_HUB_SQLITE_PATH=./data/download.db`；
> - 安卓客户端包名改为 `cn.com.zhangfuxing.filehub.client`，与旧版属于不同应用，建议卸载旧版后安装新版，旧版本地设置与未完成任务不会继承；
> - 动态共享目录配置文件路径保持 `./config/dynamic-roots.yml` 不变，已有配置可继续使用。

> **包名重构说明**：Java/Maven 包前缀与 Android 包名已从 `cn.com.kingshine` 统一重构为 `cn.com.zhangfuxing`（后端包 `cn.com.zhangfuxing.filehub`、Android 包 `cn.com.zhangfuxing.filehub.client`）。后端接口、配置项与数据存储位置不变；Android 新包名与旧包 `cn.com.kingshine.filehub.client` 属于两个独立应用，旧版本地设置、后台和未完成任务不会继承，安装新版前可先卸载旧版。

## 快速体验

想最快跑起来可以先不接 Redis，也不改前端：仓库已提交构建好的 Vue 管理页静态资源，只需 JDK 21+ 和 Maven 3.9+（或使用项目内的 `mvnw`/`mvnw.cmd`），数据库先用内置 SQLite。

### 1. 启动后端

Windows PowerShell：

```powershell
$env:FILE_HUB_STORE_TYPE = "default"             # 可选 default / redis（旧值 sqlite / h2 兼容，等价 default）
$env:FILE_HUB_SQLITE_PATH = "./data/file-hub.db"
$env:FILE_HUB_ROOTS_MISSING_POLICY = "create"    # 共享目录不存在时自动创建；默认 fail 会阻止启动
mvn spring-boot:run
```

Linux / macOS：

```bash
export FILE_HUB_STORE_TYPE=sqlite
export FILE_HUB_SQLITE_PATH=./data/file-hub.db
export FILE_HUB_ROOTS_MISSING_POLICY=create
./mvnw spring-boot:run
```

- 服务默认端口 `22222`，`application.yml` 中 `server.address` 默认 `0.0.0.0`（监听所有网卡），同一局域网的手机可以直接访问；生产环境建议按“单端口反向代理部署”设置 `SERVER_ADDRESS=127.0.0.1` 并由 Nginx 暴露唯一对外端口。
- 如使用默认的 `redis` 存储，请先启动 Redis 并设置 `REDIS_HOST` / `REDIS_PORT`，有密码时设置 `SPRING_DATA_REDIS_PASSWORD`；也可把 `FILE_HUB_STORE_TYPE` 改为 `default`。
- 需要页面动态增删改共享目录时，启动前设置 `FILE_HUB_DYNAMIC_ROOTS_ENABLED=true`（默认关闭）。
- 默认共享目录为 `local` → `./data/files`；`FILE_HUB_ROOT_PATH` 可覆盖该路径。

### 2. 打开管理页面

浏览器访问 <http://127.0.0.1:22222/admin/>（手机访问把 `127.0.0.1` 换成电脑局域网 IP，并允许系统防火墙入站 `22222` 端口）：

- 上传文件/文件夹、新建目录、删除文件/空目录、直接下载文件（支持 Range）；
- 大目录分页加载、虚拟滚动、搜索和排序；上传队列支持暂停、继续、断点恢复；
- 动态共享目录管理：确认启动时已设置 `FILE_HUB_DYNAMIC_ROOTS_ENABLED=true`。

### 3. 体验短链下载（可选）

先在管理页向 `local` 共享目录上传一个文件（例如 `demo.txt`），然后调用登记接口生成短链：

```bash
curl -X POST http://127.0.0.1:22222/api/download-links \
  -H "Content-Type: application/json" \
  -H "X-API-Key: change-me" \
  -d '{"root":"local","path":"demo.txt","ttlSeconds":3600}'
```

返回 JSON 中的 `url` 即完整下载短链（本地直连如 `http://127.0.0.1:22222/d/{code}`），`/d/{code}` 支持 `Range` 断点续传。Windows PowerShell 中请把 `curl` 换成 `curl.exe`。`X-API-Key` 对应 `file-hub.api-token`，默认 `change-me`，非体验环境请修改。

### 4. 体验安卓客户端

1. 准备一台 Android 10（API 29）及以上的手机，与后端服务处于同一局域网；
2. 安装 APK：如果已有构建产物，可直接安装共享目录中的 `data/files/file-hub-client-v1.34.0-release.apk`（该文件属于构建产物，不纳入 Git；其他机器从源码构建的方法见下文）；
3. 首次启动填写服务器地址：直连后端填 `http://<电脑局域网IP>:22222`；如果经过单端口路径前缀代理填 `http://<域名或IP>:<端口>/file-hub`；
4. 点击“测试连接”，通过后保存即可浏览共享目录、上传/下载文件、查看图片和播放视频。

## 开发环境要求

| 模块 | 环境 | 要求/说明 |
|---|---|---|
| 后端 | JDK | 21+（虚拟线程与 `jpackage` 必需；已用 JDK 21 验证） |
| 后端 | Maven | 3.9+（也可使用项目内 Maven Wrapper：Windows 用 `mvnw.cmd`，Linux/macOS 用 `./mvnw`） |
| 后端（可选） | Redis | 仅 `file-hub.store.type=redis` 时需要；default 存储无需 Redis。有密码时用 `SPRING_DATA_REDIS_PASSWORD`，可选 `SPRING_DATA_REDIS_DATABASE` |
| 后端（可选） | ffmpeg | 视频封面抽帧的可选外部工具（默认关闭，使用内置 JCodec，仅支持 H.264）；需要为 HEVC / AV1 / 10bit 等视频生成封面时启用。Windows 可安装到 `D:\env\ffmpeg\bin`，Linux 用系统包管理器或静态构建安装，详见「视频封面抽帧工具（ffmpeg）」一节 |
| 管理页前端（可选） | Node.js + npm | 仅修改 `frontend/` 源码时需要：Node.js 20 LTS+、npm 9+（已用 Node v22 / npm 10 验证）；只运行后端不需要 Node.js |
| Android 客户端 | JDK | 17+（Android Gradle Plugin 8.7.3 最低要求；已用 JDK 17 与 JDK 21 验证，可统一使用 JDK 21） |
| Android 客户端 | Android SDK | 需安装 `platform-tools`、`platforms;android-35`、`build-tools;35.0.0`；`compileSdk = 35`、`targetSdk = 35`、`minSdk = 29` |
| Android 客户端 | Gradle | 无需单独安装，项目自带 Gradle Wrapper（Gradle 8.9，首次构建自动下载）；手动安装时需 Gradle 8.9+ |
| Android 客户端 | 工具/设备 | 可选 Android Studio（支持 AGP 8.7 的版本，如 Ladybug 2024.2+）或纯命令行；真机/模拟器 Android 10（API 29）及以上 |
| 服务端安装包（可选） | JDK + 平台工具 | `jpackage` 需要 JDK 21+；Windows 生成 exe/msi 需安装 WiX Toolset 并加入 `PATH`；Linux deb/rpm 需 `dpkg-deb`、`fakeroot`、`rpm-build` 等，详见 `packaging/README.md` |
| 其他 | Git / 网络 | Git 用于拉取代码；首次 Maven/Gradle/npm 构建需联网下载依赖（Gradle 已配置阿里云/腾讯云镜像） |

> Android 客户端已用 JDK 17 和 JDK 21 分别验证构建、单测与 Lint；如果一台机器同时开发后端和 Android 客户端，可以只安装 JDK 21 统一使用，也可以安装 JDK 21 + JDK 17 两套按需切换 `JAVA_HOME`。Android 工程的 `compileOptions` / `kotlinOptions` 目标仍固定为 Java 17，构建 JDK 版本不会改变产物的字节码目标。

## 构建与运行

### 后端（Spring Boot）

```powershell
# 以 Windows PowerShell 为例，JAVA_HOME 指向 JDK 21+
$env:JAVA_HOME = "D:\env\java\21"
mvn clean package
java -jar target\file-hub-0.1.2.jar
```

- 产物：`target/file-hub-0.1.2.jar`（可执行 fat jar，内置 Tomcat 与管理页静态资源）；
- `mvn clean package` 会执行默认测试（SQLite 等；Redis 测试默认跳过，开启方式见下文“测试”）；
- 本地开发可直接 `mvn spring-boot:run`，通过环境变量或 `src/main/resources/application.yml` 调整配置；
- 认证、存储、共享目录、过期时间、限速等配置见下文“配置”。

### 管理页面（Vue 3 + Vite，可选）

`frontend/` 源码构建产物位于 `src/main/resources/static/admin/`，已随仓库提交并打进后端 jar；修改前端源码后需要重新构建并打包后端：

```powershell
cd frontend
npm install
npm run dev       # 可选：http://localhost:5173，/api 与 /d 自动代理到 127.0.0.1:22222
npm run build     # 构建到 ../src/main/resources/static/admin
cd ..
mvn clean package # 把新的管理页面打进 jar
```

### Android 客户端

工程位于 `android-client/`（包名 `cn.com.zhangfuxing.filehub.client`，Kotlin + Jetpack Compose + Material 3）。

**SDK 配置（任选其一）：**

- 设置环境变量 `ANDROID_HOME`（以及可选 `ANDROID_SDK_ROOT`）指向 Android SDK 目录；
- 在 `android-client/local.properties` 中写入 `sdk.dir=...`（Windows 示例：`sdk.dir=D\:\\env\\android-sdk`）；
- 用 Android Studio 打开 `android-client/` 目录并同步 SDK。

`android-client/local.properties`、`.gradle/`、`build/`、`app/build/`、`.kotlin/` 均为本机文件，不纳入 Git；`android-client/keystore.properties` 与 `android-client/keystore/file-hub-release.jks` 为 release 签名密钥与口令，已纳入 Git 管理以便各机器构建可直接复现同一签名（请勿公开仓库或泄露口令；丢失后无法覆盖安装升级）。

**Windows PowerShell 构建：**

```powershell
cd android-client
$env:JAVA_HOME = "D:\env\java\17"        # 按本机 JDK 17+ 路径修改
$env:ANDROID_HOME = "D:\env\android-sdk" # 按本机 Android SDK 路径修改
.\gradlew.bat :app:testDebugUnitTest :app:assembleRelease :app:lintRelease
```

**Linux / macOS 构建：**

```bash
cd android-client
export JAVA_HOME=/path/to/jdk-17
export ANDROID_HOME=/path/to/android-sdk
./gradlew :app:testDebugUnitTest :app:assembleRelease :app:lintRelease
```

- 发布 APK 输出：`android-client/app/build/outputs/apk/release/file-hub-client-v1.34.0-release.apk`；
- 版本号在 `android-client/app/build.gradle.kts` 的 `appVersionName` / `appVersionCode` 中修改，APK 文件名自动带版本号；
- 真机安装：开启 USB 调试后执行 `adb install -r android-client\app\build\outputs\apk\release\file-hub-client-v1.34.0-release.apk`；
- 如需通过共享目录分发 APK：把 APK 复制到 `data/files/`（例如 `Copy-Item ... D:\workspace\kingshine\file-hub\data\files\`），`data/` 不纳入 Git；
- release 签名：`android-client/app/build.gradle.kts` 会在构建 release 时读取 `android-client/keystore.properties`（`storeFile`/`storePassword`/`keyAlias`/`keyPassword`），使用固定的 4096 位 RSA 密钥（`keystore/file-hub-release.jks`，别名 `file-hub`，有效期 30 年，已纳入 Git）签名并启用 v1/v2/v3 签名；缺少密钥文件时 release 构建会直接报错；以后发布新版本只需递增 `appVersionCode` 并执行 `:app:assembleRelease`；从早期 debug 签名版本切换过来时需先卸载旧应用（签名不同无法覆盖安装），之后同一密钥签名的版本可直接覆盖升级；
- 客户端图片/视频播放依赖后端 `/api/admin/files/content`（inline + Range）、`/api/admin/files/thumbnail`，以及视频封面调整使用的 `/api/admin/files/thumbnail/meta` 与 `/api/admin/files/thumbnail/refresh` 接口，当前仓库后端代码已包含。

### 服务端安装包与 Windows 服务（可选）

`jpackage` 可生成自带 Java 运行时的桌面/服务端安装包（目标机器无需安装 JDK），详见下文“jpackage 打包”和 `packaging/README.md`；长期在 Windows 运行建议用项目内置 WinSW 注册为服务，详见 `packaging/windows-service/README.md` 与 `WinSW-guide.md`。

## 配置

配置文件：`src/main/resources/application.yml`，所有项都支持环境变量覆盖。

| 配置项 | 说明 | 默认值 |
|---|---|---|
| `file-hub.database.type` | 统一元数据库类型：`sqlite`（默认，零配置）/ `postgresql`（可选生产后端）；保存认证、下载记录、收藏、回收站元数据 | `sqlite` |
| `file-hub.database.url` | PostgreSQL JDBC URL，如 `jdbc:postgresql://127.0.0.1:5432/file-hub` | 空 |
| `file-hub.database.username` / `password` | PostgreSQL 用户名/密码 | 空 |
| `file-hub.database.maximum-pool-size` | PostgreSQL 连接池最大连接数（SQLite 固定单连接） | `10` |
| `file-hub.database.sqlite.path` | 统一元数据 SQLite 文件；留空时兼容旧配置：`store.type=default`（旧值 sqlite/h2）沿用 `store.sqlite.path`，否则 `./metadata/file-hub-meta.db` | 空 |
| `file-hub.store.type` | 下载映射存储：`default`（统一落在元数据库，旧值 `sqlite`/`h2` 兼容）或 `redis` | `default` |
| `file-hub.store.redis.key-prefix` | Redis key 前缀（key = 前缀 + 短码，Hash 结构） | `file-hub:link:` |
| `file-hub.store.sqlite.path` | 旧 SQLite 下载库文件；未显式配置 `file-hub.database.sqlite.path` 时同时作为元数据库路径，旧库 `download_link` 数据自动导入 | `./metadata/ds-link.db` |
| `file-hub.roots[].name` / `path` | 共享目录名称（唯一）与绝对/相对目录路径（不存在时由缺失策略决定） | `local` -> `./data/files` |
| `file-hub.roots[].missing-policy` | 可选，单个共享目录的缺失策略，覆盖全局 `file-hub.roots-missing-policy`；不配置或留空则继承全局 | 继承全局 |
| `file-hub.roots-missing-policy` | 共享目录不存在时的默认处理策略：`fail`（阻止启动）/ `create`（启动时自动创建目录）/ `ignore`（忽略该目录继续启动） | `fail` |
| `file-hub.dynamic-roots.enabled` | 是否启用页面动态共享目录管理（新增/修改/删除）；关闭时管理接口拒绝写操作且不读不写动态配置文件 | `false` |
| `file-hub.dynamic-roots.file` | 动态共享目录持久化配置文件；相对路径相对于进程工作目录 | `./config/dynamic-roots.yml` |
| `file-hub.expire.default-ttl` | 登记未传 `ttlSeconds` 时的默认有效期 | `24h` |
| `file-hub.expire.max-ttl` | 单条链接有效期上限，超过按上限截断 | `7d` |
| `file-hub.code.length` | 短码长度（Base62 随机） | `10` |
| `file-hub.stream.buffer-size` | 流式输出缓冲区 | `64KB` |
| `file-hub.stream.enable-speed-limit` / `bytes-per-second` | 单连接限速开关与速率（字节/秒，0 表示不限速） | `false` / `0` |
| `file-hub.api-token` | 注册接口鉴权 token，请求头 `X-API-Key`；认证开启时仍可作为可信上游免登录登记 | `change-me` |
| `file-hub.auth.enabled` | 是否开启访问认证；`false` 时行为与旧版完全一致（管理页与接口无需登录） | `false` |
| `file-hub.auth.db-path` | 旧认证 SQLite 文件（用户/权限/会话/公钥）；统一元数据库首次启动且 `auth_user` 为空时自动导入（原文件保留） | `./data/auth.db` |
| `file-hub.auth.session-ttl` | 登录 Token / Cookie 有效期 | `7d` |
| `file-hub.auth.bootstrap-admin-username` | 首次启动（无用户时）自动创建的管理员用户名 | `admin` |
| `file-hub.auth.bootstrap-admin-password` | 首次启动管理员密码；开启认证且未配置时启动失败 | 空 |
| `file-hub.base-url` | 对外短链前缀（含 Nginx 路径前缀，如 `https://host:8443/file-hub`）；为空时按当前请求与 `X-Forwarded-*` 自动生成 | 空 |
| `file-hub.upload.enabled` | 是否启用上传接口（上传清理任务也受 `file-hub.cleanup.enabled` 控制） | `true` |
| `file-hub.upload.chunk-size` | 上传分片大小，范围 1MB–256MB；Nginx `client_max_body_size` 必须大于该值 | `32MB` |
| `file-hub.upload.max-file-size` | 单文件大小上限，必须大于等于 `chunk-size` | `1024GB` |
| `file-hub.upload.session-ttl` | 未完成上传会话保留时间（从最后一次活动时间起算） | `7d` |
| `file-hub.cleanup.enabled` / `cron` | 元数据库过期下载记录清理任务与过期上传会话清理任务 | `true` / `0 */10 * * * *` |
| `file-hub.thumbnail.enabled` | 是否启用图片/视频缩略图持久化与视频封面抽帧；关闭后视频封面接口返回 400，图片缩略图仍可按需生成，但跳过启动扫描与上传后预生成 | `true` |
| `file-hub.thumbnail.scan-on-startup` | 启动时是否启动后台线程扫描所有共享目录，预生成图片缩略图和视频封面并清理无效元数据 | `true` |
| `file-hub.thumbnail.directory` | 缩略图根目录：`images/*.jpg` + `image-metadata.db` 保存图片缩略图与元数据，`covers/*.jpg` + `metadata.db` 保存视频封面与元数据（均独立于 `file-hub.store.type`） | `./metadata/thumbnails` |
| `file-hub.thumbnail.size` | 持久化图片缩略图/视频封面的最大边长；请求更小 `size` 时由已保存文件缩放，不重新生成 | `320` |
| `file-hub.thumbnail.max-concurrency` | 服务端同时解码/生成图片缩略图的最大并发数（后台线程池大小）；限制大图解码占用的 CPU 与内存，避免拖慢其它接口 | `2` |
| `file-hub.thumbnail.request-wait` | 缩略图尚未生成时，请求最多等待后台生成的时间；超时返回 `503` + `Retry-After: 1`（客户端稍后重试），防止请求线程长时间阻塞或客户端卡死 | `8s` |
| `file-hub.thumbnail.fallback-max-bytes` | 不支持或无法生成缩略图时允许回退原图的最大文件大小；超过则返回 400，不再把 10MB+ 大图当缩略图下发 | `2MB` |
| `file-hub.thumbnail.folder.enabled` | 是否启用文件夹缩略图；启用后文件夹内第一张图片作为文件夹封面，关闭或未配置时不生成/不返回文件夹缩略图 | `false` |
| `file-hub.thumbnail.folder.recursive` | 文件夹内没有直接图片时是否递归子目录查找第一张图片；查找时跳过 `.file-hub` 和符号链接 | `true` |
| `file-hub.thumbnail.preview.enabled` | 是否启用大图预览变体（图片查看器/轮播按需生成长边 `size` 的 JPEG 并持久化到缩略图目录下的 `previews`）；关闭后 `/api/admin/files/preview` 返回 400，客户端回退加载原图 | `true` |
| `file-hub.thumbnail.preview.size` | 大图预览基准最大边长（像素，范围 512–4096）；请求更小 `size` 时由基准变体即时缩放返回，更大时按该上限返回 | `2560` |
| `file-hub.thumbnail.preview.quality` | 大图预览 JPEG 压缩质量（0–1，非法值回退 `0.85`）；内置解码时同时作用于缩略图 | `0.85` |
| `file-hub.thumbnail.preview.max-concurrency` | 大图预览生成的最大并发数（独立线程池，任务队列后进先出，快速滑过时最新停留页的预览优先生成，避免与列表缩略图互相排队） | `3` |
| `file-hub.thumbnail.preview.request-wait` | 预览图尚未生成时单个请求最多等待的时间（虚拟线程下阻塞等待成本低），超时返回 `503` + `Retry-After` 由客户端重试 | `20s` |
| `file-hub.thumbnail.ffmpeg.enabled` | 是否启用外部 `ffmpeg`；开启后按 `priority` 顺序调用抽帧工具（关闭时固定使用内置 JCodec，仅支持 H.264），同时用于加速 JPEG 缩略图/大图预览生成（内置 ImageIO 解码一张 8700×11600 的 4:4:4 大图约 8–10 秒，ffmpeg 约 1.4 秒；失败自动回退内置解码） | `false` |
| `file-hub.thumbnail.ffmpeg.executable` | `ffmpeg` 可执行文件路径（Windows 如 `D:/env/ffmpeg/bin/ffmpeg.exe`，Linux 如 `/usr/bin/ffmpeg`）；留空时按系统 `PATH` 查找 `ffmpeg` | 空 |
| `file-hub.thumbnail.ffmpeg.priority` | 抽帧工具优先级（逗号分隔或 YAML 列表），可选值 `ffmpeg`、`jcodec`，按顺序尝试、前一个失败自动回退下一个；配置未知值或空列表时启动报错 | `ffmpeg,jcodec` |
| `file-hub.thumbnail.ffmpeg.timeout` | 单次 `ffmpeg` 抽帧超时时间，超时强制结束子进程并视为失败 | `30s` |
| `logging.file.path` | 应用日志输出目录（由 `logback-spring.xml` 读取），相对路径相对于进程工作目录；可用环境变量 `FILE_HUB_LOG_PATH` 覆盖 | `./logs/` |
| `file-hub.trash.enabled` / `file-hub.trash.retention-days` | 删除是否先移入回收站（文件在 `根/.file-hub/trash`，元数据在元数据库 `trash_item` 表）与自动清理天数；环境变量 `FILE_HUB_TRASH_ENABLED` / `FILE_HUB_TRASH_RETENTION_DAYS` | `true` / `7` |
| `file-hub.favorites.file` | 旧收藏 JSON 文件；统一元数据库 `favorite` 表为空时自动导入（原文件保留）；环境变量 `FILE_HUB_FAVORITES_FILE` | `./metadata/favorites.json` |
| `file-hub.audit.enabled` / `file-hub.audit.retention-days` | 是否记录审计日志与保留天数（`<=0` 表示永久保留不自动清理）；环境变量 `FILE_HUB_AUDIT_ENABLED` / `FILE_HUB_AUDIT_RETENTION_DAYS` | `true` / `90` |
| `file-hub.storage.cache-seconds` | 存储面板统计结果缓存秒数（`refresh=true` 时强制重算）；环境变量 `FILE_HUB_STORAGE_CACHE_SECONDS` | `60` |
| `file-hub.share.token-secret` | 密码保护分享的解锁令牌 HMAC 密钥；留空时每次启动随机生成（重启后已解锁的令牌失效，需重新输入密码）；环境变量 `FILE_HUB_SHARE_TOKEN_SECRET` | 空 |
| `file-hub.share.unlock-ttl` | 输入提取密码后签发访问令牌的有效期（不超过分享本身过期时间）；环境变量 `FILE_HUB_SHARE_UNLOCK_TTL` | `30m` |
| `file-hub.backup.enabled` | 是否启用定时自动备份元数据库（手动备份不受此开关限制）；环境变量 `FILE_HUB_BACKUP_ENABLED` | `false` |
| `file-hub.backup.directory` | 备份文件保存目录；环境变量 `FILE_HUB_BACKUP_DIR` | `./metadata/backups` |
| `file-hub.backup.cron` | 自动备份 cron（默认每天 03:30）；环境变量 `FILE_HUB_BACKUP_CRON` | `0 30 3 * * *` |
| `file-hub.backup.retention-count` | 保留最近多少份备份文件（`<=0` 表示不自动清理）；环境变量 `FILE_HUB_BACKUP_RETENTION_COUNT` | `7` |
| `file-hub.backup.pg-dump-executable` | PostgreSQL 模式下 `pg_dump` 可执行文件路径（留空按系统 PATH 查找）；环境变量 `FILE_HUB_BACKUP_PG_DUMP` | 空 |
| `file-hub.updates.directory` | 客户端自动更新的元数据与资源目录：元数据 `<platform>.json`，资源 `<platform>/<fileName>`；环境变量 `FILE_HUB_UPDATES_DIR` | `./metadata/updates` |
| `file-hub.archive.seven-zip-executable` | 解压 rar/7z 及带密码压缩包所用 7-Zip 可执行文件路径；留空按系统 PATH 与常见安装目录查找；环境变量 `FILE_HUB_ARCHIVE_7Z` | 空 |
| `file-hub.archive.max-entries` | 单次解压允许的最大条目数（防压缩炸弹） | `10000` |
| `file-hub.archive.max-total-size` | 单次解压后总大小上限（防压缩炸弹） | `10GB` |
| `file-hub.archive.timeout` | 调用 7-Zip 解压的超时时间 | `10m` |

服务端与代理相关的固定配置（`application.yml`）：

| 配置项 | 值 | 说明 |
|---|---|---|
| `server.address` | `${SERVER_ADDRESS:0.0.0.0}` | 默认监听所有网卡（便于局域网手机直连体验）；生产环境建议设为 `127.0.0.1` 由同机 Nginx 代理，代理在其他机器时保持 `0.0.0.0` 并用防火墙限制来源 |
| `server.port` | `22222` | 内部端口，不对外暴露 |
| `server.request.header.forwarded.strategy` | `framework` | 解析 `X-Forwarded-For / Proto / Host / Prefix` |
| `server.request.header.forwarded.use-prefix` | `true` | 启用 `X-Forwarded-Prefix`，自动生成的短链才会带上 `/file-hub` 前缀 |
| `spring.servlet.multipart.enabled` | `false` | 上传分片以原始请求体 PUT，不走 multipart，避免容器落盘临时文件 |

> 下载接口采用同步流式写出（请求线程为 JDK 21 虚拟线程），不经过 Spring MVC 异步请求，因此没有 `spring.mvc.async.request-timeout` 总时长限制，几百 GB 或低带宽长下载不会被应用层异步总超时截断；连接中断由客户端断开、Nginx 空闲超时和 TCP 超时控制。

应用日志由 `src/main/resources/logback-spring.xml` 配置，写入 `${logging.file.path}/file-hub.log`（默认 `./logs/file-hub.log`），同时输出到控制台。文件按天和单文件 10MB 滚动压缩，保留 7 天且总大小不超过 1GB。

共享目录不存在时的处理策略（全局默认 `fail`，每个目录可单独覆盖）：

```yaml
file-hub:
  roots:
    - name: local
      path: ./data/files
      missing-policy: create      # 可选，覆盖全局策略
    - name: archive
      path: /data/archive         # 未配置 missing-policy，继承全局 fail
  roots-missing-policy: fail      # fail | create | ignore，默认 fail
```

- `fail`：目录不存在时启动失败，不创建目录（默认行为）。
- `create`：启动时自动创建不存在的目录（含多级父目录），创建失败则启动失败。
- `ignore`：跳过不存在的目录并打印 WARN 日志，其余目录正常提供服务；所有目录都被忽略时服务仍可启动，但登记接口会返回 `400`。
- 优先级：`file-hub.roots[].missing-policy` > `file-hub.roots-missing-policy` > `fail`。例如全局配置为 `fail`，可以只给某个目录配置 `missing-policy: create`，不影响其他目录仍按 `fail` 阻止启动。
- 所有目录的配置（名称唯一性、`path`、全局及单目录策略）都会先完成校验，再创建目录，因此后续目录配置非法时不会留下前面目录被提前创建的副作用。
- 如果路径已存在但不是目录（例如指向普通文件），无论策略为何都会阻止启动，避免配置错误被静默吞掉。

切换存储示例（YAML 或环境变量）：

```yaml
file-hub:
  store:
    type: sqlite
```

```powershell
$env:FILE_HUB_STORE_TYPE = "default"
```

> 多实例部署请使用 PostgreSQL 元数据库（认证/下载记录/收藏/回收站共享）；SQLite 仅适合单实例部署（连接池固定为 1）。下载映射仍可选用 Redis。
> 多实例部署时动态共享目录配置文件应放在各实例都能访问的共享存储上，或只在一个实例开启动态目录管理；页面修改只刷新当前实例内存，不会通知其它实例。

### 认证与权限控制

`file-hub.auth.enabled` 默认 `false`：不注册认证过滤器，管理页面、API、桌面与安卓客户端保持原有开放行为。设为 `true` 后：

```yaml
file-hub:
  auth:
    enabled: true
    db-path: ./data/auth.db
    session-ttl: 7d
    bootstrap-admin-username: admin
    bootstrap-admin-password: ${FILE_HUB_ADMIN_PASSWORD:}
```

- **首次启动**：认证库中没有任何用户时，按 `bootstrap-admin-username` / `bootstrap-admin-password` 创建初始管理员（密码使用 PBKDF2-HMAC-SHA256 加盐哈希存储）。开启认证但未提供初始管理员密码会启动失败。
- **登录方式**：`POST /api/auth/login` 返回不透明随机 Token（数据库仅保存 SHA-256）并同时写入 `HttpOnly`、`SameSite=Lax` 的 `FILE_HUB_SESSION` Cookie。Web 管理页同源请求自动使用 Cookie；桌面与安卓客户端使用 `Authorization: Bearer <token>`。`GET /api/auth/status` 为公开接口，客户端据此判断是否需要展示登录页。
- **子目录级权限（可选覆盖规则）**：在共享目录级 `READ / WRITE / DELETE` 权限基础上，可为普通用户配置子目录规则 `pathPermissions: [{root, path, permissions}]`（元数据库 `auth_path_permission` 表，schema v7；`permissions` 为空数组表示该子目录显式禁止访问）。
  - **生效方式**：按**最长路径前缀**匹配覆盖共享目录级权限，未命中规则时沿用共享目录级权限。例如根目录给 `READ/WRITE`，规则 `docs/公开资料 → READ/WRITE`、`docs/内部 → []`（禁止），则只允许在指定子目录写入、隐藏内部目录。
  - **浏览可见性**：`GET /api/admin/files`（含 `scope=all` 全局搜索）按规则过滤条目——仅可读的条目可见；仅有子目录授权时，根目录与祖先目录会显示用于逐级进入；`GET /api/admin/roots` 也会列出仅通过子目录规则获得权限的目录。
  - **路径级校验**：下载/内联/缩略图/封面元数据（READ）、新建目录/重命名/封面重抽/上传会话（WRITE，上传按目标目录与目标文件名分别校验）、删除/回收站彻底删除（DELETE）、收藏与分享（READ）、回收站还原（WRITE）均按有效路径权限校验，无权限返回 `403`。
  - **整体操作保护**：删除/重命名/移动/复制/打包目录时，除目录本身权限外，还要求该目录下所有子目录规则都授予同一权限，避免通过删除/移动整个父目录绕过子目录限制（提示「该目录包含受限子目录规则，无法整体执行…操作」）。
  - **用户管理**：Web 管理页「用户与权限」→ 某用户「权限」中可在共享目录勾选下方增删子目录规则；接口 `POST /api/admin/users`、`PUT /api/admin/users/{id}/permissions` 接受可选 `pathPermissions` 列表（`PUT` 未传 `pathPermissions` 时保留原有子目录规则）；用户视图返回 `pathPermissions`。路径自动规范化（去首尾 `/`、`\` 转 `/`），拒绝空路径、`.`/`..` 段、未知共享目录与未知权限名。删除用户/共享目录时对应规则一并清理。
  - **边界**：客户端（安卓/桌面）界面按共享目录级权限展示按钮，子目录限制由服务端强制校验（越权操作返回 403 提示）；管理员不受子目录规则限制。
- **公钥登录（类 SSH，桌面/安卓客户端免密）**：不使用 SSH 协议，而是复用现有 HTTP API 做公钥 challenge-response：
  - **算法与格式**：`EC-P256-SHA256`（ECDSA P-256 + SHA-256）；公钥为 X.509 SubjectPublicKeyInfo DER 的标准 Base64，指纹为公钥 DER 字节的 SHA-256 小写十六进制；签名为 `SHA256withECDSA` ASN.1 DER 的标准 Base64；签名原文固定为 UTF-8 字符串 `file-hub-key-login-v1\n<challengeId>\n<challenge>`（无末尾换行）。
  - **绑定与管理**：公钥必须由已登录会话上传（`POST /api/auth/keys`，请求 `{name?, publicKey}`）；`GET /api/auth/keys` 列出当前用户密钥（不回显公钥），`DELETE /api/auth/keys/{id}` 移除自己的密钥。每用户最多 20 把密钥，名称默认“未命名设备”、最长 64 字符；公钥指纹全局唯一，同一公钥不能被其他用户重复绑定（409）。
  - **挑战登录**：`POST /api/auth/keys/challenge`（`{username, keyId}`）返回 `{challengeId, challenge, expiresAt}`，挑战 120 秒有效、一次性消费、每用户名最多保留 5 个待验证挑战；未知用户名或密钥也返回随机挑战以避免账号探测。客户端本地用私钥签名后调用 `POST /api/auth/keys/login`（`{username, keyId, challengeId, signature}`），成功返回与密码登录相同的 `{token, expiresAt, user}` 并写 `FILE_HUB_SESSION` Cookie，服务端会话记录 `auth_method=KEY` 与 `key_id`。密码登录始终保留作为兜底。
  - **密钥失效**：移除某把密钥会立即使通过该密钥登录的会话失效，密码登录的会话不受影响；管理员在用户管理中「清除密钥」（`DELETE /api/admin/users/{id}/keys`）可清除指定用户的全部密钥及其密钥会话；禁用用户后即使签名有效也会被拒绝（403）。
  - **客户端**：同一台桌面端或安卓端会在本机静默保存同一服务器下多个用户的登录密钥（每个用户在客户端保留当前一把；旧版单密钥配置会自动迁移，不会丢失已有绑定）。首次用密码登录成功后会自动为当前账号生成并上传本机密钥，切换账号用密码登录时各自绑定、互不覆盖；客户端不展示密钥明细列表，如需停用免密登录，可在「服务器设置」中点击「清理免密登录」，确认后会清除本机当前服务器保存的全部免密密钥，并移除当前账号在服务端绑定的全部密钥（清理后普通密码登录不会自动重建密钥；若勾选免密登录并用密码登录，仍会重新绑定）。桌面端登录页仍为「用户名+密码+免密登录勾选」旧交互（勾选后按用户名匹配密钥，有则免密、无则密码登录并绑定）。安卓端登录页为两态：本机当前服务器存有免密密钥时默认展示「免密登录」账号列表（按最近使用排序，显示账号与上次使用日期，点账号直接免密进入，行内可移除本机记录，底部「使用其他账号登录」进入密码表单）；没有密钥时直接展示密码表单、不显示免密入口；密码表单输入已保存免密的用户名时行内提示「直接进入」，否则显示默认勾选的「在此设备记住我」（清理或移除过的账号默认不勾），勾选后登录成功自动绑定并提示「已为 xx 开启免密登录」，取消勾选则不绑定并记录跳过。桌面端用户名/密码框按回车即可登录，安卓端软键盘支持 Next 切换密码框、Done 登录。密钥登录发现密钥已失效时只清除对应用户的本机失效记录并提示使用密码登录。桌面端私钥以 PKCS#8 Base64 保存在本机配置文件 `settings.json`（仅本机使用，不上传），安卓端私钥在 Android Keystore 中生成且不可导出、SharedPreferences 只保存 keyId/别名/指纹等元数据。Web 端仍在账号菜单「密钥」中查看/移除自己的登录密钥，管理员在用户管理中清除指定用户密钥；Web 登录仍使用用户名+密码。
- **权限模型**：用户直接绑定共享目录权限，角色分 `ADMIN` / `USER`。每个用户对每个共享目录可分配 `READ` / `WRITE` / `DELETE`：
  - `READ`：浏览、搜索、缩略图、预览、下载、登记短链；
  - `WRITE`：上传/分片/完成/取消、创建目录、覆盖上传、重新抽帧调整视频封面；
  - `DELETE`：删除文件/空目录。
  - 管理员拥有所有共享目录的全部权限，并额外拥有用户管理、动态共享目录管理、查看根目录完整路径的权限。开启认证后普通用户调用 `GET /api/admin/roots` 只返回有 `READ` 权限的目录（隐藏真实路径，`permissions` 为权限名数组）；全盘搜索也只返回其有权限目录的结果。
- **管理员能力**：Web 管理页「系统设置 → 用户与权限」页面可新增/编辑/启用禁用/删除用户、重置密码、按目录勾选权限矩阵；规则上禁止删除、禁用或降级当前登录用户，禁止移除最后一个启用的管理员；禁用用户或重置密码会使其旧 Token 立即失效。
- **短链**：`/d/{code}` 始终免登录，便于外部系统下载；`POST /api/download-links` 在认证开启时允许有效 `X-API-Key` 可信上游免登录登记，否则要求已登录且对目标共享目录有 `READ` 权限。
- **动态共享目录**：开启认证后，目录选项、增删改接口仅管理员可用；删除动态目录时会同时清理所有用户对该目录的授权。
- **登录态失效**：接口返回 401 时，Web 回到登录页；Android 与桌面客户端清除本地 Token 并展示登录页，重新登录后可继续使用。桌面端 VLC 与图片加载无法自定义请求头，因此后端仅对 `GET /api/admin/files/content` 与 `GET /api/admin/files/thumbnail` 额外允许 `?access_token=<token>` 查询参数，其它接口仍只接受 Bearer/Cookie。注意该查询参数可能出现在代理访问日志中，请避免在日志中记录完整 URL。
- **修改密码**：登录用户可通过 `POST /api/auth/change-password` 校验当前密码后修改自己的密码，密码长度 4–128 位；管理员也可在用户管理中重置指定用户密码（重置后该用户旧 Token 立即失效）。

### 文件夹缩略图

文件夹缩略图默认关闭；未配置或 `enabled: false` 时，浏览接口和缩略图接口都不会为文件夹生成缩略图，管理页与安卓客户端继续显示文件夹图标。

启用后在 `application.yml` 或外部配置中添加：

```yaml
file-hub:
  thumbnail:
    folder:
      enabled: true        # 可用环境变量 FILE_HUB_THUMBNAIL_FOLDER_ENABLED=true
      recursive: true      # 可用环境变量 FILE_HUB_THUMBNAIL_FOLDER_RECURSIVE=false
```

- 封面规则：在文件夹内按文件名自然排序查找第一张 `jpg/jpeg/png/gif/bmp` 图片；直接子文件优先，没有时若 `recursive=true` 再按子目录名称自然排序递归查找（跳过 `.file-hub`、符号链接与无关文件）。
- 接口：`GET /api/admin/files/thumbnail?root=...&path=<文件夹相对路径>&size=...` 返回封面 JPEG；文件夹内没有可用图片或功能关闭时返回 404，客户端自动回退文件夹图标。
- 性能与刷新：文件夹封面解析结果内存缓存 30 秒，封面图片直接复用该图片自身持久化到 `images/` 与 `image-metadata.db` 的缩略图，不重复生成；新增或替换图片后最多约 30 秒生效，缩略图响应带 `Cache-Control: private, max-age=600`。
- 浏览接口 `/api/admin/files` 返回 `folderThumbnailsEnabled` 字段告知客户端是否启用，管理页与安卓客户端仅在启用时请求文件夹缩略图。

### 视频封面抽帧工具（ffmpeg）

视频封面抽帧默认使用纯 Java 的 **JCodec**，只支持 **H.264** 编码的 MP4/MOV/MKV 等常见容器；HEVC（H.265）、AV1、10bit 等视频抽帧会失败并返回 400。可选启用外部 **ffmpeg** 抽帧以支持这些格式。

同一个 `ffmpeg` 开关也用于**加速 JPEG 图片的缩略图与大图预览生成**：内置 ImageIO 的 JPEG 解码器对超大照片（如 8000×12000、4:4:4 采样）无论是否降采样都要完整解码，单张需 8–10 秒；启用后 JPEG 优先交给 ffmpeg 一次完成解码、缩放与 JPEG 编码（单张约 1.4 秒，预览图体积通常 0.3–0.6MB），失败（程序缺失、超时、非 JPEG 格式）时自动回退内置 ImageIO，不影响原有行为。

#### 配置与优先级

配置项位于 `file-hub.thumbnail.ffmpeg.*`（默认值见 `src/main/resources/application.yml`，外部覆盖配置可参考 `D:\app\file-hub\config\application.yml`）：

```yaml
file-hub:
  thumbnail:
    ffmpeg:
      # 是否启用外部 ffmpeg；false 时固定使用内置 JCodec
      enabled: true
      # ffmpeg 可执行文件；留空时按 PATH 查找 ffmpeg
      executable: D:/env/ffmpeg/bin/ffmpeg.exe
      # 抽帧工具优先级：按顺序调用，前一个失败自动回退下一个；可选 ffmpeg、jcodec
      priority: ffmpeg,jcodec
      # 单次抽帧超时
      timeout: 30s
```

- `enabled: false`（默认）：只使用 JCodec，行为与旧版本一致，不会探测或调用 ffmpeg。
- `enabled: true`：按 `priority` 顺序依次尝试 `ffmpeg`、`jcodec`；例如 `ffmpeg,jcodec` 表示优先 ffmpeg，失败（找不到程序、超时、非零退出或无帧输出）后再尝试 JCodec；`jcodec,ffmpeg` 则相反；只写 `ffmpeg` 表示不回退。
- 自动模式（未指定抽帧时间）：每个工具先取约 1 秒处帧，失败（如视频短于 1 秒）再回退首帧；指定时间模式严格按该秒数抽帧，超出视频时长或解码失败时交给下一个工具。
- 服务启动日志出现 `视频封面抽帧工具已启用 ffmpeg: executable=..., priority=..., timeout=...ms` 表示启用生效。所有配置也支持环境变量：`FILE_HUB_THUMBNAIL_FFMPEG_ENABLED`、`FILE_HUB_THUMBNAIL_FFMPEG_EXECUTABLE`、`FILE_HUB_THUMBNAIL_FFMPEG_PRIORITY`、`FILE_HUB_THUMBNAIL_FFMPEG_TIMEOUT`。
- 启用 ffmpeg 后首次启动（或首次请求）会自动重试此前状态为 `FAILED` 的视频封面（元数据记录了抽帧方案 `extractor`，方案变化时重试一次），无需清空 `metadata.db`；已 `READY` 的封面不会重抽。也可在管理页面对单个视频点击「调整视频封面」重新抽帧。

#### Windows 部署 ffmpeg

1. 获取 ffmpeg 静态构建（任选其一）：
   - 使用项目所在机器已有的 Jellyfin FFmpeg（本项目验证使用 `ffmpeg version 7.1.4-Jellyfin`，已提取到 `D:\env\ffmpeg\bin\ffmpeg.exe`）；或
   - 从 [gyan.dev](https://www.gyan.dev/ffmpeg/builds/) 下载 `ffmpeg-release-essentials.zip`，或从 [BtbN/FFmpeg-Builds](https://github.com/BtbN/FFmpeg-Builds/releases) 下载 `ffmpeg-master-latest-win64-gpl.zip`。
2. 解压后把 `bin\ffmpeg.exe` 复制到固定目录（本机为 `D:\env\ffmpeg\bin\ffmpeg.exe`；同目录的 `ffprobe.exe` 仅便于排查，不是必需）。
3. 验证可执行：
   ```powershell
   D:\env\ffmpeg\bin\ffmpeg.exe -version
   ```
4. 在服务的外部配置 `D:\app\file-hub\config\application.yml` 的 `file-hub.thumbnail.ffmpeg` 下设置 `enabled: true`、`executable: D:/env/ffmpeg/bin/ffmpeg.exe`（`priority`/`timeout` 可按需调整）。
5. 重启服务生效（管理员终端）：
   ```powershell
   D:\app\file-hub\service\file-hub-service.exe restart
   ```
   然后查看 `D:\app\file-hub\logs\file-hub.log` 中的 `视频封面抽帧工具已启用 ffmpeg` 日志，并确认失败视频已变为 `READY`。

#### Linux 部署 ffmpeg

1. 安装方式任选其一：
   - Debian / Ubuntu：`sudo apt-get update && sudo apt-get install -y ffmpeg`（通常为 `/usr/bin/ffmpeg`）
   - RHEL / Rocky / AlmaLinux：`sudo dnf install -y epel-release && sudo dnf install -y ffmpeg`（或启用 RPM Fusion 后安装）
   - Arch Linux：`sudo pacman -S ffmpeg`
   - 无 root、离线或系统源版本过旧时，使用静态构建：从 [BtbN/FFmpeg-Builds](https://github.com/BtbN/FFmpeg-Builds/releases) 下载 `ffmpeg-master-latest-linux64-gpl.tar.xz`（或其它静态构建），解压后把 `bin/ffmpeg` 放到 `/opt/ffmpeg/bin/ffmpeg`：
     ```bash
     sudo mkdir -p /opt/ffmpeg
     sudo tar -xJf ffmpeg-master-latest-linux64-gpl.tar.xz -C /opt/ffmpeg --strip-components=1
     sudo chmod +x /opt/ffmpeg/bin/ffmpeg
     sudo ln -sf /opt/ffmpeg/bin/ffmpeg /usr/local/bin/ffmpeg
     ```
2. 验证：`ffmpeg -version`（或 `/opt/ffmpeg/bin/ffmpeg -version`）。
3. 在部署外部配置（如 `/opt/file-hub/config/application.yml`）中设置：
   ```yaml
   file-hub:
     thumbnail:
       ffmpeg:
         enabled: true
         # 已安装到 PATH（/usr/bin/ffmpeg 或 /usr/local/bin/ffmpeg）时可留空；否则写绝对路径
         executable: /opt/ffmpeg/bin/ffmpeg
         priority: ffmpeg,jcodec
         timeout: 30s
   ```
4. 重启服务（如 `sudo systemctl restart file-hub`，按实际服务管理方式操作），并在启动日志确认 `视频封面抽帧工具已启用 ffmpeg`。
5. 说明：`ffmpeg` 不随 jpackage app-image 打包，需在部署机器单独安装；运行服务的系统用户必须有该文件的执行权限。容器/无网络环境可把静态 `ffmpeg` 二进制挂载到容器内任意路径，并用 `executable` 指定绝对路径。

### 动态共享目录管理

开启后可在管理页面「管理目录」中维护动态共享目录；`application.yml` 的 `file-hub.roots` 为静态目录，始终只读（页面修改/删除返回 403）。

```yaml
file-hub:
  dynamic-roots:
    enabled: ${FILE_HUB_DYNAMIC_ROOTS_ENABLED:false} # 默认关闭
    file: ${FILE_HUB_DYNAMIC_ROOTS_FILE:./config/dynamic-roots.yml}
```

- 动态配置文件默认 `./config/dynamic-roots.yml`（相对进程工作目录），格式如下；文件由服务原子写入（临时文件 + 替换），请勿在服务运行时手工编辑：

```yaml
# 此文件由 file-hub 管理页面维护，请勿在服务运行时手工修改
version: 1
roots:
  - name: media
    path: D:\data\media
    missing-policy: fail
```

- 开启时启动过程校验并加载动态配置：名称需满足 1–64 个字符（字母/数字/中文开头，可含 `_.-`），不能与静态目录或其它动态目录重名，路径规范化后不能重复，不能包含 `.file-hub` 内部目录；不合法配置会阻止启动。动态目录缺失策略默认 `fail`，配置为 `ignore` 且目录缺失时启动跳过该目录并保留配置；`create` 时自动创建。
- 关闭动态开关时：启动不会读取或写入动态配置文件，页面只展示静态目录，`POST/PUT/DELETE /api/admin/roots/**` 返回 403，但静态目录浏览/下载/上传仍正常。
- 页面新增/修改动态目录时，目标目录必须立即可用：`fail` 要求目录已存在，`create` 自动创建，`ignore` 对本次新增/修改的目标目录缺失也会拒绝（返回 400）；其它已有动态目录若为 `ignore` 且缺失仍按忽略保留。
- 修改或删除动态目录时会在写锁内依次执行：校验并规划全部配置 → 按目录删除该目录的全部下载映射（旧短链立即 404，default/Redis 均支持）→ 清理旧目录 `.file-hub/uploads` 下的未完成上传临时文件（之后查询/写入这些上传会话返回 404，临时目录清理完后移除内部目录）→ 原子写动态配置文件 → 切换内存目录快照。已开始的下载流不持锁，不受影响；共享目录内的业务文件不会被删除。
- 持久化失败时接口返回 500；旧映射/上传临时文件可能已清理，但旧目录快照继续生效，配置文件保持原状。成功响应包含 `invalidatedLinks`、`removedUploadSessions`、`warnings` 便于核对副作用。
- 多实例部署请注意：动态目录变更只更新当前实例，其它实例需重启或后续接入配置同步；SQLite 只适合单实例部署，Redis 多实例共享映射时也需自行保证动态目录配置同步。

切换存储示例（YAML 或环境变量）：
> SQLite 依赖其默认同步提交保证持久化，进程异常退出后不会丢失已返回的短链。
> 上游服务统一调用注册接口，不直接写 Redis，这样切换存储对上游无感。

## 接口

### 1. 登记下载链接

`POST /api/download-links`

请求头：`Content-Type: application/json`、`X-API-Key: <file-hub.api-token>`

```json
{
  "root": "local",
  "path": "reports/2026/年度报告.pdf",
  "fileName": "年度报告.pdf",
  "md5": "9f86d081884c7d659a2feaa0c55ad015",
  "ttlSeconds": 86400
}
```

- `root`：配置了多个共享目录时必填；只有一个时可省略。
- `path`：相对 `root` 的路径，不能是绝对路径或通过 `..` 越出共享目录。
- `fileName`、`md5`、`ttlSeconds` 可选。`md5` 为 32 位十六进制，存在时也作为下载 ETag。
- 文件须先完整写入（建议先写临时文件再 rename）再登记；登记后不要原地修改文件，否则下载返回 410。

响应 `201 Created`：

```json
{
  "code": "k3X9aB2mQ7",
  "url": "https://files.example.com/d/k3X9aB2mQ7",
  "expireAt": "2026-12-24T12:00:00Z"
}
```

### 2. 下载

- `GET /d/{code}`：流式下载，返回 `Accept-Ranges: bytes`、`Content-Disposition: attachment`、`ETag`、`Content-Length`。
- `HEAD /d/{code}`：只返回响应头，不输出内容。
- `Range`：支持单段字节范围（`bytes=0-1023`、`bytes=1024-`、`bytes=-500`），返回 `206 Partial Content` 与 `Content-Range`；起点越界返回 `416`，语法错误或多段 Range 忽略并返回 `200` 完整文件。
- `If-Range`：与 `ETag` 或 `Last-Modified` 匹配时才按 Range 返回，否则返回 `200` 完整文件。

状态码：`200` 完整文件 / `206` 部分内容 / `400` 参数错误 / `401` API Key 错误 / `404` 链接不存在、已过期或文件不可用 / `410` 文件大小与登记时不一致 / `416` Range 越界。

```bash
curl -X POST http://localhost:22222/api/download-links ^
  -H "Content-Type: application/json" ^
  -H "X-API-Key: change-me" ^
  -d "{\"root\":\"local\",\"path\":\"reports/2026/年度报告.pdf\",\"ttlSeconds\":86400}"

curl -OJ http://localhost:22222/d/k3X9aB2mQ7
curl -H "Range: bytes=0-1023" -o part.bin http://localhost:22222/d/k3X9aB2mQ7
```

## 管理页面与文件上传

### 管理页面

- 访问 `/admin/`（`:22222` 内部端口）或通过 Nginx 访问 `/file-hub/admin/`；直接访问 `/admin` 会 302 重定向到 `/admin/`，兼容相对路径静态资源。
- 页面使用 Vue 3 + Vite 构建，产物位于 `src/main/resources/static/admin/`，已随应用 jar 打包，无需单独部署前端。
- 响应式布局：
  - **桌面端**（> 900px）：左侧「根目录 /」树形导航（根目录下列出全部共享目录） + 顶部固定路径面包屑（从 `/` 开始） + 表格文件列表 + 右侧上传队列抽屉。
  - **平板/窄屏**（≤ 900px）：隐藏侧栏，通过面包屑和根目录文件列表进入各共享目录，不再提供顶部共享目录下拉框，文件列表切换为卡片行（名称、大小/时间、操作）。
  - **手机端**（≤ 640px）：顶部精简为图标按钮，操作按钮占满工具栏，上传队列变为底部抽屉并适配安全区。
- 页面功能：统一根目录 `/` 视图（列出全部共享目录，点击进入；在具体共享目录内才允许上传/新建文件夹）、进入/返回目录（共享目录根目录返回 `/`）、面包屑跳转（`/` > 共享目录名 > 子目录）、刷新、新建文件夹、删除文件或空文件夹（有确认弹窗；文件夹可勾选「强制递归删除」删除全部内容）、多选批量删除（工具栏「多选」进入多选模式，支持全选、已选计数、批量删除确认弹窗；所选含文件夹时同样可勾选强制递归删除，逐项返回成功/失败结果）、按文件类型筛选（搜索栏类型下拉：全部类型/文件夹/图片/视频/音频/文档/压缩包/其他；进入共享目录后生效，可与关键字、搜索范围组合；结果为空或筛选生效时显示筛选摘要与「清除筛选」）、下载文件（走 Range 下载端点）、上传文件/文件夹（自动按 `webkitRelativePath` 创建目标子路径）、上传队列管理（暂停/继续/取消/重试/覆盖并重试/选择原文件续传）、清除已完成任务。
- 文件列表缩略图：图片（`jpg/jpeg/png/gif/bmp/webp/avif`）和视频（`mp4/m4v/mov/mkv/webm/3gp/avi/flv/ts/mpg/mpeg/wmv`）行内请求 `/api/admin/files/thumbnail?size=160` 显示 44×44 缩略图，视频缩略图复用持久化封面；大图（如 10MB+、6000×4000）由后台固定并发线程池降采样解码生成，解压压缩包后会自动预生成其中图片的缩略图，批量浏览不再卡顿；启用 `file-hub.thumbnail.folder.enabled=true` 后文件夹同样显示其第一张图片的缩略图（无图片或关闭时回退文件夹图标）；请求带 `v=修改时间-大小-重新抽帧版本` 参数避免覆盖文件或重新抽帧后命中旧缓存；仅渲染可视区域行，加载中显示骨架、图片或视频抽帧失败自动回退对应图标，其他文件与目录保持原图标。移动端同样显示缩略图。
- 列表/卡片视图切换：排序栏右侧提供「列表视图 / 卡片视图」切换按钮，选择保存到 `localStorage`（键 `file-hub-view-mode`），刷新或重新打开页面后保持当前视图。卡片视图类似 Windows 资源管理器平铺视图：按容器宽度自适应列数（桌面常见 4–6 列，手机 2 列），目录显示大文件夹图标，图片/视频卡片请求 `size=256` 缩略图；卡片名称最多两行，下方显示大小/修改时间（搜索模式显示所属共享目录与路径）；列表新增「类型」列显示条目类型（如 `PNG 图片`、`DOCX 文档`、`文件夹`，卡片与移动端在元信息中显示），排序可选「文件类型」（目录在前，其后按图片/视频/音频/文档/压缩包/其他分组，同组按扩展名、名称排序）；下载/删除按钮在桌面端悬停或键盘聚焦时显示，触屏与窄屏常驻；视频条目在列表操作列与卡片操作区额外提供「调整视频封面」按钮，弹窗中可预览封面、查看当前状态、输入抽帧秒数重新抽帧或恢复自动抽帧，抽帧失败时保留原封面并在弹窗内显示后端错误；切换视图时按第一个可见条目保持大致滚动位置。
- 动态目录管理：「管理目录」弹窗在所有屏幕尺寸可用；列出静态/动态目录、路径、缺失策略及动态配置文件路径。开关开启时可新增/编辑（名称、路径、缺失策略）和删除（内联确认并说明旧链接失效、上传任务清理、业务文件保留）；保存/删除中防重复提交，失败信息内联展示，操作后自动刷新目录列表与管理弹窗，删除当前所在目录后返回根目录 `/`（如无可用目录则显示空态），toast 汇总失效链接数、清理上传任务数与警告。开关关闭时只展示静态目录与开启提示，不提供写按钮。
- 大目录浏览：
  - 后端每次返回一页（默认 `size=200`，范围 1–500），页面滚动接近底部时自动加载下一页，底部显示「正在加载更多 / 加载更多 / 重试 / 已全部加载」。
  - 文件列表采用**虚拟滚动**：列表视图固定行高 64px，卡片视图按动态列数与卡片行高只渲染可视区域及上下少量缓冲行，即使目录有数万项，DOM 节点数也保持稳定；窗口尺寸变化时卡片列数、卡片尺寸和虚拟窗口自动重算。
  - 搜索支持三种范围：`directory`（仅当前目录）、`subtree`（当前目录及子目录，跳过符号链接与 `.file-hub` 内部目录）、`all`（所有共享目录及其子目录，跨共享目录结果显示 `root:/path`）；文件名子串匹配，大小写不敏感。位于虚拟根目录 `/` 时搜索范围固定为 `all`，可直接搜索所有共享目录中的文件。
  - 排序支持 `name`（名称）、`size`（大小）、`lastModified`（修改时间），配合 `asc` / `desc` 切换升降序；目录始终排在文件前面，目录和文件组内分别按所选字段排序，同值项以名称/路径做稳定排序，保证翻页结果不重复、不遗漏。
  - 搜索范围内点击目录会切换到该目录所属共享目录并清空搜索；搜索结果的下载、删除操作均按结果自身的共享目录与路径执行。虚拟根目录 `/` 下展示的共享目录条目仅支持点击进入，不提供下载/删除/自定义封面操作。
- 上传队列保存在浏览器 `localStorage`（键 `file-hub-upload-tasks-v1`），刷新后可按 `uploadId` 查询服务端已上传分片恢复；若原文件未重新选择则提示「选择文件续传」，校验文件名和大小一致后继续上传缺失分片。

前端开发/构建：

```powershell
cd frontend
npm install
npm run build       # 输出到 ../src/main/resources/static/admin
npm run dev         # 可选：http://localhost:5173，/api 与 /d 代理到 127.0.0.1:22222
```

修改前端后重新执行 `npm run build`，再执行 Maven 打包即可将新页面打进 jar。

### 管理接口

所有管理与上传接口位于 `/api/admin/**`。`file-hub.auth.enabled=false` 时不校验身份；开启认证后需要登录并按目录权限校验（见上文「认证与权限控制」），未登录返回 401，越权返回 403。

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/admin/roots` | 返回当前可用共享目录 `[{name, path, source, editable, missingPolicy}]`；`source` 为 `static`/`dynamic`，仅动态目录 `editable=true` |
| `GET` | `/api/admin/roots/options` | 返回 `{dynamicEnabled, dynamicRootsFile}`，页面据此展示开关状态与配置文件路径 |
| `POST` | `/api/admin/roots` | 新增动态目录：`{name, path, missingPolicy?}`，成功 `201`；动态关闭返回 `403`，参数/策略/缺失目录校验失败 `400`，重名/路径冲突 `409`；响应含 `action=created`、`root`、`invalidatedLinks`、`removedUploadSessions`、`warnings` |
| `PUT` | `/api/admin/roots/{name}` | 修改动态目录：`{path, missingPolicy?}`；成功 `200`，旧链接与旧目录未完成上传会被清理；静态目录 `403`，不存在 `404`，参数/缺失目录 `400`，路径冲突 `409` |
| `DELETE` | `/api/admin/roots/{name}` | 删除动态目录，成功 `200`，旧链接立即失效且清理旧目录未完成上传临时文件，业务文件保留；静态目录 `403`，不存在 `404` |
| `GET` | `/api/admin/files` | 分页浏览/搜索目录。查询参数：`root`、`path`（目录路径，默认空）、`keyword`（文件名关键字，默认空）、`scope=directory\|subtree\|all`（默认 `directory`）、`sort=name\|type\|size\|lastModified`（默认 `name`，`type` 亦可传 `fileType`）、`order=asc\|desc`（默认 `asc`）、`fileType=`（可选筛选：`directory\|image\|video\|audio\|document\|archive\|other`，空或 `all` 不筛选）、`minSize` / `maxSize`（可选，文件大小范围，单位字节，含边界）、`modifiedAfter` / `modifiedBefore`（可选，最后修改时间范围，epoch 毫秒，含边界）、`page`（默认 `0`）、`size`（默认 `200`，范围 1–500）。返回 `{root, path, entries:[{root, name, path, type, size, lastModified, fileType, extension}], page, size, total, hasMore, keyword, scope, sort, order, fileType, folderThumbnailsEnabled, minSize, maxSize, modifiedAfter, modifiedBefore}`；`type` 表示 `directory/file`，`fileType` 为文件类型分类（文件夹/图片/视频/音频/文档/压缩包/其他），`extension` 为小写扩展名（目录或无扩展名时为空串）；`scope=all` 时不要求 `root`，响应 `root`/`path` 为空串，条目携带所属 `root`；目录优先排序，内部目录 `.file-hub` 不可见；先按 `fileType` 筛选再排序分页，大小与修改时间筛选只作用于文件（目录始终保留以便继续导航）；`page<0`、`size` 越界、非法枚举/类型参数、大小或时间为负、`minSize>maxSize`、`modifiedAfter>modifiedBefore` 返回 `400` |
| `POST` | `/api/admin/directories` | 请求体 `{root, path}` 创建目录，成功 `201`，已存在返回 `409`；创建时校验父目录真实路径，防止符号链接逃出共享目录 |
| `DELETE` | `/api/admin/files?root=&path=&recursive=` | 删除文件或目录，成功 `204`；`recursive` 默认 `false`（非空目录返回 `409`），`recursive=true` 递归删除文件夹及其全部内容（不跟随符号链接）；删除文件/递归目录时立即清理对应图片缩略图/视频封面元数据与磁盘文件；越界路径返回 `400` |
| `POST` | `/api/admin/files/batch-delete` | 请求体 `{items:[{root,path}], recursive?}`（最多 1000 项），成功 `200` 返回 `{deleted:[{root,path}], failed:[{root,path,code,message}]}`；先整体校验参数与 `DELETE` 权限，任一项不合法/无权限则整个请求 4xx 且不删除任何项；执行阶段逐项容错；`recursive=true` 按路径深度降序删除 |
| `GET` / `HEAD` | `/api/admin/files/download?root=&path=` | 直接下载共享目录内文件，支持与 `/d/{code}` 相同的 `Range`（单段）、`If-Range`、`HEAD` 语义；`Content-Disposition: attachment`、`Cache-Control: no-store` |
| `GET` / `HEAD` | `/api/admin/files/content?root=&path=` | 媒体内联访问接口（供安卓客户端图片查看器、视频播放器使用）：`Content-Disposition: inline`、`Cache-Control: private, no-cache`、`ETag`、`Last-Modified`，同样支持 `Range`（单段）、`If-Range`、`HEAD` |
| `GET` | `/api/admin/files/thumbnail?root=&path=&size=320` | 服务端生成图片缩略图或视频封面（JPEG，`size` 范围 64–1024，按比例缩放）；启用 `file-hub.thumbnail.folder.enabled=true` 时 `path` 可指向文件夹，返回文件夹内自然排序第一张图片（直接子文件优先，再按 `recursive` 递归子目录）的缩略图，文件夹封面复用该封面图片自身的持久化缩略图；图片缩略图按 `root + 相对路径` 持久化到磁盘与 SQLite 元数据（`images/` + `image-metadata.db`，记录原图大小/修改时间，未变化时直接复用，变化或文件缺失时重新生成，无法解码的图片记录 `FAILED`，小文件回退原图、超过 `file-hub.thumbnail.fallback-max-bytes` 返回 400），不再使用内存 LRU，缩略图生成采用 `ImageReader` 按目标尺寸降采样解码（避免 10MB+ 大图按原分辨率解码占用百 MB 内存）；缺少缓存时由后台线程池（`file-hub.thumbnail.max-concurrency`，默认 2）生成、同一路径并发请求合并，请求最多等待 `file-hub.thumbnail.request-wait`（默认 8s），超时返回 `503` + `Retry-After: 1` 由客户端重试；解压压缩包完成后会在后台预生成解压目录内图片的缩略图；视频自动模式默认通过内置 JCodec 抽取约 1 秒处帧（失败时回退首帧），仅支持 H.264 编码的 MP4/MOV/MKV 等常见容器；启用 `file-hub.thumbnail.ffmpeg.enabled=true` 后按 `file-hub.thumbnail.ffmpeg.priority` 顺序调用外部 ffmpeg / JCodec（ffmpeg 支持 HEVC、AV1 等编码，前一个工具失败自动回退下一个），并发限制 2 个；视频封面按 `root + 相对路径` 持久化到磁盘与 SQLite 元数据（`covers/` + `metadata.db`，记录原视频大小/修改时间，未变化时直接复用，不再重复抽帧；失败结果也记录为 `FAILED` 避免反复探测，抽帧方案变化后重试一次）；响应 `Cache-Control: private, max-age=600`，ETag/缓存键包含图片/封面生成版本，源变化或重新抽帧后立即失效；不支持的图片格式或无法解码的图片在不超过 `file-hub.thumbnail.fallback-max-bytes`（默认 2MB）时回退原图，超出返回 400，无法抽帧的视频返回 400（客户端显示占位图标） |
| `GET` | `/api/admin/files/preview?root=&path=&size=2560` | 服务端按需生成并缓存大图预览变体（JPEG，`size` 范围 512–4096，超过 `file-hub.thumbnail.preview.size` 按上限返回），供图片查看器/轮播作为默认加载源，避免直接下载、完整解码 20–40MB 原图；与图片缩略图共用降采样解码（`ImageReader` 取最接近目标尺寸的采样因子，解码位图不超过目标尺寸的 1.5 倍）、后台并发队列（默认 2）、同路径请求合并与 `file-hub.thumbnail.request-wait`（超时返回 `503` + `Retry-After: 1`，`X-Preview-Status: pending`）；预览图持久化到 `previews/<sha256(root + "\0" + 相对路径 + "|preview|" + 基准边长)>.jpg`，元数据保存在 `preview-metadata.db` 的 `image_preview` 表（按原图大小/修改时间失效，删除图片、删除共享目录或启动扫描清理时同步删除）；请求更小的 `size`（如 640/1280）由已存基准变体即时缩放，不重新生成文件；启用 `file-hub.thumbnail.ffmpeg` 时 JPEG 优先由 ffmpeg 缩放（失败回退 ImageIO）；响应 `Cache-Control: private, max-age=600` 与 `ETag`（源变化自动失效），支持 `If-None-Match` 返回 `304`；功能关闭、不支持格式或无法解码返回 `400`，文件不存在返回 `404`，由客户端回退原图 |
| `GET` | `/api/admin/files/thumbnail/meta?root=&path=` | 查询视频封面当前元数据：`{status, width, height, frameTimeSeconds, customTime, generatedAt}`；`status` 可为 `READY` / `FAILED` / `MISSING`（尚未生成），`customTime=true` 表示该封面由用户指定时间抽取；非视频文件返回 `400`，文件不存在返回 `404` |
| `POST` | `/api/admin/files/thumbnail/refresh` | 请求体 `{root, path, timeSeconds?}` 强制重新抽取视频封面并返回最新元数据（结构同上）；`timeSeconds` 省略或为 `null` 时恢复自动选帧（约 1 秒处，失败回退首帧），指定时必须是 `0`–`2592000` 的秒数（`0` 表示第一帧，超出视频时长时由当前抽帧工具取末尾帧或失败），指定时间会记录为手动封面，源视频变化后仍按该时间重抽；指定时间抽帧失败不会覆盖已有可用封面，返回 `400` 并带明确原因；非视频文件返回 `400`，文件不存在返回 `404` |
| `POST` | `/api/admin/uploads` | 初始化上传：`{root, targetPath, fileName, size, overwrite?}`；`targetPath` 不存在时自动创建，`overwrite` 默认 `false`；目标已存在且不覆盖返回 `409`，超出 `max-file-size` 返回 `413` |
| `GET` | `/api/admin/uploads/{uploadId}` | 查询上传会话与已上传分片；不存在/已过期/已完成返回 `404` |
| `PUT` | `/api/admin/uploads/{uploadId}/parts/{partNumber}` | 上传分片，`partNumber` 从 0 开始，`Content-Type: application/octet-stream`，请求体为分片原始字节；长度必须与该分片预期长度一致，重复上传同一分片幂等成功 |
| `POST` | `/api/admin/uploads/{uploadId}/complete` | 合并并原子移动到目标路径；缺片或目标冲突返回 `409` |
| `DELETE` | `/api/admin/uploads/{uploadId}` | 取消上传并清理临时会话，成功 `204` |

缩略图/视频封面持久化要点：

- 目录由 `file-hub.thumbnail.directory` 配置（默认 `./metadata/thumbnails`）：图片缩略图保存为 `images/<sha256(root + "\0" + 相对路径)>.jpg`，元数据保存在 `image-metadata.db` 的 `image_thumbnail` 表；大图预览变体保存为 `previews/<sha256(root + "\0" + 相对路径 + "|preview|" + 基准边长)>.jpg`，元数据保存在 `preview-metadata.db` 的 `image_preview` 表（结构同 `image_thumbnail`）；视频封面保存为 `covers/<sha256(root + "\0" + 相对路径)>.jpg`，元数据保存在 `metadata.db` 的 `video_thumbnail` 表。三个 SQLite 库都独立于 `file-hub.store.type`（Redis / SQLite / H2 模式通用），分开存放避免并发写入互相阻塞。
- 图片持久化要点：`image_thumbnail` 表按 `(root, rel_path)` 主键记录原图 `source_size`、`source_mtime`、缩略图文件名、宽高、状态（`READY` / `FAILED`）与生成时间。请求图片缩略图时若原图大小与修改时间均未变化且缩略图文件存在，直接读取磁盘 JPEG（请求更小 `size` 时仅缩放已存 JPEG），不再解码原图；原图被替换、修改或缩略图文件丢失时自动重新生成。无法解码的图片写入 `FAILED`，同一源文件不会反复重试，接口回退原图（不超过 50MB）；原图变化后会重新尝试。上传图片完成后由后台单线程队列 `image-thumbnail-upload` 自动生成缩略图；程序启动后由后台守护线程 `image-thumbnail-scanner` 遍历所有共享目录（跳过 `.file-hub` 与符号链接）预生成缺失/过期的图片缩略图，并清理源图片已不存在的元数据及未被引用的孤立缩略图文件。
- 视频持久化要点：`metadata.db` 为独立的 SQLite 元数据库（不依赖 `file-hub.store.type`，default/Redis 模式通用），封面图片为 `covers/<sha256(...)>.jpg`。
- `video_thumbnail` 表按 `(root, rel_path)` 主键记录原视频 `source_size`、`source_mtime`、封面文件名、宽高、状态（`READY` / `FAILED`）、生成时间、`frame_time_ms`（实际/指定抽帧时间，毫秒，旧数据可为空）、`custom_time`（是否用户手动指定时间）与 `extractor`（生成该记录的抽帧方案，如 `jcodec`、`ffmpeg+jcodec`；旧数据为空按 `jcodec` 处理）；旧版 `metadata.db` 启动时自动 `ALTER TABLE` 补充缺失列，无需手删数据库。请求封面时若源视频大小与修改时间均未变化且封面文件存在，直接读取磁盘封面（请求更小尺寸时仅缩放已存 JPEG），不再抽帧；手动时间封面在源视频变化后仍沿用 `frame_time_ms` 重抽。`FAILED` 记录在同一抽帧方案下不会反复重试；当配置切换抽帧方案（如启用 ffmpeg）后，下次扫描或请求会按新方案重试一次并更新 `extractor`。
- `POST /api/admin/files/thumbnail/refresh` 绕过缓存/失败状态强制重抽并更新 `generated_at`（保证严格递增，用作 ETag 与前端缓存版本）；手动指定时间抽帧失败时若已有同源可用封面则保留原封面与元数据并返回 400，否则记录 `FAILED` 与本次 `frame_time_ms`/`custom_time`/`extractor` 方便界面回显后继续调整；默认 JCodec（`AWTFrameGrab.getFrame(file, seconds)`）对超出视频时长的秒数可能返回末尾帧而不是失败，启用 ffmpeg 时超出时长或无法解码会返回失败并回退优先级中的下一个工具。显式重抽和源变化重抽仍共用并发信号量（默认 2）与按路径分段锁。
- 通过管理接口删除图片或视频时立即删除对应缩略图/封面元数据与磁盘文件；动态共享目录修改或删除时清理该共享目录的全部图片缩略图与视频封面元数据；原文件被外部删除、被替换或缩略图文件缺失时，由启动扫描与后续请求自动清理或重建。
- 程序启动后由后台守护线程 `video-thumbnail-scanner` 遍历所有共享目录（跳过 `.file-hub` 内部目录与符号链接），预生成缺失/过期的视频封面，并清理源文件已不存在的元数据及未被引用的孤立封面文件；可通过 `file-hub.thumbnail.scan-on-startup=false` 关闭启动扫描。
- 通过分片上传接口完成视频上传后，单线程后台队列 `video-thumbnail-upload` 会自动抽帧并写入封面文件与元数据，不阻塞 `complete` 响应；覆盖上传视频时会按新文件的大小/修改时间刷新封面，抽帧失败只记录 `FAILED` 元数据与日志，不影响上传成功。

上传实现要点：

- 会话目录位于 `<root>/.file-hub/uploads/<uploadId>/`，包含 `meta.properties`（会话元数据）与 `data.part`（按偏移直接写入的临时文件），**不依赖数据库**；完成后 `force(true)` 并在同文件系统原子重命名到目标路径，不会把几百 GB 文件复制两份。
- 会话操作按 `uploadId` 加锁串行化；支持乱序分片、重复分片幂等、分片长度校验；同一分片缺片时完成返回 `409`；中途失败的分片可以重试。
- 初始化时检查磁盘可用空间（至少需 `size + 16MB`）；分片数量上限 100000；过期会话由清理任务按 `file-hub.upload.session-ttl` 清理。
- 管理页面中若目标已存在导致 `409`，任务卡片会显示「覆盖并重试」，点击后以 `overwrite=true` 重新初始化会话并上传。

示例（PowerShell）：

```powershell
# 1. 初始化上传
$init = Invoke-RestMethod -Method Post -Uri http://127.0.0.1:22222/api/admin/uploads `
  -ContentType 'application/json' `
  -Body '{"root":"local","targetPath":"uploads/2026","fileName":"big.bin","size":1572864}'
$uploadId = $init.uploadId

# 2. 上传分片（partNumber 从 0 开始）
$bytes = [System.IO.File]::ReadAllBytes('D:\tmp\big.bin')
$chunk = [int]$init.chunkSize
for ($p = 0; $p -lt $init.totalParts; $p++) {
  $start = $p * $chunk
  $len = [Math]::Min($chunk, $bytes.Length - $start)
  $part = New-Object byte[] $len
  [Array]::Copy($bytes, $start, $part, 0, $len)
  Invoke-RestMethod -Method Put -Uri "http://127.0.0.1:22222/api/admin/uploads/$uploadId/parts/$p" `
    -ContentType 'application/octet-stream' -Body $part | Out-Null
}

# 3. 完成
Invoke-RestMethod -Method Post -Uri "http://127.0.0.1:22222/api/admin/uploads/$uploadId/complete"
```

## 元数据库（SQLite / PostgreSQL）

后台服务元数据统一保存在 `MetadataDatabase`（`file-hub.database.type`）：

- **SQLite（默认）**：零配置，单文件 `./metadata/file-hub-meta.db`（或显式 `file-hub.database.sqlite.path`；兼容旧配置见配置表）。开启 WAL、`busy_timeout=5000`、`foreign_keys=ON`，连接池固定 1。适合单实例部署。
- **PostgreSQL（可选）**：适合多人并发与多实例部署，认证会话、下载记录、收藏、回收站元数据多实例共享。

表结构与迁移由内置 `SchemaMigrator` 管理（版本表 `metadata_schema_version`，幂等 DDL，SQLite/PostgreSQL 共用一套代码，方言差异集中在 `db/DatabaseType.java`）。元数据表：`auth_user`、`auth_root_permission`、`auth_session`、`auth_user_key`、`download_link`、`favorite`、`trash_item`。

**升级旧部署**：首次启动会自动从旧 `auth.db`、旧下载链接库（`store.sqlite.path`）、`favorites.json`、回收站 `meta.json` 导入到元数据库（目标表为空才导入，原文件保留作备份）。共享文件、缩略图/封面及 `thumbnail.directory` 下的两个 SQLite 元数据库、动态共享目录 YAML、客户端更新包目录仍保持文件形式。

### PostgreSQL 示例

```yaml
file-hub:
  database:
    type: postgresql
    url: jdbc:postgresql://127.0.0.1:5432/file_hub
    username: file_hub
    password: change-me
    maximum-pool-size: 10
```

本地快速起一个 PostgreSQL：

```bash
docker run -d --name file-hub-pg -p 5432:5432 \
  -e POSTGRES_DB=file_hub -e POSTGRES_USER=file_hub -e POSTGRES_PASSWORD=change-me \
  postgres:16
```

### 从 SQLite 迁移到 PostgreSQL

使用内置迁移命令（`file-hub.migration.source` 触发，迁移完成后自动退出；目标表非空会拒绝执行）：

```bash
java -jar target/file-hub-0.1.2.jar --spring.main.web-application-type=none \
  --file-hub.database.type=postgresql \
  --file-hub.database.url=jdbc:postgresql://127.0.0.1:5432/file_hub \
  --file-hub.database.username=file_hub --file-hub.database.password=change-me \
  --file-hub.migration.source=D:/app/file-hub/metadata/file-hub-meta.db \
  --file-hub.migration.dry-run=true
```

先 `dry-run=true` 预检各表行数，确认后改为 `false` 执行（可重复运行 dry-run，不会写数据）。回收站文件 payload 仍留在各共享目录 `.file-hub/trash` 中，无需迁移；客户端更新包目录也无需迁移。

### SQLite 备份与自动备份

停服后直接复制元数据 SQLite 文件即可；不停服可使用 SQLite 的在线备份：`sqlite3 file-hub-meta.db "VACUUM INTO 'backup.db';"`（WAL 模式下请同时保留 `-wal`/`-shm` 或使用该命令生成一致性快照）。

后台内置备份功能（`BackupService` / `BackupJob`）：

- **定时自动备份**：配置 `file-hub.backup.enabled=true`（及可选 `cron`、`directory`、`retention-count`），服务按 cron 自动导出元数据库；默认关闭。每次备份后按 `retention-count` 只保留最近若干份（文件名带毫秒时间戳，不覆盖）。
- **手动备份 / 管理**：Web 管理页「系统设置 → 数据备份」弹窗可「立即备份」、查看、删除；对应接口（仅管理员）：
  - `GET /api/admin/backups`：列出备份文件 `{name, size, createdAt}`，最新在前。
  - `POST /api/admin/backups`：立即备份，201 返回新备份信息。
  - `DELETE /api/admin/backups/{name}`：删除指定备份（204）。
  - 审计动作：`BACKUP_CREATE`（detail 含 `size=`）、`BACKUP_DELETE`。
- **SQLite 模式**：使用 `VACUUM INTO` 生成一致性快照文件（不停服），gzip 压缩为 `file-hub-meta-<yyyyMMdd-HHmmss-SSS>.db.gz` 存入备份目录，临时文件自动清理。
- **PostgreSQL 模式**：调用 `pg_dump`（`file-hub.backup.pg-dump-executable` 或 PATH 中的 `pg_dump`，密码通过 `PGPASSWORD` 环境变量传入，`--no-owner --no-privileges`）导出 SQL 并 gzip 为 `file-hub-pg-<yyyyMMdd-HHmmss-SSS>.sql.gz`；连接参数从 `file-hub.database.url/username/password` 解析。
- **恢复**：SQLite 备份先 `gunzip` 还原为 `.db`，停服后替换元数据库文件（或 `sqlite3 元库 ".restore"` 前先删除原 `-wal`/`-shm`）；PostgreSQL 备份 `gunzip` 后 `psql -U file_hub -d file_hub -f backup.sql` 导入空库。共享目录内的实际文件不在备份范围内，请另行备份共享目录。

## 文件管理增强与客户端自动更新

- **重命名 / 移动到 / 复制到 / ZIP 打包下载**：Web、Android、桌面客户端均已接入；打包下载由服务端流式生成 ZIP（不落临时文件），多选后在客户端保存到系统下载目录。
  - **大目录移动/复制不超时（异步任务 + 进度 + 取消）**：`POST /api/admin/files/move/tasks`、`POST /api/admin/files/copy/tasks`（请求体同旧接口 `{items, targetRoot, targetPath}`）立即返回任务快照，`GET /api/admin/files/transfer/tasks/{taskId}` 轮询、`POST /api/admin/files/transfer/tasks/{taskId}/cancel` 取消；视图字段 `{taskId, state, copy, targetRoot, targetPath, stage, currentName, totalItems, processedItems, succeededItems, failedItems, totalEntries, processedEntries, totalBytes, processedBytes, percent, elapsedMillis, result, error}`，`stage` 依次为 `QUEUED/PREPARING/COPYING/MOVING/DELETING/DONE`，`state` 为 `RUNNING/SUCCESS/FAILED/CANCELLED`，成功时 `result` 为 `{completed, failed}`（逐项成功/失败原因）。复制与跨卷移动先写入目标目录中的隐藏暂存路径 `.file-hub-transfer-<uuid>`，成功后原子改名为最终名称；失败或取消自动清理暂存，不留下半成品；跨卷移动在复制完成后删除源文件，若删源失败保留完整目标并在错误中明确提示（不删除目标，避免数据丢失）。同卷移动直接原子重命名，不遍历目录内容；移动/重命名目录后旧路径的图片缩略图、大图预览与视频封面元数据改为一条前缀 SQL 批量失效（不再逐文件删除）。同步接口 `POST /files/move`、`POST /files/copy` 继续保留并修复跨卷删源失败丢数据风险，兼容 Web/原生 Android/桌面旧客户端。Flutter 客户端已改用任务接口并重做移动/复制弹窗（目标共享目录切换、进度与取消、结果汇总、部分失败重试、断线重连与后台继续）。
- **解压压缩包**：Web、Android、桌面客户端均支持在压缩包操作菜单中执行「解压到同名文件夹」——在当前目录下生成与压缩包同名的文件夹（已存在时自动追加 ` (2)`、` (3)`…），原压缩包保留；需要源文件 READ 且目标目录 WRITE 权限。zip/jar/war、tar、tar.gz/tgz 由内置 Java 实现；rar、7z 及带密码的压缩包调用 7-Zip 可执行文件（`file-hub.archive.seven-zip-executable`，留空时在 PATH 与常见安装目录查找）。支持密码（留空表示无密码）；拒绝路径穿越与符号链接，限制条目数 `archive.max-entries` 与解压后总大小 `archive.max-total-size`，7-Zip 调用超时 `archive.timeout`；失败时自动清理临时目录不留半成品。
  - 接口：`POST /api/admin/files/extract`，请求体 `{"root","path","password"(可选)}`，返回 `{root, sourcePath, targetPath, targetName, fileCount, totalBytes, engine}`（`engine` 为 `java` 或 `7z`）；审计动作 `FILE_EXTRACT`。
  - **进度**：三端解压弹窗均实时显示进度条与百分比/已处理大小/条目数（7-Zip 预扫描阶段显示「正在分析压缩包…」）。实现为后台任务：`POST /api/admin/files/extract/tasks`（同请求体）立即返回任务快照 `{taskId, state, targetName, totalEntries, processedEntries, totalBytes, processedBytes, percent, elapsedMillis, result, error}`；`GET /api/admin/files/extract/tasks/{taskId}` 轮询（`state` 为 `RUNNING` / `SUCCESS` / `FAILED` / `CANCELLED`，成功时 `result` 为解压结果，失败时 `error` 为原因，取消时 `error` 为「解压已取消」，`percent` 成功恒为 100）；`POST /api/admin/files/extract/tasks/{taskId}/cancel` 请求取消运行中的任务（终止 7-Zip 进程或中断内置解压循环，`finally` 清理临时目录，不产生半成品目录）；任务完成后保留 30 分钟（最多保留 200 个已结束任务）；同步接口继续保留以兼容旧客户端。Android/Flutter 客户端解压弹窗内联展示进度、目标文件夹与已用时，支持取消、失败保留密码重试、成功后一键打开目标文件夹；7-Zip 列表输出按空行/条目 `Path` 分块统计条目与总大小，进度不再在开始后立即卡在 99%。
- **回收站**：删除默认移入服务端 `根/.file-hub/trash/<id>`，在客户端「回收站」中可还原（原位置已存在会提示冲突）、永久删除或清空；过期条目在查询/删除时自动清理。关闭 `file-hub.trash.enabled` 后恢复直接删除。
- **收藏与分享管理**：收藏按登录用户隔离；文件/目录重命名、移动或复制后自动迁移对应收藏路径，删除或移入回收站后自动清理失效收藏；分享链接可设置有效期、可选提取密码（4-64 位，PBKDF2 哈希入库）并随时撤销。
- **分享链接密码保护**：创建分享时传 `password`（Web 分享弹窗 / 安卓与桌面端分享面板均提供「提取密码（可选）」输入框，留空则无需密码）；列表与返回体用 `passwordProtected` 标记，不返回哈希。
  - 访问 `/d/{code}`（含 `HEAD`）时若未携带有效令牌：浏览器（`Accept` 含 `text/html`）显示解锁页输入密码；API/客户端返回 `401` JSON `{"code":"SHARE_PASSWORD_REQUIRED",...}`。
  - `POST /api/shares/{code}/unlock`（免登录）提交 `{"password":"..."}`：成功返回 `{"token","expiresAt"}` 并写入 `HttpOnly`、`SameSite=Lax`、`Path=/d/{code}` 的 `fh_share_<code>` Cookie；密码错误返回 `401 SHARE_PASSWORD_INVALID`，同一 IP 对同一分享连续失败 5 次后锁定 5 分钟（`429 TOO_MANY_ATTEMPTS`）。
  - 下载请求可携带 `Cookie`、`?token=...` 或 `X-Share-Token` 请求头；令牌为 HMAC-SHA256 签名（绑定 `code` 与过期时间），无需服务端存储，过期后重新输入密码即可。
  - 解锁成功/失败写入审计日志 `SHARE_UNLOCK`（`SUCCESS` / `DENIED`）。
- **客户端自动更新**：把安装包与元数据放到 `file-hub.updates.directory`（默认 `./metadata/updates`，推荐直接通过 Web 管理页「客户端更新」上传，或调用 `PUT /api/admin/app-updates/{platform}`）。目录结构：

```
metadata/updates/
  android.json                 # {platform, versionName, versionCode, fileName, size, sha256, notes, publishedAt}
  android/<fileName>           # 实际安装包（APK）
  windows.json                 # 桌面端 Windows；Linux 用 linux.json，macOS 用 macos.json
  windows/<fileName>
```

  Android 客户端启动后自动检查 `GET /api/app-updates/android`，`versionCode` 更大时提示下载并调用系统安装（首次需允许安装未知来源应用）；桌面端在「检查更新」中按当前系统平台检查并下载，随后由系统打开安装包。

## 审计日志与存储面板

### 审计日志（仅管理员可查看）

后台会记录关键操作到元数据库 `audit_log` 表，可在 Web 管理页「系统设置 → 审计日志」弹窗中按操作类型、结果、用户、共享目录、关键字筛选与分页查看，也可调用接口：

- `GET /api/admin/audit?action=&actor=&root=&outcome=&from=&to=&keyword=&page=1&size=50`：分页查询，最新在前；`from` / `to` 为毫秒时间戳，`size` 最大 200。
- `DELETE /api/admin/audit[?before=毫秒时间戳]`：清空全部或清空指定时间之前的日志（清空后补记一条 `AUDIT_CLEAR`）。

已记录的操作：`LOGIN` / `LOGOUT` / `KEY_LOGIN` / `PASSWORD_CHANGE` / `KEY_REGISTER` / `KEY_DELETE`、`USER_CREATE` / `USER_UPDATE` / `USER_DELETE` / `USER_RESET_PASSWORD` / `USER_CLEAR_KEYS` / `PERMISSION_UPDATE`、`FOLDER_CREATE`、`FILE_UPLOAD` / `FILE_DELETE` / `FILE_RENAME` / `FILE_MOVE` / `FILE_COPY` / `FILE_ARCHIVE`、`TRASH_RESTORE` / `TRASH_PURGE` / `TRASH_EMPTY`、`SHARE_CREATE` / `SHARE_REVOKE`、`ROOT_CREATE` / `ROOT_UPDATE` / `ROOT_DELETE`、`APP_UPDATE_PUBLISH` / `APP_UPDATE_META` / `APP_UPDATE_DELETE`、`AUDIT_CLEAR`。每条记录包含操作者、角色、对象（共享目录 / 路径 / 目标）、结果（成功 / 失败 / 拒绝）、详情与来源 IP（优先取 `X-Forwarded-For` 首段，其次 `X-Real-IP`）。

过期日志由清理任务按 `file-hub.audit.retention-days`（默认 90 天）自动删除；`file-hub.audit.enabled=false` 可关闭记录。写入失败只记日志，不影响业务操作。

### 存储面板（仅管理员可查看）

Web 管理页「系统设置 → 存储概览」弹窗展示各共享目录的占用统计：

- `GET /api/admin/storage/overview`：返回总占用、文件/目录数、回收站占用、各共享目录明细与磁盘剩余空间、按类型（图片 / 视频 / 音频 / 文档 / 压缩包 / 其他）分布，以及全局最大 10 个文件；结果按 `file-hub.storage.cache-seconds`（默认 60 秒）缓存。
- `GET /api/admin/storage/overview?refresh=true`：忽略缓存重新遍历统计。

统计时跳过各共享根目录下的 `.file-hub`（回收站单独统计），不跟随符号链接；不可访问的目录会跳过，不存在的共享目录标记为不可用。

## 单端口反向代理部署

服务器对外只暴露一个端口时，由 Nginx（或其它网关）监听对外端口（如 443），按路径前缀把请求分发给多个后端服务；本服务内部监听 `127.0.0.1:22222`，不直接对外。核心配置如下（示例文件 `deploy/nginx-file-hub.conf.example` 当前未随仓库提供，可直接参考下面片段）：

```nginx
location = /file-hub {
    return 301 /file-hub/;
}

location /file-hub/ {
    proxy_pass http://127.0.0.1:22222/;   # 末尾 / 去掉 /file-hub 前缀
    proxy_http_version 1.1;
    proxy_set_header Connection "";
    proxy_set_header Host $http_host;
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_set_header X-Forwarded-Host $http_host;
    proxy_set_header X-Forwarded-Port $server_port;
    proxy_set_header X-Forwarded-Prefix /file-hub;

    proxy_buffering off;               # 大文件流式透传，避免 Nginx 先缓冲落盘
    proxy_request_buffering off;       # 上传分片直接透传，不先完整缓冲请求体
    proxy_max_temp_file_size 0;
    client_max_body_size 64m;          # 必须大于 file-hub.upload.chunk-size（默认 32MB）
    gzip off;                          # 禁止二次压缩，避免破坏 Content-Length / Range
    proxy_read_timeout 3600s;          # 超大文件/限速下载按需调大（空闲超时）
    proxy_send_timeout 3600s;
    send_timeout 3600s;
    proxy_pass_request_headers on;     # Range / If-Range / X-API-Key 默认透传
}
```

- 外部访问路径：短链 `https://<host>:<port>/file-hub/d/{code}`、登记接口 `https://<host>:<port>/file-hub/api/download-links`、管理页面 `https://<host>:<port>/file-hub/admin/`、管理接口 `https://<host>:<port>/file-hub/api/admin/**`。
- 管理页面静态资源使用相对路径，`/file-hub/admin` 由应用 302 到相对地址 `admin/`，浏览器解析为 `/file-hub/admin/`；页面内的管理 API 也按相对路径计算为 `/file-hub/api/admin/`，无需额外改写。
- 注册接口返回的短链：优先用 `file-hub.base-url`（如 `https://files.example.com:8443/file-hub`）；留空时根据 `X-Forwarded-Proto/Host/Port/Prefix` 自动生成，两种方式都可用。
- 若采用域名分流而不是路径前缀，去掉 `location /file-hub/` 的前缀和 `X-Forwarded-Prefix` 即可。
- **安全前提**：`X-Forwarded-*` 默认应只信任 Nginx。保持 `server.address=127.0.0.1`（同机代理）或用防火墙只放行代理 IP，不要让 22222 直接对外，否则客户端可伪造转发头。
- 代理层超时与应用层解耦：`server.tomcat.connection-timeout` 只控制请求读取阶段；下载使用同步流式写出，没有 Spring MVC 异步总超时，`proxy_read_timeout / proxy_send_timeout / send_timeout` 都是两次 I/O 之间的空闲超时（持续有数据会不断重置），按允许客户端停顿的最长时间调整即可，不需要覆盖整个下载耗时。
- 上传同样采用「分片原始请求体 + `proxy_request_buffering off`」，单次请求体大小由 `client_max_body_size` 控制（需略大于 `file-hub.upload.chunk-size`）；若调大分片大小，记得同步调大该值。上传接口是同步写文件，分片大小建议结合网络带宽、内存和超时设置评估，不要盲目调得过大。
- 如需在网关限速，可在 Nginx `location` 使用 `limit_rate`；也可以继续用应用内置的 `file-hub.stream.*` 限速（两者二选一或叠加均可）。

## jpackage 打包

项目提供三个平台的 `jpackage` 打包脚本，位于 `packaging/` 目录，详见 `packaging/README.md`：

| 平台 | 脚本 | 默认输出 |
|---|---|---|
| Windows | `packaging/package-windows.ps1` | `build/jpackage/dist/file-hub/file-hub.exe` |
| Linux | `packaging/package-linux.sh` | `build/jpackage/dist/file-hub/bin/file-hub` |
| macOS | `packaging/package-macos.sh` | `build/jpackage/dist/file-hub.app` |

三个平台脚本使用统一的 `--java-home`、`--jar`、`--type`、`--skip-build` 等参数，不依赖环境变量指定 JDK 或 jar。

```powershell
# Windows：直接使用预先构建好的 jar，不现场编译
.\packaging\package-windows.ps1 `
  --java-home D:\env\java\21 `
  --jar D:\artifacts\file-hub-0.1.2.jar

# 生成 exe 安装包需要安装 WiX Toolset
.\packaging\package-windows.ps1 --java-home D:\env\java\21 --type exe --skip-build
```

```bash
# Linux：app-image / deb / rpm
./packaging/package-linux.sh \
  --java-home /opt/jdk-21 \
  --jar /opt/artifacts/file-hub-0.1.2.jar

# macOS：app-image / dmg / pkg
./packaging/package-macos.sh \
  --java-home /Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home \
  --jar /opt/artifacts/file-hub-0.1.2.jar \
  --type dmg
```

> `jpackage` 不能跨平台打包，必须在目标操作系统上使用 JDK 21+ 运行对应脚本；不传 `--jar` 时默认先执行 Maven `package`，传 `--jar` 或 `--skip-build` 可直接使用已有 jar，目标机器无需源码和 Maven。产物已内置裁剪后的 Java 运行时，目标机器无需安装 JDK。

## 版本管理与升级部署

### 版本号规则

- **服务端**：`pom.xml` 中的 `<version>` 是唯一版本来源，当前为 `0.1.2`，采用语义化版本；发版时只修改这里并打对应 Git tag（如 `server-v0.1.2`）。Maven 构建会自动生成 `META-INF/build-info.properties`，不需要在代码里硬编码版本号。
- **jpackage 打包**：三个平台的打包脚本在不传 `--app-version` 时自动读取 `pom.xml` 的版本号，避免安装包版本与 JAR 不一致；仍可用 `--app-version` 显式覆盖。
- **桌面客户端**：`desktop-client/build.gradle.kts` 中的 `version` 和 `appVersionName` 同时修改（当前 `1.4.0`）。
- **Android 客户端**：`android-client/app/build.gradle.kts` 中同时递增 `appVersionName` 和 `appVersionCode`（当前 `1.34.0` / `38`），APK 文件名自动带版本号。
- **Git 提交号（可选）**：服务端启动时可通过 JVM 参数 `-Dfile-hub.build.git-commit=<短提交号>` 或环境变量 `FILE_HUB_BUILD_GIT_COMMIT=<短提交号>` 注入；未注入时接口返回 `gitCommit: null`。

### 服务端版本接口

`GET /api/server-info` 是公开只读接口，认证开启或关闭均可访问，不返回业务数据：

```json
{
  "name": "FileHub",
  "version": "0.1.2",
  "buildTime": "2026-12-28T02:49:40.439Z",
  "gitCommit": null,
  "trashEnabled": true
}
```

- `version` 来自 Maven `build-info`（即 `pom.xml` 版本）；
- `buildTime` 为构建时间（UTC）；
- `trashEnabled` 表示服务端是否启用回收站（`file-hub.trash.enabled`），客户端据此显示「移入回收站」或「永久删除」确认文案；
- `gitCommit` 为可选的构建提交号。

三端展示位置：

- **Web 管理页**：登录页底部与主页面底部显示 `FileHub · 服务端 v0.1.2`，悬停可看构建时间与提交号；
- **桌面客户端**：登录页表单下方显示客户端与服务端版本；主窗口底部状态栏显示 `FileHub Desktop v1.4.0` 与服务端版本；服务设置页「关于」卡片显示客户端版本、服务端版本、构建时间和提交号；
- **Android 客户端**：登录页与服务设置页「关于」卡片显示，按服务器地址缓存上次成功获取的版本信息，离线或旧版服务端会降级显示「未提供」。

### 服务端升级部署（Windows 服务示例）

当前生产部署目录为 `D:\app\file-hub`：`dist\` 是 app-image 程序目录，`service\` 是 WinSW 服务目录，`config\`、`data\`、`metadata\`、`logs\` 保存配置、共享文件、元数据和日志。升级时只替换 `dist\`，不要覆盖其余目录：

```powershell
Set-Location D:\workspace\kingshine\file-hub
$env:JAVA_HOME = 'D:\env\java\21'
$env:Path = "D:\env\java\21\bin;$env:Path"

# 1. 构建（改过前端时先在 frontend 执行 npm run build）
mvn clean package -DskipTests

# 2. 用 pom.xml 版本自动生成 app-image（输出 build\jpackage\dist\file-hub）
.\packaging\package-windows.ps1 --java-home D:\env\java\21 --jar .\target\file-hub-0.1.2.jar --type app-image

# 3. 备份旧程序并停止服务
Copy-Item 'D:\app\file-hub\dist' "D:\app\file-hub\backup\dist-pre-0.1.2" -Recurse -Force
& 'D:\app\file-hub\service\file-hub-service.exe' stop

# 4. 替换程序文件并启动
Copy-Item '.\build\jpackage\dist\file-hub\*' 'D:\app\file-hub\dist' -Recurse -Force
& 'D:\app\file-hub\service\file-hub-service.exe' start

# 5. 验证服务端版本接口
Invoke-RestMethod http://127.0.0.1:22222/api/server-info
```

- 客户端升级：桌面端执行 `desktop-client\gradlew.bat createDistributable` 后更新 `D:\app\FileHub Desktop`；Android 执行 `android-client\gradlew.bat :app:assembleRelease` 后把 `app\build\outputs\apk\release\file-hub-client-v1.34.0-release.apk` 复制到共享目录 `data/files/`（或通过 Web「系统设置 → 客户端更新」发布）。
- 服务升级后刷新 Web 或重启客户端即可在登录页、主页面底部或客户端底部状态栏看到新的服务端版本号，无需手工配置客户端。
- 更完整的 WinSW 服务配置与升级注意事项见 `packaging/windows-service/README.md`；jpackage 参数说明见 `packaging/README.md`。

Windows 默认生成 GUI 启动器，双击不会弹出命令行窗口；调试时可加 `--console` 生成命令行窗口启动器。长期运行推荐使用项目内已包含的 WinSW（无需联网下载）注册为 Windows 服务：

```powershell
.\packaging\windows-service\service-windows.ps1 `
  --action install `
  --app-dir D:\apps\file-hub `
  --install-dir D:\apps\file-hub-service `
  --env FILE_HUB_STORE_TYPE=sqlite `
  --env FILE_HUB_SQLITE_PATH=D:\data\file-hub.db `
  --env FILE_HUB_ROOT_PATH=D:\data\files
```

服务安装/启停/卸载需要管理员 PowerShell；`--action prepare` 只生成配置，`--action status` 查看状态。WinSW 输出日志已关闭（`<log mode="none" />`），应用日志由 `logback-spring.xml` 写入 `<app-dir>\logs\file-hub.log`。详细步骤见 `packaging/windows-service/README.md`，WinSW 命令与 XML 配置说明见 `packaging/windows-service/WinSW-guide.md`。

## 测试

默认运行 SQLite 端到端测试与限速单元测试：

```powershell
$env:JAVA_HOME = "D:\env\java\21"
mvn test
```

Redis 测试默认跳过，需要可连接的 Redis（默认用 `127.0.0.1:6380` 的 DB 15，测试 key 带随机前缀）：

```powershell
docker run -d --rm --name file-hub-test-redis -p 127.0.0.1:16379:6379 redis:latest
mvn test -Dfile-hub.test.redis=true -Dfile-hub.test.redis.port=16379
docker stop file-hub-test-redis
```

如 Redis 启用了密码认证，追加 `-Dfile-hub.test.redis.password=<密码>`；本机服务使用默认端口时可执行：

```powershell
mvn test -Dfile-hub.test.redis=true -Dfile-hub.test.redis.port=6379 -Dfile-hub.test.redis.password=kingshine12345
```

> 服务连接带密码的 Redis 时，通过环境变量 `SPRING_DATA_REDIS_PASSWORD` 传入密码（Spring Boot 标准配置），可选 `SPRING_DATA_REDIS_DATABASE` 指定数据库编号。

PostgreSQL 实机集成测试默认跳过（会清空并重建目标 schema，请勿指向生产 schema）：

```powershell
$env:JAVA_HOME = "D:\env\java\21"
mvn test -Dfile-hub.test.postgres=true `
  -Dfile-hub.test.postgres.url=jdbc:postgresql://127.0.0.1:5432/file_hub `
  -Dfile-hub.test.postgres.username=file_hub -Dfile-hub.test.postgres.password=filehub
```

> 生成的自增主键、`LOWER(username)` 唯一索引、`RETURNING id`、SQLite→PostgreSQL 全表迁移与序列重置由 `PostgresIntegrationTest`、`PostgresMigrationTest` 实机覆盖。

测试覆盖：三种存储下的注册/下载、HEAD、Range（首段/中段/末尾/开放区间/后缀/越界 416/非法 Range/多段/If-Range）、多共享目录、共享目录缺失策略（全局策略、单目录覆盖、非法策略与副作用顺序）、鉴权与路径越界校验、TTL 默认值/上限/过期 404、文件变化 410、过期记录物理清理、`ForwardedUrlApiTest` 验证单端口代理场景下按 `X-Forwarded-*` 生成外部短链、`SyncFileHubApiTest` 验证慢速下载超过异步超时配置时不会被截断、`AdminFileUploadApiTest` 验证目录浏览/创建/删除/越界拦截、递归删除与批量删除（非递归删非空目录 409、`recursive=true` 删除整棵目录、越界/内部目录/空路径 400、批量部分失败含 `CONFLICT`/`NOT_FOUND`、批量递归父子项与重复项、空 items/空 root/越界项 400）、管理下载 Range、分片断点上传（乱序、重复幂等、缺片 409、短分片 400）、覆盖写入冲突 409 与 `overwrite=true` 覆盖、取消会话、视频上传完成后自动抽帧并持久化封面；`AdminFileBrowseSearchTest` 验证分页、三种搜索范围、大小写不敏感、目录匹配、跨共享目录结果、排序升降序、隐藏目录排除和非法参数 400，以及文件类型分类/`fileType` 字段、按类型排序（升降序与别名）、类型筛选（含与关键字/范围/分页组合、跨共享目录）和非法 `fileType` 400；`NaturalSortBrowseTest` 验证名称自然排序 `c1,c2,c3,c12,c23,c33` 及降序；`NaturalOrderTest` 验证数字段/内嵌数字/大小写比较；`FolderThumbnailServiceTest` 验证文件夹封面开关、直接图片优先、自然名称顺序、递归开关、内部目录跳过与无图场景；`FolderThumbnailApiTest` 验证文件夹缩略图接口返回第一张图片、递归子目录、无图/仅内部目录返回 404 以及 `folderThumbnailsEnabled` 标记；`AdminMediaApiTest` 额外验证文件夹缩略图默认关闭返回 404；`AdminMediaApiTest` 验证安卓客户端依赖的 `/api/admin/files/content`（inline、HEAD、Range、ETag 缓存响应）与 `/api/admin/files/thumbnail`（图片 JPEG 缩略图、视频 H.264 抽帧封面持久化与复用、删除视频同步清理封面与元数据、参数校验、不支持的格式回退、损坏视频返回 400 并持久化失败状态），以及 `/api/admin/files/thumbnail/meta` 与 `/api/admin/files/thumbnail/refresh`（MISSING→READY 状态、指定 0 秒与 1 秒抽帧得到不同颜色帧并持久化 `frame_time_ms/custom_time`、恢复自动抽帧、非法时间/非视频/不存在文件校验、失败请求不破坏已有封面、损坏视频重抽记录 FAILED）；`VideoThumbnailMetadataStoreTest` 验证旧表结构自动迁移与抽帧时间/手动标记/抽帧方案持久化；`FfmpegFrameExtractorTest` 验证外部 ffmpeg 抽帧与异常输入（本机未安装 ffmpeg 时自动跳过）；`VideoThumbnailScanTest` 验证启动后台线程扫描多个共享目录预生成封面、记录失败视频、清理失效元数据与孤立封面文件；`DynamicRootStartupTest` 验证动态配置加载、缺失策略/损坏配置与启动行为，`DynamicRootDisabledTest` 验证关闭开关后的只读限制，`DynamicRootApiTest` 验证动态目录完整生命周期（静态只读、增删改落盘、旧链接与上传清理、业务文件保留、参数/冲突/失败回滚），以及三种存储下按目录删除映射；`AuthApiTest` 验证认证开关下的 401、登录/Cookie/Bearer、媒体端点 query token 限制、目录权限过滤、READ/WRITE/DELETE 越权 403（含递归删除与批量删除的权限校验：无权限 403、批量含无权限目录整体 403 且不删除任何项）、短链免登录、可信 API Key 登记、上传会话越权、权限即时生效、禁用后 Token 失效、最后一个管理员保护、重置/修改密码与用户管理校验，以及公钥绑定/列表/移除、重复与跨用户公钥冲突、未登录上传 401、非法公钥 400、挑战登录成功、错误签名 401、挑战重放 401、删除密钥后密钥会话失效而密码会话保留、管理员清除密钥及普通用户 403、禁用用户密钥登录 403（默认共 96 个测试，其中 12 个 Redis 测试跳过、84 个通过；启用 Redis 后 Redis 相关测试全部执行，本机未安装 ffmpeg 时 `FfmpegFrameExtractorTest` 自动跳过）。

前端管理页构建校验（Vue 3 + Vite）：

```powershell
cd frontend
npm install
npm run build
```

构建成功后会生成 `src/main/resources/static/admin/index.html` 与 `assets/`，随后执行 `mvn package` 即可打包进可执行 jar。

## 桌面客户端（Windows / Linux）

工程位于 `desktop-client/`（Kotlin + Compose Multiplatform Desktop + VLCJ，复用现有 `/api/admin/**` 接口，不修改后端与安卓端代码）。功能与安卓客户端对齐：虚拟根目录与共享目录浏览/搜索/排序（名称/文件类型/大小/修改时间）/文件类型筛选/列表与网格视图（含文件类型列）、文件操作（新建文件夹、删除文件/空目录、多选批量删除、强制递归删除文件夹）、分片断点上传（暂停/继续/取消/冲突覆盖/任务持久化）、Range 断点续传下载、图片查看器（缩放/拖动/循环切换/自动轮播）、VLC 视频播放（进度/倍速/音量/拖动快进/全屏/设为封面/上下一个循环）、动态共享目录管理、外观与背景、服务器历史等。

```powershell
cd desktop-client
$env:JAVA_HOME = "D:\env\java\21"
$env:FILE_HUB_VLC_HOME = "D:\env\vlc\vlc-3.0.21\vlc-3.0.21"  # 可选：指定 libVLC 所在目录；已安装 VLC 时可省略
.\gradlew.bat run        # 运行桌面客户端
.\gradlew.bat test       # 运行单元测试
```

- 运行环境：JDK 21+（JDK 17 也可运行）；播放视频需本机安装 VLC 3.x（提供 libVLC），未找到时视频页会提示安装/配置 `FILE_HUB_VLC_HOME` 或 `-Dfilehub.vlc.home`，其他功能不受影响；
- 认证适配：服务器开启认证时启动后先展示登录页，登录 Token 保存在本地设置中并自动附加到 API、图片与视频流请求；401 时清除 Token 回登录页；按目录权限禁用上传/新建文件夹/封面调整/删除操作，普通用户隐藏共享目录管理入口，顶栏提供退出登录；首次密码登录成功后自动为当前账号生成并绑定本机 ECDSA P-256 密钥，同一设备可静默保存多个账号的密钥；不展示密钥明细列表，「服务器设置」中提供「清理免密登录」按钮，可一次清除本机当前服务器全部免密密钥并移除当前账号在服务端的全部密钥；退出后登录页密码框下方提供「免密登录」勾选，勾选后若本机已有该用户密钥则直接免密登录，没有则用密码登录并在成功后自动记录密钥；不勾选始终使用密码登录；用户名框和密码框均支持按回车键登录。
- Linux 构建/运行：`cd desktop-client && ./gradlew run`；桌面端发布直接产出 app-image（`./gradlew createDistributable`，Windows 生成 `build/compose/binaries/main/app/FileHub Desktop/`），不制作 exe/msi/deb 安装包（Linux 可选 `./gradlew packageAppImage`）；
- 配置保存在用户配置目录（Windows `%APPDATA%\file-hub-client\`，Linux `~/.config/file-hub-client/`，可用环境变量 `FILE_HUB_CLIENT_HOME` 或 `-Dfilehub.config.dir` 覆盖）；
- 详细功能、快捷键、VLC 查找顺序与测试说明见 [desktop-client/README.md](desktop-client/README.md)。

## 程序图标与品牌资源

FileHub 已为 Web、桌面端与安卓端统一使用同一套定制图标（深蓝到靛蓝渐变底板 + 白色文件夹/枢纽节点标志）：

- `branding/file-hub-icon-source.png`：1536×1536 原始母版；`branding/file-hub-icon.png`：1024×1024 标准母版。
- 一键重新生成三端图标（需要 Pillow：`python -m pip install pillow`）：在项目根目录执行 `python branding/generate_icons.py`。脚本会生成：
  - Web：`frontend/public/favicon.ico`、`favicon-32x32.png`、`apple-touch-icon.png`、`icons/icon-192.png`、`icons/icon-512.png`、`site.webmanifest`，以及页面顶栏/登录页使用的 `frontend/src/assets/file-hub-icon.png`；修改后需在 `frontend/` 执行 `npm run build` 重新生成 `src/main/resources/static/admin`。
  - 桌面端：`desktop-client/icons/file-hub.ico`（Windows 图标）、`desktop-client/icons/file-hub.png`（Linux 图标）、`desktop-client/src/main/resources/icons/file-hub.png`（窗口/任务栏运行时图标）。
  - 安卓端：`mipmap-mdpi`~`mipmap-xxxhdpi` 传统圆角/圆形启动图标，`mipmap-anydpi-v26/ic_launcher.xml` 与 `ic_launcher_round.xml` 自适应图标，以及 `mipmap-xxxhdpi/ic_launcher_foreground.png` / `ic_launcher_background.png`（前景标志位于 66dp 安全区内）。

## Flutter 跨平台客户端

客户端另有独立的 Flutter 实现仓库：<https://github.com/zhang-fuxing/file-hub-flutter>（`git@github.com:zhang-fuxing/file-hub-flutter.git`）。

- 一套 Flutter 代码同时构建 **Android** 与 **Windows 桌面端**，Android 包名 `cn.com.zhangfuxing.file_hub_flutter`，Windows 应用名 `FileHub`；
- 与本仓库原生客户端共用同一套服务端接口：登录与免密密钥（`/api/auth/*`）、文件浏览/搜索/排序、缩略图与视频封面、分片上传下载、动态共享目录、回收站、收藏、分享、应用内更新（`/api/app-updates/android`）等；图片查看器/轮播默认使用 `/api/admin/files/preview` 大图预览变体（带磁盘缓存与相邻预加载，查看原图时再按需加载 `/api/admin/files/content`）；
- 功能清单、目录结构、Android 签名配置（`android/key.properties`，不入库）与 Windows 构建步骤（需 Visual Studio C++ 工作负载，内置本地修复版 `third_party/video_player_win`）见该仓库 README。

## Android 客户端

项目新增独立安卓客户端目录 `android-client/`，采用 Kotlin + Jetpack Compose + Material 3，最低支持 Android 10（API 29），targetSdk / compileSdk 35。

### 已实现功能

- 服务器连接配置：填写基础地址（支持单端口反向代理路径前缀，例如 `http://192.168.1.10:22222/file-hub`），支持测试连接与保存；自动记录最近保存或测试成功的服务器地址（去重、最近使用在前、最多 8 个），连接页可点击历史地址填入、点「连接」一键切换或删除记录；服务地址页面与浏览页统一设计语言：透明背景 + 半透明圆角卡片，轻量品牌头部、18dp 圆角地址卡片（标签 + 带链接图标与一键清空按钮的输入框，键盘 Done 直接保存并连接）、同一行「测试连接 / 保存并连接」双按钮（52dp 高）、结果以带图标的成功/失败提示条展示在卡片内；历史服务器每条为独立圆角行（当前连接项浅蓝底 + 勾选图标 + 「当前已连接」，整行点击填入、右侧「连接」按钮直接切换、关闭按钮删除），标题旁显示数量；允许内网 HTTP 明文访问；启动时的登录状态探测与“测试连接”使用独立的 5 秒超时（连接/读写/整次调用均限制 5 秒），连接的服务掉线或网络不可达时约 5 秒内展示连接错误与重试，不会长时间停在“正在检查登录状态…”；从错误页点击重试会重新走 5 秒探测
- 共享目录：以虚拟根目录 `/` 统一展示所有静态/动态共享目录（根目录下以文件夹形式列出，点击进入具体共享目录后才允许上传与新建文件夹）；固定面包屑从 `/` 开始；支持返回上级（共享目录根目录返回 `/`，在 `/` 再按返回才询问是否退出）与下拉刷新
- 文件浏览：分页加载、虚拟滚动（`LazyColumn` 列表 / `LazyVerticalGrid` 卡片）、列表与卡片视图切换（按钮位于排序/升序工具区，切换时保留首个可见条目位置，选择持久化到本地设置，默认列表视图）、搜索（在具体共享目录内可选当前目录/当前目录及子目录/全部共享目录；在 `/` 下固定搜索所有共享目录）、排序（名称/文件类型/大小/修改时间，升降序；名称使用自然排序如 `c1,c2,c3,c12`；按文件类型排序时目录在前，其后按图片/视频/音频/文档/压缩包/其他分组，同组按扩展名、名称排序）；搜索面板支持「类型」筛选（全部/文件夹/图片/视频/音频/文档/压缩包/其他）、文件大小预设（不限/小于 1 MB/1–10 MB/10–100 MB/100 MB–1 GB/大于 1 GB）与修改时间预设（不限/今天/近 7 天/近 30 天/近 1 年），可与范围、关键字自由组合（大小/时间只过滤文件，目录保留以便继续导航）；搜索面板下方展示最近搜索记录（保存关键字 + 范围 + 类型 + 大小/时间筛选，去重、最近在前、最多 10 条，可一键回填、单条删除或清空，持久化到本地设置）；列表与卡片均显示文件类型（如 `PNG 图片`、`文档`、`文件夹`，无扩展名显示分类名）；卡片视图自适应列宽约 132dp（手机约 2–3 列，平板/横屏更多列），目录使用文件夹渐变卡片（服务端启用 `file-hub.thumbnail.folder.enabled` 时显示文件夹缩略图，否则/失败时显示文件夹图标），图片/视频显示缩略图或封面（视频叠加播放角标），名称最多两行，右上角常驻更多操作菜单；列表项与卡片均加载缩略图/封面（图片缩略图与视频封面都走 `/api/admin/files/thumbnail`，服务端持久化到磁盘与 SQLite，加载中或无法抽取时显示占位图标）；`/` 下的共享目录条目隐藏下载、删除、封面与更多操作菜单；列表与卡片元信息单行显示「类型 · 大小 · 短日期（同年 `MM-dd`，跨年 `yyyy-MM-dd`）」
- 文件操作：新建文件夹、删除文件/空目录（需确认，文件夹可勾选「强制递归删除」删除全部内容）、多选批量删除（长按列表项/卡片直接进入多选并选中该项，也可从「更多」菜单选「多选批量删除」进入；多选模式下点击条目切换选中，顶栏变为主题色并显示「已选 N 项」+ 关闭 + 全选/取消全选，底部固定「删除所选（N）」按钮，选中条目为浅蓝底 + 主题色边框 + 勾选框；支持批量删除确认弹窗；所选含文件夹时可勾选强制递归删除；部分失败时仅保留失败项选中；返回键/切换目录/搜索/排序/刷新后无可删除条目自动退出多选）、下载到系统下载目录；视频条目更多菜单提供「调整视频封面」，弹窗展示当前封面与状态，可输入抽帧秒数重新抽帧或恢复自动抽帧，成功后通过版本参数刷新列表/卡片封面缩略图
- 上传：选择文件或文件夹（SAF）、按服务端分片大小分片断点上传、暂停/继续/取消/重试、409 冲突提供“覆盖并重试”、任务持久化到本地，未完成任务重启后可继续；上传完成自动刷新目录
- 动态共享目录管理：查看静态/动态目录与缺失策略、动态开关状态与配置文件路径；动态开启时支持新增、编辑、删除，删除/修改后提示失效链接数、清理上传任务数，静态目录只读
- 图片查看器：HorizontalPager 无限循环左右滑动切换上一张/下一张（首尾无缝衔接）、双指缩放、双击放大/还原、拖动平移、预组合相邻页面实现相邻图片预加载；目录缩略图走 `/api/admin/files/thumbnail`，大图走 `/api/admin/files/content`，查看器内 `ImageRequest` 显式设置 `Size.ORIGINAL` 按原图尺寸解码；关闭后保留进入前的目录、搜索状态与滚动位置，不再跳回首页
- 图片自动播放：可开关幻灯片轮播，间隔可选 2/3/5/10 秒，用户手动滑动时自动暂停；翻页动画独立于计时协程执行，避免切换过半时被取消导致画面卡在半页，末张之后无缝回到第一张
- 视频播放：Media3 ExoPlayer 直接通过服务端 `/api/admin/files/content` 的 Range 接口流式播放 MP4/WebM/MKV 等 Android 支持的格式；支持拖动进度条、播放/暂停、前进/后退 10 秒、音量滑块与静音、倍速（0.5x–2x）、全屏横屏切换、缓冲/错误重试；左右滑动屏幕快进/快退（右滑快进、左滑快退，按滑动距离相对屏幕宽度映射进度，拖动时显示快进/快退秒数与目标时间，松手即跳转）；控制栏提供上一个/下一个视频按钮，播放列表为当前目录中已加载的视频（按列表顺序），在最后一个点下一个会循环到第一个、在第一个点上一个会循环到最后一个，仅有一个视频时重新从头播放；顶部标题显示当前视频在列表中的序号；顶部控制栏提供「设为封面」按钮，把当前播放进度（秒）提交给封面重抽接口并立即刷新缩略图缓存版本；自动记忆播放进度（退出播放器或每 5 秒保存，按根目录 + 路径保存最近 60 个视频），再次打开同一视频时从上次位置续播并提示「已从 xx:xx 继续播放」，观看位置不足 3 秒、距结尾不足 5 秒或已播完则从头播放；关闭后保留进入前的目录、搜索状态与滚动位置
- 传输任务面板：集中查看上传/下载进度、状态与操作按钮；支持多选文件上传、清空已结束任务；传输完成不再弹出 Snackbar 提示，失败/冲突/下载失败任务在传输按钮上显示红色感叹号角标，打开面板时异常任务优先置顶展示；支持“自动清理已完成任务”开关（持久化保存，开启后完成的上传/下载任务直接静默移除，仅保留异常与进行中的任务）；大文件上传/下载期间自动启动前台保活服务（类型 `dataSync`，常驻进度通知 + CPU 唤醒锁，通知栏显示进行中任务数与总进度，点击回到应用；Android 13+ 首次传输时请求通知权限），切到后台或锁屏时不易被系统回收，无进行中任务自动停止并释放唤醒锁
- 界面与交互：顶栏只保留 传输（异常/进行中角标）、搜索、更多（⋮）三个入口，标题固定单行；多选批量删除、外观与背景、管理共享目录、服务器设置、退出登录收进「更多」菜单；新建文件夹/上传文件/上传文件夹收进右下角 FAB（点击展开带文字标签的三个小按钮，虚拟根目录、无写权限或多选模式隐藏）；顶部单条工具条：面包屑（`根目录 › 共享目录 › 子目录`，可点击跳转，路径变化自动滚到最右侧保证当前目录可见）、排序字段下拉（当前项带对勾）、升降序、列表/卡片切换；折叠搜索面板（搜索入口在顶栏，默认不占空间）、列表下拉刷新；长按列表项或卡片进入多选（带振动反馈），多选时顶栏变主题色显示「已选 N 项」、左侧关闭、右侧全选/取消全选，工具条/搜索面板/FAB 隐藏，底部固定「删除所选（N）」操作栏；系统返回键在多选模式下先退出多选，其次关闭搜索/返回上一级目录，在共享目录根目录返回 `/`，位于 `/` 才弹出退出确认；图片/视频查看页作为全屏覆盖层显示，底层浏览界面保持组合，关闭媒体后保留目录、搜索与滚动位置；主界面透明 Scaffold + 半透明圆角卡片
- 认证与权限：服务器开启认证时展示登录页，Token 持久化保存并自动附加到接口、缩略图与大图请求（ExoPlayer 视频流同样携带 Bearer）；401 自动清除登录态并回到登录页；按共享目录权限禁用上传/新建/封面调整/删除，普通用户隐藏共享目录管理入口，顶栏提供退出登录；切换服务器会清除旧 Token；首次密码登录成功后（「在此设备记住我」默认勾选时）自动在 Android Keystore 中为当前账号生成不可导出的 ECDSA P-256 密钥并上传公钥绑定，同一设备可静默保存多个账号的密钥；设置页提供「清理免密登录」按钮，可一次清除本机当前服务器全部免密密钥并移除当前账号在服务端的全部密钥；退出后登录页在本机有免密账号时默认展示「免密登录」账号列表（最近使用优先、显示上次使用日期，点账号直接免密进入，行内可移除本机记录，底部「使用其他账号登录」），无免密账号时直接展示用户名+密码表单；密码表单输入已保存免密的用户名时行内提示「直接进入」，未命中时「在此设备记住我」默认勾选（清理或移除过的账号默认不勾），取消勾选登录后不会开启免密；软键盘支持 Next 跳到密码框、Done 直接登录；免密失效（401）时移除该账号本机记录并提示用密码登录一次重新开启。
- 外观与背景：顶栏调色板入口进入“外观与背景”，支持默认渐变背景、纯色背景（预设色板 + 色相/饱和度/亮度滑杆）、本地图片背景（系统文件选择器选择/更换/移除，并支持 0%–100% 透明度滑块）；设置持久化保存并实时生效

### 构建与安装

Android 客户端所需 JDK 17 / Android SDK 35 / Gradle Wrapper 环境要求、命令行构建与测试命令、APK 输出路径及真机安装步骤见上文 [构建与运行](#构建与运行) 中的“Android 客户端”小节。

- 发布 APK 输出：`android-client/app/build/outputs/apk/release/file-hub-client-v1.34.0-release.apk`（版本号由 `app/build.gradle.kts` 的 `appVersionName` / `appVersionCode` 控制，文件名自动带版本；使用固定的 release 签名密钥，`keystore.properties` 与 `keystore/file-hub-release.jks` 已纳入 Git，构建前无需额外配置）。
- 运行单元测试与静态检查：`cd android-client` 后执行 `.\gradlew.bat :app:testDebugUnitTest :app:lintDebug`（Linux/macOS 使用 `./gradlew`）。
- 当前验证环境无 Android 模拟器/真机，已完成 Gradle 构建、单元测试、Android Lint 以及后端接口契约联调；安装到真机后可直接在首次启动页填写服务地址使用。正式环境建议在服务端前加 HTTPS 反向代理，客户端默认允许 HTTP 仅用于内网联调。
