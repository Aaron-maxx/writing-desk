import { useEffect, useRef, useState } from 'react';
import type { Book, Snapshot } from './types';
import { db } from './db';
import {
  localDateKey, formatDateTime, diffLines, diffChars, buildLineHunks, applySelectedHunks,
} from './shared';
import {
  getDeviceInfo, fetchDailyStats, pushDailyStats, searchBookApi, replaceBookApi,
  previewTxtImportApi, importTxtBookApi,
  type DailyStatsResponse, type SearchResponse, type ReplaceResponse, type TxtPreviewResponse,
} from './sync';

function errText(e: unknown): string {
  return e instanceof Error ? e.message : String(e);
}

/** P1-03：每日目标 + 跨设备统计热力图与近 14 日柱状图。 */
export function StatsModal({ goal, localToday, onClose, onSetGoal }: {
  goal: number;
  localToday: number;
  onClose: () => void;
  onSetGoal: (n: number) => void;
}) {
  const [data, setData] = useState<DailyStatsResponse | null>(null);
  const [error, setError] = useState('');
  const [loading, setLoading] = useState(true);
  const [goalDraft, setGoalDraft] = useState(String(goal));

  useEffect(() => {
    let active = true;
    (async () => {
      try {
        const dev = getDeviceInfo();
        await pushDailyStats({ deviceId: dev.deviceId, deviceName: dev.deviceName, date: localDateKey(), words: localToday });
        const r = await fetchDailyStats(84);
        if (active) setData(r);
      } catch (e) {
        if (active) setError(errText(e));
      } finally {
        if (active) setLoading(false);
      }
    })();
    return () => { active = false; };
    // 只在打开时拉一次；本地今日字数单独合并展示
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const todayKey = localDateKey();
  const days = (data?.days || []).map((d) => (d.date === todayKey ? { ...d, words: Math.max(d.words, localToday) } : d));
  const g = Math.max(1, Number(goal) || 2000);
  const maxWords = Math.max(g, ...days.map((d) => d.words), 1);
  const last14 = days.slice(-14);
  const weekTotal = last14.slice(-7).reduce((s, d) => s + d.words, 0);
  const pct = Math.min(100, Math.round((localToday / g) * 100));
  const weekBuckets: { label: string; words: number }[] = [];
  for (let i = days.length; i > 0; i -= 7) {
    const chunk = days.slice(Math.max(0, i - 7), i);
    weekBuckets.unshift({ label: chunk[chunk.length - 1]?.date.slice(5) || '', words: chunk.reduce((s, d) => s + d.words, 0) });
  }
  const weekMax = Math.max(1, ...weekBuckets.map((w) => w.words));
  const weekPoints = weekBuckets.map((w, i) => {
    const x = weekBuckets.length <= 1 ? 160 : 10 + (i / (weekBuckets.length - 1)) * 300;
    const y = 90 - (w.words / weekMax) * 78;
    return { x, y, ...w };
  });

  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true">
      <div className="modal-card wide stats-modal">
        <div className="modal-head">
          <div><h2>写作统计</h2><p className="muted smalltext">每日目标与跨设备统计（服务端按设备汇总）；今日字数同时包含本机尚未同步的输入。</p></div>
          <button className="icon-btn" onClick={onClose} aria-label="关闭">✕</button>
        </div>
        <div className="modal-body p1-modal-body">
          {loading && <p className="muted smalltext">加载统计中…</p>}
          {error && <div className="warn-note">服务端统计暂不可用：{error}（仍显示本机今日数据）</div>}
          <div className="stats-head">
            <div className="stats-today">
              <div className="stats-big">{localToday.toLocaleString('zh-CN')} <small>/ {g.toLocaleString('zh-CN')} 字</small></div>
              <div className="stats-sub">今日已写 · 完成 {pct}% · 本周 {weekTotal.toLocaleString('zh-CN')} 字</div>
              <div className="stats-progress"><i style={{ width: `${pct}%` }} /></div>
            </div>
            <form className="stats-goal" onSubmit={(e) => {
              e.preventDefault();
              const n = Math.max(1, Math.min(100000, Math.trunc(Number(goalDraft) || 0)));
              if (n > 0) onSetGoal(n);
            }}>
              <label className="field-column"><b>每日目标（字）</b><input className="input" type="number" min={1} max={100000} value={goalDraft} onChange={(e) => setGoalDraft(e.target.value)} /></label>
              <button className="btn small primary" type="submit">保存目标</button>
            </form>
          </div>
          <h3 className="p1-subhead">最近 12 周</h3>
          {days.length > 0 ? (
            <div className="heatmap" aria-label="每日字数热力图">
              {days.map((d) => {
                const ratio = d.words / g;
                const level = ratio <= 0 ? 0 : ratio < 0.25 ? 1 : ratio < 0.5 ? 2 : ratio < 1 ? 3 : 4;
                return <span key={d.date} className={`heat-cell heat-${level}`} title={`${d.date}：${d.words.toLocaleString('zh-CN')} 字（${d.devices} 台设备）`} />;
              })}
            </div>
          ) : <p className="muted smalltext">暂无服务端统计数据。</p>}
          <div className="heat-legend"><span>少</span><i className="heat-cell heat-0" /><i className="heat-cell heat-1" /><i className="heat-cell heat-2" /><i className="heat-cell heat-3" /><i className="heat-cell heat-4" /><span>多（按每日目标）</span></div>
          <h3 className="p1-subhead">最近 14 天（日柱状图）</h3>
          <div className="stats-bars" aria-label="最近 14 天字数柱状图">
            {last14.map((d) => (
              <div key={d.date} className="stats-bar-col" title={`${d.date}：${d.words} 字`}>
                <div className="stats-bar" style={{ height: `${Math.max(2, Math.round((d.words / maxWords) * 120))}px` }} />
                <span className="stats-bar-label">{d.date.slice(5)}</span>
              </div>
            ))}
          </div>
          <h3 className="p1-subhead">最近 12 周（周曲线）</h3>
          <svg className="stats-week-chart" viewBox="0 0 320 100" role="img" aria-label="每周字数曲线">
            <polyline fill="none" stroke="currentColor" strokeWidth="2" points={weekPoints.map((p) => `${p.x.toFixed(1)},${p.y.toFixed(1)}`).join(' ')} />
            {weekPoints.map((p, i) => (
              <g key={i}>
                <circle cx={p.x} cy={p.y} r="3" fill="currentColor" />
                <text x={p.x} y={Math.max(10, p.y - 7)} textAnchor="middle" fontSize="8" fill="currentColor">{p.words}</text>
                <text x={p.x} y="98" textAnchor="middle" fontSize="7" fill="currentColor">{p.label}</text>
              </g>
            ))}
          </svg>
        </div>
      </div>
    </div>
  );
}

/** P1-01：全书搜索 + 跨章替换（替换前每章生成快照）。 */
export function SearchReplaceModal({ book, onClose, onDone }: {
  book: Book;
  onClose: () => void;
  onDone: () => Promise<void> | void;
}) {
  const [query, setQuery] = useState('');
  const [replacement, setReplacement] = useState('');
  const [caseSensitive, setCaseSensitive] = useState(false);
  const [result, setResult] = useState<SearchResponse | null>(null);
  const [loading, setLoading] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [confirming, setConfirming] = useState(false);
  const [replaceResult, setReplaceResult] = useState<ReplaceResponse | null>(null);

  const doSearch = async () => {
    const q = query.trim();
    if (!q) { setError('请输入要搜索的文本'); return; }
    setLoading(true); setError(''); setReplaceResult(null); setConfirming(false);
    try {
      const r = await searchBookApi(book.id, q, caseSensitive);
      setResult(r);
    } catch (e) { setError(errText(e)); }
    finally { setLoading(false); }
  };

  const doReplace = async () => {
    setBusy(true); setError('');
    try {
      const dev = getDeviceInfo();
      const r = await replaceBookApi({ bookId: book.id, query: query.trim(), replacement, caseSensitive, deviceId: dev.deviceId });
      setReplaceResult(r);
      setResult(null);
      setConfirming(false);
      await onDone();
    } catch (e) { setError(errText(e)); }
    finally { setBusy(false); }
  };

  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true">
      <div className="modal-card wide search-modal">
        <div className="modal-head">
          <div><h2>全书搜索与替换 · {book.title}</h2><p className="muted smalltext">搜索当前作品所有章节正文；跨章替换前会为每个命中章节自动生成快照（可在历史版本里恢复）。</p></div>
          <button className="icon-btn" onClick={onClose} aria-label="关闭">✕</button>
        </div>
        <div className="modal-body p1-modal-body">
          <form className="search-form" onSubmit={(e) => { e.preventDefault(); void doSearch(); }}>
            <input className="input" autoFocus value={query} onChange={(e) => setQuery(e.target.value)} placeholder="要查找的文本（支持跨章）" maxLength={200} />
            <button className="btn small" type="submit" disabled={loading}>{loading ? '搜索中…' : '搜索'}</button>
          </form>
          <label className="check"><input type="checkbox" checked={caseSensitive} onChange={(e) => setCaseSensitive(e.target.checked)} />区分大小写</label>
          <div className="search-replace-row">
            <input className="input" value={replacement} onChange={(e) => setReplacement(e.target.value)} placeholder="替换为（留空表示删除）" maxLength={200} />
            <button className="btn primary small" disabled={!result || result.total === 0 || busy} onClick={() => setConfirming(true)}>跨章替换</button>
          </div>
          {error && <div className="warn-note">{error}</div>}
          {confirming && result && (
            <div className="confirm-panel">
              <b>确认替换：</b>共 {result.total} 处，涉及 {result.matches.length} 章。替换前会自动为每个命中章节创建快照。
              <div className="row-gap" style={{ marginTop: 8 }}>
                <button className="btn primary small" disabled={busy} onClick={() => { void doReplace(); }}>{busy ? '替换中…' : '确认替换'}</button>
                <button className="btn small" disabled={busy} onClick={() => setConfirming(false)}>取消</button>
              </div>
            </div>
          )}
          {replaceResult && (
            <div className="confirm-panel ok">
              <b>替换完成：</b>共替换 {replaceResult.totalReplaced} 处，涉及 {replaceResult.chapters.length} 章；已生成 {replaceResult.chapters.length} 个替换前快照。正在同步到服务器…
            </div>
          )}
          {result && (
            <div className="search-results">
              <div className="p1-result-summary">找到 <b>{result.total}</b> 处，涉及 <b>{result.matches.length}</b> 章</div>
              {result.matches.length === 0 && <p className="muted smalltext">没有找到匹配内容。</p>}
              {result.matches.map((m) => (
                <div key={m.chapterId} className="search-match">
                  <div className="search-match-head"><b>{m.title || '未命名章节'}</b><span className="tag">{m.kind === 'outline' ? '大纲' : '正文'} · {m.count} 处</span></div>
                  {m.snippets.slice(0, 5).map((s, i) => (
                    <div key={i} className="search-snippet">…{s.before}<mark>{s.match}</mark>{s.after}…</div>
                  ))}
                  {m.count > 5 && <div className="muted smalltext">还有 {m.count - 5} 处未展示</div>}
                </div>
              ))}
            </div>
          )}
        </div>
      </div>
    </div>
  );
}

/** P1-05：TXT 文件导入拆章（服务端解析预览，确认后创建书/卷/章）。 */
export function TxtImportModal({ onClose, onImported }: {
  onClose: () => void;
  onImported: (bookId: string) => Promise<void> | void;
}) {
  const fileRef = useRef<HTMLInputElement | null>(null);
  const [title, setTitle] = useState('');
  const [author, setAuthor] = useState('');
  const [intro, setIntro] = useState('');
  const [text, setText] = useState('');
  const [fileName, setFileName] = useState('');
  const [preview, setPreview] = useState<TxtPreviewResponse | null>(null);
  const [busy, setBusy] = useState(false);
  const [importing, setImporting] = useState(false);
  const [error, setError] = useState('');

  const runPreview = async (content: string, ttl: string) => {
    if (!content.trim()) { setError('请选择或粘贴 TXT 内容'); return; }
    setBusy(true); setError('');
    try {
      const p = await previewTxtImportApi(content, ttl);
      setPreview(p);
    } catch (e) { setError(errText(e)); setPreview(null); }
    finally { setBusy(false); }
  };

  const onFile = async (file: File | null) => {
    if (!file) return;
    setFileName(file.name);
    const t = await file.text();
    setText(t);
    const ttl = title.trim() || file.name.replace(/\.txt$/i, '');
    if (!title.trim()) setTitle(ttl);
    await runPreview(t, ttl);
  };

  const doImport = async () => {
    if (!preview || !text.trim()) return;
    setImporting(true); setError('');
    try {
      const dev = getDeviceInfo();
      const r = await importTxtBookApi({
        title: title.trim() || fileName.replace(/\.txt$/i, '') || 'TXT 导入作品',
        author: author.trim(), intro: intro.trim(), text,
        deviceId: dev.deviceId,
      });
      await onImported(r.book.id);
    } catch (e) { setError(errText(e)); }
    finally { setImporting(false); }
  };

  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true">
      <div className="modal-card wide txt-import-modal">
        <div className="modal-head">
          <div><h2>导入 TXT 并拆章</h2><p className="muted smalltext">支持按「第X章 / 第X回 / 第X节」拆章，以及「第X卷」分卷；没有章标题时整篇作为一章。导入后写入服务器并同步到所有设备。</p></div>
          <button className="icon-btn" onClick={onClose} aria-label="关闭">✕</button>
        </div>
        <div className="modal-body p1-modal-body">
          <div className="row-gap">
            <input ref={fileRef} type="file" accept=".txt,text/plain" style={{ display: 'none' }} onChange={(e) => { void onFile(e.target.files?.[0] || null); }} />
            <button className="btn small" onClick={() => fileRef.current?.click()}>选择 TXT 文件</button>
            {fileName && <span className="muted smalltext">{fileName}</span>}
            <button className="btn small" disabled={busy || !text.trim()} onClick={() => { void runPreview(text, title); }}>{busy ? '解析中…' : '重新预览'}</button>
          </div>
          <div className="form-grid-3">
            <label className="field-column"><b>书名</b><input className="input" value={title} onChange={(e) => setTitle(e.target.value)} maxLength={100} placeholder="默认取文件名" /></label>
            <label className="field-column"><b>作者</b><input className="input" value={author} onChange={(e) => setAuthor(e.target.value)} maxLength={50} placeholder="可选" /></label>
            <label className="field-column"><b>简介</b><input className="input" value={intro} onChange={(e) => setIntro(e.target.value)} placeholder="可选" /></label>
          </div>
          <label className="field-column"><b>或直接粘贴 TXT 文本</b><textarea className="input textarea" rows={4} value={text} onChange={(e) => setText(e.target.value)} placeholder="粘贴后点「重新预览」" /></label>
          {error && <div className="warn-note">{error}</div>}
          {preview && (
            <div className="txt-preview">
              <div className="p1-result-summary">将导入 {preview.counts.volumes} 卷、{preview.counts.chapters} 章</div>
              {preview.chapters.map((c, i) => (
                <div key={i} className="search-match">
                  <div className="search-match-head"><b>{c.title}</b><span className="tag">{c.volumeTitle} · {c.wordCount.toLocaleString('zh-CN')} 字</span></div>
                  <div className="search-snippet">{c.content.slice(0, 80)}{c.content.length > 80 ? '…' : ''}</div>
                </div>
              ))}
            </div>
          )}
          <div className="modal-actions inline-actions">
            <button className="btn" onClick={onClose}>取消</button>
            <button className="btn primary" disabled={!preview || importing} onClick={() => { void doImport(); }}>{importing ? '导入中…' : '确认导入'}</button>
          </div>
        </div>
      </div>
    </div>
  );
}

export interface ChapterMeta { note: string; tags: string[] }

/** P1-02：章节备注/标签（存 setting key：chapter.meta.<chapterId>，随同步）。 */
export function ChapterMetaModal({ chapterTitle, initial, onSave, onClose }: {
  chapterTitle: string;
  initial: ChapterMeta;
  onSave: (meta: ChapterMeta) => Promise<void> | void;
  onClose: () => void;
}) {
  const [note, setNote] = useState(initial.note || '');
  const [tags, setTags] = useState((initial.tags || []).join(', '));
  const [busy, setBusy] = useState(false);
  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true">
      <div className="modal-card">
        <div className="modal-head"><div><h2>备注 / 标签 · {chapterTitle}</h2><p className="muted smalltext">保存后同步到所有设备（设置键会自动保存）。</p></div><button className="icon-btn" onClick={onClose} aria-label="关闭">✕</button></div>
        <div className="modal-body form-col">
          <label className="field-column"><b>章节备注</b><textarea className="input textarea" rows={4} value={note} onChange={(e) => setNote(e.target.value)} placeholder="本章要点、待改内容、伏笔…" maxLength={2000} /></label>
          <label className="field-column"><b>标签</b><input className="input" value={tags} onChange={(e) => setTags(e.target.value)} placeholder="用逗号或空格分隔，例如：伏笔, 战斗, 待修" /></label>
          <div className="modal-actions inline-actions"><button className="btn" onClick={onClose}>取消</button><button className="btn primary" disabled={busy} onClick={() => { setBusy(true); void Promise.resolve(onSave({ note: note.trim(), tags: tags.split(/[,，\s]+/).map((s) => s.trim()).filter(Boolean).slice(0, 30) })).finally(() => setBusy(false)); }}>{busy ? '保存中…' : '保存'}</button></div>
        </div>
      </div>
    </div>
  );
}

export interface CharacterCard { id: string; name: string; identity: string; relations: string; note: string }

/** P1-02：角色卡编辑（存 setting key：book.characters.<bookId>，随书同步）。 */
export function CharacterModal({ initial, onSave, onClose }: {
  initial: CharacterCard;
  onSave: (card: CharacterCard) => Promise<void> | void;
  onClose: () => void;
}) {
  const [card, setCard] = useState<CharacterCard>(initial);
  const [busy, setBusy] = useState(false);
  const set = (key: keyof CharacterCard, val: string) => setCard((c) => ({ ...c, [key]: val }));
  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true">
      <div className="modal-card">
        <div className="modal-head"><div><h2>{initial.name ? '编辑角色卡' : '新建角色卡'}</h2><p className="muted smalltext">角色卡保存在本书设置里，随同步到其他设备。</p></div><button className="icon-btn" onClick={onClose} aria-label="关闭">✕</button></div>
        <div className="modal-body form-col">
          <label className="field-column"><b>姓名</b><input className="input" autoFocus value={card.name} onChange={(e) => set('name', e.target.value)} maxLength={60} /></label>
          <label className="field-column"><b>身份</b><input className="input" value={card.identity} onChange={(e) => set('identity', e.target.value)} placeholder="例如：主角 / 反派 / 师父" maxLength={100} /></label>
          <label className="field-column"><b>关系</b><input className="input" value={card.relations} onChange={(e) => set('relations', e.target.value)} placeholder="例如：沈青的父亲；与林晚是旧识" maxLength={300} /></label>
          <label className="field-column"><b>备注</b><textarea className="input textarea" rows={3} value={card.note} onChange={(e) => set('note', e.target.value)} maxLength={1000} /></label>
          <div className="modal-actions inline-actions">
            <button className="btn" onClick={onClose}>取消</button>
            <button className="btn primary" disabled={busy || !card.name.trim()} onClick={() => { setBusy(true); void Promise.resolve(onSave({ ...card, name: card.name.trim() })).finally(() => setBusy(false)); }}>{busy ? '保存中…' : '保存'}</button>
          </div>
        </div>
      </div>
    </div>
  );
}

const HISTORY_REASON: Record<string, string> = {
  auto: '自动快照', manual: '手动快照', beforeFormat: '排版前快照', beforeRestore: '恢复前快照', beforeConflictResolve: '冲突解决前快照',
};

/** P1-10：任意两版本逐字 diff + 行级 hunk 局部合并。任意快照或当前正文都可作为对比目标。 */
export function HistoryModalP1({ chapter, currentContent, onClose, onRestore, onMerge }: {
  chapter: { id: string; title: string };
  currentContent: string;
  onClose: () => void;
  onRestore: (snapshot: Snapshot) => Promise<void>;
  onMerge: (mergedText: string) => Promise<void>;
}) {
  const [items, setItems] = useState<Snapshot[]>([]);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [compare, setCompare] = useState(false);
  const [compareId, setCompareId] = useState<string>('current');
  const [mode, setMode] = useState<'line' | 'char'>('line');
  const [accepted, setAccepted] = useState<Set<number>>(new Set());
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [mergeBusy, setMergeBusy] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    let active = true;
    (async () => {
      const all = await db.snapshots.where('chapterId').equals(chapter.id).toArray();
      const alive = all.filter((s) => !s.deletedAt).sort((a, b) => b.createdAt.localeCompare(a.createdAt));
      if (!active) return;
      setItems(alive);
      setSelectedId(alive[0]?.id ?? null);
      setLoading(false);
    })();
    return () => { active = false; };
  }, [chapter.id]);

  const selected = items.find((s) => s.id === selectedId) || null;
  const target = compareId === 'current' ? currentContent : (items.find((s) => s.id === compareId)?.content ?? '');
  const oldText = selected?.content ?? '';
  const hunks = compare ? buildLineHunks(oldText, target) : [];
  const changeHunks = hunks.filter((h) => h.type === 'change');
  const chars = compare && mode === 'char' ? diffChars(oldText, target) : [];

  useEffect(() => {
    setAccepted(new Set());
  }, [selectedId, compareId, compare]);

  // 默认对比目标：另一条最新快照或当前正文
  useEffect(() => {
    if (!compare) return;
    if (compareId !== 'current' && compareId === selectedId) {
      const other = items.find((s) => s.id !== selectedId);
      setCompareId(other ? other.id : 'current');
    }
  }, [compare, compareId, selectedId, items]);

  const doRestore = async () => {
    if (!selected) return;
    setBusy(true); setError('');
    try { await onRestore(selected); } catch (e) { setError(errText(e)); } finally { setBusy(false); }
  };

  const doMerge = async () => {
    if (!selected) return;
    setMergeBusy(true); setError('');
    try {
      const merged = applySelectedHunks(selected.content, hunks, accepted);
      await onMerge(merged);
    } catch (e) { setError(errText(e)); } finally { setMergeBusy(false); }
  };

  const toggleHunk = (id: number) => {
    setAccepted((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id); else next.add(id);
      return next;
    });
  };

  const charPreview = chars.slice(0, 400);
  const charTotal = chars.reduce((s, c) => s + Array.from(c.text).length, 0);

  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true">
      <div className="modal-card wide history-modal">
        <div className="modal-head">
          <div><h2>历史版本 · {chapter.title || '未命名章节'}</h2><p className="muted smalltext">可选任意两条版本或当前正文逐字对比；局部合并以左侧快照为基线，勾选要采纳的变更 hunk，应用前自动保存当前正文快照。</p></div>
          <button className="icon-btn" onClick={onClose} aria-label="关闭">✕</button>
        </div>
        <div className="history-layout">
          <div className="history-list">
            {loading && <p className="muted smalltext" style={{ padding: 14 }}>加载中…</p>}
            {!loading && items.length === 0 && <p className="muted smalltext" style={{ padding: 14 }}>还没有历史版本。编辑后切换或点击「保存历史版本」即可创建。</p>}
            {items.map((s) => (
              <button key={s.id} className={`hist-row ${selectedId === s.id ? 'on' : ''}`} onClick={() => setSelectedId(s.id)}>
                <div className="hist-row-top"><b>{HISTORY_REASON[s.reason] || s.reason}</b><span className="tag">{formatDateTime(s.createdAt)}</span></div>
                <div className="hist-row-meta"><span>{s.wordCount.toLocaleString('zh-CN')} 字</span>{s.note && <span>备注：{s.note}</span>}<span>revision {s.chapterRevision}</span></div>
              </button>
            ))}
            <div className="hist-current-hint muted smalltext">当前正文最新字数：{currentContent.length.toLocaleString('zh-CN')} 字符</div>
          </div>
          <div className="history-preview">
            {selected ? (
              <>
                <div className="history-preview-head p1-history-head">
                  <b>{HISTORY_REASON[selected.reason] || selected.reason} · {formatDateTime(selected.createdAt)}</b>
                  <label className="check"><input type="checkbox" checked={compare} onChange={(e) => setCompare(e.target.checked)} />对比</label>
                  {compare && (
                    <>
                      <select className="select small" value={compareId} onChange={(e) => setCompareId(e.target.value)} aria-label="对比目标">
                        <option value="current">当前正文</option>
                        {items.filter((s) => s.id !== selected.id).map((s) => (
                          <option key={s.id} value={s.id}>{HISTORY_REASON[s.reason] || s.reason} · {formatDateTime(s.createdAt)}</option>
                        ))}
                      </select>
                      <div className="seg small-seg">
                        <button className={mode === 'line' ? 'on' : ''} onClick={() => setMode('line')}>逐行 + 局部合并</button>
                        <button className={mode === 'char' ? 'on' : ''} onClick={() => setMode('char')}>逐字对比</button>
                      </div>
                    </>
                  )}
                </div>
                {error && <div className="warn-note">{error}</div>}
                {!compare ? (
                  <pre className="history-pre">{selected.content}</pre>
                ) : mode === 'char' ? (
                  <div className="diff-chars" aria-label="逐字版本对比">
                    {charPreview.map((c, i) => (
                      <span key={i} className={`diff-char ${c.type}`}>{c.text}</span>
                    ))}
                    {charTotal > charPreview.reduce((s, c) => s + Array.from(c.text).length, 0) && (
                      <div className="muted smalltext" style={{ padding: 8 }}>内容较长，仅展示前 400 个 diff 块；可切换到「逐行 + 局部合并」查看全文。</div>
                    )}
                  </div>
                ) : (
                  <div className="diff-merge">
                    <div className="diff-controls">
                      <span className="muted smalltext">勾选要采纳的变更（未勾选保留基线行）：</span>
                      <button className="btn small" onClick={() => setAccepted(new Set(changeHunks.map((h) => h.id)))} disabled={!changeHunks.length}>全选</button>
                      <button className="btn small" onClick={() => setAccepted(new Set())} disabled={!accepted.size}>全不选</button>
                      <span className="grow" />
                      <button className="btn primary small" onClick={() => { void doMerge(); }} disabled={mergeBusy || !changeHunks.length}>{mergeBusy ? '合并中…' : '局部合并到当前章节'}</button>
                    </div>
                    <div className="diff-view" aria-label="版本对比">
                      {hunks.length === 0 && <div className="muted smalltext" style={{ padding: 10 }}>两个版本内容一致。</div>}
                      {hunks.map((h) => h.type === 'same' ? (
                        h.ops.map((d, i) => <div key={`${h.id}-${i}`} className="diff-line same">  {d.text || ' '}</div>)
                      ) : (
                        <div key={h.id} className={`diff-hunk ${accepted.has(h.id) ? 'accepted' : ''}`}>
                          <label className="diff-hunk-check">
                            <input type="checkbox" checked={accepted.has(h.id)} onChange={() => toggleHunk(h.id)} />
                            <span>采纳变更 #{h.id + 1}</span>
                          </label>
                          {h.ops.map((d, i) => (
                            <div key={i} className={`diff-line ${d.type}`}>{d.type === 'add' ? '+ ' : d.type === 'del' ? '- ' : '  '}{d.text || ' '}</div>
                          ))}
                        </div>
                      ))}
                    </div>
                  </div>
                )}
                <div className="history-preview-foot">
                  <span className="muted smalltext">恢复只替换正文，不改标题；当前正文会先保存为 beforeRestore 快照。</span>
                  <span className="grow" />
                  <button className="btn" onClick={() => { void navigator.clipboard?.writeText(selected.content); }}>复制</button>
                  <button className="btn primary" onClick={doRestore} disabled={busy}>{busy ? '恢复中…' : '恢复此版本'}</button>
                </div>
              </>
            ) : <p className="muted smalltext" style={{ padding: 20 }}>选择左侧一条快照查看。</p>}
          </div>
        </div>
      </div>
    </div>
  );
}
