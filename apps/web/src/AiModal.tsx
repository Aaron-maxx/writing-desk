import { useEffect, useState } from 'react';
import { aiAssistApi, fetchAiStatus, type AiStatus } from './sync';

export interface AiContext { full: string; selection: string; chapterTitle: string; bookTitle: string }

function errText(e: unknown): string {
  return e instanceof Error ? e.message : String(e);
}

/** P2-02 AI 辅助弹窗：生成 / 续写 / 润色。未配置时如实提示并禁用调用。 */
export default function AiAssistModal({ onClose, getContext, onInsert, onReplaceSelection }: {
  onClose: () => void;
  getContext: () => AiContext;
  onInsert: (text: string) => void;
  onReplaceSelection: (text: string) => void;
}) {
  const [status, setStatus] = useState<AiStatus | null>(null);
  const [statusError, setStatusError] = useState('');
  const [action, setAction] = useState<'continue' | 'polish' | 'generate'>('continue');
  const [instruction, setInstruction] = useState('');
  const [result, setResult] = useState('');
  const [error, setError] = useState('');
  const [busy, setBusy] = useState(false);
  const [ctxInfo, setCtxInfo] = useState<AiContext | null>(null);

  useEffect(() => {
    let active = true;
    setCtxInfo(getContext());
    (async () => {
      try {
        const s = await fetchAiStatus();
        if (active) setStatus(s);
      } catch (e) {
        if (active) setStatusError(errText(e));
      }
    })();
    return () => { active = false; };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const run = async () => {
    setError('');
    setBusy(true);
    try {
      const ctx = getContext();
      const payload = action === 'generate'
        ? { action, instruction, text: '', context: ctx.full.slice(-8000) }
        : action === 'polish'
          ? { action, text: ctx.selection || ctx.full, instruction }
          : { action, text: ctx.full, instruction };
      const res = await aiAssistApi(payload);
      setResult(res.text);
    } catch (e) {
      setError(errText(e));
    } finally { setBusy(false); }
  };

  const configured = status?.configured === true;
  const hasSelection = Boolean(ctxInfo?.selection);

  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true">
      <div className="modal-card wide ai-modal">
        <div className="modal-head">
          <div>
            <h2>AI 辅助</h2>
            <p className="muted smalltext">由主人在设置里自行配置的 OpenAI 兼容模型端点提供服务；密钥只保存在服务端，不在此显示。</p>
          </div>
          <button className="icon-btn" onClick={onClose} aria-label="关闭">✕</button>
        </div>
        <div className="modal-body">
          {statusError && <div className="warn-note">读取 AI 状态失败：{statusError}</div>}
          {!status && !statusError && <p className="muted smalltext">检查 AI 配置中…</p>}
          {status && !configured && (
            <div className="warn-note">AI 辅助未配置：请先到「设置 → AI 辅助」填写模型端点、模型名与密钥；未配置时不会发送任何内容。</div>
          )}
          {status && configured && (
            <p className="muted smalltext">当前模型：{status.model}（{status.endpointHost || status.endpoint}）{status.hasKey ? ' · 已保存密钥' : ' · 未设置密钥'}</p>
          )}
          <div className="ai-actions">
            <div className="seg">
              {([['continue', '续写'], ['polish', '润色'], ['generate', '生成']] as const).map(([k, label]) => (
                <button key={k} className={action === k ? 'on' : ''} onClick={() => { setAction(k); setResult(''); setError(''); }}>{label}</button>
              ))}
            </div>
          </div>
          <p className="muted smalltext">
            {action === 'continue' && '续写：把当前正文发给模型，紧接其后继续写。'}
            {action === 'polish' && (hasSelection ? '润色：处理当前选中的文字。' : '润色：未选中文字，将处理整章正文。')}
            {action === 'generate' && '生成：根据下方要求与当前正文上下文生成片段。'}
          </p>
          <div className="field-column">
            <b>{action === 'generate' ? '生成要求（必填）' : '额外要求（可选）'}</b>
            <textarea className="textarea" rows={3} value={instruction} onChange={(e) => setInstruction(e.target.value)} placeholder={action === 'generate' ? '例如：写一个雨夜归乡的开场，约 300 字' : '例如：更克制一些，不要改变情节'} />
          </div>
          <div className="ai-run-row">
            <button className="btn primary" onClick={() => { void run(); }} disabled={!configured || busy || (action === 'generate' && !instruction.trim())}>{busy ? '生成中…' : '开始'}</button>
            {busy && <span className="muted smalltext">正在请求模型服务，最长约 60 秒…</span>}
          </div>
          {error && <div className="warn-note">调用失败：{error}</div>}
          {result && (
            <>
              <div className="field-column">
                <b>结果（可修改后插入）</b>
                <textarea className="textarea ai-result" rows={10} value={result} onChange={(e) => setResult(e.target.value)} />
              </div>
              <div className="modal-actions">
                <button className="btn" onClick={() => { setResult(''); }}>清空</button>
                <button className="btn" onClick={() => { onReplaceSelection(result); onClose(); }} disabled={!hasSelection || !result.trim()}>替换选中内容</button>
                <button className="btn primary" onClick={() => { onInsert(result); onClose(); }} disabled={!result.trim()}>插入到光标处</button>
              </div>
            </>
          )}
        </div>
      </div>
    </div>
  );
}
