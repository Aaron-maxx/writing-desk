# 写作台（writing-desk）

私有、本地优先的写作应用：**Web PWA + 自建同步服务 + Android 原生 App**。手机和电脑可以各写各的、离线也能写，联网后同步到自己的服务器；中文纯文本编辑器、历史版本、字数统计、查找替换、一键排版、TXT/DOCX/PDF 导出与全量备份/恢复。

- **Phase 1 状态（2026-12-29）**：服务端 + Web PWA + 同步已完成并部署。
- **Android 原生端（Kotlin + Jetpack Compose）**：Phase 2 已交付源码与签名 Release（`apps/android`，见下文「Android 原生端」）。
- **线上地址**：<https://deepseek-harness-yuyu.site/write/>（**沿用站点现有 nginx basic auth**，与 `/dsh` 同一账号密码；没有第二层 App 令牌/Cookie）。
- **数据归属**：浏览器 IndexedDB + 自有服务器 SQLite（`/var/lib/write/write.db`）；不接入第三方服务，不复制任何第三方产品的代码、名称、图标或界面。

## 功能（Phase 1 Web / Phase 2 Android 已交付）

- 书架、作品/卷/章/大纲管理（新建、重命名、上下移动、跨卷移动、软删除到回收站、恢复）
- CodeMirror 6 纯文本编辑器：中文输入法组合输入、自动保存（约 600ms debounce + 隐藏/离开强制落盘）、刷新/重开恢复最后章节
- 历史版本：自动快照（每章保留最近 100 条）、手动快照（不自动删）、排版前/恢复前/冲突解决前快照；预览、与当前正文对比、恢复
- 字数统计：本章字数、全书正文/大纲字数、今日新增（本地统计）、码字速度
- 查找替换：计数、上一处/下一处、替换、全部替换（可一次撤销）、区分大小写；一键排版（预览后应用，可撤销）
- 设置：日间/夜间/护眼主题、正文无衬线/衬线/等宽、字号、行距、段距、首行缩进、快捷标点/角色名、导出选项
- 导出：**离线 TXT**（浏览器本地生成，逐字节稳定）、DOCX、PDF（服务端生成，A4、内嵌 Noto 中文字体）
- 备份：全量 ZIP 导出/导入（manifest + data.json，sha256 校验；导入前服务端自动 pre-import 备份；成功后换 epoch 全量重拉）
- 同步：`revision` / `baseRevision` / `deviceId` / 删除墓碑 / `clientMutationId` 幂等；双端冲突保留主章节 + 冲突副本，不丢文字；三种处理 `keep_both` / `use_copy` / `keep_server`
- PWA：离线加载、离线写作与持久化；Cache Storage 不缓存 API；有更新时页内提示「写作台有新版本可用 / 点击更新」
- 适配：手机 390×844 与桌面；移动端目录抽屉、键盘弹起时编辑区自适应、状态栏与快捷栏可横向滚动

## 仓库结构

```
.
├── apps/web/                # React 19 + TS + Vite + CodeMirror 6 + Dexie + vite-plugin-pwa
│   ├── src/                 # App/Editor/db/sync/shared/types/styles
│   ├── public/icons/        # 原创图标（PIL 自绘：墨绿底 + 纸页 + 笔）
│   └── test/shared.test.mjs # F2/F3/F4 与纯正文导出、diff 等共享逻辑测试
├── server/                  # Node 24 + Fastify 5 + better-sqlite3（ESM）
│   ├── src/                 # index/app/api/db/sync/repo/backup/export/...
│   ├── scripts/backup.js    # 每日热备入口（03:30 timer）
│   ├── assets/fonts/        # NotoSerifCJKsc-Regular.otf + LICENSE-OFL.txt（OFL）
│   └── test/acceptance.test.js
├── 00-功能清单.md / 00-验收清单-P0.md / 01-数据模型与接口.md / 03-技术栈与构建.md
├── 02-原型/                  # Phase 0 静态原型
├── apps/android/             # Kotlin + Jetpack Compose 原生 App（Room/DataStore/OkHttp）
│   └── app/src/main/java/site/yuyu/xiezuotai/  # data/domain/net/ui
├── docs/evidence/            # Phase 1 截图与测试日志（见该目录说明）
└── .github/workflows/        # ci.yml（Web/Server）、android-ci.yml、android-release.yml
```

## 本地运行与测试

要求：Node 24（本机实测 `v24.23.0`）、pnpm 12（`12.25.1`）。

```bash
pnpm install
# 类型检查 + 构建 Web（产物 apps/web/dist）
pnpm --filter @writing-desk/web build
# 服务端 API 验收测试（node:test，内存 SQLite，不碰生产库）
pnpm --filter @writing-desk/server test
# Web 共享算法测试（F2/F3/F4、纯正文、diff；Node 24 直接运行 .ts）
pnpm --filter @writing-desk/web test
# 本地启动服务端（默认 127.0.0.1:3090；开发时另开 pnpm --filter @writing-desk/web dev）
pnpm --filter @writing-desk/server start
```

`server` 默认读取 `server/data/write.db`（测试可用 `WRITE_DB_PATH=/tmp/xzt-test.db`）；`WRITE_PORT`、`WRITE_HOST`、`WRITE_BACKUP_DIR`、`WRITE_WEB_DIR` 可覆盖。

## Android 原生端（Phase 2 + Material 3 Expressive 改版，2026-12-29 已交付）

- **仓库位置**：`apps/android`。**包名 / applicationId**：`site.yuyu.xiezuotai`。**minSdk 26**，`compileSdk = targetSdk = 37`（Android 17；vivo X Fold3 可安装运行）。**versionName** 当前 `0.3.0`。
- **技术栈**：Kotlin 2.2.20（AGP 9.1.1 内置 Kotlin）+ Jetpack Compose BOM 2026.12.00 / Material 3 **1.5.0**、Gradle 9.3.1、KSP 2.3.16、Room 2.7.1（books/volumes/chapters/snapshots/settings/conflicts/outbox/meta/daily_stats）、DataStore（设备 ID/名、服务器地址、上次位置）、OkHttp 4.12（`Authorization: Basic ...`）。**不使用 WebView / Capacitor 套壳**。
- **Material 3 / Material You（W339 改版）**：全量使用 `MaterialTheme.colorScheme`、`typography`、`shapes` 设计令牌，无硬编码字号/颜色/圆角；`MaterialExpressiveTheme` + `MotionScheme.expressive()` 弹簧动效；Android 12+ 默认跟随系统壁纸动态取色（`dynamicLightColorScheme` / `dynamicDarkColorScheme`），旧系统或关闭开关时使用打磨过的 fallback palette（日间墨蓝 / 夜间蓝灰 / 护眼鼠尾草绿）；设置页提供「跟随系统配色」开关（默认开），保留日间/夜间/护眼切换。界面组件使用 Large/Medium/TopAppBar、ExtendedFloatingActionButton、ElevatedCard、ListItem、SegmentedButton、Switch、Slider、FilterChip/AssistChip、Snackbar、ModalBottomSheet、AlertDialog、HorizontalFloatingToolbar 等；页面切换 `AnimatedContent` shared-axis、列表 `animateItem`、按压缩放、预测性返回、底部悬浮工具栏带描边+渐变；尊重系统动画时长缩放，编辑区打字不播放动画。
- **编辑器**：Compose `BasicTextField` + `TextFieldValue`，IME composition 期间不回写/不重置选区；800ms 防抖自动保存 + 切后台（`onStop`）即时落盘；自建 100 步撤销/重做栈；查找替换高亮与下一处/替换/全部替换；一键排版预览（先落 `beforeFormat` 快照，可撤销）；快捷标点/角色名插入光标处；首行缩进为编辑态视觉前缀，不改正文。
- **功能**：书架/卷/章/大纲增删改、上下移动、跨卷移动、软删除与回收站恢复；自动快照（每章最近 100 条、manual 不删）、恢复前快照、快照查看/恢复；字数（本章/全书正文/大纲）/今日新增/码字速度（口径同 Web/服务端）；主题/字体/字号/行距/段距/首行缩进；离线 TXT 本地生成（保存到本机或分享，SAF + FileProvider）；DOCX/PDF 与全量备份走服务端 API；备份 ZIP 导入；同步 outbox / revision / baseRevision / deviceId / 墓碑 / 冲突保留双份与三选（keep_both / use_copy / keep_server），离线可写、前台联网自动同步+手动同步。
- **认证**：只用站点现有 nginx basic auth 一层，不新增第二层令牌/Cookie。设置页填写站点账号密码，使用 **Android Keystore AES-GCM** 加密后仅存本机私有 SharedPreferences 密文；日志与错误信息不打印账号、密码、请求头或正文；可一键清除凭据。
- **权限清单**：`android.permission.INTERNET`；另有 AndroidX 自动合入的 `site.yuyu.xiezuotai.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`（签名级自定义权限，用于 AndroidX 内部 receiver），无存储/位置/通讯录等危险权限。
- **CI 与出包**：
  - `.github/workflows/android-ci.yml`：push/PR 运行 `:app:testDebugUnitTest`（含 5 条文本逻辑单测 + 11 张 Roborazzi JVM 截图，上传 `writing-desk-screenshots` 产物）、`:app:lintDebug`、`:app:assembleDebug`。
  - `.github/workflows/android-release.yml`：tag `android-v*` 或手动触发（`workflow_dispatch`）；`versionName` 取输入或 tag，`versionCode = 10000 + run_number × 100 + run_attempt`（本次 10101，**严格递增、可覆盖安装**）；PKCS12 签名 keystore 由 repo secrets 注入（`ANDROID_KEYSTORE_BASE64`、`ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_PASSWORD`、`ANDROID_KEY_ALIAS`），keystore 与密码**不在仓库**；`apksigner verify` 与 `aapt2` 权限检查通过后发布到 GitHub Release。
  - 本地/CI 构建命令：`cd apps/android && gradle :app:assembleDebug`；release 需 env `ANDROID_KEYSTORE_PATH` 等（`gradle :app:assembleRelease -PversionCode=... -PversionName=...`）。
- **已发布**：Release tag `android-v0.3.0`（prerelease）<https://github.com/Aaron-maxx/writing-desk/releases/tag/android-v0.3.0>；APK 文件名 `writing-desk-0.3.0-10201.apk`，大小 **2,046,386 bytes**，sha256 **`efbffb12b62a1ef83404970fa544da7f1b645fd6a78d6239231279d9347b517f`**；签名方案 APK v2 验证通过（沿用 `WritingDesk Release` keystore），`package: site.yuyu.xiezuotai versionCode=10201 versionName=0.3.0`，targetSdk 37，权限仍只有 `INTERNET` + AndroidX 签名级自定义权限；GitHub Release asset digest 与本地 sha256 一致。
- **下载**：Release 直链（国内可加镜像前缀）：`https://github.com/Aaron-maxx/writing-desk/releases/download/android-v0.3.0/writing-desk-0.3.0-10201.apk`；实测可用镜像 `https://gh-proxy.com/` + 直链、`https://ghproxy.net/` + 直链（均返回 206/1024 字节；`ghfast.top` 实测 DNS 解析失败）。
- **验收限制**：本机无真机/模拟器/Android SDK，因此「安装启动、冷启动 <1.5s、真实中文 IME、切后台/杀进程恢复、与 Web 双端同步冲突、TXT 分享到其他 App、动态取色实际生效、动效手感」需主人在 vivo X Fold3 真机按 W339 报告的真机验收重点确认；本环境已完成编译、Lint、JVM 单测（F2/F3/F4 文本逻辑 5 条）、11 张 Roborazzi 截图、Release 构建与签名/Manifest 校验。

### 验收黄金夹具

- **F2 字数向量**：`你好，world!\n　　A\tB 😀\n` → **12**（Unicode 码点去除所有 `\p{White_Space}`）。
- **F4 TXT 默认导出**：书《雨夜归人》/作者 鱼鱼/简介 测试简介。；卷「第一卷 归来」；大纲「大纲：主角在雨夜回到小镇。」；正文两章，合计 24 字；默认四个导出选项全 true 时 `sha256 = 1ef463df3971998c71c02c036704d47713ec52aae83a7030f5aad588c16fb259`。
- **纯正文导出**：四个结构选项全 false 时不输出 `【正文】`、书名、大纲、卷名、章节标题；仅正文内容拼接，DOCX 非空白字符数 = 24。
- **F3 一键排版**：见 `apps/web/test/shared.test.mjs` 与 `00-验收清单-P0.md` 的期望输出，逐字节一致且幂等。

## 认证与接口

- 对外所有 `/write/` 与 `/write/api/*` 由 **nginx server 级 basic auth** 保护：与 `/dsh` 同一套账号密码（`/etc/nginx/.htpasswd-dsh`）；未登录/密码错误返回 `401` + `WWW-Authenticate: Basic realm="dsh"`。
- 新增的 `/etc/nginx/snippets/write.conf` **故意不写** `auth_basic` / `auth_basic_user_file` / `auth_basic off`，继承所在 server 块原有认证；**没有** App 令牌、登录页、会话 Cookie、应用层限速。
- 浏览器由原生 basic auth 弹窗/凭据管理处理；Android Phase 2 使用 `Authorization: Basic ...` 请求头，凭据保存在 Android Keystore 加密存储中。
- Fastify 只监听 `127.0.0.1:3090`，不公网暴露；`/write/api/*` 是前端使用的路径；`/api/*` 是同处理函数的别名，仅本机直连 3090 的运维/测试使用。
- 日志：Fastify 仅记录 `method path status 耗时`（不打印请求头/body/响应正文）；nginx 现有日志不记录请求头；服务端环境文件 `/etc/write/write.env` **不含任何密码或令牌**。不得把站点密码或 `Authorization` 写入日志/仓库/报告。

主要端点（均在 `/write/api` 下；详见 [01-数据模型与接口.md](01-数据模型与接口.md)）：

```
GET  /health
GET  /sync/pull?since=<seq>&limit=500
POST /sync/push
GET  /sync/meta
GET  /books, /books/:id, /chapters/:id, /chapters/:id/snapshots
GET  /conflicts, POST /conflicts/:id/resolve
POST /export {bookId, format:"txt"|"docx"|"pdf", options:{...}}
GET  /backup/export, POST /backup/import (multipart file)
GET  /devices, PATCH /devices/:id
```

## 导出规则（txt-v1 / DOCX / PDF）

- 全部按 `deletedAt=null` 过滤；不导出删除的卷/章/大纲。
- 归一化：`\r\n`→`\n`、去 BOM；块首尾空白行清理；空章节跳过；未删除卷即使无内容也按 `includeVolumeTitles` 输出；默认全 true 的 F4 黄金夹具保持不变。
- **纯正文规则（Phase 1 新增）**：当 `includeBookHeader`、`includeOutline`、`includeVolumeTitles`、`includeChapterTitles` 全为 `false` 时，不输出 `【正文】` 标题，仅输出正文内容；任何一个为 true 时，正文块组前输出 `【正文】`。Web 离线生成与服务器生成规则一致，均有回归测试。
- DOCX：A4、正文宋体 12pt、首行缩进、1.5 倍行距；每章分页；标题/分页元数据。服务端测试验证 zip 合法、`document.xml` 文本与字数一致。
- PDF：A4、内嵌 `NotoSerifCJKsc-Regular.otf`（OFL）；标题/正文/页脚 `第 n / N 页`；页脚写入前临时取消底边距，避免 PDFKit 把页脚挤到新页。已用 `pypdf` 验证中文文本可提取与页数（F4 默认导出 2 页）。

## 实际部署（2026-12-29，本机）

| 项 | 实际值 |
|---|---|
| 应用目录 | `/opt/xiezuotai/app/`（服务端源码、`apps/web/dist`、`node_modules`、字体） |
| 服务 | systemd `write-server.service`，`ExecStart=/usr/local/bin/node /opt/xiezuotai/app/server/src/index.js`，`WorkingDirectory=/opt/xiezuotai/app/server`，`Restart=always`，`After=network-online.target` |
| 监听 | `127.0.0.1:3090` |
| 环境文件 | `/etc/write/write.env`（`600`；`NODE_ENV=production`、`WRITE_HOST`、`WRITE_PORT`、`WRITE_DB_PATH=/var/lib/write/write.db`、`WRITE_BACKUP_DIR=/root/backups/写作台`、`WRITE_WEB_DIR=/opt/xiezuotai/app/apps/web/dist`） |
| 数据库 | `/var/lib/write/write.db`（目录 `700`） |
| 日志 | `/var/log/write-server.log`、`/var/log/write-backup.log` |
| 每日热备 | `write-backup.service` + `write-backup.timer`（`OnCalendar=*-*-* 03:30:00`、`Persistent=true`）；输出 `write-YYYY-MM-DD.db`，`integrity_check=ok`，保留 14 每日 + 每月 1 份共 6 个月；目录 `/root/backups/写作台`（文件 `600`） |
| nginx | 新增 `/etc/nginx/snippets/write.conf`（`644`）；`/etc/nginx/conf.d/dsh-web.conf` 只在 80 与 443 两个 server 块各加一行 `include /etc/nginx/snippets/write.conf;`（新增 2 行，删除 0 行） |
| 反向代理 | `location /write/ { proxy_pass http://127.0.0.1:3090; ... }`（**不带尾斜杠**，保留 `/write/` 前缀）；`client_max_body_size 100m`；`location = /write { return 301 /write/; }` |
| 未动 | dsh-web（3080）、dsh-go-gateway（3081）、17830 等 dsh 相关进程与配置；改 nginx 后 `nginx -t` 通过再 `systemctl reload nginx`，reload 前后 master PID 未变 |

部署与回滚记录见 `/root/backups/writingdesk-phase1-20261229-200255/`（`dsh-web.conf.orig`、`CHANGELOG.md`、`nginx-conf.sha256`、`state-before.txt`、`listen-before.txt`）。

```bash
# 常用运维
systemctl status write-server.service --no-pager
systemctl status write-backup.timer --no-pager
tail -n 50 /var/log/write-server.log
curl -sS http://127.0.0.1:3090/api/health
# 立即做一次热备（非生产数据变更）
systemctl start write-backup.service
```

重新部署 Web 时：在项目根执行 `pnpm --filter @writing-desk/web build`，复制 `apps/web/dist/` 到 `/opt/xiezuotai/app/apps/web/dist/`（`cp -a apps/web/dist/. /opt/xiezuotai/app/apps/web/dist/`），无需重启 `write-server`（静态文件每次请求读取）；服务端代码改动需 `systemctl restart write-server.service`（不涉及 dsh-web）。

## 安全与运维注意事项

- 不直接 `systemctl restart/stop dsh-web`（本任务未重启/停止 dsh-web；nginx reload 前后 `dsh-web` `ActiveState=active`、`MainPID` 未变）。
- 修改 nginx 前先备份到 `/root/backups`；改后先 `nginx -t`，再 `systemctl reload nginx`，并复核 `/dsh/` 仍为 401（无凭据）而非 5xx。
- `/var/lib/write` 仅 root 可读写；备份文件含全文，按私密资料保护；不要提交 `*.db`、`.env`、`node_modules`、`dist` 或任何密码/令牌。
- 不要读取、打印或外传站点 `.htpasswd-dsh`；自动化只用临时等价 nginx 实例 + 独立测试凭据验证三态，生产正确凭据由主人/鱼鱼用站点现有密码人工验证。
- 备份目录 `/root/backups/写作台` 不在仓库内；GitHub 仓库是公开的，仅代码/文档/字体/原创图标/测试夹具，不含生产数据。

## 测试证据摘要（2026-12-29）

- `server/test/acceptance.test.js`：**2/2 pass**（F2/F4、完整 API：同步、导出 TXT 黄金哈希、DOCX 24 字、PDF、冲突三种处理、墓碑/update_delete、设置冲突、快照去重、备份导入/坏包 422、404/400）。
- `apps/web/test/shared.test.mjs`：**5/5 pass**（F2、F3 幂等、F4 Web TXT 黄金哈希、纯正文、diff、设置解析）。
- Playwright（Chromium）本地直连测试（临时 DB/3091，不碰生产）：
  - 中文 IME 合成：CDP `Input.imeSetComposition` 两轮拼音 → 提交 `雨下`、`得很`，`compositionstart/update/end` 事件齐全，正文精确 `雨下得很大。`，刷新后一致。
  - 刷新 5 次 `.cm-content` 文本 sha256 全部 `ae3ba8a...`（无丢失/乱序）；离线重载编辑器成功，离线输入 `离线新增` 并再离线重载持久化；联网后同步到服务端 `revision=2`、`wordCount=16`。
  - **SIGKILL 杀进程恢复**：输入后等待 1.5 秒再 SIGKILL 全部 Chromium 进程，用同一持久化 profile 重启仍自动回到上次章节，正文含最后标记；0.6 秒自动保存窗口内的强杀未测（设计口径最多丢约 1 秒输入）。
  - 查找计数 `0 / 1`、全部替换、撤销；一键排版预览/应用、排版前快照；历史对比、恢复、恢复前快照；快捷角色名插入。
  - 冲突 UI：API 制造 stale push → 同步后出现 `⚠ 冲突 1`，弹窗显示「云端A版本。」「本机B版本。」，「保留两份」后服务端 `resolution=keep_both`、`resolvedAt` 已设。
  - 备份 UI：导出 ZIP、改书名、导入 ZIP 后服务端与书架恢复原标题；导入后 epoch 变化、全量重拉。
  - PWA Cache Storage 仅有 `workbox-precache-v2-.../write/` 静态条目，**无 `/write/api/` 或 `/api/` 缓存**；manifest、SW、图标 200；390×844 书架/目录/编辑器无横向溢出，无 page error。
  - 截图：`docs/evidence/e2e-*.png`（桌面书架、编辑器、导出、夜间设置、冲突、手机三页、历史对比等）。
- 服务端单元/接口日志与截图详见 `docs/evidence/` 与本轮 Phase 1 报告（`/root/.dsh/bot/workspace/程序鱼-工作/` 下）。

## 已知限制 / 未完成（如实记录）

1. **Android 真机未测**：源码、签名 Release 与 CI 已交付（见「Android 原生端」），但本机无 Android 真机/模拟器：安装启动、冷启动 <1.5s、真实中文输入法（拼音组合/删改/长按选词）、杀进程恢复、Web↔Android 双端同步与冲突、TXT 通过 Intent/SAF 分享、Keystore 实际解密流程均未在本环境执行；需主人真机验收。Android 端当前仅前台进程内自动同步（每 20s 轮询 + 保存后 1.8s 触发），未接入 WorkManager 后台同步（P1-08）。
2. **真实设备/真实输入法**：本机无 Android 真机；中文 IME 用 Chromium CDP 合成事件验证（非 Windows/macOS/手机真实拼音输入法），Web 移动端仅用 Playwright 390×844 视口验证，未做真实手机键盘弹起录屏。
3. **WPS/Word 实开**：本机无 WPS/Word/LibreOffice；DOCX 通过合法 zip、`document.xml` 文本与字符数（24）验证，未在 WPS/Word 中实际打开；建议主人用 WPS/Word 打开 `docs/evidence/` 里的 F4 DOCX 样例确认一次。
4. **PDF 视觉**：已用 `pypdf` 验证 2 页与中文可提取，未逐页像素级目检版式（可用 `office`/PDF 查看器另行确认）。
5. **生产正确密码登录**：自动化不掌握/不读取主人站点密码，只验证了生产无凭据 401 + 临时等价 nginx 实例的无/错/对三态；请主人用现有站点账号密码打开 `/write/` 确认一次。
6. **Web bundle**：Vite 提示主 chunk > 500KB（约 674KB，gzip 约 211KB）；功能正常，后续可做路由/编辑器按需拆包。
7. **PWA 更新提示实测**：已实现 `registerType:'prompt'` + 更新 banner；未在真实跨版本发布时自动化验证替换；`clientsClaim: true` 已加入（首次访问后由 SW 接管，离线重载在前几次访问后生效）。
8. **应用层限速/多用户**：不做多用户、注册、收费；P0 单用户；basic auth 失败由 nginx 处理；无应用层登录限速。
9. **GitHub Actions**：CI 配置已写入仓库；首次 push 后的 Actions 运行结果取决于 token/仓库权限与 GitHub 可用性（若未能触发/读取，会如实报告）。
10. **备份保留策略**：每日备份保留 14 天 + 每月 1 份共 6 个月；回收站不过期；自动快照每章最近 100 条、手动快照不自动删；monthly 逻辑按 00 文档实现。

## Android 实现说明与已知限制

- 架构：`data/`（Room 实体/DAO/数据库、DataStore、Keystore 凭据、`WritingRepository` 负责 outbox 推送/拉取/epoch 重拉/墓碑恢复/快照/导出备份）、`domain/`（与 Web/服务端一致的字数、排版、`txt-v1` 导出、时间工具）、`net/`（OkHttp + basic auth，401 统一提示，不打印凭据）、`ui/`（Bookshelf/Book/Editor/Settings/Conflicts/ExportBackup + Theme/Motion/Components）。
- Material 3 / 动效（W339）：`Theme.kt` 提供墨蓝/夜间/鼠尾草绿三套 fallback color role 与动态取色；`Motion.kt` 封装共享轴转场、按压缩放、淡入淡出（基于 `MaterialTheme.motionScheme` 的 fastSpatial/fastEffects 弹簧）；`AppRoot` 用 `AnimatedContent` + `PredictiveBackHandler`；各个列表用 `animateItem`；编辑页底栏为带描边+渐变的 `HorizontalFloatingToolbar`，快捷栏可折叠，搜索/历史版本/排版预览为 `ModalBottomSheet`；首屏加载、空态、同步状态均为 M3 风格。
- 截图测试：`app/src/test/.../ScreenshotTest.kt` 用 Roborazzi 1.84 + Robolectric 4.18.1（NATIVE 图形、sdk 35）在 JVM 渲染 11 张 PNG：书架浅/深/空、书籍详情、编辑器浅/深（含快捷键栏）、历史版本、设置（含动态取色开关与主题）、冲突处理、导出/备份、同步状态。测试数据全部为假数据，不接真实账号；CI 产物名 `writing-desk-screenshots`。
- 编辑器：`BasicTextField` 不拦截 IME composition；`onValueChange` 只更新本地 `TextFieldValue`，文本变化才触发 800ms 防抖写库；`onStop`/`onDispose`/返回时在 ViewModel scope 落盘；同步前先 flush；外部拉取的新内容仅在无未保存输入且无 outbox 时刷新编辑器，避免覆盖草稿。
- 冲突：客户端推送 stale `baseRevision` 时，服务端保留主章节并生成「冲突副本」章节与 conflict 记录；客户端接收 current/copy 并入库；冲突页可查看两版并选择三种处理。**不静默覆盖、不永久删除任何一版文字**。
- 回收站：删除=墓碑；未同步过的本地新记录直接清除；恢复用当前 `baseRevision` upsert。服务端 `sync.js` 在本轮同步修复：章节/卷/书 `upsert` 匹配 revision 时清除 `deleted_at`（新增 `server/test/restore.test.js` 覆盖）。
- 已知差异（P1/后续）：历史版本对比（diff）未做（仅有预览/恢复）；WorkManager 后台同步未做；段间距在 Android 编辑态为近似显示（`lineHeight + 0.5×paragraphSpacing`）；PDF/DOCX 不在本地生成；导出/备份与冲突处理需要联网；同步队列在 App 进程存活时自动重试。Android 共享元素转场 API 在 Compose 1.13.1 仍为实验性，未接入，改用 `AnimatedContent` shared-axis；动态取色只作用于日间/夜间，护眼模式固定绿色纸面；冲突三选按钮因窄屏文字会被截断，采用纵向全宽按钮。
- 签名密钥：本机备份在 `/root/backups/android-signing-20261229-214936/`（0700/0600，含 README 与回滚说明），未入库；丢失将无法覆盖升级已安装 App，请主人离线妥善保管。

## 许可与字体

- 代码：本项目私有，公开托管于 `https://github.com/Aaron-maxx/writing-desk`。
- 字体：`server/assets/fonts/NotoSerifCJKsc-Regular.otf`（SIL Open Font License 1.1），许可证见同目录 `LICENSE-OFL.txt`。字体文件较大（约 24MB）随仓库分发，下载/部署时需保留许可证。
