# Phase 1 测试证据（2026-12-29）

本目录是写作台 Phase 1（服务端 + Web PWA + 同步）的验收证据；所有测试数据均为自写夹具，不含真实用户数据、密码、令牌或 Authorization 值。

## 文件

| 文件 | 说明 |
|---|---|
| `xzt-final-server-test.log` | `pnpm --filter @writing-desk/server test` 输出（2/2 pass） |
| `xzt-final-web-test.log` | `pnpm --filter @writing-desk/web test` 输出（5/5 pass） |
| `xzt-final-web-build.log` | `pnpm --filter @writing-desk/web build` 输出（tsc + vite + PWA） |
| `F4-默认导出.txt` | 默认四个结构选项全 true 的 F4 TXT，272 bytes，sha256 `1ef463df3971998c71c02c036704d47713ec52aae83a7030f5aad588c16fb259` |
| `F4-默认导出.docx` / `F4-默认导出.pdf` | 默认选项导出样例（PDF 2 页，A4；DOCX 纯文本字符 76） |
| `F4-纯正文导出.docx` / `F4-纯正文导出.pdf` | 四个结构选项全 false 的纯正文样例；DOCX 非空白字符 24（=正文 24 字）；PDF 2 页 |
| `e2e-*.png` | 无头 Chromium 截图：桌面编辑器/目录/导出/夜间设置/冲突弹窗/历史对比，手机 390×844 书架/目录/编辑器 |

## 自动化测试命令与结果

```bash
cd /root/.dsh/bot/workspace/写作台
pnpm --filter @writing-desk/web build     # tsc --noEmit + vite build + PWA，通过（仅 chunk >500KB 提示）
pnpm --filter @writing-desk/server test   # tests 2 / pass 2
pnpm --filter @writing-desk/web test      # tests 5 / pass 5
```

`server/test/acceptance.test.js` 覆盖（内存 SQLite，临时目录）：

- F2 字数向量 = 12；F4 TXT 默认黄金哈希；正文 24 字。
- 完整 HTTP API：health；初始 settings 同步；创建 F4 书/卷/大纲/两章；TXT 导出 sha 与 `X-Content-SHA256`、`filename*`；两次导出字节一致；DOCX zip 合法且仅正文文本 24 字；PDF `%PDF-` 与大小。
- 同步冲突：A/B 同 baseRevision 修改同一章 → 副本标题含 `（冲突副本·设备B·YYYY-MM-DD HH:mm）`，副本内容 B，主内容 A；冲突写入 change_log；幂等重发 3 次只产生 1 条变更；`keep_both` 幂等、不同 resolution 409；`keep_server` 副本软删；`use_copy` 主=副本并生成 `beforeConflictResolve` 快照。
- 删除墓碑；对已删章节用旧 revision 编辑 → `update_delete` 冲突且编辑内容保存为副本；导出排除软删章节；设置冲突 `settings_stale` 返回 current；快照幂等。
- 备份导出 manifest/sha/counts；修改书名后导入恢复原标题并更换 `epoch`（pre-import 备份文件存在）；坏 sha 的 ZIP 返回 422 且数据不变；404/400。

`apps/web/test/shared.test.mjs` 覆盖：F2；F3 一键排版期望输出且幂等；F4 Web 本地 `buildTxtLocal` 黄金哈希；纯正文模式不提【正文】/标题且与正文一致；diffLines；设置行合并默认值。

## 浏览器 E2E（Playwright Chromium；临时测试服务/临时 SQLite，不碰生产数据）

1. **自动保存与刷新**：新建书/卷/章，输入 `　　雨下得很大。\n　　他推开了门。`；刷新 5 次，`.cm-content.innerText` sha256 全部为 `ae3ba8abeec08090a3df25baf027230bea34a96aa56b45fbb5cd8447152b3b35`；pageerror/console error 无。
1b. **杀进程恢复（SIGKILL）**：Chromium 持久化 profile 打开已有章节，末尾输入唯一标记后等待 1.5 秒（超过 600ms 自动保存 debounce），对匹配该 profile 的全部 Chromium 进程发 SIGKILL，再用同一 profile 重启打开；启动自动回到上次章节，正文保留原前缀并包含标记 `杀进程持久化1798546748322`（before: `雨下得很大。沈青`，after: `雨下得很大。沈青杀进程持久化1798546748322`）。未在输入后 0.6 秒内强杀（该窗口内允许最多约 1 秒输入丢失，属设计口径）。
2. **PWA 离线**：Service Worker 安装并接管后 `context.setOffline(true)` 重载，编辑器仍加载；离线追加 `离线新增`，再次离线重载内容保留；恢复网络后服务端 `/api/books` 显示 `revision=2`、`wordCount=16`。
3. **中文 IME 合成**：CDP `Input.imeSetComposition` 模拟两轮拼音组合（`yu`→`yu xia`，提交 `雨下`；`de`→`de hen`，提交 `得很`），页面收到 `compositionstart/compositionupdate/compositionend` 事件，最终正文精确 `雨下得很大。`，刷新后一致。**限制：为 Chromium 合成事件，不是真机/真实 OS 拼音输入法。**
4. **查找替换**：查找 `雨` 计数 `0 / 1`；全部替换为雪后内容为雪；Ctrl+Z 撤销后雨恢复。
5. **一键排版**：输入杂乱文本，预览弹窗，应用后按 F3 规则（标题与段落各加两个全角空格、连续空行压缩、文末单 LF）；历史列表出现 `排版前快照`。
6. **历史版本**：保存手动快照（备注 手工版本1）→ 编辑追加「版本二」→ 历史选择手动快照 → 勾选与当前对比显示删除/新增行 → 恢复后正文回到快照内容（刷新后仍一致）→ 历史出现 `恢复前快照`。
7. **设置/主题**：点击夜间后 `<html data-theme="night">`；截图 e2e-settings-night.png；再切回日间。
8. **快捷栏**：设置里添加角色名「沈青」→ 编辑器出现角色名按钮 → 点击在光标处插入「沈青」。
9. **冲突 UI**：API 创建章节并由 A/B 制造 stale push → 浏览器点击同步后出现 `⚠ 冲突 1` → 弹窗显示「云端A版本。」与「本机B版本。」→ 点击「保留两份」→ 服务端冲突 `resolution=keep_both`、`resolvedAt` 已设。
10. **备份 UI**：导出备份 ZIP（1705 bytes）→ API 改书名 → 同步 → 界面上传原 ZIP 并确认 → 服务端与书架恢复原标题；导入后 epoch 改变、客户端全量重拉。
11. **PWA Cache Storage / 接管**：缓存仅有 `workbox-precache-v2-http://127.0.0.1:3091/write/`，条目为 index/manifest/icons/assets；无任何 `/write/api/` 或 `/api/` 条目。最终构建（`clientsClaim: true`）实测首次加载后 `navigator.serviceWorker.controller` 即为 true，随后直接离线重载成功；此前未加 clientsClaim 时需刷新几次才接管。
12. **移动端 390×844**：书架、目录、编辑器 `document.documentElement.scrollWidth = window.innerWidth = 390`，无横向溢出、无 pageerror；截图 e2e-mobile-*.png。
13. **导出**：Web 离线 TXT 下载 `雨夜归人_TXT_20261229-1957.txt`，sha256 与黄金值一致；纯正文 DOCX 下载 9,819 bytes、`document.xml` 文本非空白字符 24；PDF 2 页（pypdf 提取到中文与页码）。

## 服务端/部署冒烟

- `systemctl is-active write-server.service` = `active`；`MainPID=1688337`（20:03:31 CST 启动）；`ss -ltnp` 仅 `127.0.0.1:3090`。
- `curl http://127.0.0.1:3090/api/health` → `{"ok":true,"version":"0.1.0",...}`；`/write/` 直连 200。
- `write-backup.service` 手动运行 → `write-2026-12-29.db`，114688 bytes，`integrity_check=ok`，权限 `600`；`write-backup.timer` enabled，下次 03:30 CST。
- nginx：`nginx -t` 通过；reload 前后 master PID 1111 未变、worker 换新；新增配置仅 2 行 `include`，删除 0 行。
- 生产无凭据：`/write/`、`/write/api/health`、`/dsh/`、`/`（IP Host）均 401 + `WWW-Authenticate: Basic realm="dsh"`；域名 HTTPS `/write/` 401；域名 `/` 公开首页仍 200。
- 临时等价 nginx 实例（127.0.0.1:18090、独立测试 htpasswd）：无凭据 401 / 错误凭据 401 / 正确凭据 `/write/` 200、`/write/api/health` 200、`/write/api/books` 200；`/write` 无凭据 301 → `/write/`。
- dsh-web 未重启/停止：`ActiveState=active`、`MainPID=1564596`（启动时间 2026-12-29 09:21:04 CST）与改前一致；3080/3081/17830 正常监听。
- 临时测试进程（3090/3091）按 PID 精确停止；生产 3090 由 systemd write-server 持有。
- 生产 nginx 访问日志中 `/write` 请求（20:09 起）已有真实浏览器会话：17 次 200、1 次 301、3 次 401（无凭据/错误凭据）；`/write` 请求行中 `authorization|basic |password|secret|token` 匹配数为 0。说明生产 basic auth 对正确客户端已生效（自动化未读取/打印主人密码）。
