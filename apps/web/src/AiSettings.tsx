import { useEffect, useState } from 'react';
import { clearAiConfigApi, fetchAiStatus, saveAiConfigApi, type AiStatus } from './sync';

function errText(e: unknown): string {
  return e instanceof Error ? e.message : String(e);
}

/** P2-02 AI 辅助配置：端点和模型由主人自填，密钥只提交给服务端保存（不回显）。 */
export default function AiSettings() {
  const [status, setStatus] = useState<AiStatus | null>(null);
  const [endpoint, setEndpoint] = useState('');
  const [model, setModel] = useState('');
  const [apiKey, setApiKey] = useState('');
  const [notice, setNotice] = useState('');
  const [busy, setBusy] = useState(false);

  const load = async () => {
    try {
      const s = await fetchAiStatus();
      setStatus(s);
      setEndpoint(s.endpoint || '');
      setModel(s.model || '');
    } catch (e) { setNotice(`读取 AI 配置失败：${errText(e)}`); }
  };
  useEffect(() => { void load(); }, []);

  const save = async () => {
    setBusy(true);
    setNotice('');
    try {
      const payload: { endpoint?: string; model?: string; apiKey?: string } = { endpoint, model };
      if (apiKey.trim()) payload.apiKey = apiKey.trim();
      const s = await saveAiConfigApi(payload);
      setStatus(s);
      setApiKey('');
      setNotice('AI 配置已保存到服务端（密钥不回显）');
    } catch (e) { setNotice(`保存失败：${errText(e)}`); } finally { setBusy(false); }
  };

  const clearAll = async () => {
    if (!window.confirm('清除 AI 配置（含服务端保存的密钥）？清除后 AI 辅助将显示未配置。')) return;
    setBusy(true);
    try {
      const s = await clearAiConfigApi();
      setStatus(s);
      setEndpoint('');
      setModel('');
      setApiKey('');
      setNotice('已清除 AI 配置');
    } catch (e) { setNotice(`清除失败：${errText(e)}`); } finally { setBusy(false); }
  };

  return (
    <section className="card">
      <div className="card-head"><h3>AI 辅助</h3><small>生成 / 续写 / 润色 · OpenAI 兼容端点</small></div>
      <div className="card-body">
        <div className={`ai-status ${status?.configured ? 'ok' : 'off'}`}>
          {status ? (status.configured
            ? `已配置：${status.model}（${status.endpointHost || status.endpoint}）${status.hasKey ? ' · 已保存密钥' : ' · 未设置密钥'}`
            : '未配置：AI 辅助不可用，不会发送任何内容') : '读取中…'}
        </div>
        <div className="field-column">
          <b>模型端点（OpenAI 兼容）</b>
          <input className="input" value={endpoint} onChange={(e) => setEndpoint(e.target.value)} placeholder="例如 https://api.example.com/v1" autoComplete="off" />
        </div>
        <div className="field-column">
          <b>模型名称</b>
          <input className="input" value={model} onChange={(e) => setModel(e.target.value)} placeholder="例如 deepseek-chat / gpt-4o-mini" autoComplete="off" />
        </div>
        <div className="field-column">
          <b>API 密钥</b>
          <input className="input" type="password" value={apiKey} onChange={(e) => setApiKey(e.target.value)} placeholder={status?.hasKey ? '已保存，留空表示不修改' : '填写服务商提供的密钥'} autoComplete="new-password" />
          <span className="muted smalltext">密钥只保存在服务端本机 0600 配置文件里，不回显、不写入日志、不进备份 ZIP；本应用不会读取或复用 dsh 自己的模型凭据。</span>
        </div>
        <div className="ai-settings-actions">
          <button className="btn primary" onClick={() => { void save(); }} disabled={busy || !endpoint.trim() || !model.trim()}>{busy ? '处理中…' : '保存 AI 配置'}</button>
          {status?.configured && <button className="btn danger" onClick={() => { void clearAll(); }} disabled={busy}>清除配置</button>}
        </div>
        {notice && <p className="muted smalltext">{notice}</p>}
      </div>
    </section>
  );
}
