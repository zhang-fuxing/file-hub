# FileHub 接手开发指南（AGENTS.md）

> 面向后续接手本仓库的 AI / 开发者。**请先读完本文，再按“按任务找文件”只读相关文件，不要先全仓库扫描。**
>
> 本文以 2026-12-28 的代码状态为准：后端 `0.1.2`（Spring Boot `4.2.1` / Java 21），Android 客户端 `1.34.0`（versionCode `38`），桌面客户端 `1.4.0`。

---

## 0. 先记住这 12 条硬约束

1. **后端是 Spring MVC，不是 WebFlux**；下载使用 **同步写出 + JDK 21 虚拟线程**。不要把下载改回 `StreamingResponseBody`、异步 Servlet、WebFlux，也不要试图用 `spring.mvc.async.request-timeout` 控制下载总时长——目标就是支持几百 GB、低带宽、长时间不断开。
2. **短链 code 是随机 Base62 字符串，不是 MD5 大进制转换**。`md5` 只是可选的上游元数据：只校验 32 位十六进制格式，保存后用于 ETag，服务端不会重新计算文件 MD5；不传也能登记。
3. **元数据统一走 `MetadataDatabase`（`file-hub.database.type=sqlite|postgresql`），下载映射支持 default（元数据库）/ Redis（`file-hub.store.type`，旧值 sqlite/h2 兼容等价 default）**。SQLite（默认）与 PostgreSQL 可选，DDL 集中在 `db/SchemaMigrator`，方言差异集中在 `db/DatabaseType`；新增表/字段必须同时兼容两种数据库并递增迁移版本。文件名/路径等大文件数据不存数据库。
4. **上传是原始请求体分片 PUT，不走 multipart**（`spring.servlet.multipart.enabled=false`）。不要改成 multipart，也不要把大文件整体读进内存。
5. **共享目录静态配置只读，动态目录可选开启**。`application.yml` 中的 `file-hub.roots` 运行期不可改；只有开启 `file-hub.dynamic-roots.enabled=true` 后，管理页/接口才能增删改动态目录，配置写入 `./config/dynamic-roots.yml`（可配）。
6. **动态目录修改或删除时：旧下载链接立即删除、旧目录未完成上传临时文件清理、封面元数据清理；但如果旧目录和旧目录里的业务文件保留，不要删除业务文件**。
7. **所有共享目录访问必须经过 `RootPathRegistry` 的边界校验**：禁止绝对路径、`..` 越界、符号链接/junction 逃逸，禁止访问 `根目录/.file-hub` 内部目录。
8. **单端口反向代理是正式部署形态**：保留 `X-Forwarded-*` / `X-Forwarded-Prefix` 支持、`file-hub.base-url` 和相对静态资源路径。不要写死 `localhost:22222`、`/admin` 根路径或忽略代理前缀。
9. **认证由 `file-hub.auth.enabled` 开关控制，默认 `false`**：关闭时不注册 `AuthFilter`，行为必须与旧版开放模式完全一致；开启后管理页面与 `/api/admin/**` 需要登录（Web 用 Cookie，Android/Desktop 用 `Authorization: Bearer`），`/d/{code}` 短链始终免登录，`POST /api/download-links` 仍支持有效 `X-API-Key` 可信上游。权限按「用户 × 共享目录」绑定 `READ/WRITE/DELETE`，新增接口必须显式接入 `PermissionService` 校验，不能绕过。认证数据保存在统一元数据库的 `auth_user`、`auth_root_permission`、`auth_session`、`auth_user_key` 表（旧 `./data/auth.db` 首次启动自动导入，原文件保留备份）。**类 SSH 公钥登录**在同一认证体系内实现：公钥由已登录会话上传绑定，采用 `EC-P256-SHA256`（ECDSA P-256 + SHA-256），挑战 120 秒有效、一次性、每用户名最多 5 个待验证；签名原文固定 `file-hub-key-login-v1\n<challengeId>\n<challenge>`；移除密钥会立即失效通过它登录的 KEY 会话（密码会话不受影响）；管理员可清除指定用户全部密钥；密码登录始终保留兜底。
10. **图片缩略图与视频封面统一持久化到磁盘 + 独立 SQLite（不并入统一元数据库），不放内存**：图片用 `images/` + `image-metadata.db`，视频用 `covers/` + `metadata.db`；启动时各自后台线程预扫描所有共享目录并清理失效元数据，上传完成后自动生成/抽帧，解压压缩包后在后台预生成解压目录内的图片缩略图（`ImageThumbnailService.prefetchDirectory`），删除文件/动态根目录时同步清理元数据与磁盘文件。
11. **大目录体验不能退化**：分页 + 虚拟滚动 + 搜索范围（当前目录/子树/全部共享目录）+ 排序 + 列表/卡片视图，Web 和 Android 都要保留；不要一次渲染全部条目。
12. **改完必须验证并更新交付物**：后端测试、前端构建（如改前端）、Android 单测/Lint/APK；APK 文件名必须带版本号，并复制到 `data/files/`；Git 提交保持工作区干净（运行时数据不提交）。

---

## 1. 项目速览

FileHub（原名 `download-service`，已重命名并迁移）不是一个单纯的“短链下载器”，当前包含四块：

| 模块 | 位置 | 作用 |
|---|---|---|
| 后端服务 | `src/` | 短链登记与下载（Range/断点续传）、文件浏览/搜索/排序、分片断点上传、动态共享目录、图片/视频缩略图、代理支持、日志 |
| Web 管理页 | `frontend/` → `src/main/resources/static/admin/` | Vue 3 + Vite 单页管理界面，构建产物提交进仓库并打进 JAR |
| Android 客户端 | `android-client/` | Kotlin + Jetpack Compose 原生客户端，支持浏览、上传下载、图片/视频查看播放、动态目录管理、外观背景 |
| Flutter 客户端（独立仓库） | 不在本仓库内：<https://github.com/zhang-fuxing/file-hub-flutter> | Flutter 跨平台客户端，一套代码构建 Android + Windows 桌面端，共用本服务端接口；改服务端接口时需同步检查该仓库的 `lib/data/api.dart` 与 `lib/data/models.dart` |
| 打包/部署 | `packaging/` | jpackage（Windows/Linux/macOS）与 Windows 服务 WinSW |

当前包名/标识：

- Maven `groupId`：`cn.com.zhangfuxing`，`artifactId`：`file-hub`，版本 `0.1.2`（唯一来源是 `pom.xml` 的 `<version>`；构建生成 `META-INF/build-info.properties`，公开接口 `GET /api/server-info` 返回 `name/version/buildTime/gitCommit`，三端登录页/主页面底部/客户端状态栏/设置区域展示，客户端按服务器地址缓存版本）
- 后端根包：`cn.com.zhangfuxing.filehub`
- Android `namespace` / `applicationId`：`cn.com.zhangfuxing.filehub.client`
- 运行数据目录（默认，均相对进程工作目录）：`./metadata/file-hub-meta.db`（统一元数据库，`store.type=sqlite` 且未显式配置 `database.sqlite.path` 时沿用 `store.sqlite.path` 如 `./metadata/ds-link.db`）、旧 `./metadata/auth.db` 与 `./metadata/favorites.json`（仅首次导入源）、`./metadata/thumbnails/`（`images/` + `image-metadata.db`、`previews/` + `preview-metadata.db`、`covers/` + `metadata.db`）、`./config/dynamic-roots.yml`、`./logs/file-hub.log`、共享目录内 `./.file-hub/`

> `packaging/` 中的 vendor `kingshine` 和 macOS bundle id `com.kingshine.file-hub` 不属于 `cn.com.kingshine` 前缀，目前未改。`README.md` 里“从 download-service 重命名”和“包名重构说明”保留旧名称是迁移说明，不是漏改。

功能现状（避免误以为 Web 已具备 Android 的交互）：

| 功能 | 后端 | Web 管理页 | Android |
|---|---|---|---|
| 登记短链 + Range 下载 | ✅ | 文件直接下载 | ✅ 下载到系统下载目录 |
| 认证与目录权限（开关控制） | ✅ | ✅ 登录页、用户与权限管理、按权限禁用操作、登录密钥管理 | ✅ 登录页、Token/401、媒体鉴权、按权限禁用操作、Keystore 密钥登录 |
| 共享目录浏览/新建目录/删除 | ✅ | ✅ | ✅ |
| 多选批量删除与强制递归删除文件夹 | ✅ | ✅ 多选模式 + 批量删除弹窗 | ✅ 长按列表项/卡片或「更多」菜单进入多选（主题色顶栏 + 底部删除栏）+ 批量删除弹窗 + 全选（桌面端同样支持多选批量删除） |
| 文件类型列、按类型排序/筛选 | ✅ | ✅ 类型列 + 排序字段“文件类型” + 类型筛选下拉 | ✅ 列表/卡片显示类型 + 排序“文件类型” + 搜索面板类型筛选（桌面端同样支持） |
| 虚拟根目录 `/` 统一挂载共享目录 | —（由 Web/Android 用 `GET /api/admin/roots` 组合，无额外后端接口） | ✅ 根目录下列出全部共享目录；根目录不可上传/新建；面包屑从 `/` 开始 | ✅ 根目录下列出全部共享目录；根目录不可上传/新建；返回键逐级回到 `/` |
| 分页、虚拟滚动、搜索三范围、排序 | ✅ | ✅（列表/卡片） | ✅（LazyColumn/LazyVerticalGrid） |
| 图片/视频缩略图 | ✅ | ✅ | ✅ |
| 分片断点上传、队列 | ✅ | ✅ 多选文件/文件夹上传、队列面板 | ✅ SAF 多选文件/文件夹、暂停/继续/取消/重试、任务持久化 |
| 动态共享目录管理 | ✅ | ✅ | ✅ |
| 自定义背景（纯色/本地图片+透明度）、外观 | — | ❌ 目前没有 | ✅ 有 |
| 顶栏刷新按钮 | — | 仍有刷新按钮 | 已去掉，改为列表下拉刷新 |
| 传输完成静默、异常角标/置顶、自动清理已完成开关 | — | 队列与任务管理已有，交互与 Android 不完全一致 | ✅ |
| 图片/视频手势（单击显隐控制、双击播放暂停、自动播放、系统返回） | — | 浏览器默认行为 | ✅ 已定制 |
| 重命名 / 移动到 / 复制到 | ✅ | ✅ 行操作与多选栏 | ✅ 更多菜单/多选栏，带目录选择弹窗（桌面端与安卓端） |
| 多选批量打包下载（ZIP） | ✅ 流式打包 | ✅ | ✅ 保存到系统下载目录 / 本机下载目录 |
| 解压压缩包（zip/tar/tgz/rar/7z，支持密码与安全限制） | ✅ 解压按钮 + 密码弹窗 | ✅ 更多菜单 → 解压到同名文件夹 | ✅ 更多菜单 → 解压到同名文件夹 |
| 回收站（移入/还原/永久删除/清空/过期清理） | ✅ `.file-hub/trash` | ✅ 回收站弹窗 | ✅ 更多菜单 → 回收站（安卓端底部操作栏/弹窗、桌面端工具中心） |
| 收藏（服务端按登录用户隔离） | ✅ | ✅ 侧栏收藏 | ✅ 更多菜单收藏 + 我的收藏列表 |
| 分享链接管理（创建/复制/撤销/列表/可选提取密码） | ✅ 密码分享解锁接口与解锁页 | ✅ 分享弹窗输入密码与「密码保护」标记 | ✅ 分享面板输入密码与「密码保护」标记 |
| 客户端检查更新（版本对比 + 下载安装） | ✅ `metadata/updates` | ✅ 更新管理 | ✅ 启动检查 + 更多菜单检查更新（桌面端工具中心） |
| 音频播放 / 文本预览 / PDF 等外部打开 | — | — | ✅ 安卓端内置音频播放器、文本预览、外部文档交给系统应用；桌面端文本预览 + 系统默认应用打开 |
| 审计日志（登录/文件/回收站/分享/用户权限/更新发布） | ✅ `audit_log` 表 + `GET/DELETE /api/admin/audit` | ✅ 系统设置 → 审计日志弹窗（筛选、分页、清空） | —（管理功能仅 Web） |
| 元数据库自动/手动备份（定时任务、保留份数、gzip 快照） | ✅ `BackupService`/`BackupJob` + `GET/POST/DELETE /api/admin/backups` | ✅ 系统设置 → 数据备份弹窗（立即备份/列表/删除） | —（管理功能仅 Web） |
| 子目录级权限（最长前缀覆盖、浏览过滤、整体操作保护） | ✅ `auth_path_permission` + `PermissionService.requirePath/requirePathTree` | ✅ 用户权限编辑支持子目录规则 | 按根级权限提示，越权由服务端 403 |
| 存储面板（容量/类型分布/回收站占用/最大文件） | ✅ `GET /api/admin/storage/overview` | ✅ 系统设置 → 存储概览弹窗（重新统计） | —（管理功能仅 Web） |

---

## 2. 技术栈与版本

### 后端

- JDK **21**（必须；`pom.xml` `<java.version>21</java.version>`，虚拟线程 + jpackage）
- Spring Boot **4.2.1**（`spring-boot-starter-webmvc`、`spring-boot-starter-data-redis`、`spring-boot-starter-jdbc`）
- 内嵌 Tomcat，未使用 WebFlux
- SQLite JDBC `3.53.4.0`、PostgreSQL JDBC `42.6.0`（runtime）；H2 支持已移除
- jcodec `0.2.5` / jcodec-javase（视频抽帧，主要支持 H.264 编码的 MP4/MOV/MKV 等）
- Logback（`logback-spring.xml`，`logging.file.path` 默认 `./logs`）
- 构建：Maven 3.9+（项目自带 `mvnw` / `mvnw.cmd`）

### Web 管理页

- Vue `^3.5.13`、Vite `^6.0.7`、`@vitejs/plugin-vue`
- 纯 JavaScript（非 TypeScript），没有 Pinia/Vue Router；页面状态集中在 `frontend/src/App.vue`，上传队列在 `uploadStore.js`
- Vite `base: './'`，`outDir: ../src/main/resources/static/admin`，开发代理 `/api`、`/d` → `http://127.0.0.1:22222`
- 样式集中在 `frontend/src/styles.css`（单文件较大，修改前先 Grep 选择器）；`frontend/src/theme.css` 为在 styles.css 之后加载的视觉升级主题层（只覆盖颜色/圆角/阴影/字体等视觉，不改虚拟列表等布局几何）；入口 `main.js` 依次引入两者；改完需 `npm run build` 提交 `static/admin` 产物

### Android 客户端

- Kotlin，Jetpack Compose + Material 3（Compose BOM `2024.12.01`）
- `compileSdk = 35`、`targetSdk = 35`、`minSdk = 29`、Java/Kotlin target 17
- Gradle Wrapper 8.9（AGP 8.7.3）
- Media3 ExoPlayer `1.5.1`、Coil Compose `2.7.0`
- Retrofit `2.11.0` + Gson converter、OkHttp `4.12.0`、kotlinx-coroutines-android `1.9.0`
- 包名 `cn.com.zhangfuxing.filehub.client`，APK 输出文件名由 `appVersionName` 自动生成

### 打包/部署

- jpackage 脚本：`packaging/package-windows.ps1`、`package-linux.sh`、`package-macos.sh`
- 统一显式参数：`--java-home`、`--jar`、`--type`、`--skip-build` 等；**不要改回从 `JAVA_HOME` / `APP_JAR` 等环境变量隐式推断**，传入 `--jar` 后自动跳过 Maven
- Windows 服务：`packaging/windows-service/`，WinSW 可执行文件与说明在仓库内，服务 ID `file-hub`、显示名 `FileHub`；已关闭 WinSW 自身 stdout/stderr 输出日志，统一由 logback 写文件

---

## 3. 环境要求与本机参考路径

| 用途 | 要求 | 本机（当前开发机）参考 |
|---|---|---|
| 后端构建/运行 | JDK 21+、Maven 3.9+ | `D:\env\java\21`、`D:\env\maven\3.9.9\bin\mvn.cmd` |
| 前端构建（可选） | Node.js 20 LTS+、npm 9+ | 系统 PATH 中 `node` / `npm` |
| Android 构建 | JDK 17+（已用 JDK 17 和 JDK 21 验证，可与后端统一使用 JDK 21）、Android SDK `platform-tools`、`platforms;android-35`、`build-tools;35.0.0` | `D:\env\java\17` 或 `D:\env\java\21`、`D:\env\android-sdk` |
| Redis（可选） | 默认 `store.type=redis` 时需要 | `D:\app\Redis-8.10.1`，本机 `127.0.0.1:6379`（密码以本机实际配置/README 测试命令为准） |
| jpackage | JDK 21+；Windows 生成 exe/msi 需 WiX Toolset 在 PATH | 同 JDK 21 |
| Android 真机 | Android 10（API 29）及以上，USB 调试 | `adb` 位于 SDK `platform-tools` |

注意：

- 后端和 Android 可以使用两套 JDK，也可以都用 JDK 21（Android 工程已实测 JDK 21 可完成单测、Lint、assembleDebug；`compileOptions` / `kotlinOptions` 仍保持字节码目标 Java 17）。命令行里显式指定 `JAVA_HOME`，不要互相污染。
- **Windows 上重命名/删除 Android 工程目录前先执行 `adb kill-server`**：adb server 是常驻进程，会继承启动时工作目录并锁住旧目录；杀掉 IDEA/Gradle 不会释放该句柄。
- `android-client/local.properties` 是机器相关文件，不提交；可用 `ANDROID_HOME` 环境变量代替。

---

## 4. 快速命令（Windows PowerShell 示例）

> 版本管理约定：服务端只改 `pom.xml` 的 `<version>`（当前 `0.1.2`），jpackage 默认跟随该版本；桌面端改 `desktop-client/build.gradle.kts` 的 `version`/`appVersionName`（当前 `1.4.0`）；Android 同时递增 `android-client/app/build.gradle.kts` 的 `appVersionName`/`appVersionCode`（当前 `1.34.0`/`38`）。升级部署与 `GET /api/server-info` 说明见 `README.md`「版本管理与升级部署」。

### 后端测试 / 打包

```powershell
cd D:\workspace\kingshine\file-hub
$env:JAVA_HOME = "D:\env\java\21"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"

mvn clean test                 # 默认 128 个测试；PostgreSQL/Redis 实机测试 13 个跳过，其余通过（测试默认关闭认证，认证专项显式开启）
mvn clean package              # 产出 target/file-hub-0.1.2.jar，并执行默认测试
mvn package -DskipTests        # 仅重新打包（已确认测试通过后可用）
```

启用 Redis 跑全量测试（测试默认连 `127.0.0.1:6380` DB 15，测试 key 带随机前缀）：

```powershell
mvn test -Dfile-hub.test.redis=true -Dfile-hub.test.redis.port=6379 -Dfile-hub.test.redis.password=<本机Redis密码>
```

> 当前默认：`77 tests`；启用 Redis 后应为 `77 tests / 0 failures / 0 errors / 0 skipped`。如果本机 Redis 密码未知，先查 `README.md` 的测试章节或用户环境，不要改测试代码绕过。

### 前端构建

```powershell
cd frontend
npm install
npm run dev      # 本地开发 http://localhost:5173，/api 与 /d 代理到 127.0.0.1:22222
npm run build    # 输出到 ../src/main/resources/static/admin（提交的静态资源会更新）
cd ..
mvn package -DskipTests
```

**不要手改 `src/main/resources/static/admin/` 里构建产物**；改源码后重新 `npm run build`，并把生成的文件一起提交。

### Android 构建与交付

```powershell
cd android-client
$env:JAVA_HOME = "D:\env\java\17"   # 已用 JDK 21 验证通过，也可直接使用 JDK 21
$env:ANDROID_HOME = "D:\env\android-sdk"
$env:Path = "$env:JAVA_HOME\bin;$env:Path"

.\gradlew.bat --console=plain clean :app:testDebugUnitTest :app:lintDebug :app:assembleDebug

# 核对包名/版本
& 'D:\env\android-sdk\build-tools\35.0.0\aapt.exe' dump badging `
  'app\build\outputs\apk\debug\file-hub-client-v1.9.0-debug.apk' |
  Select-String '^(package:|application-label:|launchable-activity:)'

# 分发副本（不提交 Git）
Copy-Item 'app\build\outputs\apk\debug\file-hub-client-v1.9.0-debug.apk' `
  '..\data\files\file-hub-client-v1.9.0-debug.apk' -Force
```

发版前先在 `android-client/app/build.gradle.kts` 同时增加 `appVersionName` 和 `appVersionCode`；不要复用旧版本文件名覆盖旧包。

### 服务端安装包（按需）

```powershell
# 先构建好 jar，再执行 jpackage 打包脚本（不传 --app-version 时自动读取 pom.xml 版本）
.\packaging\package-windows.ps1 --java-home "D:\env\java\21" --jar ".\target\file-hub-0.1.2.jar" --type exe
```

更多参数/平台见 `packaging/README.md`、`packaging/windows-service/README.md`、`WinSW-guide.md`。

---

## 5. 按任务找文件（避免全项目扫描）

| 要改什么 | 后端 | 前端 / Android | 测试 |
|---|---|---|---|
| 短链登记、TTL、code、MD5、URL 生成 | `service/DownloadLinkService.java`、`web/LinkAdminController.java`、`web/RegisterLinkRequest.java`、`web/RegisterLinkResponse.java`、`domain/DownloadLink.java` | Android `data/Models.kt`、`ui/AppViewModel.kt`、`ui/components/TransferDialog.kt` | `AbstractFileHubApiTest`、`ForwardedUrlApiTest`、`SyncFileHubApiTest` |
| 下载、HEAD、Range、If-Range、限速 | `web/DownloadController.java`、`service/DownloadStreamer.java`、`domain/DownloadTarget.java` | `service/DownloadStreamer` 与 Web/Android 下载逻辑（Android `FileHubApi.kt`、`ui/AppViewModel.kt`） | `AbstractFileHubApiTest`、`SyncFileHubApiTest`、`DownloadStreamerTest` |
| 存储切换/default/Redis | `store/DownloadLinkStore.java`、`JdbcDownloadLinkStore.java`、`RedisDownloadLinkStore.java`、`config/StoreConfiguration.java` | — | `SqliteFileHubApiTest`、`RedisFileHubApiTest` |
| 统一元数据库（SQLite/PostgreSQL）与迁移 | `db/DatabaseType.java`、`MetadataDatabase.java`、`DatabaseConfiguration.java`、`SchemaMigrator.java`、`LegacyDataImporter.java`、`MetadataMigrator.java`、`MetadataMigrationRunner.java`、`TrashRepository.java` | — | `DatabaseBasicsTest`、`LegacyAuthImportTest`、`LegacyDownloadLinkImportTest`、`LegacyFavoritesImportTest`、`LegacyTrashImportApiTest`、`MetadataMigratorTest` |
| 审计日志与存储面板 | `service/AuditService.java`、`service/AuditLogCleanupJob.java`、`service/StorageStatsService.java`、`web/AuditController.java`、`web/StorageController.java` | — | `AuditLogApiTest`、`StorageOverviewApiTest`、`AuthApiTest` |
| 分片上传、断点、清理 | `service/UploadService.java`、`web/AdminUploadController.java`、`service/UploadCleanupJob.java` | Web `src/uploadStore.js`、`src/api.js`、`src/App.vue`；Android `data/UploadTaskStore.kt`、`data/FileHubApi.kt`、`ui/AppViewModel.kt` | `AdminFileUploadApiTest` |
| 文件浏览、搜索、排序、新建/删除 | `service/FileBrowserService.java`、`web/AdminFileController.java`、`service/UploadService`（删除级联） | Web `src/App.vue`；Android `ui/screens/BrowserScreen.kt`、`ui/AppViewModel.kt` | `AdminFileBrowseSearchTest`、`AdminFileUploadApiTest` |
| 共享目录静态配置、缺失策略 | `config/RootPathRegistry.java`、`config/FileHubProperties.java`、`config/StartupConfigValidator.java` | Web 虚拟根目录 `/` 与共享目录管理；Android `ui/screens/ServerConfigScreen.kt`、`RootsManageScreen.kt` | `RootMissingPolicyTest`、`DynamicRootStartupTest` |
| 动态共享目录增删改 | `config/RootPathRegistry.java`、`config/DynamicRootFileStore.java`、`config/DynamicRootSpec.java`、`service/RootManagementService.java`、`web/AdminRootController.java` | Web `App.vue` 根目录管理区域；Android `ui/screens/RootsManageScreen.kt`、`ui/AppViewModel.kt` | `DynamicRootApiTest`、`DynamicRootDisabledTest`、`DynamicRootStartupTest` |
| 缩略图/视频封面 | `service/ImageThumbnailService.java`、`service/ImageThumbnailStartupScanner.java`、`store/ImageThumbnailMetadataStore.java`、`service/VideoThumbnailService.java`、`service/VideoThumbnailStartupScanner.java`、`store/VideoThumbnailMetadataStore.java`、`service/FolderThumbnailService.java`、`web/AdminFileController.java`、`web/RefreshThumbnailRequest.java`、`web/ThumbnailInfoResponse.java` | Web `src/components/FileThumbnail.vue`、`App.vue`；Android `BrowserScreen.kt`、`ImageViewerScreen.kt`、`VideoPlayerScreen.kt`、`AppViewModel.kt`、`data/FileHubApi.kt` | `AdminMediaApiTest`、`ImageThumbnailAsyncTest`、`ImageThumbnailScanTest`、`VideoThumbnailMetadataStoreTest`、`VideoThumbnailScanTest`、`FolderThumbnailApiTest` |
| 服务端版本/关于信息 | `web/ServerInfoController.java`、`auth/AuthFilter.java`、`pom.xml`（build-info） | Web `frontend/src/api.js`、`App.vue`；Android `Models.kt`、`FileHubApi.kt`、`SettingsStore.kt`、`AppViewModel.kt`、`LoginScreen.kt`、`ServerConfigScreen.kt`、`MainActivity.kt`；桌面 `Models.kt`、`FileHubApi.kt`、`SettingsStore.kt`、`AppState.kt`、`LoginScreen.kt`、`ServerConfigScreen.kt`、`Main.kt` | `AuthApiTest`、`ServerInfoApiTest` |
| 鉴权、统一错误码 | `web/LinkAdminController.java`、`web/GlobalExceptionHandler.java`、`exception/*` | — | 各 API 测试 |
| 单端口代理/短链前缀 | `application.yml`、`LinkAdminController.java`、`README.md`「单端口反向代理部署」 | Android 服务器地址配置支持带前缀 baseUrl | `ForwardedUrlApiTest` |
| 日志/WinSW/jpackage | `logback-spring.xml`、`application.yml` 的 `logging.file.path`、`packaging/` | — | 手工冒烟 |
| Android 媒体查看器 | — | `MainActivity.kt`（覆盖层保留浏览组合）、`ui/screens/VideoPlayerScreen.kt`、`ImageViewerScreen.kt`、`theme/AppBackground.kt`、`data/AppearanceSettings.kt`、`data/SettingsStore.kt` | `:app:testDebugUnitTest`、真机验证 |
| Android 传输保活 | — | `TransferKeepAliveService.kt`（前台服务 dataSync + 进度通知 + 唤醒锁）、`util/TransferKeepAlive.kt`、`ui/AppViewModel.kt`（任务变更时 `syncTransferKeepAlive`）、`MainActivity.kt`（请求通知权限）、`AndroidManifest.xml` | `:app:testDebugUnitTest`（`TransferKeepAliveTest`） |

几个“大文件”，改之前先用 Grep 定位函数/模板区块，不要整文件硬读：

- `frontend/src/App.vue`（核心页面、虚拟滚动、上传队列、根目录管理、搜索/排序）
- `frontend/src/styles.css`
- `frontend/src/theme.css`
- `android-client/app/src/main/java/cn/com/zhangfuxing/filehub/client/ui/AppViewModel.kt`
- `android-client/app/src/main/java/cn/com/zhangfuxing/filehub/client/ui/screens/BrowserScreen.kt`
- `android-client/app/src/main/java/cn/com/zhangfuxing/filehub/client/ui/screens/VideoPlayerScreen.kt`
- `README.md`（用户文档 51KB，按标题跳读）

---

## 6. 核心设计与业务不变量

### 6.1 下载与短链

- 登记接口：`POST /api/download-links`，请求头 `X-API-Key`，JSON：`{ root?, path, fileName?, md5?, ttlSeconds? }`。
- 只配置一个共享目录时 `root` 可省略；多个目录必须传 `root`。
- `ttlSeconds` 未传用 `file-hub.expire.default-ttl`（默认 24h），大于 `max-ttl`（默认 7d）截断，`<=0` 返回 400。
- `code` 采用 `SecureRandom` 生成 Base62，长度 `file-hub.code.length`（4–32，默认 10）；**不是**根据路径或 MD5 算出来的。不要为了“同文件同短链”改成确定性 code，除非用户明确要求。
- `md5` 不传为 null；传了只校验 `[0-9a-fA-F]{32}` 并转小写。下载 ETag 优先使用它（带双引号），否则用 `size-mtime`；**不会校验真实文件内容 MD5**。
- 下载 `GET/HEAD /d/{code}`：
  - 只支持单段 `Range`；多段 Range 按忽略处理返回完整文件；非法 Range 按 RFC 忽略返回 200；越界返回 416 + `Content-Range: bytes */total`。
  - `If-Range` 支持强 ETag 或匹配到秒的 Last-Modified，不满足时返回完整文件。
  - 文件大小和登记时不一致返回 `410 FILE_CHANGED`；过期、不存在、路径非法或逃逸统一按 `404 NOT_FOUND`。
  - 响应头包含 `Accept-Ranges: bytes`、`Content-Disposition: attachment`、`Content-Type`（按登记文件名推断，失败回退 octet-stream）、`ETag`、`Last-Modified`、`NoStore`、`X-Content-Type-Options: nosniff`。
  - 正常和 206 都由 `DownloadStreamer` 循环读 `FileChannel` 同步写到 `response.getOutputStream()`；客户端断开抛 `IOException` 结束请求即可；文件被截断时退出循环，让客户端根据 `Content-Length` 判断不完整。
- URL 生成：`file-hub.base-url` 非空优先，否则 `ServletUriComponentsBuilder.fromCurrentContextPath()` 按转发后的请求生成。修改代理相关配置时保留 `server.request.header.forwarded.strategy: framework` 与 `use-prefix: true`。

### 6.2 存储层

- `DownloadLinkStore` 接口：`saveIfAbsent`、`find`、`delete`、`deleteByRoot`、`deleteExpired`。Redis 的过期由 key TTL 实现，`deleteExpired` 可返回 0；JDBC 实现负责物理清理。
- 统一元数据库：SQLite 用 Hikari `maximumPoolSize=1`（单文件写入串行化，避免 SQLITE_BUSY），WAL + `busy_timeout=5000` + `foreign_keys=ON`；PostgreSQL 用 Hikari 连接池（`maximum-pool-size` 默认 10）。
- 默认 `store.type=default`（旧值 sqlite/h2 兼容）；可选 redis。时间统一截断到毫秒再存，保证 Redis/JDBC 回读与登记返回一致。
- 清理定时任务 `DownloadLinkCleanupJob` / `UploadCleanupJob` 由 `file-hub.cleanup.cron`（默认每 10 分钟）驱动，`file-hub.cleanup.enabled` 可关。修改存储结构时别破坏 `deleteByRoot`（动态目录立即失效链接依赖它）。

### 6.3 文件浏览与搜索

- 分页参数：`page` 从 0 开始，`size` 1–500，默认 200；`scope` 仅 `directory` / `subtree` / `all`；`sort` 仅 `name` / `size` / `lastModified`；`order` 仅 `asc` / `desc`。
- 排序时目录永远排在文件前；名称比较大小写不敏感；搜索大小写不敏感，目录名也匹配；`all` 返回的 `root`/`path` 为空字符串。
- 排除 `.file-hub` 内部目录、指向共享目录外的符号链接/目录联接；损坏链接跳过，权限错误继续搜索其他项而不是整体失败。
- 递归搜索目前是把结果收集到内存后排序再分页；大目录很多时已知有内存/耗时压力，若要优化需保持返回结构与前端分页/虚拟滚动协议不变（或同步改 Web/Android），不要只改一边。
- 文件类型由 `util/FileTypes` 统一分类：`directory`（文件夹）、`image`、`video`、`audio`、`document`、`archive`、`other`；`FileEntry` 返回 `fileType`（分类键）与 `extension`（小写扩展名，无则为空串），`BrowseResponse` 回显 `fileType` 筛选值。`sort=type`（别名 `fileType`）排序：目录永远最前，其后按固定分类顺序 `image→video→audio→document→archive→other`，同分类按扩展名再按自然名称；`fileType=` 为空或 `all` 表示不筛选，否则只保留该分类条目（先筛选再排序、分页），非法值返回 400；筛选可与关键字、`scope`、分页组合。
- 大小/时间筛选：`minSize`/`maxSize`（字节，含边界）与 `modifiedAfter`/`modifiedBefore`（epoch 毫秒，含边界）只过滤文件，目录始终保留以便导航；负值、`minSize>maxSize`、`modifiedAfter>modifiedBefore` 返回 400；`BrowseResponse` 回显这四个值（未传为 `null`），`FileBrowserService.BrowseFilter` 统一承载 `fileType + 大小 + 时间`。Android 搜索面板用 `util/SearchFilters` 的预设（大小 5 档 + 时间 今天/7 天/30 天/1 年）换算为上述参数，并在 `SettingsStore` 持久化最近 10 条搜索历史（`SearchHistoryEntry`，关键字+范围+类型+预设）。
- 删除文件时同步清理对应图片缩略图/视频封面元数据与磁盘文件；`DELETE /api/admin/files` 默认 `recursive=false`：文件直接删除、目录仅允许空目录（非空返回 409）；`recursive=true` 时用 `Files.walkFileTree` 递归删除文件夹及其中全部内容（不跟随符号链接，`postVisitDirectory` 删目录，`visitFile` 删文件并清理缩略图/封面元数据）。
- 批量删除 `POST /api/admin/files/batch-delete`：请求体 `{items:[{root,path}], recursive?}`（`recursive` 必须为包装类型 `Boolean`，Jackson 3 缺失基本类型会 400），最多 1000 项；**先整体校验所有项的 root/path 非空与 `DELETE` 权限，任一项不满足整个请求 4xx 且不删除任何条目**；执行阶段逐项容错，返回 `{deleted:[{root,path}], failed:[{root,path,code,message}]}`，`code` 为 `CONFLICT`/`NOT_FOUND`/`BAD_REQUEST`/`FORBIDDEN`/`OPERATION_FAILED`；`recursive=true` 时按路径深度降序删除（先删深层），Web/Android/桌面端都在删除后仅保留失败项的选中状态。

### 6.4 共享目录与动态配置

- `RootPathRegistry` 使用 `ReentrantReadWriteLock` + `volatile` 不可变快照；所有业务操作（登记、打开、上传、浏览、动态变更）都通过它的读锁/写锁，**不要绕过 registry 直接用 `Path` 访问共享目录**。
- 静态目录启动时校验：名称必填且唯一，路径必填，缺失策略 `fail`（默认，阻止启动）/ `create` / `ignore`，每个目录可用 `missing-policy` 覆盖全局 `roots-missing-policy`。先完成所有配置校验再创建目录，避免“前面的目录已创建、后面的配置报错”。
- 没有静态目录且未开启动态目录会启动失败；若开启动态目录，静态目录可为空。动态目录名称规则：字母/数字/中文开头，后接字母/数字/中文/`_ . -`，长度 1–64；名称不能和静态目录或动态目录重复；路径不能重复（含真实路径）；路径任意一段不能是 `.file-hub`。
- 动态新增/修改的目标目录必须立即可用：即使 `missingPolicy=ignore`，如果本次新增/修改的目录不存在也会被拒绝（`ignore` 只适用于已有的其他目录在规划时缺失）。
- 动态修改/删除顺序固定：规划校验 → 删除该 root 的所有下载映射 → 清理旧目录未完成上传会话 → 原子写 YAML（临时文件 + 替换/回退）→ 切换内存快照 → 删除该 root 的封面元数据/封面文件。业务文件不做删除。整个写过程持写锁，新登记/打开/浏览/上传阻塞，已开始的下载流不受影响。
- 动态目录文件每次由服务和页面维护，运行期间不要手工改；关闭动态开关时服务既不会加载也不会写这个文件，管理接口返回 403。
- 相对路径统一以进程工作目录为基准（`Path.of(...).toAbsolutePath().normalize()`）；启动校验会检查 `code.length`、TTL 关系、buffer 1KB–8MB、限速配置、chunk 1MB–256MB、max-file-size ≥ chunk-size、cron 合法性等，改配置校验时补测试。

### 6.5 分片断点上传

- 流程：`POST /api/admin/uploads` 初始化 → `PUT /{uploadId}/parts/{partNumber}` 逐片上传 → `POST /{uploadId}/complete` 合并 → 或 `DELETE /{uploadId}` 取消；`GET /{uploadId}` 查状态。
- 原始请求体上传，请求体必须**恰好等于**预期分片长度（除最后一片按剩余大小）；`partNumber` 从 0 开始，偏移 `partNumber * chunkSize`，乱序可写，重复上传已完成片幂等返回成功，缺片 complete 返回 409，短/长片返回 400。
- 会话数据保存在目标共享目录的 `.file-hub/uploads/{uploadId}/`：`meta.properties` + `data.part`，**不存数据库也不存 Redis**。初始化会检查磁盘可用空间（含 16MB 余量）、单文件上限、分片数上限 100000；`partNumber` 与 `uploadId` 有格式校验防路径注入。
- 每片写文件用 `FileChannel` 定位写；每片后保存 meta；同一 uploadId 用内存 `ReentrantLock` 串行化。
- complete 校验临时文件大小、`force(true)` 刷盘、按 `overwrite` 决定冲突（409）或覆盖、原子移动（不支持原子移动时回退普通替换）到目标目录，删除会话目录并移除锁；完成后如果目标是视频，异步触发抽帧（不阻塞 complete 响应）。
- 过期会话清理 `session-ttl`（默认 7d）；`UploadCleanupJob` 定期执行。上传功能开关 `file-hub.upload.enabled`。分片大小改变要同步调整 Nginx `client_max_body_size`（需大于 chunk-size）及客户端/测试假设。

### 6.6 缩略图/视频封面

- 图片：`GET /api/admin/files/thumbnail?root=&path=&size=` 生成 JPEG 缩略图；图片缩略图与视频封面一样持久化到磁盘 + SQLite（`images/` + `image-metadata.db`，表 `image_thumbnail`，键 `(root, rel_path)`，字段 `source_size/source_mtime/thumbnail_file/width/height/status/generated_at`）。原图大小/修改时间未变化且缩略图文件存在时直接读取磁盘 JPEG（请求更小 `size` 仅缩放，缩放结果在内存有 512 条 LRU 变体缓存，key 含 `thumbnail_file + targetSize + generated_at`），不再解码原图；原图变化或缩略图文件丢失时重新生成；不支持扩展名（如 webp）或无法解码的图片仅在文件不超过 `file-hub.thumbnail.fallback-max-bytes`（默认 2MB）时回退原图，超出返回 400（不再下发 10MB+ 原图）；无法解码时记录 `FAILED` 避免同一源文件反复重试。**不要恢复内存 LRU 作为主缓存**。图片生成性能与过载保护：`ImageThumbnailService.encodeImageFile` 用 `FileImageInputStream + ImageReader` 读取宽高后按 `max(width,height)/(target*2)` 计算 `ImageReadParam.setSourceSubsampling` 降采样解码，限制源像素 `MAX_SOURCE_PIXELS=300M`，避免 6000×4000 大图完整解码占用 ~96MB 堆内存。列表请求走 `requestThumbnail`（不再直接调用同步 `getOrGenerate`）：先 `lookupCached` 快速命中 READY/FAILED；缺失时写入 `inflightRequests`（`ConcurrentHashMap<String, CompletableFuture<Optional<StoredThumbnail>>>`，key 为 `root\0relPath`）合并同路径并发请求，提交到固定线程池 `image-thumbnail-worker`（大小 `file-hub.thumbnail.max-concurrency`，默认 2），请求线程最多 `future.get(request-wait)`（默认 8s），超时返回 `LookupStatus.PENDING` 由 Controller 返回 `503 + Retry-After: 1 + X-Thumbnail-Status: pending + Cache-Control: no-store`，避免 Tomcat 线程被大量大图解码占满；`LookupStatus.FAILED` 走回退逻辑。`prefetchDirectory` 在 `archive-extract` 解压成功后经 `image-thumbnail-prefetch` 单线程遍历目标目录，逐个 `generateIfNeeded`（已有最新缓存跳过）。`getOrGenerate` 保留同步语义供兼容调用；`close()` 关闭 worker/prefetch/upload 线程池。`jpegResponse` 支持 `If-None-Match` 命中返回 304（ETag 同缓存键）。`AdminMediaApiTest` 覆盖持久化、源变化重建、删除清理与失败回退；`ImageThumbnailAsyncTest` 覆盖 `request-wait=0s` 返回 503 后后台生成、ETag 304、超大不支持格式拒绝原图；`ArchiveExtractApiTest.extractionPrefetchesImageThumbnailsInBackground` 覆盖解压后预生成。
- 视频：支持扩展名 `mp4, m4v, mov, mkv, webm, 3gp, avi, flv, ts, mpg, mpeg, wmv`；jcodec 实际抽帧主要支持 H.264 编码的常见容器；不支持的视频返回 400 并记录 FAILED 状态。
- 大图预览变体：`GET /api/admin/files/preview?root=&path=&size=2560`（`ImageThumbnailService.requestPreview`）复用同一套降采样解码与后台线程池/请求合并/`request-wait` 超时机制，按 `file-hub.thumbnail.preview.size`（默认 2560，范围 512–4096）持久化到 `previews/` + `preview-metadata.db` 的 `image_preview` 表（`ImageThumbnailMetadataStore` 按表名参数化）；降采样因子用 `round(maxDim/target)` 保留清晰度又避免完整解码原图。请求更小 `size` 由基准变体即时缩放；响应 `Cache-Control: private, max-age=600` + ETag；关闭/不支持格式/无法解码返回 400 由客户端回退原图。删除图片/目录、启动扫描清理时同步清理预览元数据与文件。启用 `file-hub.thumbnail.ffmpeg` 时，JPEG 的缩略图/预览图在 `ImageThumbnailService.encodeImageFile` 中优先走 `FfmpegImageScaler`（ffmpeg 一次完成解码+缩放+JPEG 编码，`yuvj420p`、`force_divisible_by=2`、qscale 映射 `round(2+(1-q)*16)`，约 1.4s/张，失败自动回退内置 ImageIO；超大 4:4:4 JPEG 用 ImageIO 需 8–10s）。预览使用独立 `image-preview-worker` 线程池（`preview.max-concurrency`，默认 3；任务队列为后进先出，快速滑过时最新停留页的预览优先生成）与 `preview.request-wait`（默认 20s），不要与缩略图共用等待时间。
- 持久化目录：都在 `file-hub.thumbnail.directory`（默认 `./metadata/thumbnails`）；图片元数据 `image-metadata.db`，大图预览元数据 `preview-metadata.db`，视频元数据 `metadata.db`。**这两份元数据独立于 `file-hub.store.type`**，不要并入链接存储；图片/视频分开 SQLite 文件避免并发写锁竞争。记录键是 `(root, 相对路径)`，并保存源大小与修改时间毫秒值；源文件未变化直接复用缩略图/封面/失败状态，源变化才重新生成。视频 `video_thumbnail` 表另有 `frame_time_ms`（抽帧时间毫秒，旧数据可空）与 `custom_time`（0/1 是否手动指定时间），`VideoThumbnailMetadataStore` 启动时需用 `PRAGMA table_info` + `ALTER TABLE` 兼容旧库，`VideoThumbnailMetadataStoreTest` 覆盖迁移。
- 文件夹缩略图：`FolderThumbnailService` 找到封面图片后，`AdminFileController` 按封面图片的相对路径调用 `ImageThumbnailService`，即直接复用该图片自身的持久化缩略图，不为文件夹单独存一份缩略图或元数据；封面解析路径内存缓存仍为 30 秒。
- 重抽与指定时间：`GET /api/admin/files/thumbnail/meta?root=&path=` 返回当前元数据（无记录 `MISSING`）；`POST /api/admin/files/thumbnail/refresh` 请求 `{root, path, timeSeconds?}` 强制重抽，`timeSeconds` 为空恢复自动（约 1 秒处，失败回退首帧），非负秒数（上限 30 天 / `2592000`）固定该时间点并持久化 `custom_time=1`，此后源视频变化也沿用该时间重抽。指定时间失败时若已有同源可用封面必须保留旧封面/元数据并返回 400；没有可用旧封面时才写 `FAILED` 并记录本次时间。`generated_at` 必须严格递增，并进入 HTTP ETag 缓存键与 `ThumbnailResult`，供前端/Android 通过 `v` 查询参数刷新缓存。JCodec `AWTFrameGrab.getFrame(file, sec)` 对过大秒数可能返回末尾帧，不要写死为必然报错；测试用 4 帧彩色 H.264（2fps）验证 0 秒/1 秒取到不同帧。
- Web/Android 入口：Web 视频行操作列与卡片操作区有「调整视频封面」按钮，弹窗预览+状态+秒数输入+「恢复自动/重新抽帧」，成功后递增 `thumbnailRevisions` 并传给 `FileThumbnail` 的 `revision`；Android 视频条目更多菜单有「调整视频封面」弹窗（先查 meta 回填手动时间），播放器顶部控制栏有「设为封面」按当前进度提交，`BrowserState.thumbnailRevisions` 变化驱动 `ApiClient.thumbnailUrl(..., version)` 追加 `v` 使 Coil 重新加载。不要把 `v` 缓存刷新逻辑删掉，否则重新抽帧后页面会继续显示旧封面。
- 启动扫描与后台队列：`ImageThumbnailStartupScanner` 与 `VideoThumbnailStartupScanner` 在 `thumbnail.scan-on-startup=true` 时分别启动后台守护线程 `image-thumbnail-scanner`、`video-thumbnail-scanner` 扫描所有当前共享目录，预生成图片缩略图/视频封面、清理失效元数据与孤立文件；视频后台抽帧并发默认 2（`Semaphore`）；图片上传/预生成/列表按需生成线程名分别为 `image-thumbnail-upload`、`image-thumbnail-prefetch`、`image-thumbnail-worker`（worker 并发 `file-hub.thumbnail.max-concurrency`，默认 2）。
- 删除文件/动态目录时 `ImageThumbnailService` / `VideoThumbnailService` 都提供 `deleteMetadata` / `deleteByRoot`，必须同步清理元数据和磁盘 JPEG；新增删除入口时记得调用两者。
- Android 图片查看器 `ImageViewerScreen.kt` 的 `ZoomableImage` 中 `ImageRequest` 必须显式 `.size(Size.ORIGINAL)`，保证查看大图时按原图尺寸解码，不受控件尺寸限制；列表/卡片仍走 `/files/thumbnail`。Flutter 客户端图片查看器（`lib/ui/image_viewer_screen.dart`）默认加载 `/files/preview` 预览变体（`CachedNetworkImageProvider` 磁盘缓存 + `ResizeImage` 按屏幕宽度降采样解码、缩略图模糊占位、相邻页 `precacheImage` 预加载、点「原图」按需加载 `/files/content`）；`PhotoViewGalleryPageOptions` 不要传 `filterQuality`，否则 photo_view 走图片自适应分支让自定义 child 无界约束收缩成 0 尺寸黑屏且缩放失效。

### 6.7 单端口反向代理

- 完整 Nginx 配置片段在 `README.md`「单端口反向代理部署」（注意：README 文中提到过 `deploy/nginx-file-hub.conf.example`，但该文件目前不在仓库，以 README 内嵌配置为准）。
- 核心点：`proxy_pass http://127.0.0.1:22222/;`（末尾 `/` 去掉前缀）、`X-Forwarded-Prefix /file-hub`、`proxy_buffering off`、`proxy_request_buffering off`、`gzip off`、`client_max_body_size` 略大于分片大小、`proxy_read_timeout/proxy_send_timeout/send_timeout` 按客户端可停顿时间调大（它们是**空闲超时**，不是下载总时长）。
- 应用无异步总超时；`server.tomcat.connection-timeout` 只控制请求读取阶段。不要给下载接口加 `@Async` / `StreamingResponseBody` / 异步超时配置。
- 安全前提：`SERVER_ADDRESS=127.0.0.1`（同机 Nginx）或用防火墙只放行代理 IP，避免客户端伪造 `X-Forwarded-*`。

### 6.8 Web 与 Android 交互约定（避免改回旧行为）

Web 管理页：

- 顶部栏含品牌、刷新（当前仍在）、上传、上传队列；左侧桌面端「根目录 /」树形侧栏（根目录下列出全部共享目录，不再用顶部移动端目录下拉框）；内容区上方固定面包屑从 `/` 开始（`/` > 共享目录名 > 子目录）；搜索栏和范围/排序工具区；列表/卡片视图切换；空/加载/骨架/错误态；响应式适配电脑/平板/手机。
- **所有共享目录统一挂在虚拟根目录 `/` 下**：`currentRoot === ''`（且 roots 非空）表示在 `/`，此时不调用浏览接口，而是把 `roots` 映射为目录条目供点击进入（`entry.root = root.name, path = ''`）；进入具体共享目录后才允许上传/新建文件夹/删除；`/` 下的共享目录条目不可删除/下载/调整封面；面包屑和返回上级都先回到 `/`。
- 在 `/` 下搜索时范围固定为 `all`（后端支持 `scope=all` 且不传 `root`），搜索框可用；`/` 下没有关键字时 `isSearchMode=false`，避免把共享目录列表误当成搜索结果。
- 搜索/排序会请求后端分页接口；滚动使用虚拟列表/虚拟网格；`localStorage` key：`file-hub-view-mode`、`file-hub-upload-tasks-v1`（不再保存上次共享目录）。
- **Web 目前仍保留顶栏刷新按钮，也没有 Android 那套外观背景设置**；如果用户要求对齐，先确认范围再改，不要声称已存在。

Android 客户端（用户对交互有明确要求）：

- **虚拟根目录 `/`**：`BrowserState.selectedRoot == null`（`roots` 非空时）表示位于 `/`，列表由 `buildVirtualRootEntries` 按名称/升降序生成共享目录文件夹（`root=根名, path=""`），不再自动选中第一个共享目录；进入共享目录后 `selectedRoot != null`。根目录 `/` 下隐藏条目更多操作菜单（禁止删除整个共享目录），上传/新建文件夹按钮禁用，搜索范围固定 `all`（后端 `browse(root="", path="", scope="all")`）；在 `/` 下有关键字时可全局搜索并显示所属共享目录标签。删除/失效当前共享目录后回到 `/`。
- 顶栏不放刷新按钮，列表顶部下拉刷新；顶部有 `/ 根目录` 快捷入口；固定面包屑从 `/` 开始（`/` > 共享目录名 > 子目录）；搜索入口在顶栏，点击后展开搜索框和范围选择（`/` 下只显示固定范围提示），默认不占空间；排序与面包屑同行。
- 返回键语义：搜索打开时先关闭搜索/清空关键字 -> 子目录返回父目录 -> 共享目录根目录返回虚拟根目录 `/` -> 位于 `/` 才弹确认退出对话框，不要直接退出 App。
- **媒体查看后必须保留原目录与滚动位置**：`MainActivity` 保持 `NavHost/BrowserScreen` 一直在组合树中，图片查看器与视频播放器只作为同一 `Box` 中后绘制的全屏覆盖层（`mediaTarget` 变化只增删覆盖层），不要改回 `when` 分支直接替换主界面，否则返回会重建 `BrowserScreen`、丢失滚动位置并看似回到首页。
- **进入子目录再返回必须恢复文件夹列表滚动位置**：`AppViewModel.browseScrollMemory` 按服务器 + 共享目录/路径 + 搜索排序条件 + 列表/卡片视图缓存 `firstVisibleItemIndex` 与 `firstVisibleItemScrollOffset`（`BrowseScrollMemory`，LRU 80 条）；`BrowserScreen` 在进入子目录、面包屑跳转、系统返回和切换视图前记录位置，目录重新加载后恢复；若目标位置在后续分页（每页 100 条），通过 `planScrollRestore` 自动调用 `loadMore()` 加载到目标页再滚动。不要退回只记录 `currentFirstVisibleIndex` 或切目录即清零的逻辑。
- 图片/视频查看页：进入后控制面板默认显示，播放/浏览开始后应自动隐藏；**单击屏幕显示/隐藏控制面板，双击暂停/播放**（视频）；图片同样能隐藏导航/控制层；系统返回键优先关闭查看器。
- 图片查看器：`HorizontalPager` 左右滑动上下张、双指缩放、双击放大/还原、拖动平移、相邻预加载；幻灯片自动播放可开关，间隔 2/3/5/10 秒，手动滑动暂停。
- 视频播放器：Media3 ExoPlayer 走 `/api/admin/files/content` 的 inline Range；进度拖动、播放/暂停、前后 10 秒、音量滑块与静音、0.5x–2x 倍速、全屏横屏、缓冲/错误重试；顶部控制栏「设为封面」按当前播放位置调用封面重抽；自动记忆播放进度（`PlaybackProgressStore` + `PlaybackResume`，SharedPreferences 最多 60 条，退出/每 5 秒保存，开始不足 3 秒或距结尾不足 5 秒从头播，续播时提示已从 xx:xx 继续播放）；`BackHandler` 关闭。
- 视频封面调整：列表/卡片更多菜单「调整视频封面」弹窗先调 `thumbnail/meta` 回显当前状态与手动时间，可输入秒数重新抽帧或恢复自动抽帧；成功后刷新 `thumbnailRevisions` 使封面 URL 带新 `v`。保持该入口与播放器「设为封面」。
- 上传/下载任务：多选文件或文件夹（SAF）；完成不再弹 Snackbar 静默处理；失败/冲突/下载失败在传输按钮上显示红色感叹号角标，打开传输面板异常任务优先置顶；支持“自动清理已完成任务”开关，开启后完成的任务直接移除只保留异常和进行中；任务与设置持久化到 SharedPreferences（`file_hub_client_settings`、`file_hub_client_uploads`）。
- 外观背景：默认渐变 / 纯色（预设色板 + 色相饱和度亮度滑杆）/ 本地图片（系统选择器，透明度 0%–100%），持久化并实时生效。
- 列表/卡片视图自适应列宽（约 132dp），切换保留首个可见条目位置，选择持久化；目录卡片/列表、图片/视频缩略图、加载占位与失败回退都要保持。
- **浏览页布局与多选交互**：顶栏普通模式只保留 传输（异常/进行中角标）/ 搜索 / 更多（⋮）三个入口，标题固定单行不换行；「多选批量删除」、外观与背景、管理共享目录（管理员）、服务器设置、退出登录（认证时）收进「更多」菜单。新建文件夹/上传文件/上传文件夹收进右下角可展开 FAB（虚拟根目录、无 WRITE 权限或多选模式隐藏；列表底部预留 96dp 防止遮挡）。顶部只保留一条工具条：面包屑（`根目录 › 共享目录 › 子目录`，路径变化自动滚到最右端保住当前目录）、排序字段下拉（当前项带对勾）、升降序、列表/卡片切换。多选：长按列表项/卡片进入并选中该项（`LocalHapticFeedback` 振动反馈），多选模式下点击/长按切换选中；顶栏变为主题色显示「已选 N 项」+ 左侧关闭 + 右侧全选/取消全选，同时隐藏工具条/搜索面板/FAB，底部固定操作栏「删除所选（N）」；选中卡片为 `primaryContainer` 底 + 1.5dp `primary` 边框 + 蓝色勾选框。返回键、切换目录/搜索/排序、刷新后无可删除条目都会退出多选；无 DELETE 权限条目与虚拟根目录 `/` 不可选。列表/卡片元信息为单行「类型 · 大小 · 短日期」（`formatModifiedShort`：同年 `MM-dd`，跨年 `yyyy-MM-dd`），避免出现 `2026-...` 截断。选中计算抽在 `util/Selection.kt`（`selectOnLongPress` / `toggleSelectionKey`），有单测 `SelectionTest`。
- **连接 FileHub 服务页**：与浏览页统一风格（透明 Scaffold + 半透明 surface 卡片、18dp 圆角、1dp elevation、单行顶栏）。顶部为轻量品牌头部（46dp 圆角 `primaryContainer` 云图标 + 「FileHub 文件管理」+ 说明），历史页不再用大块色卡；地址卡片内为「服务器地址」标签 + 圆角 14dp 的 `OutlinedTextField`（前置 `Link` 图标、有内容时右侧 40dp 清空按钮、URI 键盘 Done 直接保存并连接，无浮动 label），测试成功/失败结果以带 `CheckCircle`/`ErrorOutline` 图标的 `ConnectionResultBanner` 显示在卡片内；操作按钮同一行：`测试连接`（`OutlinedButton`，weight 0.42，`NetworkCheck` 图标，测试中显示 16dp 进度圈与「测试中…」）+ `保存并连接`（`Button`，weight 0.58，`Check` 图标），高度 52dp、圆角 14dp。历史服务器卡片：标题 + 数量徽标 + 副说明「点地址填入输入框，点「连接」直接切换」；每条为圆角 14dp `Surface(onClick)` 行，当前连接项用 `primaryContainer` 底 + `CheckCircle` + 主色粗体 + 「当前已连接」，其余用 `surfaceVariant` 底 + `Dns` 图标，整行点击填入输入框，`FilledTonalButton`「连接」直接切换，右侧 36dp 关闭按钮删除记录。免密登录卡片与底部提示（`Info` 图标 + 小字）沿用同一圆角与配色；地址校验、5 秒测试超时、历史去重/删除、清理免密确认弹窗等原有逻辑不变。
- 允许明文 HTTP（内网自用），`usesCleartextTraffic="true"`，不要随意移除；后端地址支持带路径前缀。
- 包名/数据隔离：当前包名 `cn.com.zhangfuxing.filehub.client`，SharedPreferences 文件名仍为 `file_hub_client_*`。从旧包 `cn.com.kingshine.filehub.client` 切换过来是全新应用，旧设置/任务不会继承。
- **启动连接检测固定 5 秒超时**：`ApiClient.probeApi(...)` 使用独立 OkHttp 客户端（connect/read/write/callTimeout 均为 5 秒），`checkAuth()` 启动探测和 `testServer()` 测试连接必须走 `probeApi`，不要改回 `api()`（普通业务请求 15s connect / 60s read 是为大文件与慢网络准备）。`checkAuth()` 遇到 `IOException`（掉线/超时）时直接置 `BrowserState(error=连接错误, initialized=true, loading=false)`，不能再调用 `refreshRootsAndBrowse()` 触发第二轮等待；HTTP 异常（如旧服务的 404）仍按无认证回退浏览。浏览页错误条「重试」调用 `retryConnection()`，未认证/离线回退状态重新走 5 秒 `checkAuth()` 探测。
- **统一程序图标**：三端共用 `branding/file-hub-icon.png`（1024 标准母版，`file-hub-icon-source.png` 为 1536 原图），由 `branding/generate_icons.py`（依赖 Pillow）统一生成，不要只改单端 PNG。安卓用 `@mipmap/ic_launcher` + `@mipmap/ic_launcher_round`，`mipmap-anydpi-v26/*.xml` 自适应图标引用 `mipmap-xxxhdpi/ic_launcher_foreground.png`（白色标志缩至 108dp 画布 45% 以落在 66dp 安全区）与 `ic_launcher_background.png`；桌面 Windows 用 `desktop-client/icons/file-hub.ico`（`build.gradle.kts` 的 `windows.iconFile`），Linux 用 `icons/file-hub.png`（512×512，`linux.iconFile`），运行时 `Main.kt` 通过 AWT `window.iconImage` 加载 classpath `icons/file-hub.png`（不要用已弃用的 Compose `painterResource`）；Web 用 `frontend/public/` 下 favicon/apple-touch/PWA 图标与 `src/assets/file-hub-icon.png`（顶栏与登录页品牌位），改完必须 `npm run build` 刷新 `src/main/resources/static/admin`。

### 6.9 日志与 Windows 服务

- `logback-spring.xml` 通过 `springProperty` 读取 `logging.file.path`（`application.yml` 默认 `${FILE_HUB_LOG_PATH:./logs}`），写 `${dir}/file-hub.log`，按天+10MB 滚动 gzip，保留 7 天、总量 1GB。
- 不要改回在 `application.yml` 里硬编码固定日志路径；WinSW 的 stdout/stderr 日志已关闭，靠该文件日志排障。
- 测试/联调产生的推送日志记录是用户要求保留的，不要清理。

---

### 6.10 文件管理增强与客户端自动更新（2026-12-26）

- **重命名/移动/复制**（`FileOperationService`）：`POST /api/admin/files/rename`（WRITE，大小写不敏感重命名走临时名两步 move）、`POST /api/admin/files/move`（目标 WRITE，每项源 WRITE+DELETE）、`POST /api/admin/files/copy`（目标 WRITE，源 READ）；批量返回 `{completed, failed}`，目标目录必须已存在，移动到自身/子目录 400，跨卷移动回退复制后删除，复制目录跳过符号链接。
  - **异步任务**：`POST /api/admin/files/move/tasks` 与 `/files/copy/tasks`（权限/请求体同同步接口；目标目录在提交前同步校验）返回 `TransferTaskView`，后台 2 线程 daemon 池 `file-transfer-worker` 执行（任务保留 30 分钟、上限 200）；`GET /api/admin/files/transfer/tasks/{taskId}`、`POST /api/admin/files/transfer/tasks/{taskId}/cancel` 轮询/取消（重新校验与起始相同的源/目标权限）。视图字段 `taskId,state,copy,targetRoot,targetPath,stage,currentName,totalItems,processedItems,succeededItems,failedItems,totalEntries,processedEntries,totalBytes,processedBytes,percent,elapsedMillis,result,error`；`stage=QUEUED/PREPARING/COPYING/MOVING/DELETING/DONE`，`state=RUNNING/SUCCESS/FAILED/CANCELLED`；`result` 仅结束后非空（含完成/取消时的分项结果）。复制始终走 1MB 缓冲区流式读写并统计 `processedBytes/processedEntries`；移动按 `Files.getFileStore(source).equals(getFileStore(targetDir))` 判断同卷：同卷仅批量失效元数据（不遍历内容），跨卷或重命名失败但源仍在时扫描总量→复制到目标目录隐藏暂存 `.file-hub-transfer-<uuid>`（`copyTree` 失败/取消清理暂存）→`Files.move(staging, target)` 原子改名→删除源（`deleteSourceAfterCopy`：删源失败保留完整目标并抛错，禁止删除目标）→失效元数据。取消检查在扫描/复制每 1MB 块及每个条目边界进行，删源阶段不中断当前条目；取消/失败时当前项进度回滚（`ItemProgress.rollback`）。审计通过 `AuditService.defer()` 在 `onFinished` 回调逐项写 `FILE_MOVE`/`FILE_COPY`。
  - **缩略图前缀失效**：`ImageThumbnailService.deleteMetadataTree(root, relativeDir)` / `VideoThumbnailService.deleteMetadataTree(root, relativeDir)` 调 `store.deleteByPrefix(root, "dir/")`（SQL `substr(rel_path,1,?)=?` 精确前缀，避免 LIKE 通配与大小写问题），一条查询删除子树元数据再删对应缩略图/预览/封面文件；`FileOperationService.invalidateMetadata` 目录走前缀、单文件走单条，rename/move（同步与任务）统一使用。测试见 `FileTransferTaskApiTest`（含真实取消、暂存清理、前缀不误删相邻目录 `album2`）。
- **批量打包下载**（`ArchiveService` + `POST /api/admin/files/archive`）：每项需 READ，`ZipOutputStream` 流式写响应不落临时文件；多共享目录混合打包时顶层加 `root/` 前缀，同名顶层项追加 ` (1)`，条目名过滤 `..` 与 `:` 防 zip slip；上限 500 项/5000 文件。文件名 `filehub-yyyyMMdd-HHmmss.zip`。
- **回收站**（`TrashService`，文件 `根/.file-hub/trash/<id>/payload`，元数据主存储在 `trash_item` 表并同步写 `meta.json` 作降级备份，ID 形如 `yyyyMMdd-HHmmss-<6hex>`）：单删/批量删除改为经 `trashService.delete`，默认移入回收站（`file-hub.trash.enabled=true`、`retention-days=7`，关闭时退回直接删除）；`GET /api/admin/trash` 按 DELETE 权限过滤，`POST /{id}/restore` 需 WRITE（原位置已存在 409；父目录缺失自动重建），`DELETE /{id}` 需 DELETE，`POST /empty {root}` 需 DELETE。过期清理在 list/delete 时惰性执行。还原/删除后缩略图元数据同步清理。
- **收藏**（`FavoriteService`，保存在元数据库 `favorite` 表；旧 JSON 文件 `./metadata/favorites.json` 可配 `file-hub.favorites.file` / `FILE_HUB_FAVORITES_FILE` 仅作首次导入源）：按登录用户名隔离（认证关闭共用 `default`），`GET/POST /api/admin/favorites`、`DELETE /api/admin/favorites?root=&path=`，去重幂等，不能收藏共享目录根；原子写（临时文件+移动）。
- **分享管理**（`ShareController`）：`GET/POST /api/admin/shares`（POST 201，仅文件可分享，目录 400，`ttlSeconds` 受 `expire.max-ttl` 限制）、`DELETE /api/admin/shares/{code}`；URL 由 `file-hub.base-url` 或当前请求拼 `/d/{code}`。
- **子目录级权限**：`auth_path_permission(user_id, root_name, path_prefix, permission)`（schema v7，`MetadataMigrator` 同步该表）；`AuthUser.pathPermissions` 为 `root -> prefix -> mask`，`effectiveMask(root, path)` 按最长前缀覆盖 `rootPermissions`（mask 可 0）；`PermissionService.requirePath` 做单路径校验、`requirePathTree` 额外要求该路径下所有子规则都授予同一权限（用于 delete/rename/move/copy/archive，防父目录整体操作绕过）；`canBrowsePath` 让仅有子目录 READ 的用户能逐级进入祖先目录，`FileBrowserService.EntryFilter` 在过滤/排序/分页前剔除不可见条目；`rootsWithPermission` 与 `/api/admin/roots` 包含仅通过子路径规则获得权限的目录。用户接口 `pathPermissions` 列表读写；`PUT /permissions` 未传该字段（null）时保留旧规则，传数组（含空数组）则整体替换；`AuthStore.deleteRootPermissions` 同时删子规则。测试见 `PathPermissionApiTest`。
- **数据备份**（`BackupService`/`BackupJob`/`BackupController`）：`file-hub.backup.enabled`（默认 false）控制 `@Scheduled(cron=file-hub.backup.cron)` 定时备份，手动 post 不受开关限制；SQLite 用 `VACUUM INTO`（路径单引号转义）生成临时快照后 gzip 为 `file-hub-meta-yyyyMMdd-HHmmss-SSS.db.gz`，PostgreSQL 调用 `pg_dump`（密码走 `PGPASSWORD` 环境变量、stderr 重定向临时文件，超时 300s）生成 `file-hub-pg-*.sql.gz`；每次备份后按 `retention-count` 删旧（`<=0` 不清理）；删除/列表只接受正则 `file-hub-(meta|pg)-\d{8}-\d{6}-\d{3}\.(db|sql)\.gz` 防止路径穿越；接口仅管理员，审计 `BACKUP_CREATE`/`BACKUP_DELETE`；测试见 `BackupApiTest`。
- **分享密码保护**（`SharePasswordService` + `ShareAccessController` + `DownloadController`）：`POST /api/admin/shares` 支持可选 `password`（4-64 位，PBKDF2 哈希存 `download_link.password_hash`，schema v6 补列），`ShareView` 返回 `passwordProtected` 布尔值，绝不回显密码/哈希；`POST /api/shares/{code}/unlock` 为免登录白名单接口（`AuthFilter` 仅放行 `/api/shares/*/unlock`），校验通过签发 HMAC 令牌（`file-hub.share.token-secret` 留空则启动随机生成；`unlock-ttl` 默认 30m 且不超过分享过期时间）并写 `fh_share_<code>` HttpOnly/SameSite=Lax Cookie，`Path=contextPath + /d/{code}`；同一 IP 对同一分享失败 5 次锁定 5 分钟返回 429。`/d/{code}` 与 `HEAD` 对带密码分享校验 Cookie、`?token=` 或 `X-Share-Token`：浏览器 `Accept` 含 `text/html` 时返回 `share-unlock.html` 解锁页，其余返回 401 `SHARE_PASSWORD_REQUIRED`；令牌绑定短码，不能跨分享使用。审计动作 `SHARE_CREATE`（detail 含 `password=yes/no`）、`SHARE_UNLOCK`。测试见 `SharePasswordApiTest`。
- **客户端更新**：元数据 `metadata/updates/<platform>.json`，资源 `metadata/updates/<platform>/<fileName>`；目录由 `file-hub.updates.directory` 配置（默认 `./metadata/updates`，环境变量 `FILE_HUB_UPDATES_DIR`）；`platform` 正则 `[a-z0-9][a-z0-9_-]{0,31}`（安卓用 `android`，桌面端按系统用 `windows`/`linux`/`macos`）。公开接口 `GET /api/app-updates/{platform}`（无更新 404）与 `/download`（`AuthFilter` 放行 `/api/app-updates/`）；管理接口 `GET /api/admin/app-updates`、`PUT /api/admin/app-updates/{platform}`（原始请求体 + 查询参数 `versionName/versionCode/notes/fileName`，写入 SHA-256 与大小，替换旧文件名）、`PUT .../meta`、`DELETE .../{platform}`。**发布新版本只需把资源与元数据放进配置的目录（或 Web 更新管理上传）**，客户端比较 `versionCode` 后提示下载；安卓下载到 `filesDir/updates` 经 FileProvider 安装（Manifest 已声明 `REQUEST_INSTALL_PACKAGES` 与 `${applicationId}.fileprovider`，`res/xml/file_paths.xml`），桌面端下载到临时目录后调用系统默认方式运行安装包。升级客户端版本时要同步改 `android-client/app/build.gradle.kts`（`versionName/versionCode`）与 `desktop-client/build.gradle.kts`/`util/AppVersion.kt`。
- **客户端上传冲突**：409 时任务进入 `CONFLICT`，三端（Web/Android/桌面）统一提供「保留两者」（自动改名为 `name (1).ext` 并递增后重试）、「覆盖」、「跳过/取消」。
- **安卓端预览**：点击音频进入内置 ExoPlayer 音频播放页（MediaTarget.AudioPlayer），文本/Markdown/代码进入 `TextPreviewScreen`（拉取前 512 KB 以 UTF-8 显示，可选中复制），PDF/Office 进入 `DocumentPreviewScreen` 下载到 `cacheDir/preview` 后用 FileProvider 交给系统应用打开。桌面端文本预览走 `TextPreviewDialog`，音频/外部文档下载到临时目录后由 `Desktop.open` 打开。**新增 MediaTarget 分支时记得在 `MainActivity.kt` 的 overlay `when` 中补上并保持 BrowserScreen 不重建。**
- **桌面端入口**：顶栏新增 收藏/回收站/分享管理/检查更新 四个图标，打开同一个 `ToolsCenterDialog`（收藏/回收站/分享/更新 四个标签）；行/卡片操作新增「更多」菜单（重命名/移动到/复制到/收藏/分享/下载/删除）；多选栏新增 移动到…/复制到…/打包下载。桌面端版本常量在 `desktop-client/util/AppVersion.kt`，需与 `build.gradle.kts` 一致。
- **压缩包解压**（`ArchiveExtractService` + `POST /api/admin/files/extract`）：请求体 `{root, path, password?}`，源文件需 READ、父目录需 WRITE，审计 `FILE_EXTRACT`（detail 含 `files=` 与 `engine=`）；返回 `{root, sourcePath, targetPath, targetName, fileCount, totalBytes, engine}`。解压到同目录同名子文件夹（剥离 `.tar.gz`/`.tgz`/`.zip`/`.rar`/`.7z`/`.tar`/`.gz` 等后缀；已存在自动追加 ` (2)` 递增编号），先写入同目录临时目录 `.file-hub-extract-<UUID>` 校验后 `Files.move` 为目标目录，失败在 finally 清理。zip/jar/war 用 `ZipArchiveInputStream`（UTF-8 优先、GBK 回退），tar/tar.gz/tgz 用 `TarArchiveInputStream`，gz 解单文件；无密码且内置实现失败（非安全类异常）时回退 7-Zip。rar/7z/加密包/不支持格式走 7-Zip：`seven-zip-executable` 显式配置优先，否则按 PATH/常见目录候选查找，找不到报 400 提示安装或配置；先 `l -slt` 预扫描条目/总大小/符号链接，再 `x -y -o<staging> -- <src>`，关闭 stdin 防等待输入，超时强杀；密码参数 `-p<密码>`（空则 `-p`）；错误按输出映射为「压缩包已加密」「密码错误」「压缩包已损坏或格式不受支持」。安全限制：条目名拒绝绝对路径、`:` 与 `..`（`InvalidDownloadRequestException`→400），拒绝符号链接/硬链接/设备文件，`max-entries`/`max-total-size` 超限 400（含 7-Zip 预扫描与解压后 `validateTree` 二次校验），`timeout` 默认 10m；配置见 `file-hub.archive.*`（`FILE_HUB_ARCHIVE_7Z`）。前端 `api.extractArchive` + `App.vue` 密码弹窗（仅 `fileType==='archive'` 且该根 WRITE 时显示）；桌面端 `AppState.extractArchive` + `ExtractArchiveDialog` + `EntryAction.EXTRACT`；安卓端 `AppViewModel.extractArchive` + `ExtractArchiveDialog` + 更多菜单项（`FileEntry.isArchive()`）。测试见 `ArchiveExtractApiTest`（含 zip slip/GBK 文件名/超限/7z 加密包）。**异步任务与进度**：`POST /api/admin/files/extract/tasks` 启动后台任务（`startTask`，2 线程 daemon 线程池 `archive-extract-worker`，校验在提交前同步完成；成功/失败回调经 `AuditService.defer()` 捕获的用户身份在后台线程写审计 `FILE_EXTRACT`），`GET /api/admin/files/extract/tasks/{taskId}` 查询（`getTaskView`，状态 `RUNNING/SUCCESS/FAILED/CANCELLED`，`ExtractTaskView` 含 `percent/totalBytes/processedBytes/totalEntries/processedEntries/elapsedMillis/result/error`；任务按 UUID 存 `ConcurrentHashMap`，结束 30 分钟清理、上限 200 个；轮询同样校验源 READ 与父目录 WRITE）。`POST /api/admin/files/extract/tasks/{taskId}/cancel`（`cancelTask`）请求取消：`ExtractTask.requestCancel()` 置位并 `destroyForcibly()` 当前 7-Zip 进程，`attachProcess/clearProcess` 处理与进程启动的竞态；`runSevenZip` 检测到取消或非零退出时抛「解压已取消」，Java 引擎在条目/缓冲区循环内 `checkCancelled`；`startTask` 捕获后调用 `markCancelled` 标记 `CANCELLED`，`finally` 清理 staging。**7-Zip 列表解析**：`parseListing` 必须按空行与新的 `Path = ` 分块（7-Zip `-slt` 条目之间是空行而非 `---`，旧实现把所有条目合并成 1 块，导致 `totalEntries=1`、`totalBytes=首文件大小`、进度瞬间卡 99% 且防压缩炸弹校验失效）。进度口径：Java 引擎（zip/tar/tgz/gz 无密码）用 `CountingInputStream` 统计已读归档字节数，分母为压缩包文件大小，条目总数未知；7-Zip 引擎先 `l -slt` 得到解压后总条目与总大小，再由后台 `scanStaging` 每 250ms 扫描 staging 目录统计已写出条目/字节；`percent` 运行中封顶 99，成功置 100，分析阶段 `totalBytes=0` 客户端显示不确定进度条。同步接口 `POST /files/extract` 保留兼容旧客户端（内部 task=null，零进度开销）；Web/桌面/Android 解压弹窗轮询间隔约 350-400ms 并展示进度条与百分比/大小/条目文本；桌面端 `AppState.extractArchive(entry, password, onProgress)` 回调 `ExtractTaskView`；Android 端 `AppViewModel.extractProgress: StateFlow<ExtractTaskView?>` + `clearExtractProgress()`，弹窗改由 `viewModel.extractArchive` 驱动；Flutter 端 `AppModel.extractArchive` 返回 `ExtractOutcome`（SUCCESS/FAILED/CANCELLED）并支持 `cancelExtract()` 与 3 次轮询容错，`dialogs.dart` 的 `_ExtractDialog` 按阶段展示输入/进度（真实百分比、条目与大小、目标文件夹、已用时、取消解压）/成功（打开文件夹）/失败（内联错误、保留密码重试），运行中 `PopScope` 阻止返回键误关。测试见 `ArchiveExtractApiTest` 与 `ArchiveExtractCancelApiTest`（真实取消、清理 staging、完成后取消不改变结果）。

### 6.11 统一元数据库与 PostgreSQL 支持（2026-12-26）

- **数据源**：`DatabaseConfiguration` 创建唯一 `metadataDataSource` 与 `MetadataDatabase`（包装 Hikari + JdbcTemplate + 方言）。SQLite 路径解析：`file-hub.database.sqlite.path` 显式配置 > `store.type=default`（旧值 sqlite/h2）的 `store.sqlite.path` > `store.type=h2` 的 `store.h2.path + "-meta.db"` > `./metadata/file-hub-meta.db`。PostgreSQL 必须配置 `file-hub.database.url`，用户名/密码/连接池来自 `file-hub.database.*`。
- **表结构**：`SchemaMigrator` 版本迁移（v1 baseline、v2 auth、v3 download_link、v4 favorites_and_trash、v5 audit_log），版本记录在 `metadata_schema_version`。SQLite 自增用 `INTEGER PRIMARY KEY AUTOINCREMENT`，PostgreSQL 用 `BIGSERIAL PRIMARY KEY`；用户名唯一索引用 `LOWER(username)` 表达式索引（两种数据库通用）；插入返回主键统一走 `MetadataDatabase.insertReturningId`（PostgreSQL `RETURNING id`）。新增表/列时在 `SchemaMigrator` 追加新版本，不要改已发布版本。
- **旧数据导入**：`LegacyDataImporter` 在元数据库初始化后自动执行（幂等：目标表为空才导入，原文件保留）：`auth.db` → auth_* 表（PostgreSQL 导入后 `setval` 重置序列）；旧 `store.sqlite.path` 的 `download_link` → `download_link`；`favorites.json` → `favorite`。回收站旧 `meta.json` 由 `TrashService` 按根目录首次访问时惰性导入 `trash_item`。
- **回收站存储**：`trash_item` 为元数据主存储，`TrashService` 同时写 `meta.json` 作为降级备份；`payload` 文件保持在 `根/.file-hub/trash/<id>/payload`。`list`/`find` 时清理缺失 payload 的数据库行；删除/还原/永久删除/清空/过期清理都同步数据库。
- **一次性迁移命令**：配置 `file-hub.migration.source=<SQLite 元数据库路径>` 时 `MetadataMigrationRunner` 启动后把源库所有表数据复制到当前目标元数据库（支持 `file-hub.migration.dry-run=true` 只统计），目标表非空拒绝执行；完成后退出进程。命令示例见 README。
- **保留文件形式的数据**：共享文件、缩略图/封面及 `thumbnail.directory` 下的两个 SQLite 元数据、动态共享目录 YAML、回收站 payload、客户端更新包与元数据（`metadata/updates`）不并入统一元数据库。

### 6.12 审计日志与存储面板（2026-12-26）

- **表结构**：`SchemaMigrator` v5 `audit_log`（`id` 自增主键、`occurred_at` 毫秒、`actor`、`actor_role`、`action`、`root`、`path`、`target`、`outcome`、`detail`、`client_ip`；索引 `occurred_at/action/actor/root`）。`MetadataMigrator.TABLES` 已包含该表，旧源库缺表按空表处理。
- **AuditService**：`record(action, root, path, target, outcome, detail)` 自动解析当前登录用户（认证关闭为 `default/SYSTEM`）；`recordAs(...)` 用于登录成功/失败等尚无会话场景；`outcome` 取值 `SUCCESS`/`FAILURE`/`DENIED`；`clientIp` 优先 `X-Forwarded-For` 首段，其次 `X-Real-IP`，最后 `remoteAddr`；写入失败仅告警不影响业务。新增敏感操作时在对应控制器调用 `AuditService.record`（遵循“谁变更谁记录”，不要放进 Service 以免内部调用重复记录）。
- **已挂钩操作**：`AuthController`（LOGIN/LOGOUT/KEY_LOGIN/PASSWORD_CHANGE/KEY_REGISTER/KEY_DELETE）、`AdminUserController`（USER_CREATE/UPDATE/DELETE/RESET_PASSWORD/CLEAR_KEYS、PERMISSION_UPDATE）、`AdminFileController`（FOLDER_CREATE、FILE_DELETE/RENAME/MOVE/COPY/ARCHIVE，批量操作逐项记录成功与失败）、`AdminUploadController.complete`（FILE_UPLOAD）、`TrashController`（TRASH_RESTORE/PURGE/EMPTY）、`ShareController`（SHARE_CREATE/REVOKE）、`AdminRootController`（ROOT_CREATE/UPDATE/DELETE）、`AppUpdateController`（APP_UPDATE_PUBLISH/META/DELETE）、`AuditController.clear`（AUDIT_CLEAR）。
- **查询与清理**：`GET /api/admin/audit`（仅管理员，`action/actor/root/outcome/from/to/keyword/page/size`，`size` 最大 200，`keyword` 模糊匹配 user/root/path/target/detail，`LIKE` 通配符已转义）；`DELETE /api/admin/audit[?before=毫秒]` 清空后补记一条 AUDIT_CLEAR；`AuditLogCleanupJob` 按 `file-hub.audit.retention-days`（`<=0` 不清理，默认 90 天）随 `file-hub.cleanup.cron` 清理。
- **存储面板**：`StorageStatsService` 遍历各共享根（跳过根下 `.file-hub`，回收站单独统计 `trashSize/trashFiles`，不跟随符号链接，不可访问路径跳过；不存在的共享根 `available=false`），输出各根及汇总的 `size/files/directories/types`（类型使用 `FileTypes.classify`：image/video/audio/document/archive/other）、磁盘 `freeSpace/totalSpace` 与全局最大 10 个文件；结果按 `file-hub.storage.cache-seconds`（默认 60 秒）缓存，`GET /api/admin/storage/overview?refresh=true` 强制重算；仅管理员可访问。
- **Web**：`frontend/src/App.vue` 顶栏次级入口统一收进「系统设置」下拉菜单：文件工具（回收站、分享链接）、系统管理（用户与权限、存储概览、数据备份、审计日志、客户端更新）、账号与安全（登录密钥、退出登录）；无认证时隐藏账号与用户管理，普通用户只保留文件工具与账号入口。菜单支持点击外部关闭、Esc 关闭并恢复焦点、方向键/Home/End 导航；`adminApi.storageOverview / audit / clearAudit` 保持不变；`AppIcon.vue` 新增 `settings`、`chevronDown` 图标。注意 `.topbar` 不要加 `backdrop-filter`，否则 Chromium 会裁剪顶栏内部的下拉菜单绘制区域。UI 2.0 主题层（`theme.css`）因此改用高不透明度纯色顶栏。

## 7. HTTP 接口速查

| 方法 | 路径 | 说明 |
|---|---|---|
| `POST` | `/api/auth/login` | 登录 `{username,password}` → `{token,expiresAt,user}`，同时写 `FILE_HUB_SESSION` Cookie；`GET /api/auth/status` 公开判断是否开启/已登录；`POST /api/auth/logout`；`POST /api/auth/change-password` |
| `GET/POST/DELETE` | `/api/auth/keys`、`/api/auth/keys/{id}` | 已登录用户查看/绑定/移除自己的登录密钥；`POST {name?, publicKey}`（标准 Base64 X.509 SPKI DER，201，不回显公钥）；每用户最多 20 把、名称 ≤64 字符默认“未命名设备”；SHA-256 指纹全局唯一（重复/跨用户 409） |
| `POST` | `/api/auth/keys/challenge`、`/api/auth/keys/login` | 公开端点；挑战 `{username,keyId}` → `{challengeId,challenge,expiresAt}`（120 秒一次性，每用户名最多 5 个）；登录 `{username,keyId,challengeId,signature}`（`SHA256withECDSA` ASN.1 DER Base64）→ 与密码登录相同 Token/Cookie，会话记录 `auth_method=KEY` 与 `key_id`；错误 401、禁用 403 |
| `GET/POST` | `/api/admin/users` | 管理员用户列表/新建；`PUT/DELETE /api/admin/users/{id}`、`POST /api/admin/users/{id}/reset-password`、`PUT /api/admin/users/{id}/permissions`、`DELETE /api/admin/users/{id}/keys`（清除该用户全部密钥及 KEY 会话）；认证关闭时 404 |
| `GET/PUT/DELETE` | `/api/admin/roots`、`/api/admin/roots/options` | 认证开启时普通用户仅见有 `READ` 的目录且隐藏路径；动态目录选项/增删改要求管理员 |
| `GET/HEAD` | `/api/admin/files/content`、`/api/admin/files/thumbnail` | 只读媒体端点额外允许 `?access_token=<token>` query token（供桌面 VLC/Coil 无法加 Header 时使用）；其余接口只接受 Bearer/Cookie |
| `POST` | `/api/download-links` | 登记下载短链；`X-API-Key`；认证开启时有效 API Key 可信放行，否则要求登录且目标目录有 `READ`；请求 `{root?, path, fileName?, md5?, ttlSeconds?}`；返回 `{code, url, expireAt}`，201 |
| `HEAD/GET` | `/d/{code}` | 短链下载/探测；支持单段 Range/If-Range；`HEAD` 返回长度与基础头 |
| `GET` | `/admin`、`/admin/` | 管理页面（`/admin` 302 到相对地址） |
| `GET` | `/api/admin/roots` | 共享目录列表（含 `source=static/dynamic`、`editable`、`missingPolicy`） |
| `GET` | `/api/admin/roots/options` | 动态开关与配置文件路径 |
| `POST/PUT/DELETE` | `/api/admin/roots`、`/api/admin/roots/{name}` | 动态目录增/改/删；关闭开关时 403，静态目录 403；返回 `RootChangeResult`（含失效链接数、清理上传会话数、警告） |
| `GET` | `/api/admin/files` | 浏览/搜索：`root, path, keyword, scope, sort(name/size/lastModified/type), order, fileType, minSize, maxSize, modifiedAfter, modifiedBefore, page, size` |
| `POST` | `/api/admin/directories` | 新建目录；已存在 409 |
| `DELETE` | `/api/admin/files` | 删除文件或空目录（`root, path, recursive?`，默认 `recursive=false`）；`recursive=true` 递归删除文件夹及内容；删除文件级联清理缩略图/封面元数据 |
| `POST` | `/api/admin/files/batch-delete` | 批量删除 `{items:[{root,path}], recursive?}`，最多 1000 项；先整体校验权限（越权整体 403）再逐项删除，返回 `{deleted, failed}` |
| `HEAD/GET` | `/api/admin/files/download` | 管理页附件下载（attachment + Range） |
| `HEAD/GET` | `/api/admin/files/content` | 内联内容（inline + Range + ETag），图片查看器/视频播放器/Android 依赖 |
| `GET` | `/api/admin/files/thumbnail` | 图片/视频缩略图（JPEG，`root, path, size`） |
| `GET` | `/api/admin/files/thumbnail/meta` | 视频封面元数据：`status/width/height/frameTimeSeconds/customTime/generatedAt`，无记录 `MISSING` |
| `POST` | `/api/admin/files/thumbnail/refresh` | 强制重抽视频封面：`{root, path, timeSeconds?}`；空值自动、指定秒数手动并持久化；失败保留已有可用封面 |
| `POST` | `/api/admin/uploads` | 初始化上传 `{root, targetPath, fileName, size, overwrite?}`，201 |
| `GET` | `/api/admin/uploads/{uploadId}` | 查询上传会话进度 |
| `PUT` | `/api/admin/uploads/{uploadId}/parts/{partNumber}` | 上传原始分片，`partNumber` 0 开始 |
| `POST` | `/api/admin/uploads/{uploadId}/complete` | 完成合并；缺片/冲突 409 |
| `DELETE` | `/api/admin/uploads/{uploadId}` | 取消并删除临时会话，204 |

统一错误响应 `ApiError{code, message, timestamp}`：

- 400 `BAD_REQUEST`：参数/路径非法；401 `UNAUTHORIZED`：API Key 无效；403 `FORBIDDEN`：动态关闭/静态目录只读；404 `NOT_FOUND`：短链/文件/目录/会话不存在；409 `CONFLICT`：重名/缺片/覆盖冲突；410 `FILE_CHANGED`：短链对应文件大小变化；413 `PAYLOAD_TOO_LARGE`：超大小/分片数过多；415 `UNSUPPORTED_MEDIA_TYPE`；405 `METHOD_NOT_ALLOWED`；500 `OPERATION_FAILED`。
- JSON 请求体格式错误统一返回 400；未捕获异常当前由容器/默认行为处理，如需统一封装可加 handler 并补测试，但不要改变已有业务错误码。

---

## 8. 配置速查

配置文件：`src/main/resources/application.yml`。所有项都支持 Spring Environment 覆盖（`FILE_HUB_*`、`SERVER_PORT`、`SPRING_DATA_REDIS_*` 等）。

| 配置 | 默认 | 备注 |
|---|---|---|
| `server.address` / `server.port` | `0.0.0.0` / `22222` | 单端口代理时建议 `SERVER_ADDRESS=127.0.0.1`；`SERVER_PORT` 可覆盖端口 |
| `file-hub.base-url` | 空 | 对外短链前缀（含 Nginx 前缀），留空按请求/转发头生成 |
| `file-hub.api-token` | `change-me` | 登记接口 `X-API-Key`；生产必须改；未配置时拒绝所有登记；认证开启时仍可免登录登记 |
| `file-hub.auth.enabled` | `false` | 认证总开关；关闭时保持原有开放行为 |
| `file-hub.auth.db-path` | `./data/auth.db` | 旧认证 SQLite（用户、权限、会话、公钥）；统一元数据库 `auth_user` 为空时首次启动自动导入 |
| `file-hub.auth.session-ttl` | `7d` | 登录 Token/Cookie 有效期 |
| `file-hub.auth.bootstrap-admin-username` / `bootstrap-admin-password` | `admin` / 空 | 首次无用户时创建管理员；开启认证但密码为空会启动失败 |
| `file-hub.database.type` | `sqlite` | `sqlite` / `postgresql`；统一元数据库（认证、下载记录、收藏、回收站） |
| `file-hub.database.url` / `username` / `password` | 空 | PostgreSQL JDBC URL 与账号密码（`type=postgresql` 时必填 URL） |
| `file-hub.database.sqlite.path` | 空 | 统一元数据 SQLite 文件；留空时按 store.type 兼容旧路径，默认 `./metadata/file-hub-meta.db` |
| `file-hub.store.type` | `default` | 下载链接统一使用元数据库 `download_link` 表（旧值 sqlite/h2 兼容）；`redis` 走 Redis |
| `file-hub.store.redis.key-prefix` | `file-hub:link:` | 旧部署迁移可指回 `download:link:` |
| `file-hub.store.sqlite.path` | `./metadata/ds-link.db` | 旧 SQLite 下载库路径；未配 `database.sqlite.path` 时作为元数据文件，旧 `download_link` 自动导入 |
| `file-hub.roots[]` | `local -> ./data/files` | 静态目录，可配多组；根目录名唯一、路径唯一；`missing-policy` 可单独覆盖 |
| `file-hub.roots-missing-policy` | `fail` | `fail` / `create` / `ignore` |
| `file-hub.dynamic-roots.enabled` | `false` | 动态目录总开关；关闭时不读不写配置文件，管理接口 403 |
| `file-hub.dynamic-roots.file` | `./config/dynamic-roots.yml` | 相对进程工作目录；目录不可用/配置损坏启动失败 |
| `file-hub.expire.default-ttl` | `24h` | 登记默认 TTL |
| `file-hub.expire.max-ttl` | `7d` | 登记 TTL 上限 |
| `file-hub.code.length` | `10` | Base62 短码长度 4–32 |
| `file-hub.stream.buffer-size` | `64KB` | 1KB–8MB；下载循环缓冲区 |
| `file-hub.stream.enable-speed-limit` / `bytes-per-second` | `false` / `0` | 单连接限速；开启时必须 >0 |
| `file-hub.upload.enabled` | `true` | 上传总开关 |
| `file-hub.upload.chunk-size` | `32MB` | 1MB–256MB；Nginx `client_max_body_size` 必须略大 |
| `file-hub.upload.max-file-size` | `1024GB` | 单文件上限，不能小于 chunk-size |
| `file-hub.upload.session-ttl` | `7d` | 未完成会话按最后活动时间保留 |
| `file-hub.cleanup.enabled` / `cron` | `true` / `0 */10 * * * *` | 短链+上传清理任务 |
| `file-hub.thumbnail.enabled` | `true` | 封面开关 |
| `file-hub.thumbnail.scan-on-startup` | `true` | 启动后台扫描预生成与清理 |
| `file-hub.thumbnail.directory` | `./metadata/thumbnails` | 图片 `images/` + `image-metadata.db`、视频 `covers/` + `metadata.db` 根目录 |
| `file-hub.thumbnail.size` | `320` | 持久化封面最大边长，小尺寸请求缩放复用 |
| `logging.file.path` | `./logs` | 也可用 `FILE_HUB_LOG_PATH` |
| `spring.data.redis.host/port/password/database` | `localhost` / `6379` / 空 / 默认 | 密码用 `SPRING_DATA_REDIS_PASSWORD` |

配置校验在 `StartupConfigValidator` 和 `RootPathRegistry` 构造阶段执行，出错要快速失败并给出明确中文信息；新增配置必须同时更新 `FileHubProperties`、`application.yml`、README 和测试。

---

## 9. 测试地图与验收口径

测试基类 `AbstractFileHubApiTest` 用集成测试覆盖三种存储的公共行为；`SqliteFileHubApiTest`、`RedisFileHubApiTest` 分别设置存储；`SyncFileHubApiTest` 专门验证慢速下载不会被异步超时截断；`ForwardedUrlApiTest` 验证代理转发头生成 URL；其余测试按功能命名（见第 5 节表格）。

最低验收：

1. 改后端：`mvn clean test`（默认 127 个：11 个 Redis + 2 个 PostgreSQL 条件测试跳过、114 个通过，0 失败）；动到 Redis 或存储层时再用 Redis 跑全量，确认 Redis 相关测试全部执行（本机未安装 ffmpeg 时 `FfmpegFrameExtractorTest` 自动跳过）；改认证/权限必须跑 `AuthApiTest`（含公钥绑定与挑战登录测试 `publicKeyEnrollmentAndChallengeLoginWork`）。本地 `application.yml` 若把 `file-hub.auth.enabled` 改为 `true`，跑旧测试时可临时设置环境变量 `FILE_HUB_AUTH_ENABLED=false` 保持开放模式基线。
2. 改前端：`cd frontend && npm run build`，检查静态资源生成，再 `mvn package -DskipTests`；页面冒烟（电脑 + 手机视口，至少检查分页/虚拟滚动/搜索/卡片切换/上传队列）。
3. 改 Android：`gradlew clean :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`，Lint 0 errors 0 warnings；用 `aapt dump badging` 核对包名、版本、入口 Activity；涉及媒体/手势/返回键要真机或模拟器手动验证。
4. 涉及打包/代理/动态目录/上传完成/缩略图删除等跨模块行为，补对应集成测试，不靠只测单个 Service。
5. 每次功能完成：更新 README / 本文相关段落 → 构建 JAR / APK / jpackage（按改动范围）→ 需要时复制 APK 到 `data/files/` → Git 提交，工作区保持干净。

---

## 10. 修改或新增功能时的注意事项、踩过的坑

1. **不要做全局文本替换**：历史上把 `download-service` 重命名为 `file-hub` 时，全局替换 `download.` / `/download` 差点/曾经误伤 `download.statusCode()`、`/files/download` 接口、`download:link:` 迁移配置、README 迁移说明。改包名/名称要用精确模式并检查 diff。
2. **不要在 `mvn clean` 期间把日志重定向到 `target/` 文件**（Windows 上 clean 会因占用删不掉自己重定向的日志而失败）；验证日志放临时目录。
3. **不要修改 `spring.servlet.multipart.enabled=false`**，也不要在下载/上传链路引入 `byte[]` 全量缓冲；大文件是核心场景。
4. **不要按客户端本地时间/大小缓存业务状态**：后端以共享目录真实文件为准，短链只在登记时保存大小，下载时大小不符要 410；文件替换后必须重新登记。
5. **不要忘记清理联动**：删除文件/空目录、动态根目录改删、上传覆盖、启动扫描都涉及缩略图元数据和临时上传目录；只删业务文件会造成孤立封面或残留失败状态。
6. **不要在锁外改 `RootPathRegistry` 快照或绕过读写锁**；动态目录变更期间不要让新请求看到半更新状态。
7. **不要假设只有单个共享目录或只有 `local`**：测试里有 `rootA`/`rootB`，Web 与 Android 都把所有共享目录挂在虚拟根目录 `/` 下；默认根名 `local` 只是默认配置。前端/Android 的 localStorage/设置里不要写死 `local`；也不要在虚拟根 `/` 允许上传/新建/删除共享目录条目（根管理仍走「管理目录」界面/接口）。
8. **不要破坏旧部署迁移兼容**：README 迁移说明中 `download:link:`、`./data/download.db`、`./data/download`、`DOWNLOAD_*` 等旧名称是给已有部署看的，不要清理掉这些说明文字。
9. **不要忽略代理前缀**：任何新增的 API 调用、静态资源引用、下载 URL 生成都要兼容 `X-Forwarded-Prefix` / `base-url`；前端 API 用相对路径，不要写死 `/api/...` 根路径（当前 `api.js` 已按此处理）。
10. **不要改变 Android 返回键/手势语义**：查看器返回关闭、目录返回上级、根目录确认退出；媒体控制层默认隐藏、单击显示、双击播放/暂停。用户已经明确提过这些 bug，回归会被认为严重。
11. **不要在 Android 上恢复完成 Snackbar 或去掉异常角标**；传输完成要静默，异常置顶角标提示；自动清理开关持久化。
12. **不要把缩略图数据放到内存或链接存储的库里**；重启后应能复用 `image-metadata.db` / `metadata.db`，删除源文件后不能留下可命中的旧缓存（除非源大小/时间变化触发重建）。图片与视频的删除/改目录/扫描联动都要同时覆盖。
13. **前端源码改了要重新 build 并提交 `static/admin` 产物**，否则 JAR 里还是旧页面；不要只提交 `frontend/src` 就认为页面生效。
14. **Android 包名/版本变更要同步检查**：`build.gradle.kts` 的 `namespace`、`applicationId`、`versionName`、`versionCode`、`proguard-rules.pro`、SharedPreferences 兼容性、README 和 aapt badging；新包名是独立应用，旧版数据不会迁移。
15. **不要提交运行时文件**：`data/`（含 `data/files`、数据库、上传分发 APK）、`config/`、`logs/`、`target/`、`build/`、`android-client/app/build`、`local.properties`、`.idea`、`.openidea`、`frontend/node_modules` 均被 `.gitignore` 忽略；只提交源码、配置模板、静态构建产物与文档。
16. **与用户沟通约定**：默认中文、简洁给结论和可执行步骤；用户偏好“直接做完并验证”，功能完成通常会重建 JAR/APK、更新 README、Git 提交。调试接口被拦截时如临时使用 `@OpenAPI` 标记，用完必须删除，不能留在提交里；联调测试产生的推送日志记录保留供用户查看，不要清理。
17. **认证改动注意**：`AuthService` 不透明 Token 仅存 SHA-256，Cookie 必须保持 `HttpOnly`/`SameSite=Lax`/`Path=contextPath`；`AuthFilter` 放行路径（`/`、`/admin/**`、`/api/auth/status`、`/api/auth/login`、`/api/auth/keys/challenge`、`/api/auth/keys/login`、`/d/**`、`/api/download-links` 等）不要误拦静态资源；`/api/auth/keys` 本身必须要求已登录会话，不能放行；新增 `/api/admin/**` 接口必须调用 `PermissionService.requireRootPermission(...)`，上传会话要从 `uploadService.getSession(uploadId).root()` 取真实 root 再校验防止跨目录越权；用户管理要保留「不能删除/禁用/降级当前登录用户」「不能移除最后一个启用的管理员」「禁用/重置密码清理 session」规则；`/api/admin/roots` 对普通用户必须隐藏真实路径；媒体 query token 仅限 `GET /api/admin/files/content` 与 `GET /api/admin/files/thumbnail`，不要扩大到其它接口；三端都要处理 401 回登录页，登录页在 `auth.enabled=false` 时不能出现。公钥登录约束：算法保持 `EC-P256-SHA256`（不要改用 Ed25519，Android minSdk 29 兼容性）；签名原文保持 `file-hub-key-login-v1\n<challengeId>\n<challenge>` UTF-8 无末尾换行；挑战缓存 `ConcurrentHashMap` 中一次性消费、120 秒过期、每用户名最多 5 个；未知用户名/密钥也返回随机挑战避免探测；删除密钥必须同时删除该 `key_id` 的 KEY 会话，删除用户/清除密钥要同步清理 `auth_user_key`；`auth_session` 旧库启动时自动补 `auth_method`/`key_id` 列。桌面端登录密钥（`data/LoginKeyCrypto.kt` + `SettingsStore.loginKeys`，PKCS#8 存本机配置，兼容旧 `loginKey` 自动迁移）与安卓端（`data/AndroidKeyStoreCrypto.kt` + SharedPreferences JSON `login_keys_json`，兼容旧单密钥字段迁移，私钥在 Android Keystore 不可导出）同一客户端支持保存同一服务器下多个用户密钥（按 `serverUrl+username` 匹配，每个用户保留一把当前密钥；切换账号密码登录只自动绑定当前账号，不覆盖其他账号，`autoKeyBindSkipped` 按 `serverUrl|username` 以集合/列表保存主动移除或清理过的账号，避免多账号清理后普通密码登录把密钥重新自动建回来）；客户端不展示密钥明细弹窗，也不在顶栏放密钥入口；只在设置页 `ServerConfigScreen`（认证开启且已登录时）提供「清理免密登录」，确认后调用 `clearAllLoginKeys()`：遍历删除当前账号在服务端的全部密钥、清除本机当前服务器的全部密钥、注销 Android Keystore 别名并为这些账号标记跳过自动绑定；服务端删除失败时仍清理本机并在结果消息中提示失败数量；安卓端登录页为两态（`LoginScreen.kt`）：本机当前服务器存在免密密钥时默认展示「免密登录」账号列表（`localKeys` 按 `LocalLoginKey.lastUsedAt` 倒序，行内显示用户名与「本机 · 上次使用 X 月 X 日」，点账号直接 `loginWithKey(username)`，行内可移除本机记录调用 `clearLocalLoginKeyRecord`，底部「使用其他账号登录」切到密码表单），无密钥时直接展示用户名+密码表单（不出现免密入口空列表）；密码表单输入已保存免密的用户名时行内提示「已为 xx 开启免密登录」+「直接进入」并隐藏「记住我」，未命中时显示「在此设备记住我」勾选（默认取 `shouldRememberAccount(username)`，即 `autoKeyBindSkipped` 内的账号默认不勾）；`login(username, password, rememberDevice)` 第三参已由 `forceAutoBind` 改为 `rememberDevice` 语义：为 true 时 `force=true` 自动绑定并清除跳过标记，为 false 时不绑定并把该账号写入 `autoKeyBindSkipped`；每次密码或密钥登录成功都会更新该账号的 `lastUsedAt`；列表只展示账号与上次使用时间，不展示指纹/keyId 明细；桌面端登录页仍是旧的「密码框下方免密登录勾选」交互（勾选后按用户名匹配密钥，有则免密、无则密码登录并强制绑定），尚未同步；桌面端用户名/密码框按回车提交登录（`onPreviewKeyEvent` 监听 Enter/NumPadEnter），安卓端软键盘用户名 Next 聚焦密码框、密码 Done 提交登录；`loginWithKey` 必须显式用户名，不能再默认取唯一密钥；密钥登录返回“用户名或密钥无效”且为 401 时只清除对应用户的本机失效记录，不影响其他账号；Web 仍提供密钥管理但不提供密钥登录，客户端不再提供密钥明细列表；测试用 `AuthApiTest.publicKeyEnrollmentAndChallengeLoginWork` 覆盖。
18. **已知过时/待改小项**：README 中个别示例 APK 文件名可能仍是旧版本号，以 `android-client/app/build.gradle.kts` 当前版本为准；README 提到的 `deploy/nginx-file-hub.conf.example` 文件当前不在仓库，代理配置以 README 内嵌片段为准（如顺手修复这两处，属允许的文档维护，不要顺手改业务逻辑）。

---

## 11. 典型任务开工清单

### 改后端接口/业务

1. 先读本文第 6、7、8 节和对应 Controller/Service；改动涉及存储则同时看三种 Store 实现。
2. 确认是否需要更新 Web 和 Android 调用（它们可能依赖字段/状态码/分页结构）。
3. 先补/改测试，再实现；涉及并发/锁/清理路径要覆盖异常回滚。
4. `mvn clean test`；必要跑 Redis 全量；`mvn package` 产出新 JAR。
5. 更新 README 接口/配置说明和本文如有变化，提交 Git。

### 改 Web 页面

1. 读 `frontend/src/App.vue` 相关片段、`api.js`、`uploadStore.js`、`styles.css` 对应样式；先 Grep 不要全读。
2. 保持 API 相对路径、响应式布局、虚拟滚动/分页、可访问性（已有 `aria-label`/键盘处理不要删）。
3. `npm run build` → 检查 `src/main/resources/static/admin/index.html` 与 `assets/` 更新 → `mvn package`。
4. 用桌面 + 手机视口手动验证关键路径；更新 README/本文；提交。

### 改 Android 客户端

1. 读 `FileHubApi.kt` / `ApiClient.kt` / `Models.kt` / 对应 Screen + `AppViewModel.kt` 相关片段；先确认后端现有接口。
2. 保持 Compose Material3 风格、列表/卡片视图、缩略图占位、下拉刷新、返回键语义、传输任务持久化与静默规则。
3. `gradlew clean :app:testDebugUnitTest :app:lintDebug :app:assembleDebug`；真机验证媒体/手势/上传下载/外观。
4. 升版本（`appVersionName` + `appVersionCode`），复制带版本 APK 到 `data/files/`；更新 README/本文；提交。

### 改打包/部署

1. 读 `packaging/README.md` 和对应平台脚本；保持显式参数约定，不再依赖环境变量选择 JDK/JAR。
2. 优先使用已构建好的 JAR 验证打包，不在脚本里默认现场编译；同步更新 `packaging/windows-service` 文档（WinSW 用法、日志关闭说明、服务安装/卸载/启停）。
3. Windows 提权/服务注册操作前确认用户意图；改完至少验证 app-image 启动、页面 `/admin/`、roots 接口与日志文件生成。
4. **本机部署路径固定为 `D:/app/file-hub/dist/`**（app-image 的 `file-hub.exe`、`app/`、`runtime/` 直接放在该目录下，`file-hub-service.xml` 的 `executable`/`workingdirectory` 固定指向它），**不要再按提交号新建 `dist/file-hub-main-<hash>/` 之类的子目录**；升级时先停服务或等用户重启后再覆盖旧文件，旧版本目录/残留文件统一移动到 `D:/app/file-hub/backup/`（专用备份目录）或直接删除；改动 `file-hub-service.xml` 前先在同目录留备份。