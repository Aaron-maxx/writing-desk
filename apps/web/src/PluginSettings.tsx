import { useEffect, useState } from 'react';
import { fetchPlugins, type PluginManifest } from './sync';

function errText(e: unknown): string {
  return e instanceof Error ? e.message : String(e);
}

/** P2-04 插件/主题管理（只读列表）：只加载服务端本机插件目录里的受信任声明式插件。 */
export default function PluginSettings({ plugins, errors, onReload, onUseTheme, activeTheme }: {
  plugins: PluginManifest[];
  errors: { dir: string; error: string }[];
  onReload: () => Promise<void> | void;
  onUseTheme: (pluginId: string) => void;
  activeTheme: string;
}) {
  const [busy, setBusy] = useState(false);
  const themes = plugins.filter((p) => p.type === 'theme');
  const exports = plugins.filter((p) => p.type === 'export');
  return (
    <section className="card">
      <div className="card-head"><h3>主题与导出插件</h3><small>声明式 · 仅本机受信任来源</small></div>
      <div className="card-body">
        <p className="muted smalltext">插件放在服务端本机插件目录（内置插件 + WRITE_PLUGINS_DIR / 数据目录 plugins），由管理员手工放置；应用不联网拉取、不执行远程代码。插件格式见 docs/plugins.md。</p>
        <div className="field-column">
          <b>主题插件</b>
          {themes.length === 0 && <span className="muted smalltext">没有可用主题插件。</span>}
          <div className="chip-list">
            {themes.map((p) => (
              <button key={p.id} className={`btn small ${activeTheme === p.id ? 'primary' : ''}`} title={p.description} onClick={() => onUseTheme(p.id)}>{p.name} <small>v{p.version}</small></button>
            ))}
            {activeTheme && <button className="btn small" onClick={() => onUseTheme('')}>停用主题插件</button>}
          </div>
        </div>
        <div className="field-column">
          <b>导出插件</b>
          {exports.length === 0 && <span className="muted smalltext">没有可用导出插件。</span>}
          <ul className="plugin-list">
            {exports.map((p) => <li key={p.id}><b>{p.name}</b> <small>v{p.version} · {p.export?.format.toUpperCase()} · {p.id}</small><br /><span className="muted smalltext">{p.description}</span></li>)}
          </ul>
        </div>
        {errors.length > 0 && (
          <div className="warn-note">有 {errors.length} 个插件被忽略：{errors.map((e) => `${e.dir}（${e.error}）`).join('；')}</div>
        )}
        <button className="btn small" onClick={() => { setBusy(true); void Promise.resolve(onReload()).finally(() => setBusy(false)); }} disabled={busy}>{busy ? '刷新中…' : '重新读取插件列表'}</button>
      </div>
    </section>
  );
}
