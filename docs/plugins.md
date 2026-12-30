# 写作台插件 / 主题格式与接口（P2-04）

写作台的插件与主题是**声明式、仅本机受信任来源**的扩展：

- 插件是服务端本机插件目录里的一个子目录，内含 `plugin.json`；**不含可执行代码**。
- 应用**不联网拉取插件、不执行远程代码**；服务端只解析 JSON 与纯文本模板。
- 非法插件（未知字段、危险 CSS 值、未知占位符等）会被忽略并在 `/write/api/plugins` 的 `errors` 里报告，不会被执行。

## 1. 目录与加载

按顺序读取：

1. 内置目录：仓库 `server/plugins/`（部署后在 `/opt/xiezuotai/app/server/plugins/`）。
2. 用户目录：环境变量 `WRITE_PLUGINS_DIR` 指定的目录；未设置时使用数据目录下的 `plugins/`（默认 `/var/lib/write/plugins/`，与 `WRITE_DB_PATH` 同目录）。

每个插件一个子目录，例如：

```
/var/lib/write/plugins/my-theme/plugin.json
```

管理员手工放置文件即可，无需重启（每次请求 `/plugins` 时重新读取）。同一 `id` 只取第一次出现的插件，重复的会进 `errors`。

## 2. 清单格式（schemaVersion 1）

公共字段：

| 字段 | 说明 |
|---|---|
| `schemaVersion` | 必须为 `1` |
| `id` | 小写字母/数字/连字符，2–41 位，全局唯一 |
| `name` | 显示名，≤60 字 |
| `version` | semver，如 `1.0.0` |
| `type` | `theme` 或 `export` |
| `description` | 可选，≤300 字 |

### 2.1 主题插件（`type: "theme"`）

```json
{
  "schemaVersion": 1,
  "id": "theme-warm-paper",
  "name": "暖纸",
  "version": "1.0.0",
  "type": "theme",
  "description": "暖白纸面与赭石强调色。",
  "theme": {
    "tokens": {
      "bg": "#f4ead8",
      "surface": "#fff8ec",
      "accent": "#8a5a2b"
    }
  }
}
```

- `theme.tokens` 只能使用白名单 CSS 变量键：
  `bg`、`surface`、`surface2`、`ink`、`ink2`、`ink3`、`line`、`line2`、`accent`、`accent-ink`、`accent-soft`、`warn`、`warn-soft`、`danger`、`danger-soft`、`shadow`（≤32 个）。
- 值只能是安全字符（`#a-zA-Z0-9(),.% -`，≤120 字符），禁止 `url(`、`expression`、`javascript:`、`@import`、`</`、`;`、`{`、`}`。
- 客户端把 tokens 作为 `--<key>` CSS 变量覆盖在根元素上；主题插件叠加在内置日间/夜间/护眼主题之上。设置键 `theme.plugin` 记录当前启用的主题插件 id（随现有设置同步），空字符串表示不用插件。

### 2.2 导出插件（`type: "export"`）

```json
{
  "schemaVersion": 1,
  "id": "export-chapter-list",
  "name": "章节清单 TXT",
  "version": "1.0.0",
  "type": "export",
  "description": "书名、作者、目录与正文的纯文本清单。",
  "export": {
    "format": "txt",
    "template": "书名：{{title}}\n作者：{{author}}\n\n目录：\n{{toc}}\n\n====================\n\n{{body}}\n"
  }
}
```

- `export.format`：`txt` / `md` / `html`。
- `export.template`：纯文本模板（≤10000 字符），**只支持以下占位符**，未知占位符直接判插件无效：
  - `{{title}}` 书名
  - `{{author}}` 作者
  - `{{intro}}` 简介
  - `{{toc}}` 目录（大纲 + 章节标题，一行一条）
  - `{{body}}` 正文（按导出选项拼装：大纲/卷名/章节标题/正文，同纯文本导出规则）
- 模板不做表达式求值、不执行代码、不抓取远程资源。

## 3. 服务端 API

所有 API 挂在 `/write/api`（仍受站点 `/write/` 认证保护）：

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/plugins` | 返回 `{ ok, plugins: [...], errors: [{ dir, error }] }`；`plugins` 只含通过校验的插件 |
| POST | `/export/plugin` | 请求体 `{ bookId, pluginId, options? }`；按导出插件模板返回文件（带 `Content-Disposition` 与 `X-Content-SHA256`） |

错误码：`400` 缺参数、`404` 插件或作品不存在（含把主题插件当导出插件调用）、`422` 校验失败。

## 4. 客户端行为

- **Web / 桌面（复用 Web 界面）**：设置页「主题与导出插件」列出已加载插件与错误；外观区可切换主题插件；导出页可选择导出插件并下载。设置页/导出页打开时重新读取插件列表。
- **Android**：暂不加载插件与主题包（保持原生内置主题与导出流程），需要时按同样 JSON 校验规则扩展。

## 5. 安全边界

1. 插件来源仅限本机插件目录，必须由管理员手工放置；没有上传/下载/安装远程插件的入口。
2. 插件没有脚本、模板表达式或网络访问能力。
3. 主题值白名单 + 字符校验阻止 CSS 注入；导出模板只替换有限占位符。
4. 用户插件与内置插件同 id 时，先加载的生效，后加载的进 `errors`。

## 6. 内置示例

- `server/plugins/theme-warm-paper/`：暖纸主题
- `server/plugins/theme-night-ink/`：夜墨主题
- `server/plugins/export-chapter-list/`：章节清单 TXT 导出
- `server/plugins/export-html-simple/`：简单 HTML 导出
