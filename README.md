# download-service

文件下载与管理服务：上游服务登记共享目录中的文件路径并拿到短链，外部用户通过短链下载；同时提供基于 Vue 3 的响应式管理页面，支持文件浏览、下载、新建/删除目录，以及超大文件分片断点上传（适配电脑、平板和手机）。支持：

- 映射记录存储可配置切换：Redis / SQLite / H2
- HTTP Range 断点续传（206 / 416 / If-Range / HEAD）
- 过期时间可配置：全局默认 TTL、上限 TTL、单次登记 `ttlSeconds`
- 多个共享目录（`download.roots`），登记时按 `root + 相对路径` 定位文件；共享目录不存在时可配置为阻止启动、自动创建或忽略，且支持每个目录单独覆盖策略
- 动态共享目录管理（可选开关）：`application.yml` 中的静态目录只读；开启后可在管理页面新增、修改、删除动态共享目录，配置持久化到本地 YAML，修改/删除时旧下载短链立即失效并清理未完成上传临时文件
- 同步流式输出（JDK 21 虚拟线程）+ 可选单连接限速
- 管理页面 `/admin/`：共享目录切换、面包屑浏览、新建文件夹、删除文件/空目录、文件直接下载（支持 Range）；大目录支持分页加载、虚拟滚动、搜索（当前目录 / 当前目录及子目录 / 所有共享目录及子目录）和排序（名称 / 大小 / 修改时间，升降序）
- 分片断点上传：原始请求体分片 PUT，不经过 multipart，支持乱序/重复分片、暂停、续传、失败重试、同名覆盖；单个文件上限默认 1TB（几百 GB 场景按需调整）

> **安全提示**：按当前需求，管理页面与 `/api/admin/**` 管理接口**未启用用户认证**，仅适合内网/受信任环境或由上层网关限制访问来源；生产环境暴露到公网前请增加认证与访问控制。原下载登记接口 `/api/download-links` 的 `X-API-Key` 鉴权保持不变。

## 环境要求

- JDK 21+（`spring.threads.virtual.enabled=true` 需要 JDK 21 及以上，推荐 24+）
- Maven 3.9+

## 配置

配置文件：`src/main/resources/application.yml`，所有项都支持环境变量覆盖。

| 配置项 | 说明 | 默认值 |
|---|---|---|
| `download.store.type` | 映射存储类型：`redis` / `sqlite` / `h2` | `redis` |
| `download.store.redis.key-prefix` | Redis key 前缀（key = 前缀 + 短码，Hash 结构） | `download:link:` |
| `download.store.sqlite.path` | SQLite 数据库文件 | `./data/download.db` |
| `download.store.h2.path` | H2 数据库文件前缀（生成 `.mv.db`） | `./data/download` |
| `download.roots[].name` / `path` | 共享目录名称（唯一）与绝对/相对目录路径（不存在时由缺失策略决定） | `local` -> `./data/files` |
| `download.roots[].missing-policy` | 可选，单个共享目录的缺失策略，覆盖全局 `download.roots-missing-policy`；不配置或留空则继承全局 | 继承全局 |
| `download.roots-missing-policy` | 共享目录不存在时的默认处理策略：`fail`（阻止启动）/ `create`（启动时自动创建目录）/ `ignore`（忽略该目录继续启动） | `fail` |
| `download.dynamic-roots.enabled` | 是否启用页面动态共享目录管理（新增/修改/删除）；关闭时管理接口拒绝写操作且不读不写动态配置文件 | `false` |
| `download.dynamic-roots.file` | 动态共享目录持久化配置文件；相对路径相对于进程工作目录 | `./config/dynamic-roots.yml` |
| `download.expire.default-ttl` | 登记未传 `ttlSeconds` 时的默认有效期 | `24h` |
| `download.expire.max-ttl` | 单条链接有效期上限，超过按上限截断 | `7d` |
| `download.code.length` | 短码长度（Base62 随机） | `10` |
| `download.stream.buffer-size` | 流式输出缓冲区 | `64KB` |
| `download.stream.enable-speed-limit` / `bytes-per-second` | 单连接限速开关与速率（字节/秒，0 表示不限速） | `false` / `0` |
| `download.api-token` | 注册接口鉴权 token，请求头 `X-API-Key` | `change-me` |
| `download.base-url` | 对外短链前缀（含 Nginx 路径前缀，如 `https://host:8443/download`）；为空时按当前请求与 `X-Forwarded-*` 自动生成 | 空 |
| `download.upload.enabled` | 是否启用上传接口（上传清理任务也受 `download.cleanup.enabled` 控制） | `true` |
| `download.upload.chunk-size` | 上传分片大小，范围 1MB–256MB；Nginx `client_max_body_size` 必须大于该值 | `32MB` |
| `download.upload.max-file-size` | 单文件大小上限，必须大于等于 `chunk-size` | `1024GB` |
| `download.upload.session-ttl` | 未完成上传会话保留时间（从最后一次活动时间起算） | `7d` |
| `download.cleanup.enabled` / `cron` | SQLite/H2 过期记录清理任务与过期上传会话清理任务 | `true` / `0 */10 * * * *` |
| `logging.file.path` | 应用日志输出目录（由 `logback-spring.xml` 读取），相对路径相对于进程工作目录；可用环境变量 `DOWNLOAD_LOG_PATH` 覆盖 | `./logs/` |

服务端与代理相关的固定配置（`application.yml`）：

| 配置项 | 值 | 说明 |
|---|---|---|
| `server.address` | `${SERVER_ADDRESS:127.0.0.1}` | 默认只监听回环地址，由同机 Nginx 代理；代理在其他机器时设 `SERVER_ADDRESS=0.0.0.0` 并用防火墙限制来源 |
| `server.port` | `22222` | 内部端口，不对外暴露 |
| `server.request.header.forwarded.strategy` | `framework` | 解析 `X-Forwarded-For / Proto / Host / Prefix` |
| `server.request.header.forwarded.use-prefix` | `true` | 启用 `X-Forwarded-Prefix`，自动生成的短链才会带上 `/download` 前缀 |
| `spring.servlet.multipart.enabled` | `false` | 上传分片以原始请求体 PUT，不走 multipart，避免容器落盘临时文件 |

> 下载接口采用同步流式写出（请求线程为 JDK 21 虚拟线程），不经过 Spring MVC 异步请求，因此没有 `spring.mvc.async.request-timeout` 总时长限制，几百 GB 或低带宽长下载不会被应用层异步总超时截断；连接中断由客户端断开、Nginx 空闲超时和 TCP 超时控制。

应用日志由 `src/main/resources/logback-spring.xml` 配置，写入 `${logging.file.path}/download-service.log`（默认 `./logs/download-service.log`），同时输出到控制台。文件按天和单文件 10MB 滚动压缩，保留 7 天且总大小不超过 1GB。

共享目录不存在时的处理策略（全局默认 `fail`，每个目录可单独覆盖）：

```yaml
download:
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
- 优先级：`download.roots[].missing-policy` > `download.roots-missing-policy` > `fail`。例如全局配置为 `fail`，可以只给某个目录配置 `missing-policy: create`，不影响其他目录仍按 `fail` 阻止启动。
- 所有目录的配置（名称唯一性、`path`、全局及单目录策略）都会先完成校验，再创建目录，因此后续目录配置非法时不会留下前面目录被提前创建的副作用。
- 如果路径已存在但不是目录（例如指向普通文件），无论策略为何都会阻止启动，避免配置错误被静默吞掉。

切换存储示例（YAML 或环境变量）：

```yaml
download:
  store:
    type: sqlite
```

```powershell
$env:DOWNLOAD_STORE_TYPE = "h2"
```

> 多实例部署请使用 Redis；SQLite / H2 仅适合单实例部署（SQLite 连接池固定为 1，H2 为内嵌文件库）。
> 多实例部署时动态共享目录配置文件应放在各实例都能访问的共享存储上，或只在一个实例开启动态目录管理；页面修改只刷新当前实例内存，不会通知其它实例。

### 动态共享目录管理

开启后可在管理页面「管理目录」中维护动态共享目录；`application.yml` 的 `download.roots` 为静态目录，始终只读（页面修改/删除返回 403）。

```yaml
download:
  dynamic-roots:
    enabled: ${DOWNLOAD_DYNAMIC_ROOTS_ENABLED:false} # 默认关闭
    file: ${DOWNLOAD_DYNAMIC_ROOTS_FILE:./config/dynamic-roots.yml}
```

- 动态配置文件默认 `./config/dynamic-roots.yml`（相对进程工作目录），格式如下；文件由服务原子写入（临时文件 + 替换），请勿在服务运行时手工编辑：

```yaml
# 此文件由 download-service 管理页面维护，请勿在服务运行时手工修改
version: 1
roots:
  - name: media
    path: D:\data\media
    missing-policy: fail
```

- 开启时启动过程校验并加载动态配置：名称需满足 1–64 个字符（字母/数字/中文开头，可含 `_.-`），不能与静态目录或其它动态目录重名，路径规范化后不能重复，不能包含 `.download-service` 内部目录；不合法配置会阻止启动。动态目录缺失策略默认 `fail`，配置为 `ignore` 且目录缺失时启动跳过该目录并保留配置；`create` 时自动创建。
- 关闭动态开关时：启动不会读取或写入动态配置文件，页面只展示静态目录，`POST/PUT/DELETE /api/admin/roots/**` 返回 403，但静态目录浏览/下载/上传仍正常。
- 页面新增/修改动态目录时，目标目录必须立即可用：`fail` 要求目录已存在，`create` 自动创建，`ignore` 对本次新增/修改的目标目录缺失也会拒绝（返回 400）；其它已有动态目录若为 `ignore` 且缺失仍按忽略保留。
- 修改或删除动态目录时会在写锁内依次执行：校验并规划全部配置 → 按目录删除该目录的全部下载映射（旧短链立即 404，Redis/SQLite/H2 均支持）→ 清理旧目录 `.download-service/uploads` 下的未完成上传临时文件（之后查询/写入这些上传会话返回 404，临时目录清理完后移除内部目录）→ 原子写动态配置文件 → 切换内存目录快照。已开始的下载流不持锁，不受影响；共享目录内的业务文件不会被删除。
- 持久化失败时接口返回 500；旧映射/上传临时文件可能已清理，但旧目录快照继续生效，配置文件保持原状。成功响应包含 `invalidatedLinks`、`removedUploadSessions`、`warnings` 便于核对副作用。
- 多实例部署请注意：动态目录变更只更新当前实例，其它实例需重启或后续接入配置同步；SQLite/H2 只适合单实例部署，Redis 多实例共享映射时也需自行保证动态目录配置同步。

切换存储示例（YAML 或环境变量）：
> H2 连接串已设置 `WRITE_DELAY=0`，登记记录提交即同步落盘，进程异常退出后不会丢失已返回的短链；SQLite 依赖其默认同步提交保证持久化。
> 上游服务统一调用注册接口，不直接写 Redis，这样切换存储对上游无感。

## 接口

### 1. 登记下载链接

`POST /api/download-links`

请求头：`Content-Type: application/json`、`X-API-Key: <download.api-token>`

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

- 访问 `/admin/`（`:22222` 内部端口）或通过 Nginx 访问 `/download/admin/`；直接访问 `/admin` 会 302 重定向到 `/admin/`，兼容相对路径静态资源。
- 页面使用 Vue 3 + Vite 构建，产物位于 `src/main/resources/static/admin/`，已随应用 jar 打包，无需单独部署前端。
- 响应式布局：
  - **桌面端**（> 900px）：左侧共享目录栏 + 顶部路径面包屑 + 表格文件列表 + 右侧上传队列抽屉。
  - **平板/窄屏**（≤ 900px）：隐藏侧栏，顶部提供共享目录下拉选择，文件列表切换为卡片行（名称、大小/时间、操作）。
  - **手机端**（≤ 640px）：顶部精简为图标按钮，操作按钮占满工具栏，上传队列变为底部抽屉并适配安全区。
- 页面功能：切换共享目录、进入/返回目录、面包屑跳转、刷新、新建文件夹、删除文件或空文件夹（有确认弹窗）、下载文件（走 Range 下载端点）、上传文件/文件夹（自动按 `webkitRelativePath` 创建目标子路径）、上传队列管理（暂停/继续/取消/重试/覆盖并重试/选择原文件续传）、清除已完成任务。
- 动态目录管理：「管理目录」弹窗在所有屏幕尺寸可用；列出静态/动态目录、路径、缺失策略及动态配置文件路径。开关开启时可新增/编辑（名称、路径、缺失策略）和删除（内联确认并说明旧链接失效、上传任务清理、业务文件保留）；保存/删除中防重复提交，失败信息内联展示，操作后自动刷新目录列表与管理弹窗，删除当前所在目录后切换到剩余首个目录或空态，toast 汇总失效链接数、清理上传任务数与警告。开关关闭时只展示静态目录与开启提示，不提供写按钮。
- 大目录浏览：
  - 后端每次返回一页（默认 `size=200`，范围 1–500），页面滚动接近底部时自动加载下一页，底部显示「正在加载更多 / 加载更多 / 重试 / 已全部加载」。
  - 文件列表采用**虚拟滚动**：固定行高 64px，只渲染可视区域及上下少量缓冲行，即使目录有数万项，DOM 行数也保持稳定。
  - 搜索支持三种范围：`directory`（仅当前目录）、`subtree`（当前目录及子目录，跳过符号链接与 `.download-service` 内部目录）、`all`（所有共享目录及其子目录，跨共享目录结果显示 `root:/path`）；文件名子串匹配，大小写不敏感。
  - 排序支持 `name`（名称）、`size`（大小）、`lastModified`（修改时间），配合 `asc` / `desc` 切换升降序；目录始终排在文件前面，目录和文件组内分别按所选字段排序，同值项以名称/路径做稳定排序，保证翻页结果不重复、不遗漏。
  - 搜索范围内点击目录会切换到该目录所属共享目录并清空搜索；搜索结果的下载、删除操作均按结果自身的共享目录与路径执行。
- 上传队列保存在浏览器 `localStorage`（键 `download-service-upload-tasks-v1`），刷新后可按 `uploadId` 查询服务端已上传分片恢复；若原文件未重新选择则提示「选择文件续传」，校验文件名和大小一致后继续上传缺失分片。

前端开发/构建：

```powershell
cd frontend
npm install
npm run build       # 输出到 ../src/main/resources/static/admin
npm run dev         # 可选：http://localhost:5173，/api 与 /d 代理到 127.0.0.1:22222
```

修改前端后重新执行 `npm run build`，再执行 Maven 打包即可将新页面打进 jar。

### 管理接口（无认证）

所有管理与上传接口位于 `/api/admin/**`，当前不校验身份，请仅在受信任网络使用。

| 方法 | 路径 | 说明 |
|---|---|---|
| `GET` | `/api/admin/roots` | 返回当前可用共享目录 `[{name, path, source, editable, missingPolicy}]`；`source` 为 `static`/`dynamic`，仅动态目录 `editable=true` |
| `GET` | `/api/admin/roots/options` | 返回 `{dynamicEnabled, dynamicRootsFile}`，页面据此展示开关状态与配置文件路径 |
| `POST` | `/api/admin/roots` | 新增动态目录：`{name, path, missingPolicy?}`，成功 `201`；动态关闭返回 `403`，参数/策略/缺失目录校验失败 `400`，重名/路径冲突 `409`；响应含 `action=created`、`root`、`invalidatedLinks`、`removedUploadSessions`、`warnings` |
| `PUT` | `/api/admin/roots/{name}` | 修改动态目录：`{path, missingPolicy?}`；成功 `200`，旧链接与旧目录未完成上传会被清理；静态目录 `403`，不存在 `404`，参数/缺失目录 `400`，路径冲突 `409` |
| `DELETE` | `/api/admin/roots/{name}` | 删除动态目录，成功 `200`，旧链接立即失效且清理旧目录未完成上传临时文件，业务文件保留；静态目录 `403`，不存在 `404` |
| `GET` | `/api/admin/files` | 分页浏览/搜索目录。查询参数：`root`、`path`（目录路径，默认空）、`keyword`（文件名关键字，默认空）、`scope=directory\|subtree\|all`（默认 `directory`）、`sort=name\|size\|lastModified`（默认 `name`）、`order=asc\|desc`（默认 `asc`）、`page`（默认 `0`）、`size`（默认 `200`，范围 1–500）。返回 `{root, path, entries:[{root, name, path, type, size, lastModified}], page, size, total, hasMore, keyword, scope, sort, order}`；`scope=all` 时不要求 `root`，响应 `root`/`path` 为空串，条目携带所属 `root`；目录优先排序，内部目录 `.download-service` 不可见；`page<0`、`size` 越界或非法枚举参数返回 `400` |
| `POST` | `/api/admin/directories` | 请求体 `{root, path}` 创建目录，成功 `201`，已存在返回 `409`；创建时校验父目录真实路径，防止符号链接逃出共享目录 |
| `DELETE` | `/api/admin/files?root=&path=` | 删除文件或**空目录**，成功 `204`，非空目录返回 `409` |
| `GET` / `HEAD` | `/api/admin/files/download?root=&path=` | 直接下载共享目录内文件，支持与 `/d/{code}` 相同的 `Range`（单段）、`If-Range`、`HEAD` 语义 |
| `POST` | `/api/admin/uploads` | 初始化上传：`{root, targetPath, fileName, size, overwrite?}`；`targetPath` 不存在时自动创建，`overwrite` 默认 `false`；目标已存在且不覆盖返回 `409`，超出 `max-file-size` 返回 `413` |
| `GET` | `/api/admin/uploads/{uploadId}` | 查询上传会话与已上传分片；不存在/已过期/已完成返回 `404` |
| `PUT` | `/api/admin/uploads/{uploadId}/parts/{partNumber}` | 上传分片，`partNumber` 从 0 开始，`Content-Type: application/octet-stream`，请求体为分片原始字节；长度必须与该分片预期长度一致，重复上传同一分片幂等成功 |
| `POST` | `/api/admin/uploads/{uploadId}/complete` | 合并并原子移动到目标路径；缺片或目标冲突返回 `409` |
| `DELETE` | `/api/admin/uploads/{uploadId}` | 取消上传并清理临时会话，成功 `204` |

上传实现要点：

- 会话目录位于 `<root>/.download-service/uploads/<uploadId>/`，包含 `meta.properties`（会话元数据）与 `data.part`（按偏移直接写入的临时文件），**不依赖 Redis / SQLite / H2**；完成后 `force(true)` 并在同文件系统原子重命名到目标路径，不会把几百 GB 文件复制两份。
- 会话操作按 `uploadId` 加锁串行化；支持乱序分片、重复分片幂等、分片长度校验；同一分片缺片时完成返回 `409`；中途失败的分片可以重试。
- 初始化时检查磁盘可用空间（至少需 `size + 16MB`）；分片数量上限 100000；过期会话由清理任务按 `download.upload.session-ttl` 清理。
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

## 单端口反向代理部署

服务器对外只暴露一个端口时，由 Nginx（或其它网关）监听对外端口（如 443），按路径前缀把请求分发给多个后端服务；本服务内部监听 `127.0.0.1:22222`，不直接对外。完整示例见 `deploy/nginx-download-service.conf.example`，核心点：

```nginx
location = /download {
    return 301 /download/;
}

location /download/ {
    proxy_pass http://127.0.0.1:22222/;   # 末尾 / 去掉 /download 前缀
    proxy_http_version 1.1;
    proxy_set_header Connection "";
    proxy_set_header Host $http_host;
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_set_header X-Forwarded-Host $http_host;
    proxy_set_header X-Forwarded-Port $server_port;
    proxy_set_header X-Forwarded-Prefix /download;

    proxy_buffering off;               # 大文件流式透传，避免 Nginx 先缓冲落盘
    proxy_request_buffering off;       # 上传分片直接透传，不先完整缓冲请求体
    proxy_max_temp_file_size 0;
    client_max_body_size 64m;          # 必须大于 download.upload.chunk-size（默认 32MB）
    gzip off;                          # 禁止二次压缩，避免破坏 Content-Length / Range
    proxy_read_timeout 3600s;          # 超大文件/限速下载按需调大（空闲超时）
    proxy_send_timeout 3600s;
    send_timeout 3600s;
    proxy_pass_request_headers on;     # Range / If-Range / X-API-Key 默认透传
}
```

- 外部访问路径：短链 `https://<host>:<port>/download/d/{code}`、登记接口 `https://<host>:<port>/download/api/download-links`、管理页面 `https://<host>:<port>/download/admin/`、管理接口 `https://<host>:<port>/download/api/admin/**`。
- 管理页面静态资源使用相对路径，`/download/admin` 由应用 302 到相对地址 `admin/`，浏览器解析为 `/download/admin/`；页面内的管理 API 也按相对路径计算为 `/download/api/admin/`，无需额外改写。
- 注册接口返回的短链：优先用 `download.base-url`（如 `https://files.example.com:8443/download`）；留空时根据 `X-Forwarded-Proto/Host/Port/Prefix` 自动生成，两种方式都可用。
- 若采用域名分流而不是路径前缀，去掉 `location /download/` 的前缀和 `X-Forwarded-Prefix` 即可。
- **安全前提**：`X-Forwarded-*` 默认应只信任 Nginx。保持 `server.address=127.0.0.1`（同机代理）或用防火墙只放行代理 IP，不要让 22222 直接对外，否则客户端可伪造转发头。
- 代理层超时与应用层解耦：`server.tomcat.connection-timeout` 只控制请求读取阶段；下载使用同步流式写出，没有 Spring MVC 异步总超时，`proxy_read_timeout / proxy_send_timeout / send_timeout` 都是两次 I/O 之间的空闲超时（持续有数据会不断重置），按允许客户端停顿的最长时间调整即可，不需要覆盖整个下载耗时。
- 上传同样采用「分片原始请求体 + `proxy_request_buffering off`」，单次请求体大小由 `client_max_body_size` 控制（需略大于 `download.upload.chunk-size`）；若调大分片大小，记得同步调大该值。上传接口是同步写文件，分片大小建议结合网络带宽、内存和超时设置评估，不要盲目调得过大。
- 如需在网关限速，可在 Nginx `location` 使用 `limit_rate`；也可以继续用应用内置的 `download.stream.*` 限速（两者二选一或叠加均可）。

## jpackage 打包

项目提供三个平台的 `jpackage` 打包脚本，位于 `packaging/` 目录，详见 `packaging/README.md`：

| 平台 | 脚本 | 默认输出 |
|---|---|---|
| Windows | `packaging/package-windows.ps1` | `build/jpackage/dist/download-service/download-service.exe` |
| Linux | `packaging/package-linux.sh` | `build/jpackage/dist/download-service/bin/download-service` |
| macOS | `packaging/package-macos.sh` | `build/jpackage/dist/download-service.app` |

三个平台脚本使用统一的 `--java-home`、`--jar`、`--type`、`--skip-build` 等参数，不依赖环境变量指定 JDK 或 jar。

```powershell
# Windows：直接使用预先构建好的 jar，不现场编译
.\packaging\package-windows.ps1 `
  --java-home D:\env\java\21 `
  --jar D:\artifacts\download-service-0.0.1.jar

# 生成 exe 安装包需要安装 WiX Toolset
.\packaging\package-windows.ps1 --java-home D:\env\java\21 --type exe --skip-build
```

```bash
# Linux：app-image / deb / rpm
./packaging/package-linux.sh \
  --java-home /opt/jdk-21 \
  --jar /opt/artifacts/download-service-0.0.1.jar

# macOS：app-image / dmg / pkg
./packaging/package-macos.sh \
  --java-home /Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home \
  --jar /opt/artifacts/download-service-0.0.1.jar \
  --type dmg
```

> `jpackage` 不能跨平台打包，必须在目标操作系统上使用 JDK 21+ 运行对应脚本；不传 `--jar` 时默认先执行 Maven `package`，传 `--jar` 或 `--skip-build` 可直接使用已有 jar，目标机器无需源码和 Maven。产物已内置裁剪后的 Java 运行时，目标机器无需安装 JDK。

Windows 默认生成 GUI 启动器，双击不会弹出命令行窗口；调试时可加 `--console` 生成命令行窗口启动器。长期运行推荐使用项目内已包含的 WinSW（无需联网下载）注册为 Windows 服务：

```powershell
.\packaging\windows-service\service-windows.ps1 `
  --action install `
  --app-dir D:\apps\download-service `
  --install-dir D:\apps\download-service-service `
  --env DOWNLOAD_STORE_TYPE=sqlite `
  --env DOWNLOAD_SQLITE_PATH=D:\data\download.db `
  --env DOWNLOAD_ROOT_PATH=D:\data\files
```

服务安装/启停/卸载需要管理员 PowerShell；`--action prepare` 只生成配置，`--action status` 查看状态。WinSW 输出日志已关闭（`<log mode="none" />`），应用日志由 `logback-spring.xml` 写入 `<app-dir>\logs\download-service.log`。详细步骤见 `packaging/windows-service/README.md`，WinSW 命令与 XML 配置说明见 `packaging/windows-service/WinSW-guide.md`。

## 测试

默认运行 SQLite、H2 端到端测试与限速单元测试：

```powershell
$env:JAVA_HOME = "D:\env\java\21"
mvn test
```

Redis 测试默认跳过，需要可连接的 Redis（默认用 `127.0.0.1:6380` 的 DB 15，测试 key 带随机前缀）：

```powershell
docker run -d --rm --name download-test-redis -p 127.0.0.1:16379:6379 redis:latest
mvn test -Ddownload.test.redis=true -Ddownload.test.redis.port=16379
docker stop download-test-redis
```

如 Redis 启用了密码认证，追加 `-Ddownload.test.redis.password=<密码>`；本机服务使用默认端口时可执行：

```powershell
mvn test -Ddownload.test.redis=true -Ddownload.test.redis.port=6379 -Ddownload.test.redis.password=kingshine12345
```

> 服务连接带密码的 Redis 时，通过环境变量 `SPRING_DATA_REDIS_PASSWORD` 传入密码（Spring Boot 标准配置），可选 `SPRING_DATA_REDIS_DATABASE` 指定数据库编号。

测试覆盖：三种存储下的注册/下载、HEAD、Range（首段/中段/末尾/开放区间/后缀/越界 416/非法 Range/多段/If-Range）、多共享目录、共享目录缺失策略（全局策略、单目录覆盖、非法策略与副作用顺序）、鉴权与路径越界校验、TTL 默认值/上限/过期 404、文件变化 410、过期记录物理清理、`ForwardedUrlApiTest` 验证单端口代理场景下按 `X-Forwarded-*` 生成外部短链、`SyncDownloadApiTest` 验证慢速下载超过异步超时配置时不会被截断、`AdminFileUploadApiTest` 验证目录浏览/创建/删除/越界拦截、管理下载 Range、分片断点上传（乱序、重复幂等、缺片 409、短分片 400）、覆盖写入冲突 409 与 `overwrite=true` 覆盖、取消会话，`AdminFileBrowseSearchTest` 验证分页、三种搜索范围、大小写不敏感、目录匹配、跨共享目录结果、排序升降序、隐藏目录排除和非法参数 400；`DynamicRootStartupTest` 验证动态配置加载、缺失策略/损坏配置与启动行为，`DynamicRootDisabledTest` 验证关闭开关后的只读限制，`DynamicRootApiTest` 验证动态目录完整生命周期（静态只读、增删改落盘、旧链接与上传清理、业务文件保留、参数/冲突/失败回滚），以及三种存储下按目录删除映射（默认共 64 个测试，其中 11 个 Redis 测试跳过、53 个通过；启用 Redis 后全部执行）。

前端管理页构建校验（Vue 3 + Vite）：

```powershell
cd frontend
npm install
npm run build
```

构建成功后会生成 `src/main/resources/static/admin/index.html` 与 `assets/`，随后执行 `mvn package` 即可打包进可执行 jar。