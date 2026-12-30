import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import Editor from './Editor';
import {
  db, nowIso, newId, queueMutation, setSettingValue,
} from './db';
import type { Book, Chapter, Conflict, OutboxEntry, SettingRow, Snapshot, Volume } from './types';
import {
  DEFAULT_SETTINGS, countWords, formatText, diffLines, formatDateTime, localDateKey,
  settingsFromRows, buildTxtLocal, normalizeExportOptions, safeFilename, stampNow, downloadBlob,
} from './shared';
import type { AppSettings } from './types';
import {
  syncNow, resolveConflictRemote, fetchServerExport, fetchBackupExport, uploadBackupImport,
  getDeviceInfo, setDeviceName, pushDailyStats, fetchRemoteBackupStatus, uploadRemoteBackup, drillRemoteBackup,
  fetchPlugins, fetchPluginExport, getApiBase, setApiBase, hasBasicAuth, setBasicAuth,
  type PluginManifest,
  type SyncResult,
} from './sync';
import {
  StatsModal, SearchReplaceModal, TxtImportModal, ChapterMetaModal, CharacterModal, HistoryModalP1,
  type ChapterMeta, type CharacterCard,
} from './P1Modals';
import AiSettings from './AiSettings';
import PluginSettings from './PluginSettings';

type View = 'shelf' | 'book' | 'editor' | 'settings' | 'export' | 'trash';

const REASON_LABEL: Record<string, string> = {
  auto: '自动快照', manual: '手动快照', beforeFormat: '排版前快照', beforeRestore: '恢复前快照', beforeConflictResolve: '冲突解决前快照',
};

const CASCADE_VOL_KEY = (id: string) => `writingdesk.cascade.vol.${id}`;
const CASCADE_BOOK_KEY = (id: string) => `writingdesk.cascade.book.${id}`;

function loadCascade(key: string): string[] {
  try { const s = localStorage.getItem(key); return s ? JSON.parse(s) as string[] : []; } catch { return []; }
}
function saveCascade(key: string, ids: string[]): void {
  try { if (ids.length) localStorage.setItem(key, JSON.stringify(ids)); else localStorage.removeItem(key); } catch { /* ignore */ }
}

interface DailyState { date: string; added: number; activeMs: number; lastInputAt: number }

function loadDaily(): DailyState {
  const today = localDateKey();
  try {
    const raw = localStorage.getItem('writingdesk.daily');
    if (raw) {
      const d = JSON.parse(raw) as DailyState;
      if (d.date === today) return d;
    }
  } catch { /* ignore */ }
  return { date: today, added: 0, activeMs: 0, lastInputAt: 0 };
}

function HistoryModal({ chapter, currentContent, onClose, onRestore }: {
  chapter: Chapter;
  currentContent: string;
  onClose: () => void;
  onRestore: (snapshot: Snapshot) => Promise<void>;
}) {
  const [items, setItems] = useState<Snapshot[]>([]);
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [compare, setCompare] = useState(false);
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const selected = items.find((s) => s.id === selectedId) || null;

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

  const doRestore = async () => {
    if (!selected) return;
    setBusy(true);
    try { await onRestore(selected); } finally { setBusy(false); }
  };

  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true">
      <div className="modal-card wide history-modal">
        <div className="modal-head">
          <div><h2>历史版本 · {chapter.title || '未命名章节'}</h2><p className="muted smalltext">自动快照每章保留最近 100 条；手动快照不自动删除；恢复前会自动生成 beforeRestore 快照。</p></div>
          <button className="icon-btn" onClick={onClose} aria-label="关闭">✕</button>
        </div>
        <div className="history-layout">
          <div className="history-list">
            {loading && <p className="muted smalltext" style={{ padding: 14 }}>加载中…</p>}
            {!loading && items.length === 0 && <p className="muted smalltext" style={{ padding: 14 }}>还没有历史版本。编辑后切换或点击「保存历史版本」即可创建。</p>}
            {items.map((s) => (
              <button key={s.id} className={`hist-row ${selectedId === s.id ? 'on' : ''}`} onClick={() => setSelectedId(s.id)}>
                <div className="hist-row-top"><b>{REASON_LABEL[s.reason] || s.reason}</b><span className="tag">{formatDateTime(s.createdAt)}</span></div>
                <div className="hist-row-meta"><span>{s.wordCount.toLocaleString('zh-CN')} 字</span>{s.note && <span>备注：{s.note}</span>}<span>revision {s.chapterRevision}</span></div>
              </button>
            ))}
          </div>
          <div className="history-preview">
            {selected ? (
              <>
                <div className="history-preview-head">
                  <b>{REASON_LABEL[selected.reason] || selected.reason} · {formatDateTime(selected.createdAt)}</b>
                  <label className="check"><input type="checkbox" checked={compare} onChange={(e) => setCompare(e.target.checked)} />与当前正文对比</label>
                </div>
                {compare ? (
                  <div className="diff-view" aria-label="版本对比">
                    {diffLines(selected.content, currentContent).slice(0, 1200).map((d, i) => (
                      <div key={i} className={`diff-line ${d.type}`}>{d.type === 'add' ? '+ ' : d.type === 'del' ? '- ' : '  '}{d.text || ' '}</div>
                    ))}
                  </div>
                ) : (
                  <pre className="history-pre">{selected.content}</pre>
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

function ConflictModal({ conflicts, books, chapters, onResolve, onClose }: {
  conflicts: Conflict[];
  books: Book[];
  chapters: Chapter[];
  onResolve: (conflict: Conflict, resolution: 'keep_both' | 'use_copy' | 'keep_server') => Promise<void>;
  onClose: () => void;
}) {
  const [busy, setBusy] = useState<string | null>(null);
  const open = conflicts.filter((c) => !c.resolvedAt);
  const c = open[0];
  if (!c) {
    return (
      <div className="modal-backdrop" role="dialog" aria-modal="true">
        <div className="modal-card"><div className="modal-head"><h2>同步冲突</h2><button className="icon-btn" onClick={onClose} aria-label="关闭">✕</button></div><div className="modal-body"><p>当前没有未处理的冲突。</p></div><div className="modal-actions"><button className="btn primary" onClick={onClose}>关闭</button></div></div>
      </div>
    );
  }
  const master = chapters.find((ch) => ch.id === (c.chapterId || c.entityId));
  const copy = c.copyChapterId ? chapters.find((ch) => ch.id === c.copyChapterId) : null;
  const book = books.find((b) => b.id === c.bookId);
  const act = async (resolution: 'keep_both' | 'use_copy' | 'keep_server') => {
    setBusy(resolution);
    try { await onResolve(c, resolution); } finally { setBusy(null); }
  };
  return (
    <div className="modal-backdrop" role="dialog" aria-modal="true">
      <div className="modal-card wide conflict-modal">
        <div className="modal-head">
          <div>
            <h2>同步冲突 · {master?.title || '章节'}（还有 {open.length} 个待处理）</h2>
            <p className="muted smalltext">作品：{book?.title || '未知作品'}。系统没有覆盖任何一份正文：云端主章节与推送来的冲突副本都已保留。请选择处理方式；任何选择都不会永久删除两份文本，可在回收站或快照找回。</p>
          </div>
          <button className="icon-btn" onClick={onClose} aria-label="关闭">✕</button>
        </div>
        <div className="conflict-versions">
          <div className="conflict-ver">
            <div className="conflict-ver-head"><b>云端主章节</b><span className="tag">revision {master?.revision ?? '—'} · {formatDateTime(master?.updatedAt || c.createdAt)}</span></div>
            <pre className="conflict-pre">{master?.content || '（章节已删除或为空）'}</pre>
          </div>
          <div className="conflict-ver copy">
            <div className="conflict-ver-head"><b>冲突副本（推送来的版本）</b><span className="tag">{c.deviceName || c.deviceId.slice(0, 6)} · {formatDateTime(c.createdAt)}</span></div>
            <pre className="conflict-pre">{copy?.content || (c.copyChapterId ? '（副本无法读取，可能已同步中）' : '（无副本：这是删除/更新冲突，原章节与你的编辑都未被覆盖）')}</pre>
          </div>
        </div>
        <div className="modal-actions conflict-actions">
          <button className="btn" disabled={busy !== null} onClick={() => act('keep_both')}>保留两份</button>
          <button className="btn" disabled={busy !== null || !copy} onClick={() => act('use_copy')}>用冲突副本覆盖主章节（先自动快照）</button>
          <button className="btn primary" disabled={busy !== null} onClick={() => act('keep_server')}>以云端为准（副本进回收站）</button>
        </div>
        <p className="muted smalltext" style={{ padding: '0 20px 16px' }}>冲突副本标题格式：原标题（冲突副本·设备名·时间）。选择「以云端为准」或「用冲突副本覆盖」后，副本章节会进入回收站；回收站不自动过期。</p>
      </div>
    </div>
  );
}

export default function App() {
  const [ready, setReady] = useState(false);
  const [view, setView] = useState<View>('shelf');
  const [books, setBooks] = useState<Book[]>([]);
  const [volumes, setVolumes] = useState<Volume[]>([]);
  const [chapters, setChapters] = useState<Chapter[]>([]);
  const [settings, setSettings] = useState<AppSettings>(DEFAULT_SETTINGS);
  const [conflicts, setConflicts] = useState<Conflict[]>([]);
  const [currentBookId, setCurrentBookId] = useState<string | null>(null);
  const [currentChapterId, setCurrentChapterId] = useState<string | null>(null);
  const [editorRefreshKey, setEditorRefreshKey] = useState(0);
  const [sidebarOpen, setSidebarOpen] = useState(false);
  const [historyOpen, setHistoryOpen] = useState(false);
  const [conflictOpen, setConflictOpen] = useState(false);
  const [newBookOpen, setNewBookOpen] = useState(false);
  const [newBookForm, setNewBookForm] = useState({ title: '', author: '', intro: '' });
  const [rawSettings, setRawSettings] = useState<SettingRow[]>([]);
  const [statsOpen, setStatsOpen] = useState(false);
  const [searchOpen, setSearchOpen] = useState(false);
  const [txtImportOpen, setTxtImportOpen] = useState(false);
  const [metaChapter, setMetaChapter] = useState<Chapter | null>(null);
  const [charModal, setCharModal] = useState<CharacterCard | null>(null);
  const [remoteStatus, setRemoteStatus] = useState<{ configured: boolean; dir: string; host: string | null } | null>(null);
  const [plugins, setPlugins] = useState<PluginManifest[]>([]);
  const [pluginErrors, setPluginErrors] = useState<{ dir: string; error: string }[]>([]);
  const [exportPluginId, setExportPluginId] = useState('');
  const [desktopBase, setDesktopBase] = useState(() => getApiBase());
  const [desktopAuthUser, setDesktopAuthUser] = useState('');
  const [desktopAuthPass, setDesktopAuthPass] = useState('');
  const [remoteBusy, setRemoteBusy] = useState('');
  const [remoteMsg, setRemoteMsg] = useState('');
  const [isWide, setIsWide] = useState(typeof window !== 'undefined' && window.innerWidth >= 1100);
  const [toast, setToast] = useState('');
  const toastTimer = useRef<number | null>(null);
  const [syncBusy, setSyncBusy] = useState(false);
  const [online, setOnline] = useState(typeof navigator !== 'undefined' ? navigator.onLine : true);
  const [syncError, setSyncError] = useState('');
  const [lastSyncAt, setLastSyncAt] = useState<string>('');
  const [daily, setDaily] = useState<DailyState>(() => loadDaily());
  const [typingWords, setTypingWords] = useState<number>(0);

  const currentBookIdRef = useRef<string | null>(null);
  const currentChapterIdRef = useRef<string | null>(null);
  const saveTimerRef = useRef<number | null>(null);
  const savingChapterIdRef = useRef<string | null>(null);
  const latestTextRef = useRef('');
  const lastWcRef = useRef(0);
  const syncSoonTimer = useRef<number | null>(null);
  const syncingRef = useRef(false);
  const dailyRef = useRef<DailyState>(daily);
  const flushSaveRef = useRef<(() => Promise<void>) | null>(null);
  const editorDirtyRef = useRef(false);
  const statsPushTimer = useRef<number | null>(null);

  useEffect(() => { currentBookIdRef.current = currentBookId; }, [currentBookId]);
  useEffect(() => { currentChapterIdRef.current = currentChapterId; }, [currentChapterId]);
  useEffect(() => { dailyRef.current = daily; }, [daily]);

  const notify = useCallback((text: string) => {
    setToast(text);
    if (toastTimer.current) window.clearTimeout(toastTimer.current);
    toastTimer.current = window.setTimeout(() => setToast(''), 2600);
  }, []);

  const refreshLocal = useCallback(async () => {
    const [b, v, c, sRows, conf] = await Promise.all([
      db.books.toArray(), db.volumes.toArray(), db.chapters.toArray(), db.settings.toArray(), db.conflicts.toArray(),
    ]);
    setBooks(b.sort((x, y) => x.sortOrder - y.sortOrder || x.createdAt.localeCompare(y.createdAt)));
    setVolumes(v.sort((x, y) => x.sortOrder - y.sortOrder || x.createdAt.localeCompare(y.createdAt)));
    setChapters(c.sort((x, y) => x.sortOrder - y.sortOrder || x.createdAt.localeCompare(y.createdAt)));
    setSettings(settingsFromRows(sRows));
    setRawSettings(sRows);
    setConflicts(conf.sort((x, y) => y.createdAt.localeCompare(x.createdAt)));
  }, []);

  const persistDaily = useCallback((d: DailyState) => {
    dailyRef.current = d;
    setDaily(d);
    try { localStorage.setItem('writingdesk.daily', JSON.stringify(d)); } catch { /* ignore */ }
  }, []);

  const setChapterContext = useCallback((ch: Chapter | null) => {
    savingChapterIdRef.current = ch ? ch.id : null;
    latestTextRef.current = ch ? ch.content : '';
    lastWcRef.current = ch ? ch.wordCount : 0;
    editorDirtyRef.current = false;
    setTypingWords(ch ? ch.wordCount : 0);
  }, []);

  const runSync = useCallback(async (manual: boolean): Promise<SyncResult | null> => {
    if (syncingRef.current) return null;
    syncingRef.current = true;
    setSyncBusy(true);
    try {
      // 同步前先把编辑器里尚未落盘的输入写入本地并加入 outbox，避免 pull 覆盖未保存草稿
      if (flushSaveRef.current) await flushSaveRef.current();
      const result = await syncNow();
      if (result.offline) {
        setOnline(false);
        if (manual) notify('当前离线，改动保存在本机，联网后会自动同步');
        return result;
      }
      if (!result.ok) {
        setSyncError(result.error || '同步失败');
        if (manual) notify(result.error || '同步失败');
        return result;
      }
      setOnline(true);
      setSyncError('');
      setLastSyncAt(new Date().toISOString());
      await refreshLocal();
      const curId = currentChapterIdRef.current;
      if (curId) {
        const cur = await db.chapters.get(curId);
        const outbox = await db.outbox.where('entityType').equals('chapter').toArray();
        const pending = outbox.some((e) => e.entityId === curId);
        if (cur && !pending && !editorDirtyRef.current) {
          if (cur.deletedAt) {
            setCurrentChapterId(null);
          } else if (latestTextRef.current !== cur.content) {
            // 服务端（或其他设备/冲突处理）更新了当前章节，且编辑器没有未保存输入：载入新正文
            savingChapterIdRef.current = cur.id;
            latestTextRef.current = cur.content;
            lastWcRef.current = cur.wordCount;
            setTypingWords(cur.wordCount);
            setEditorRefreshKey((k) => k + 1);
          }
        }
      }
      if (result.epochReset) notify('服务器数据已重置（备份导入/恢复），已清空本地非草稿并全量重新同步');
      if (manual && result.ok) notify('已同步');
      return result;
    } finally {
      syncingRef.current = false;
      setSyncBusy(false);
    }
  }, [notify, refreshLocal]);

  const scheduleSyncSoon = useCallback(() => {
    if (syncSoonTimer.current) window.clearTimeout(syncSoonTimer.current);
    syncSoonTimer.current = window.setTimeout(() => { void runSync(false); }, 1800);
  }, [runSync]);

  // 同步循环/在线恢复
  useEffect(() => {
    const onOnline = () => { setOnline(true); void runSync(false); };
    const onOffline = () => setOnline(false);
    window.addEventListener('online', onOnline);
    window.addEventListener('offline', onOffline);
    const timer = window.setInterval(() => { if (navigator.onLine) void runSync(false); }, 20_000);
    return () => {
      window.removeEventListener('online', onOnline);
      window.removeEventListener('offline', onOffline);
      window.clearInterval(timer);
    };
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  const flushSave = useCallback(async (chapterId?: string | null): Promise<void> => {
    if (saveTimerRef.current) { window.clearTimeout(saveTimerRef.current); saveTimerRef.current = null; }
    const id = chapterId ?? savingChapterIdRef.current;
    if (!id) return;
    const ch = await db.chapters.get(id);
    if (!ch) return;
    const text = latestTextRef.current;
    if (ch.content === text) { editorDirtyRef.current = false; return; }
    const now = nowIso();
    const wc = countWords(text);
    const updated: Chapter = { ...ch, content: text, wordCount: wc, updatedAt: now, dirty: 1 };
    await db.chapters.put(updated);
    await queueMutation('chapter', id, 'upsert', {
      bookId: updated.bookId, volumeId: updated.volumeId, title: updated.title,
      content: updated.content, kind: updated.kind, sortOrder: updated.sortOrder,
    }, ch.baseRevision ?? ch.revision ?? 0);
    await maybeAutoSnapshot(updated);
    await refreshLocal();
    if (latestTextRef.current === text) editorDirtyRef.current = false;
    scheduleSyncSoon();
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [refreshLocal, scheduleSyncSoon]);
  flushSaveRef.current = flushSave;

  const maybeAutoSnapshot = useCallback(async (ch: Chapter): Promise<void> => {
    const existing = (await db.snapshots.where('chapterId').equals(ch.id).toArray())
      .filter((s) => s.reason === 'auto' && !s.deletedAt)
      .sort((a, b) => b.createdAt.localeCompare(a.createdAt));
    const last = existing[0];
    if (last && Date.now() - new Date(last.createdAt).getTime() < 5 * 60 * 1000) return;
    if (last && last.content === ch.content) return;
    await createSnapshotRow(ch, 'auto', ch.content, '', ch.revision);
    // 自动快照每章保留最近 100 条，超出删除最旧 auto（手动快照不自动删）
    const autos = (await db.snapshots.where('chapterId').equals(ch.id).toArray())
      .filter((s) => s.reason === 'auto' && !s.deletedAt)
      .sort((a, b) => b.createdAt.localeCompare(a.createdAt));
    for (const s of autos.slice(100)) {
      await db.snapshots.put({ ...s, deletedAt: nowIso() });
      await queueMutation('snapshot', s.id, 'delete', {}, 0);
    }
  }, []);

  const createSnapshotRow = useCallback(async (chapter: Chapter, reason: Snapshot['reason'], content: string, note: string, chapterRevision: number): Promise<Snapshot> => {
    const now = nowIso();
    const s: Snapshot = {
      id: newId(), chapterId: chapter.id, bookId: chapter.bookId, title: chapter.title, content,
      wordCount: countWords(content), reason, chapterRevision, note, createdAt: now,
      createdByDeviceId: getDeviceInfo().deviceId, dirty: 1,
    };
    await db.snapshots.put(s);
    await queueMutation('snapshot', s.id, 'upsert', {
      chapterId: s.chapterId, bookId: s.bookId, title: s.title, content: s.content,
      reason: s.reason, chapterRevision: s.chapterRevision, note: s.note,
    }, 0);
    scheduleSyncSoon();
    return s;
  }, [scheduleSyncSoon]);

  // 启动：读取本地数据并首次同步
  useEffect(() => {
    let active = true;
    (async () => {
      await refreshLocal();
      if (!active) return;
      // 如果本地没有任何设置（首次运行），也把默认设置落入 DB 以便后续保存
      const settingsRows = await db.settings.toArray();
      if (settingsRows.length === 0) {
        for (const key of Object.keys(DEFAULT_SETTINGS)) {
          const valueJson = JSON.stringify((DEFAULT_SETTINGS as unknown as Record<string, unknown>)[key]);
          const row: SettingRow = { key, valueJson, revision: 0, updatedAt: nowIso(), dirty: 0, baseRevision: 0 };
          await db.settings.put(row);
        }
      }
      // 恢复上次打开的章节/作品，刷新或重开后直接回到写作位置
      try {
        const lastChapterId = localStorage.getItem('writingdesk.lastChapter');
        const lastBookId = localStorage.getItem('writingdesk.lastBook');
        if (lastChapterId) {
          const ch = await db.chapters.get(lastChapterId);
          if (ch && !ch.deletedAt) {
            currentChapterIdRef.current = ch.id;
            setChapterContext(ch);
            setCurrentBookId(ch.bookId);
            setCurrentChapterId(ch.id);
            setView('editor');
          } else if (lastBookId) {
            const b = await db.books.get(lastBookId);
            if (b && !b.deletedAt) { setCurrentBookId(b.id); setView('book'); }
          }
        } else if (lastBookId) {
          const b = await db.books.get(lastBookId);
          if (b && !b.deletedAt) { setCurrentBookId(b.id); setView('book'); }
        }
      } catch { /* 恢复上次位置失败时回退书架 */ }
      setDaily(loadDaily());
      setReady(true);
      void runSync(false);
    })();
    return () => { active = false; };
  // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // 主题变量
  useEffect(() => {
    document.documentElement.dataset.theme = settings['editor.theme'];
  }, [settings]);

  // P2-04：主题插件只覆盖白名单 CSS 变量；卸载/切换时清除
  useEffect(() => {
    const root = document.documentElement;
    const plugin = plugins.find((p) => p.type === 'theme' && p.id === settings['theme.plugin']);
    const tokens = plugin?.theme?.tokens || {};
    const keys = Object.keys(tokens);
    for (const key of keys) root.style.setProperty(`--${key}`, tokens[key]);
    return () => { for (const key of keys) root.style.removeProperty(`--${key}`); };
  }, [plugins, settings]);

  // P2-04：读取本机受信任插件列表（主题与导出插件）
  const reloadPlugins = useCallback(async () => {
    try {
      const res = await fetchPlugins();
      setPlugins(res.plugins || []);
      setPluginErrors(res.errors || []);
    } catch { /* 离线时保留已有列表 */ }
  }, []);

  useEffect(() => {
    void reloadPlugins();
  }, [reloadPlugins]);

  useEffect(() => {
    if (view === 'settings' || view === 'export') void reloadPlugins();
  }, [view, reloadPlugins]);

  // P1-04：全局保存快捷键（其余编辑快捷键由 Editor 的 CodeMirror keymap 处理）
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      const binding = settings['shortcut.keymap'].save || 'Ctrl+S';
      const parts = binding.split('+').map((s) => s.trim().toLowerCase()).filter(Boolean);
      const key = parts[parts.length - 1];
      if (!key) return;
      const needCtrl = parts.includes('ctrl') || parts.includes('meta') || parts.includes('cmd') || parts.includes('command');
      const needShift = parts.includes('shift');
      const needAlt = parts.includes('alt') || parts.includes('option');
      const ctrl = e.ctrlKey || e.metaKey;
      if (e.key.toLowerCase() === key && ctrl === needCtrl && e.shiftKey === needShift && e.altKey === needAlt) {
        e.preventDefault();
        e.stopPropagation();
        void flushSave(savingChapterIdRef.current);
      }
    };
    window.addEventListener('keydown', onKey, true);
    return () => window.removeEventListener('keydown', onKey, true);
  }, [settings['shortcut.keymap'].save, flushSave]);

  // P1-07：宽屏 / 平板 / 折叠屏展开态（>=1100px）启用编辑分栏
  useEffect(() => {
    const mq = window.matchMedia('(min-width: 1100px)');
    const onChange = () => setIsWide(mq.matches);
    onChange();
    mq.addEventListener?.('change', onChange);
    return () => mq.removeEventListener?.('change', onChange);
  }, []);

  // 页面隐藏/离开时强制落盘当前编辑
  useEffect(() => {
    const flush = () => { if (savingChapterIdRef.current) void flushSave(savingChapterIdRef.current); };
    const onVisibility = () => { if (document.visibilityState === 'hidden') flush(); };
    window.addEventListener('pagehide', flush);
    window.addEventListener('beforeunload', flush);
    document.addEventListener('visibilitychange', onVisibility);
    return () => {
      window.removeEventListener('pagehide', flush);
      window.removeEventListener('beforeunload', flush);
      document.removeEventListener('visibilitychange', onVisibility);
    };
  }, [flushSave]);

  const currentBook = useMemo(() => books.find((b) => b.id === currentBookId && !b.deletedAt) || null, [books, currentBookId]);
  const currentChapter = useMemo(() => chapters.find((c) => c.id === currentChapterId && !c.deletedAt) || null, [chapters, currentChapterId]);
  const aliveBooks = useMemo(() => books.filter((b) => !b.deletedAt), [books]);
  const openConflicts = useMemo(() => conflicts.filter((c) => !c.resolvedAt), [conflicts]);
  const bookBodyWords = useMemo(() => chapters.filter((c) => c.bookId === currentBookId && c.kind === 'body' && !c.deletedAt).reduce((s, c) => s + c.wordCount, 0), [chapters, currentBookId]);
  const bookOutlineWords = useMemo(() => chapters.filter((c) => c.bookId === currentBookId && c.kind === 'outline' && !c.deletedAt).reduce((s, c) => s + c.wordCount, 0), [chapters, currentBookId]);
  const writingSpeed = daily.activeMs > 0 ? Math.round(daily.added / (daily.activeMs / 60000)) : 0;
  const characters: CharacterCard[] = useMemo(() => {
    const raw = currentBookId ? rawSettings.find((r) => r.key === `book.characters.${currentBookId}`)?.valueJson : '';
    if (!raw) return [];
    try {
      const parsed = JSON.parse(raw);
      if (!Array.isArray(parsed)) return [];
      return parsed.filter((c) => c && typeof c === 'object').map((c) => ({
        id: String(c.id || newId()), name: String(c.name || ''), identity: String(c.identity || ''),
        relations: String(c.relations || ''), note: String(c.note || ''),
      })).filter((c) => c.name);
    } catch { return []; }
  }, [rawSettings, currentBookId]);
  const chapterMetaMap = useMemo(() => {
    const map = new Map<string, ChapterMeta>();
    for (const r of rawSettings) {
      if (!r.key.startsWith('chapter.meta.')) continue;
      try {
        const v = JSON.parse(r.valueJson);
        map.set(r.key.slice('chapter.meta.'.length), {
          note: String(v?.note || ''),
          tags: Array.isArray(v?.tags) ? v.tags.map(String).filter(Boolean) : [],
        });
      } catch { /* ignore malformed meta */ }
    }
    return map;
  }, [rawSettings]);

  // Editor 字数回调：今日新增只累计正向增量，有效写作时长按输入间隔 ≤60s 累积
  const onEditorWordCount = useCallback((wc: number) => {
    const now = Date.now();
    const prev = dailyRef.current;
    const date = localDateKey();
    const base: DailyState = prev.date === date ? prev : { date, added: 0, activeMs: 0, lastInputAt: 0 };
    const delta = Math.max(0, wc - lastWcRef.current);
    let activeMs = base.activeMs;
    if (base.lastInputAt && now - base.lastInputAt <= 60_000) activeMs += now - base.lastInputAt;
    lastWcRef.current = wc;
    const next: DailyState = { date, added: base.added + delta, activeMs, lastInputAt: now };
    if (delta > 0 || activeMs !== base.activeMs) persistDaily(next);
    if (delta > 0 && (typeof navigator === 'undefined' || navigator.onLine)) {
      if (statsPushTimer.current) window.clearTimeout(statsPushTimer.current);
      statsPushTimer.current = window.setTimeout(() => {
        const dev = getDeviceInfo();
        void pushDailyStats({ deviceId: dev.deviceId, deviceName: dev.deviceName, date, words: next.added }).catch(() => { /* 离线/失败不打断写作 */ });
      }, 2500);
    }
    setTypingWords(wc);
  }, [persistDaily]);

  const onEditorChange = useCallback((text: string) => {
    latestTextRef.current = text;
    editorDirtyRef.current = true;
    const id = savingChapterIdRef.current;
    if (!id) return;
    if (saveTimerRef.current) window.clearTimeout(saveTimerRef.current);
    saveTimerRef.current = window.setTimeout(() => { void flushSave(id); }, 600);
  }, [flushSave]);

  const openChapter = useCallback(async (chapterId: string) => {
    await flushSave(savingChapterIdRef.current);
    const ch = await db.chapters.get(chapterId);
    if (!ch || ch.deletedAt) return;
    currentChapterIdRef.current = ch.id;
    setChapterContext(ch);
    setCurrentBookId(ch.bookId);
    setCurrentChapterId(ch.id);
    try {
      localStorage.setItem('writingdesk.lastBook', ch.bookId);
      localStorage.setItem('writingdesk.lastChapter', ch.id);
    } catch { /* ignore */ }
    setView('editor');
    setSidebarOpen(false);
  }, [flushSave, setChapterContext]);

  const openBook = useCallback(async (bookId: string) => {
    await flushSave(savingChapterIdRef.current);
    const b = await db.books.get(bookId);
    if (!b || b.deletedAt) return;
    setCurrentBookId(bookId);
    try { localStorage.setItem('writingdesk.lastBook', bookId); } catch { /* ignore */ }
    setView('book');
    setSidebarOpen(false);
    await refreshLocal();
  }, [flushSave, refreshLocal]);

  const createBook = async () => {
    const title = newBookForm.title.trim() || '未命名作品';
    const now = nowIso();
    const id = newId();
    const sortOrder = books.reduce((m, b) => Math.max(m, b.sortOrder), 0) + 100;
    const book: Book = {
      id, title, author: newBookForm.author.trim(), intro: newBookForm.intro.trim(), sortOrder,
      revision: 0, createdAt: now, updatedAt: now, deletedAt: null, dirty: 1, baseRevision: 0,
    };
    await db.books.put(book);
    await queueMutation('book', id, 'upsert', { title: book.title, author: book.author, intro: book.intro, sortOrder: book.sortOrder }, 0);
    setNewBookOpen(false);
    setNewBookForm({ title: '', author: '', intro: '' });
    await refreshLocal();
    await openBook(id);
    scheduleSyncSoon();
  };

  const updateChapterTitle = async (title: string) => {
    if (!currentChapter) return;
    const t = title.trim();
    if (!t || t === currentChapter.title) return;
    const now = nowIso();
    const updated: Chapter = { ...currentChapter, title: t, updatedAt: now, dirty: 1 };
    await db.chapters.put(updated);
    await queueMutation('chapter', updated.id, 'upsert', {
      bookId: updated.bookId, volumeId: updated.volumeId, title: updated.title,
      content: updated.content, kind: updated.kind, sortOrder: updated.sortOrder,
    }, currentChapter.baseRevision ?? currentChapter.revision ?? 0);
    await refreshLocal();
    scheduleSyncSoon();
  };

  const addVolume = async (bookId: string) => {
    const existing = volumes.filter((v) => v.bookId === bookId && !v.deletedAt);
    const title = window.prompt('卷名', `第${existing.length + 1}卷`);
    if (!title) return;
    const now = nowIso();
    const id = newId();
    const sortOrder = existing.reduce((m, v) => Math.max(m, v.sortOrder), 0) + 100;
    const v: Volume = { id, bookId, title: title.trim(), sortOrder, revision: 0, createdAt: now, updatedAt: now, deletedAt: null, dirty: 1, baseRevision: 0 };
    await db.volumes.put(v);
    await queueMutation('volume', id, 'upsert', { bookId, title: v.title, sortOrder }, 0);
    await refreshLocal();
    scheduleSyncSoon();
  };

  const addChapter = async (bookId: string, volumeId: string) => {
    const existing = chapters.filter((c) => c.volumeId === volumeId && c.kind === 'body' && !c.deletedAt);
    const title = window.prompt('章节标题', `第${existing.length + 1}章 未命名`);
    if (!title) return;
    const now = nowIso();
    const id = newId();
    const sortOrder = existing.reduce((m, c) => Math.max(m, c.sortOrder), 0) + 100;
    const ch: Chapter = {
      id, bookId, volumeId, title: title.trim(), content: '', kind: 'body', sortOrder, wordCount: 0,
      revision: 0, createdAt: now, updatedAt: now, deletedAt: null, dirty: 1, baseRevision: 0,
    };
    await db.chapters.put(ch);
    await queueMutation('chapter', id, 'upsert', {
      bookId, volumeId, title: ch.title, content: '', kind: 'body', sortOrder,
    }, 0);
    await refreshLocal();
    await openChapter(id);
    scheduleSyncSoon();
  };

  const addOutline = async (bookId: string) => {
    const existing = chapters.filter((c) => c.bookId === bookId && c.kind === 'outline' && !c.deletedAt);
    const title = window.prompt('大纲标题', existing.length === 0 ? '故事大纲' : `大纲 ${existing.length + 1}`);
    if (!title) return;
    const now = nowIso();
    const id = newId();
    const sortOrder = existing.reduce((m, c) => Math.max(m, c.sortOrder), 0) + 100;
    const ch: Chapter = {
      id, bookId, volumeId: null, title: title.trim(), content: '', kind: 'outline', sortOrder, wordCount: 0,
      revision: 0, createdAt: now, updatedAt: now, deletedAt: null, dirty: 1, baseRevision: 0,
    };
    await db.chapters.put(ch);
    await queueMutation('chapter', id, 'upsert', {
      bookId, volumeId: null, title: ch.title, content: '', kind: 'outline', sortOrder,
    }, 0);
    await refreshLocal();
    await openChapter(id);
    scheduleSyncSoon();
  };

  const editBookInfo = async (book: Book) => {
    const title = window.prompt('书名', book.title);
    if (title === null) return;
    const author = window.prompt('笔名', book.author);
    if (author === null) return;
    const intro = window.prompt('简介', book.intro);
    if (intro === null) return;
    const updated: Book = { ...book, title: title.trim() || book.title, author: author.trim(), intro, updatedAt: nowIso(), dirty: 1 };
    await db.books.put(updated);
    await queueMutation('book', book.id, 'upsert', { title: updated.title, author: updated.author, intro: updated.intro, sortOrder: updated.sortOrder }, book.baseRevision ?? book.revision ?? 0);
    await refreshLocal();
    scheduleSyncSoon();
  };

  const renameVolume = async (vol: Volume) => {
    const title = window.prompt('卷名', vol.title);
    if (!title || title === vol.title) return;
    const updated: Volume = { ...vol, title: title.trim(), updatedAt: nowIso(), dirty: 1 };
    await db.volumes.put(updated);
    await queueMutation('volume', vol.id, 'upsert', { bookId: updated.bookId, title: updated.title, sortOrder: updated.sortOrder }, vol.baseRevision ?? vol.revision ?? 0);
    await refreshLocal();
    scheduleSyncSoon();
  };

  const renameChapter = async (ch: Chapter) => {
    const title = window.prompt('章节标题', ch.title);
    if (!title || title === ch.title) return;
    const updated: Chapter = { ...ch, title: title.trim(), updatedAt: nowIso(), dirty: 1 };
    await db.chapters.put(updated);
    await queueMutation('chapter', updated.id, 'upsert', {
      bookId: updated.bookId, volumeId: updated.volumeId, title: updated.title,
      content: updated.content, kind: updated.kind, sortOrder: updated.sortOrder,
    }, ch.baseRevision ?? ch.revision ?? 0);
    await refreshLocal();
    scheduleSyncSoon();
  };

  const removeChapter = async (ch: Chapter) => {
    if (!window.confirm(`删除「${ch.title || '未命名章节'}」？将进入回收站，可恢复。`)) return;
    if (savingChapterIdRef.current === ch.id) await flushSave(ch.id);
    if ((ch.baseRevision ?? ch.revision ?? 0) === 0) {
      await db.chapters.delete(ch.id);
      const ob = await db.outbox.where('entityType').equals('chapter').filter((e) => e.entityId === ch.id).toArray();
      if (ob.length) await db.outbox.bulkDelete(ob.map((e) => e.clientMutationId));
    } else {
      const updated: Chapter = { ...ch, deletedAt: nowIso(), updatedAt: nowIso(), dirty: 1 };
      await db.chapters.put(updated);
      await queueMutation('chapter', ch.id, 'delete', {}, ch.baseRevision ?? ch.revision ?? 0);
    }
    if (currentChapterId === ch.id) setCurrentChapterId(null);
    await refreshLocal();
    scheduleSyncSoon();
  };

  const removeVolume = async (vol: Volume) => {
    if (!window.confirm(`删除「${vol.title}」及其中的章节？章节进入回收站，可恢复。`)) return;
    const children = chapters.filter((c) => c.volumeId === vol.id && !c.deletedAt);
    if ((vol.baseRevision ?? vol.revision ?? 0) === 0) {
      for (const ch of children) {
        await db.chapters.delete(ch.id);
        const obs = await db.outbox.where('entityType').equals('chapter').filter((e) => e.entityId === ch.id).toArray();
        if (obs.length) await db.outbox.bulkDelete(obs.map((e) => e.clientMutationId));
      }
      await db.volumes.delete(vol.id);
      const ob = await db.outbox.where('entityType').equals('volume').filter((e) => e.entityId === vol.id).toArray();
      if (ob.length) await db.outbox.bulkDelete(ob.map((e) => e.clientMutationId));
    } else {
      saveCascade(CASCADE_VOL_KEY(vol.id), children.map((c) => c.id));
      const now = nowIso();
      await db.volumes.put({ ...vol, deletedAt: now, updatedAt: now, dirty: 1 });
      for (const ch of children) await db.chapters.put({ ...ch, deletedAt: now, updatedAt: now, dirty: 1 });
      await queueMutation('volume', vol.id, 'delete', {}, vol.baseRevision ?? vol.revision ?? 0);
    }
    if (currentChapter && children.some((c) => c.id === currentChapter.id)) setCurrentChapterId(null);
    await refreshLocal();
    scheduleSyncSoon();
  };

  const removeBook = async (book: Book) => {
    if (!window.confirm(`删除作品「${book.title}」？所有章节进入回收站，可恢复。`)) return;
    const vols = volumes.filter((v) => v.bookId === book.id && !v.deletedAt);
    const chs = chapters.filter((c) => c.bookId === book.id && !c.deletedAt);
    if ((book.baseRevision ?? book.revision ?? 0) === 0) {
      for (const ch of chs) {
        await db.chapters.delete(ch.id);
        const obs = await db.outbox.where('entityType').equals('chapter').filter((e) => e.entityId === ch.id).toArray();
        if (obs.length) await db.outbox.bulkDelete(obs.map((e) => e.clientMutationId));
      }
      for (const v of vols) {
        await db.volumes.delete(v.id);
        const obs = await db.outbox.where('entityType').equals('volume').filter((e) => e.entityId === v.id).toArray();
        if (obs.length) await db.outbox.bulkDelete(obs.map((e) => e.clientMutationId));
      }
      await db.books.delete(book.id);
      const obs = await db.outbox.where('entityType').equals('book').filter((e) => e.entityId === book.id).toArray();
      if (obs.length) await db.outbox.bulkDelete(obs.map((e) => e.clientMutationId));
    } else {
      try { localStorage.setItem(CASCADE_BOOK_KEY(book.id), JSON.stringify({ volumes: vols.map((v) => v.id), chapters: chs.map((c) => c.id) })); } catch { /* ignore */ }
      const now = nowIso();
      for (const ch of chs) await db.chapters.put({ ...ch, deletedAt: now, updatedAt: now, dirty: 1 });
      for (const v of vols) await db.volumes.put({ ...v, deletedAt: now, updatedAt: now, dirty: 1 });
      await db.books.put({ ...book, deletedAt: now, updatedAt: now, dirty: 1 });
      await queueMutation('book', book.id, 'delete', {}, book.baseRevision ?? book.revision ?? 0);
    }
    if (currentBookId === book.id) { setCurrentBookId(null); setCurrentChapterId(null); setView('shelf'); }
    await refreshLocal();
    scheduleSyncSoon();
  };

  const restoreVolume = async (vol: Volume) => {
    const ids = loadCascade(CASCADE_VOL_KEY(vol.id));
    const now = nowIso();
    await db.volumes.put({ ...vol, deletedAt: null, updatedAt: now, dirty: 1 });
    await queueMutation('volume', vol.id, 'upsert', { bookId: vol.bookId, title: vol.title, sortOrder: vol.sortOrder }, vol.baseRevision ?? vol.revision ?? 0);
    for (const id of ids) {
      const ch = await db.chapters.get(id);
      if (ch && ch.deletedAt) {
        await db.chapters.put({ ...ch, deletedAt: null, updatedAt: now, dirty: 1 });
        await queueMutation('chapter', ch.id, 'upsert', {
          bookId: ch.bookId, volumeId: ch.volumeId, title: ch.title, content: ch.content, kind: ch.kind, sortOrder: ch.sortOrder,
        }, ch.baseRevision ?? ch.revision ?? 0);
      }
    }
    saveCascade(CASCADE_VOL_KEY(vol.id), []);
    await refreshLocal();
    scheduleSyncSoon();
  };

  const restoreBook = async (book: Book) => {
    const now = nowIso();
    await db.books.put({ ...book, deletedAt: null, updatedAt: now, dirty: 1 });
    await queueMutation('book', book.id, 'upsert', { title: book.title, author: book.author, intro: book.intro, sortOrder: book.sortOrder }, book.baseRevision ?? book.revision ?? 0);
    let cascade: { volumes?: string[]; chapters?: string[] } = {};
    try { cascade = JSON.parse(localStorage.getItem(CASCADE_BOOK_KEY(book.id)) || '{}'); } catch { cascade = {}; }
    for (const vid of cascade.volumes || []) {
      const v = await db.volumes.get(vid);
      if (v && v.deletedAt) {
        await db.volumes.put({ ...v, deletedAt: null, updatedAt: now, dirty: 1 });
        await queueMutation('volume', v.id, 'upsert', { bookId: v.bookId, title: v.title, sortOrder: v.sortOrder }, v.baseRevision ?? v.revision ?? 0);
      }
    }
    for (const cid of cascade.chapters || []) {
      const ch = await db.chapters.get(cid);
      if (ch && ch.deletedAt) {
        await db.chapters.put({ ...ch, deletedAt: null, updatedAt: now, dirty: 1 });
        await queueMutation('chapter', ch.id, 'upsert', {
          bookId: ch.bookId, volumeId: ch.volumeId, title: ch.title, content: ch.content, kind: ch.kind, sortOrder: ch.sortOrder,
        }, ch.baseRevision ?? ch.revision ?? 0);
      }
    }
    saveCascade(CASCADE_BOOK_KEY(book.id), []);
    try { localStorage.removeItem(CASCADE_BOOK_KEY(book.id)); } catch { /* ignore */ }
    await refreshLocal();
    scheduleSyncSoon();
  };

  const restoreChapter = async (ch: Chapter) => {
    const now = nowIso();
    if (ch.volumeId) {
      const vol = await db.volumes.get(ch.volumeId);
      if (vol?.deletedAt) { notify('请先恢复所属卷，再恢复章节'); return; }
    }
    await db.chapters.put({ ...ch, deletedAt: null, updatedAt: now, dirty: 1 });
    await queueMutation('chapter', ch.id, 'upsert', {
      bookId: ch.bookId, volumeId: ch.volumeId, title: ch.title, content: ch.content, kind: ch.kind, sortOrder: ch.sortOrder,
    }, ch.baseRevision ?? ch.revision ?? 0);
    await refreshLocal();
    scheduleSyncSoon();
  };

  const moveChapter = async (ch: Chapter, dir: -1 | 1) => {
    const siblings = chapters
      .filter((c) => c.bookId === ch.bookId && c.kind === ch.kind && !c.deletedAt && (ch.kind === 'outline' || c.volumeId === ch.volumeId))
      .sort((a, b) => a.sortOrder - b.sortOrder || a.createdAt.localeCompare(b.createdAt));
    const idx = siblings.findIndex((c) => c.id === ch.id);
    const j = idx + dir;
    if (idx < 0 || j < 0 || j >= siblings.length) return;
    const reordered = [...siblings];
    [reordered[idx], reordered[j]] = [reordered[j], reordered[idx]];
    const now = nowIso();
    for (let i = 0; i < reordered.length; i++) {
      const item = reordered[i];
      const newSort = (i + 1) * 100;
      if (item.sortOrder === newSort) continue;
      const updated: Chapter = { ...item, sortOrder: newSort, updatedAt: now, dirty: 1 };
      await db.chapters.put(updated);
      await queueMutation('chapter', item.id, 'upsert', {
        bookId: updated.bookId, volumeId: updated.volumeId, title: updated.title,
        content: updated.content, kind: updated.kind, sortOrder: newSort,
      }, item.baseRevision ?? item.revision ?? 0);
    }
    await refreshLocal();
    scheduleSyncSoon();
  };

  const moveVolume = async (vol: Volume, dir: -1 | 1) => {
    const siblings = volumes.filter((v) => v.bookId === vol.bookId && !v.deletedAt).sort((a, b) => a.sortOrder - b.sortOrder || a.createdAt.localeCompare(b.createdAt));
    const idx = siblings.findIndex((v) => v.id === vol.id);
    const j = idx + dir;
    if (idx < 0 || j < 0 || j >= siblings.length) return;
    const reordered = [...siblings];
    [reordered[idx], reordered[j]] = [reordered[j], reordered[idx]];
    const now = nowIso();
    for (let i = 0; i < reordered.length; i++) {
      const item = reordered[i];
      const newSort = (i + 1) * 100;
      if (item.sortOrder === newSort) continue;
      const updated: Volume = { ...item, sortOrder: newSort, updatedAt: now, dirty: 1 };
      await db.volumes.put(updated);
      await queueMutation('volume', item.id, 'upsert', { bookId: updated.bookId, title: updated.title, sortOrder: newSort }, item.baseRevision ?? item.revision ?? 0);
    }
    await refreshLocal();
    scheduleSyncSoon();
  };

  const moveChapterToVolume = async (ch: Chapter, targetVolumeId: string) => {
    if (ch.kind !== 'body' || !targetVolumeId || targetVolumeId === ch.volumeId) return;
    const siblings = chapters.filter((c) => c.volumeId === targetVolumeId && c.kind === 'body' && !c.deletedAt);
    const sortOrder = siblings.reduce((m, c) => Math.max(m, c.sortOrder), 0) + 100;
    const updated: Chapter = { ...ch, volumeId: targetVolumeId, sortOrder, updatedAt: nowIso(), dirty: 1 };
    await db.chapters.put(updated);
    await queueMutation('chapter', ch.id, 'upsert', {
      bookId: updated.bookId, volumeId: updated.volumeId, title: updated.title,
      content: updated.content, kind: updated.kind, sortOrder: updated.sortOrder,
    }, ch.baseRevision ?? ch.revision ?? 0);
    await refreshLocal();
    scheduleSyncSoon();
  };

  const updateSetting = async <K extends keyof AppSettings>(key: K, value: AppSettings[K]) => {
    setSettings((prev) => ({ ...prev, [key]: value }));
    try {
      await setSettingValue(key, value);
      scheduleSyncSoon();
    } catch (err) {
      notify(`设置保存失败：${err instanceof Error ? err.message : String(err)}`);
    }
  };

  const updateRawSetting = async (key: string, value: unknown) => {
    try {
      await setSettingValue(key, value);
      await refreshLocal();
      scheduleSyncSoon();
    } catch (err) {
      notify(`设置保存失败：${err instanceof Error ? err.message : String(err)}`);
    }
  };

  const moveShortcut = (kind: 'names' | 'punctuation', index: number, dir: -1 | 1) => {
    const key = kind === 'names' ? 'shortcut.names' : 'shortcut.punctuation';
    const arr = [...settings[key]];
    const j = index + dir;
    if (j < 0 || j >= arr.length) return;
    [arr[index], arr[j]] = [arr[j], arr[index]];
    void updateSetting(key, arr);
  };

  const handleBeforeFormat = async (currentText: string) => {
    if (!currentChapter) return;
    const ch = await db.chapters.get(currentChapter.id);
    if (!ch) return;
    await createSnapshotRow(ch, 'beforeFormat', currentText, '', ch.revision);
  };

  const handleManualSnapshot = async (currentText: string) => {
    if (!currentChapter) return;
    const note = window.prompt('历史版本备注（可选）', '');
    if (note === null) return;
    const ch = await db.chapters.get(currentChapter.id);
    if (!ch) return;
    await createSnapshotRow(ch, 'manual', currentText, note.trim(), ch.revision);
    notify('已保存手动历史版本');
  };

  const restoreSnapshot = async (snapshot: Snapshot) => {
    const ch = await db.chapters.get(snapshot.chapterId);
    if (!ch) return;
    await flushSave(ch.id);
    const current = await db.chapters.get(ch.id);
    if (!current) return;
    await createSnapshotRow(current, 'beforeRestore', current.content, '', current.revision);
    const now = nowIso();
    const updated: Chapter = { ...current, content: snapshot.content, wordCount: countWords(snapshot.content), updatedAt: now, dirty: 1 };
    await db.chapters.put(updated);
    await queueMutation('chapter', updated.id, 'upsert', {
      bookId: updated.bookId, volumeId: updated.volumeId, title: updated.title,
      content: updated.content, kind: updated.kind, sortOrder: updated.sortOrder,
    }, current.baseRevision ?? current.revision ?? 0);
    latestTextRef.current = updated.content;
    lastWcRef.current = updated.wordCount;
    editorDirtyRef.current = false;
    setTypingWords(updated.wordCount);
    setHistoryOpen(false);
    await refreshLocal();
    // 先让章节 state 使用恢复后的正文，再通知编辑器刷新，避免编辑器读到旧正文
    setEditorRefreshKey((k) => k + 1);
    scheduleSyncSoon();
    notify('已恢复到所选版本（恢复前正文已自动保存）');
  };

  // P1-10：将历史版本局部合并结果应用到当前章节（合并前先保存当前正文快照）
  const handleMergeText = async (mergedText: string) => {
    if (!currentChapter) return;
    const ch = await db.chapters.get(currentChapter.id);
    if (!ch) return;
    await flushSave(ch.id);
    const current = await db.chapters.get(ch.id);
    if (!current) return;
    await createSnapshotRow(current, 'beforeRestore', current.content, '局部合并前自动快照', current.revision);
    const now = nowIso();
    const updated: Chapter = { ...current, content: mergedText, wordCount: countWords(mergedText), updatedAt: now, dirty: 1 };
    await db.chapters.put(updated);
    await queueMutation('chapter', updated.id, 'upsert', {
      bookId: updated.bookId, volumeId: updated.volumeId, title: updated.title,
      content: updated.content, kind: updated.kind, sortOrder: updated.sortOrder,
    }, current.baseRevision ?? current.revision ?? 0);
    latestTextRef.current = updated.content;
    lastWcRef.current = updated.wordCount;
    editorDirtyRef.current = false;
    setTypingWords(updated.wordCount);
    setHistoryOpen(false);
    await refreshLocal();
    setEditorRefreshKey((k) => k + 1);
    scheduleSyncSoon();
    notify('已局部合并到当前章节（合并前正文已自动保存快照）');
  };

  const saveCharacter = async (card: CharacterCard) => {
    if (!currentBookId) return;
    const exists = characters.some((c) => c.id === card.id);
    const next = exists ? characters.map((c) => (c.id === card.id ? card : c)) : [...characters, { ...card, id: card.id || newId() }];
    await updateRawSetting(`book.characters.${currentBookId}`, next);
    setCharModal(null);
    notify('角色卡已保存并同步');
  };

  const removeCharacter = async (id: string) => {
    if (!currentBookId) return;
    if (!window.confirm('删除这张角色卡？')) return;
    await updateRawSetting(`book.characters.${currentBookId}`, characters.filter((c) => c.id !== id));
    notify('角色卡已删除');
  };

  const saveChapterMeta = async (ch: Chapter, meta: ChapterMeta) => {
    await updateRawSetting(`chapter.meta.${ch.id}`, meta);
    setMetaChapter(null);
    notify('章节备注/标签已保存并同步');
  };

  const onTxtImported = async (bookId: string) => {
    setTxtImportOpen(false);
    await runSync(true);
    await refreshLocal();
    await openBook(bookId);
    notify('TXT 已导入并拆章');
  };

  const runRemoteAction = async (kind: 'upload' | 'drill') => {
    setRemoteBusy(kind);
    setRemoteMsg('');
    try {
      if (kind === 'upload') {
        const r = await uploadRemoteBackup();
        const msg = `已上传异地备份：${r?.upload?.filename || ''}（${Number(r?.upload?.bytes || 0).toLocaleString('zh-CN')} 字节）`;
        setRemoteMsg(msg);
        notify('异地备份已上传');
      } else {
        const r = await drillRemoteBackup();
        const msg = `恢复演练通过：${r?.remoteFile || ''}，integrity=${r?.integrity || ''}，表 ${Array.isArray(r?.tables) ? r.tables.length : 0} 个`;
        setRemoteMsg(msg);
        notify('异地备份恢复演练通过');
      }
    } catch (err) {
      const msg = err instanceof Error ? err.message : String(err);
      setRemoteMsg(`失败：${msg}`);
      notify(`异地备份操作失败：${msg}`);
    } finally { setRemoteBusy(''); }
  };

  const handleResolve = async (conflict: Conflict, resolution: 'keep_both' | 'use_copy' | 'keep_server') => {
    try {
      await resolveConflictRemote(conflict.id, resolution);
      await runSync(false);
      await refreshLocal();
      if (currentChapterIdRef.current && (conflict.chapterId === currentChapterIdRef.current || conflict.entityId === currentChapterIdRef.current)) {
        const ch = await db.chapters.get(currentChapterIdRef.current);
        if (ch) {
          savingChapterIdRef.current = ch.id; latestTextRef.current = ch.content; lastWcRef.current = ch.wordCount; editorDirtyRef.current = false; setTypingWords(ch.wordCount);
        }
        setEditorRefreshKey((k) => k + 1);
      }
      notify(resolution === 'keep_both' ? '已保留两份' : resolution === 'use_copy' ? '已用冲突副本覆盖主章节，旧正文已自动快照' : '已以云端为准，副本进入回收站');
      if (openConflicts.filter((c) => c.id !== conflict.id).length === 0) setConflictOpen(false);
    } catch (err) {
      notify(`处理冲突失败：${err instanceof Error ? err.message : String(err)}`);
    }
  };

  const updateBookTitle = async (title: string) => {
    if (!currentBook) return;
    const t = title.trim() || '未命名作品';
    if (t === currentBook.title) return;
    const updated: Book = { ...currentBook, title: t, updatedAt: nowIso(), dirty: 1 };
    await db.books.put(updated);
    await queueMutation('book', updated.id, 'upsert', { title: updated.title, author: updated.author, intro: updated.intro, sortOrder: updated.sortOrder }, currentBook.baseRevision ?? currentBook.revision ?? 0);
    await refreshLocal();
    scheduleSyncSoon();
  };

  const goShelf = async () => {
    await flushSave(savingChapterIdRef.current);
    setView('shelf');
    setSidebarOpen(false);
    await refreshLocal();
  };
  const goBook = async () => { await flushSave(savingChapterIdRef.current); if (currentBookId) await openBook(currentBookId); };

  const openLastChapter = async () => {
    if (!currentBook) return;
    const list = chapters.filter((c) => c.bookId === currentBook.id && !c.deletedAt).sort((a, b) => {
      if (a.kind !== b.kind) return a.kind === 'body' ? -1 : 1;
      return a.sortOrder - b.sortOrder;
    });
    if (list.length) await openChapter(list[0].id);
    else notify('还没有章节，先新建卷和章节');
  };

  // ---------- 导出/备份 ----------
  const [exportFormat, setExportFormat] = useState<'txt' | 'md' | 'epub' | 'docx' | 'pdf' | 'html'>('txt');
  const [exportBusy, setExportBusy] = useState(false);
  const [importBusy, setImportBusy] = useState(false);
  const fileInputRef = useRef<HTMLInputElement | null>(null);
  const exportOptions = settings['export.options'];

  useEffect(() => {
    if (view !== 'export') return;
    let active = true;
    fetchRemoteBackupStatus().then((r) => { if (active) setRemoteStatus(r); })
      .catch(() => { if (active) setRemoteStatus({ configured: false, dir: '', host: null }); });
    return () => { active = false; };
  }, [view]);

  const setExportOption = (key: keyof typeof exportOptions, value: boolean) => {
    void updateSetting('export.options', { ...exportOptions, [key]: value });
  };

  const doExport = async () => {
    if (!currentBook) { notify('先在书架打开一本书'); return; }
    await flushSave(savingChapterIdRef.current);
    const book = currentBook;
    const freshBook = (await db.books.get(book.id)) || book;
    const volList = await db.volumes.where('bookId').equals(book.id).toArray();
    const chList = await db.chapters.where('bookId').equals(book.id).toArray();
    const opts = normalizeExportOptions({ ...exportOptions, template: settings['export.template'] });
    setExportBusy(true);
    try {
      if (exportFormat === 'txt') {
        const txt = buildTxtLocal(freshBook, volList, chList, opts);
        const blob = new Blob([txt], { type: 'text/plain;charset=utf-8' });
        downloadBlob(blob, `${safeFilename(book.title)}_TXT_${stampNow()}.txt`);
        notify('已导出 TXT（本地离线生成，逐字节稳定）');
      } else {
        if (!navigator.onLine) { notify('离线时只能导出 TXT；MD/EPUB/DOCX/PDF 需要联网由服务端生成'); return; }
        const syncRes = await runSync(false);
        if (syncRes && syncRes.ok === false && !syncRes.offline) { notify(`同步失败，无法导出 ${exportFormat.toUpperCase()}：${syncRes.error || ''}`); return; }
        const { blob, filename } = await fetchServerExport(book.id, exportFormat, { ...opts });
        downloadBlob(blob, filename || `${safeFilename(book.title)}_${exportFormat.toUpperCase()}_${stampNow()}.${exportFormat}`);
        notify(`已导出 ${exportFormat.toUpperCase()}`);
      }
    } catch (err) {
      notify(`导出失败：${err instanceof Error ? err.message : String(err)}`);
    } finally { setExportBusy(false); }
  };

  const doBackupExport = async () => {
    try {
      const { blob, filename } = await fetchBackupExport();
      downloadBlob(blob, filename);
      notify('已导出全量备份 ZIP');
    } catch (err) { notify(`备份导出失败：${err instanceof Error ? err.message : String(err)}`); }
  };

  // P2-04：声明式导出插件（服务端按插件模板渲染，不执行远程代码）
  const doPluginExport = async () => {
    if (!currentBook) { notify('先在书架打开一本书'); return; }
    if (!exportPluginId) { notify('先选择一个导出插件'); return; }
    await flushSave(savingChapterIdRef.current);
    setExportBusy(true);
    try {
      if (!navigator.onLine) { notify('离线时无法使用导出插件（需要联网由服务端渲染）'); return; }
      const syncRes = await runSync(false);
      if (syncRes && syncRes.ok === false && !syncRes.offline) { notify(`同步失败，无法导出：${syncRes.error || ''}`); return; }
      const opts = normalizeExportOptions({ ...exportOptions, template: settings['export.template'] });
      const { blob, filename } = await fetchPluginExport(currentBook.id, exportPluginId, { ...opts });
      downloadBlob(blob, filename);
      notify(`已导出插件模板：${exportPluginId}`);
    } catch (err) {
      notify(`导出失败：${err instanceof Error ? err.message : String(err)}`);
    } finally { setExportBusy(false); }
  };

  const onImportFile = async (file: File | null) => {
    if (!file) return;
    if (!window.confirm(`导入「${file.name}」会整库替换服务端数据，并清空本机本地同步数据后全量重拉。建议先导出当前备份。继续？`)) return;
    setImportBusy(true);
    try {
      const res = await uploadBackupImport(file);
      notify('备份校验通过，服务端已导入；正在全量同步…');
      await runSync(false);
      await refreshLocal();
      setCurrentChapterId(null);
      setView('shelf');
      notify(`导入成功：书 ${res?.counts?.books ?? 0}、章 ${res?.counts?.chapters ?? 0}、快照 ${res?.counts?.snapshots ?? 0}`);
    } catch (err) {
      notify(`导入失败：${err instanceof Error ? err.message : String(err)}`);
    } finally {
      setImportBusy(false);
      if (fileInputRef.current) fileInputRef.current.value = '';
    }
  };

  const openEditorFromLibrary = async (c: Chapter) => { await openChapter(c.id); };

  const syncLabel = !online ? '离线' : syncBusy ? '同步中…' : syncError ? '同步失败' : `已同步${lastSyncAt ? ' · ' + formatDateTime(lastSyncAt) : ''}`;
  const aliveChapters = chapters.filter((c) => !c.deletedAt && c.bookId === currentBookId);
  const deletedBooks = books.filter((b) => b.deletedAt);
  const deletedVolumes = volumes.filter((v) => v.deletedAt);
  const deletedChapters = chapters.filter((c) => c.deletedAt);

  if (!ready) {
    return <div className="loading-screen"><div className="brand-logo">写</div><p>正在打开写作台…</p></div>;
  }

  return (
    <div className="app-shell">
      <header className="topbar">
        <button className="icon-btn menu-btn" onClick={() => setSidebarOpen(true)} aria-label="打开目录">☰</button>
        <button className="brand" onClick={() => { void goShelf(); }}>
          <span className="brand-logo" aria-hidden="true">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.9" strokeLinecap="round" strokeLinejoin="round"><path d="M5 19l2.2-5.4L16.8 4l3.2 3.2L10.4 16.8 5 19z" /><path d="M14.2 6.6l3.2 3.2" /></svg>
          </span>
          <span className="brand-name">写作台</span>
        </button>
        <div className="crumbs">
          {currentBook && <button className="crumb-link" onClick={() => { void goBook(); }}>{currentBook.title}</button>}
          {currentChapter && <><span className="crumb-sep">/</span><span className="crumb-current">{currentChapter.title || '未命名章节'}</span></>}
        </div>
        <div className="top-actions">
          {openConflicts.length > 0 && <button className="btn small warn-btn" onClick={() => setConflictOpen(true)}>⚠ 冲突 {openConflicts.length}</button>}
          <button className={`sync-pill ${!online ? 'offline' : syncError ? 'error' : syncBusy ? 'busy' : ''}`} onClick={() => { void runSync(true); }} title={syncError || '点击立即同步'}><i />{syncLabel}</button>
          {currentBook && <button className="btn small" onClick={() => setSearchOpen(true)}>全书搜索</button>}
          <button className="btn small" onClick={() => setStatsOpen(true)}>统计</button>
          <button className="btn small" onClick={() => { void flushSave(savingChapterIdRef.current); setView('settings'); }}>设置</button>
          <button className="btn small" onClick={() => { void flushSave(savingChapterIdRef.current); setView('export'); }}>导出/备份</button>
          {currentChapter && <button className="btn small" onClick={() => { void flushSave(currentChapter.id); setHistoryOpen(true); }}>历史</button>}
        </div>
      </header>

      {openConflicts.length > 0 && view !== 'shelf' && (
        <div className="conflict-banner"><span>⚠ 有 {openConflicts.length} 个同步冲突待处理，两份文本均已保留。</span><button className="btn small" onClick={() => setConflictOpen(true)}>查看并处理</button></div>
      )}

      <div className="layout">
        {sidebarOpen && <div className="sidebar-backdrop" onClick={() => setSidebarOpen(false)} />}
        <aside className={`sidebar ${sidebarOpen ? 'open' : ''}`}>
          <div className="side-section">
            <div className="side-head"><span>我的作品</span><button className="btn small primary" onClick={() => setNewBookOpen(true)}>＋ 新建</button></div>
            {aliveBooks.length === 0 && <p className="muted smalltext side-empty">还没有作品，点「新建」开始写。</p>}
            {aliveBooks.map((b, idx) => (
              <button key={b.id} className={`book-item ${currentBookId === b.id ? 'current' : ''}`} onClick={() => { void openBook(b.id); }}>
                <span className={`book-cover cover-${idx % 3}`}>{b.title.slice(0, 1) || '书'}</span>
                <span className="book-item-text"><b>{b.title}</b><small>{chapters.filter((c) => c.bookId === b.id && c.kind === 'body' && !c.deletedAt).reduce((s, c) => s + c.wordCount, 0).toLocaleString('zh-CN')} 字 · {formatDateTime(b.updatedAt)}</small></span>
              </button>
            ))}
          </div>
          {currentBook && (
            <div className="side-tree">
              <div className="side-head"><span>{currentBook.title} · 目录</span><button className="btn small" onClick={() => setView('book')}>管理</button></div>
              {aliveChapters.filter((c) => c.kind === 'outline').sort((a, b) => a.sortOrder - b.sortOrder).map((c) => (
                <button key={c.id} className={`tree-item ${currentChapterId === c.id ? 'on' : ''}`} onClick={() => { void openChapter(c.id); }}><span>大纲 · {c.title}</span><small>{c.wordCount}</small></button>
              ))}
              {volumes.filter((v) => v.bookId === currentBook.id && !v.deletedAt).sort((a, b) => a.sortOrder - b.sortOrder).map((vol) => (
                <div key={vol.id} className="tree-vol">
                  <div className="tree-vol-title"><span>{vol.title}</span><button className="mini-add" title="新建章节" onClick={(e) => { e.stopPropagation(); void addChapter(vol.bookId, vol.id); }}>＋</button></div>
                  {chapters.filter((c) => c.volumeId === vol.id && c.kind === 'body' && !c.deletedAt).sort((a, b) => a.sortOrder - b.sortOrder).map((c) => (
                    <button key={c.id} className={`tree-item ${currentChapterId === c.id ? 'on' : ''}`} onClick={() => { void openChapter(c.id); }}><span>{c.title || '未命名章节'}</span><small>{c.wordCount}</small></button>
                  ))}
                </div>
              ))}
            </div>
          )}
          <div className="sidebar-foot">
            <div className="side-foot-row"><span className="sync-dot-wrap"><i />{getDeviceInfo().deviceName}</span></div>
            <div className="side-foot-btns">
              <button className="btn small" onClick={() => { setView('trash'); setSidebarOpen(false); }}>回收站 {(deletedBooks.length + deletedVolumes.length + deletedChapters.length) > 0 ? `(${deletedBooks.length + deletedVolumes.length + deletedChapters.length})` : ''}</button>
              <button className="btn small" onClick={() => setConflictOpen(true)}>冲突 {openConflicts.length}</button>
            </div>
            <p className="muted smalltext side-hint">本地优先：改动先存本机，联网后自动同步到自己的服务器。</p>
          </div>
        </aside>

        <main className="main">
          {view === 'shelf' && (
            <div className="view-pad">
              <div className="page-head">
                <div><h1>书架</h1><p className="muted">本地优先，打开即写；改动自动保存并同步到自己的服务器。数据只保存在你的设备和服务器。</p></div>
                <div className="head-actions">
                  <button className="btn" onClick={() => setTxtImportOpen(true)}>导入 TXT 拆章</button>
                  <button className="btn primary" onClick={() => setNewBookOpen(true)}>＋ 新建作品</button>
                </div>
              </div>
              {aliveBooks.length === 0 ? (
                <div className="empty-card"><h2>开始写第一本书</h2><p>新建作品后添加卷、章节和大纲；支持离线写作、历史版本、同步冲突保留双份，导出 TXT（离线）与 DOCX/PDF（联网服务端生成）。</p><button className="btn primary" onClick={() => setNewBookOpen(true)}>＋ 新建作品</button></div>
              ) : (
                <div className="book-grid">
                  {aliveBooks.map((b, idx) => {
                    const bchs = chapters.filter((c) => c.bookId === b.id && !c.deletedAt);
                    const bodyWords = bchs.filter((c) => c.kind === 'body').reduce((s, c) => s + c.wordCount, 0);
                    const outlineWords = bchs.filter((c) => c.kind === 'outline').reduce((s, c) => s + c.wordCount, 0);
                    const volsCount = volumes.filter((v) => v.bookId === b.id && !v.deletedAt).length;
                    const chCount = bchs.filter((c) => c.kind === 'body').length;
                    const first = bchs.filter((c) => c.kind === 'body').sort((x, y) => x.sortOrder - y.sortOrder)[0] || bchs.sort((x, y) => x.sortOrder - y.sortOrder)[0];
                    return (
                      <article key={b.id} className="book-card">
                        <div className={`book-card-cover cover-${idx % 3}`}><span>{b.title}</span><small>{b.author || '未署名'}</small></div>
                        <div className="book-card-body">
                          <h3>{b.title}</h3>
                          <div className="book-card-meta"><span>正文 {bodyWords.toLocaleString('zh-CN')} 字</span><span>大纲 {outlineWords.toLocaleString('zh-CN')} 字</span></div>
                          <div className="book-card-sub">{volsCount} 卷 · {chCount} 章 · 更新于 {formatDateTime(b.updatedAt)}</div>
                          <div className="book-card-actions">
                            <button className="btn primary small" onClick={() => { void (async () => { await openBook(b.id); if (first) await openChapter(first.id); else setView('book'); })(); }}>{first ? '继续写' : '打开'}</button>
                            <button className="btn small" onClick={() => { void openBook(b.id); }}>目录</button>
                            <button className="btn small ghost" onClick={() => { void editBookInfo(b); }}>编辑</button>
                            <button className="btn small ghost danger" onClick={() => { void removeBook(b); }}>删除</button>
                          </div>
                        </div>
                      </article>
                    );
                  })}
                </div>
              )}
            </div>
          )}

          {view === 'book' && currentBook && (
            <div className="view-pad">
              <div className="page-head">
                <div><h1>{currentBook.title}</h1><p className="muted">{currentBook.author || '未署名'} · 正文 {bookBodyWords.toLocaleString('zh-CN')} 字 · 大纲 {bookOutlineWords.toLocaleString('zh-CN')} 字 · {volumes.filter((v) => v.bookId === currentBook.id && !v.deletedAt).length} 卷</p></div>
                <div className="head-actions">
                  <button className="btn primary" onClick={() => { void openLastChapter(); }}>继续写作</button>
                  <button className="btn" onClick={() => setSearchOpen(true)}>全书搜索/替换</button>
                  <button className="btn" onClick={() => { void editBookInfo(currentBook); }}>编辑信息</button>
                  <button className="btn" onClick={() => { void addVolume(currentBook.id); }}>＋ 新建卷</button>
                  <button className="btn" onClick={() => { void addOutline(currentBook.id); }}>＋ 新建大纲</button>
                  <button className="btn danger" onClick={() => { void removeBook(currentBook); }}>删除作品</button>
                </div>
              </div>
              {currentBook.intro && <div className="book-intro"><b>简介：</b>{currentBook.intro}</div>}
              <section className="card character-block">
                <div className="card-head">
                  <h3>角色卡</h3><small>姓名 / 身份 / 关系 / 备注，随书同步到其他设备</small><span className="grow" />
                  <button className="btn small" onClick={() => setCharModal({ id: newId(), name: '', identity: '', relations: '', note: '' })}>＋ 新建角色</button>
                </div>
                <div className="card-body character-grid">
                  {characters.length === 0 ? <p className="muted smalltext" style={{ margin: 0 }}>还没有角色卡。记录人物身份与关系，方便写作时随时查看。</p> : characters.map((c) => (
                    <div key={c.id} className="character-card">
                      <div className="character-top"><b>{c.name}</b>{c.identity && <span className="tag">{c.identity}</span>}<span className="grow" /><button className="btn small" onClick={() => setCharModal(c)}>编辑</button><button className="btn small danger" onClick={() => { void removeCharacter(c.id); }}>删除</button></div>
                      {c.relations && <div className="character-rel">关系：{c.relations}</div>}
                      {c.note && <div className="character-note">{c.note}</div>}
                    </div>
                  ))}
                </div>
              </section>
              {volumes.filter((v) => v.bookId === currentBook.id && !v.deletedAt).sort((a, b) => a.sortOrder - b.sortOrder).length === 0 && (
                <div className="empty-card small"><p>还没有卷。先新建卷，再在卷里新建章节。</p><button className="btn primary" onClick={() => { void addVolume(currentBook.id); }}>＋ 新建卷</button></div>
              )}
              {volumes.filter((v) => v.bookId === currentBook.id && !v.deletedAt).sort((a, b) => a.sortOrder - b.sortOrder).map((vol) => {
                const chs = chapters.filter((c) => c.volumeId === vol.id && c.kind === 'body' && !c.deletedAt).sort((a, b) => a.sortOrder - b.sortOrder);
                const wc = chs.reduce((s, c) => s + c.wordCount, 0);
                const volIndex = volumes.filter((v) => v.bookId === currentBook.id && !v.deletedAt).sort((a, b) => a.sortOrder - b.sortOrder).findIndex((v) => v.id === vol.id);
                const volCount = volumes.filter((v) => v.bookId === currentBook.id && !v.deletedAt).length;
                return (
                  <section key={vol.id} className="vol-block">
                    <div className="vol-head">
                      <span className="vol-order">{volIndex + 1}</span>
                      <h2>{vol.title}</h2>
                      <span className="muted smalltext">{chs.length} 章 · {wc.toLocaleString('zh-CN')} 字</span>
                      <span className="grow" />
                      <button className="btn small" onClick={() => { void addChapter(vol.bookId, vol.id); }}>＋ 新建章节</button>
                      <button className="btn small" onClick={() => { void renameVolume(vol); }}>重命名</button>
                      <button className="btn small" disabled={volIndex === 0} onClick={() => { void moveVolume(vol, -1); }}>↑</button>
                      <button className="btn small" disabled={volIndex === volCount - 1} onClick={() => { void moveVolume(vol, 1); }}>↓</button>
                      <button className="btn small danger" onClick={() => { void removeVolume(vol); }}>删除</button>
                    </div>
                    {chs.length === 0 ? <div className="empty-row muted smalltext">本卷还没有章节。</div> : (
                      <div className="chapter-list">
                        {chs.map((ch, i) => {
                          const targets = volumes.filter((v) => v.bookId === currentBook.id && !v.deletedAt).sort((a, b) => a.sortOrder - b.sortOrder);
                          return (
                            <div key={ch.id} className="chapter-row">
                              <span className="chapter-index">{i + 1}</span>
                              <button className="chapter-title-btn" onClick={() => { void openEditorFromLibrary(ch); }}><b>{ch.title || '未命名章节'}</b><small>{ch.wordCount.toLocaleString('zh-CN')} 字 · {formatDateTime(ch.updatedAt)}</small></button>
                              {(() => { const meta = chapterMetaMap.get(ch.id); return meta && (meta.note || meta.tags.length > 0) ? <span className="chapter-meta-badges">{meta.tags.map((t) => <span key={t} className="tag">{t}</span>)}{meta.note && <span className="tag" title={meta.note}>备注</span>}</span> : null; })()}
                              <button className="btn small" onClick={() => setMetaChapter(ch)}>备注/标签</button>
                              <select className="select small" value={ch.volumeId || ''} onChange={(e) => { void moveChapterToVolume(ch, e.target.value); }} title="移动到其他卷">
                                {targets.map((v) => <option key={v.id} value={v.id}>{v.title}</option>)}
                              </select>
                              <button className="btn small" disabled={i === 0} onClick={() => { void moveChapter(ch, -1); }}>↑</button>
                              <button className="btn small" disabled={i === chs.length - 1} onClick={() => { void moveChapter(ch, 1); }}>↓</button>
                              <button className="btn small" onClick={() => { void renameChapter(ch); }}>重命名</button>
                              <button className="btn small danger" onClick={() => { void removeChapter(ch); }}>删除</button>
                            </div>
                          );
                        })}
                      </div>
                    )}
                  </section>
                );
              })}
              <section className="outline-block">
                <div className="outline-head"><h2>大纲</h2><span className="muted smalltext">不计入正文字数</span><span className="grow" /><button className="btn small" onClick={() => { void addOutline(currentBook.id); }}>＋ 新建大纲</button></div>
                {aliveChapters.filter((c) => c.kind === 'outline').sort((a, b) => a.sortOrder - b.sortOrder).length === 0 ? <div className="empty-row muted smalltext">还没有大纲条目。</div> : (
                  <div className="chapter-list">
                    {aliveChapters.filter((c) => c.kind === 'outline').sort((a, b) => a.sortOrder - b.sortOrder).map((ch, i, arr) => (
                      <div key={ch.id} className="chapter-row">
                        <span className="chapter-index">纲</span>
                        <button className="chapter-title-btn" onClick={() => { void openEditorFromLibrary(ch); }}><b>{ch.title || '未命名大纲'}</b><small>{ch.wordCount.toLocaleString('zh-CN')} 字 · {formatDateTime(ch.updatedAt)}</small></button>
                        {(() => { const meta = chapterMetaMap.get(ch.id); return meta && (meta.note || meta.tags.length > 0) ? <span className="chapter-meta-badges">{meta.tags.map((t) => <span key={t} className="tag">{t}</span>)}{meta.note && <span className="tag" title={meta.note}>备注</span>}</span> : null; })()}
                        <button className="btn small" onClick={() => setMetaChapter(ch)}>备注/标签</button>
                        <button className="btn small" disabled={i === 0} onClick={() => { void moveChapter(ch, -1); }}>↑</button>
                        <button className="btn small" disabled={i === arr.length - 1} onClick={() => { void moveChapter(ch, 1); }}>↓</button>
                        <button className="btn small" onClick={() => { void renameChapter(ch); }}>重命名</button>
                        <button className="btn small danger" onClick={() => { void removeChapter(ch); }}>删除</button>
                      </div>
                    ))}
                  </div>
                )}
              </section>
            </div>
          )}

          {view === 'editor' && currentChapter && (
            <div className={`editor-view ${isWide ? 'wide' : ''}`}>
              <div className="editor-titlebar">
                <button className="icon-btn" onClick={() => { void goBook(); }} aria-label="返回目录">←</button>
                <input
                  className="chapter-title-input"
                  value={currentChapter.title}
                  aria-label="章节标题"
                  onChange={(e) => { const t = e.target.value; setChapters((prev) => prev.map((c) => c.id === currentChapter.id ? { ...c, title: t } : c)); }}
                  onBlur={(e) => { void updateChapterTitle(e.target.value); }}
                  onKeyDown={(e) => { if (e.key === 'Enter') (e.target as HTMLInputElement).blur(); }}
                />
                <span className="muted smalltext chapter-kind-tag">{currentChapter.kind === 'outline' ? '大纲（不计正文）' : '正文'}</span>
              </div>
              <div className="editor-body-split">
                {isWide && (
                  <aside className="editor-chapter-pane" aria-label="章节目录">
                    <div className="editor-pane-head"><b>{currentBook?.title || '目录'}</b><button className="btn small" onClick={() => { void goBook(); }}>管理</button></div>
                    {chapters.filter((c) => c.bookId === currentChapter.bookId && c.kind === 'outline' && !c.deletedAt).sort((a, b) => a.sortOrder - b.sortOrder).map((c) => (
                      <button key={c.id} className={`editor-pane-item ${currentChapter.id === c.id ? 'on' : ''}`} onClick={() => { void openChapter(c.id); }}><span>大纲 · {c.title || '未命名'}</span><small>{c.wordCount}</small></button>
                    ))}
                    {volumes.filter((v) => v.bookId === currentChapter.bookId && !v.deletedAt).sort((a, b) => a.sortOrder - b.sortOrder).map((vol) => (
                      <div key={vol.id} className="editor-pane-vol">
                        <div className="editor-pane-vol-title">{vol.title}</div>
                        {chapters.filter((c) => c.volumeId === vol.id && c.kind === 'body' && !c.deletedAt).sort((a, b) => a.sortOrder - b.sortOrder).map((c) => (
                          <button key={c.id} className={`editor-pane-item ${currentChapter.id === c.id ? 'on' : ''}`} onClick={() => { void openChapter(c.id); }}><span>{c.title || '未命名章节'}</span><small>{c.wordCount}</small></button>
                        ))}
                      </div>
                    ))}
                  </aside>
                )}
                <div className="editor-main">
                  <Editor
                    key={currentChapter.id}
                    chapter={currentChapter}
                    settings={settings}
                    refreshKey={editorRefreshKey}
                    bookWordCount={bookBodyWords}
                    outlineWordCount={bookOutlineWords}
                    todayAdded={daily.added}
                    writingSpeed={writingSpeed}
                    onChange={onEditorChange}
                    onBeforeFormat={handleBeforeFormat}
                    onManualSnapshot={handleManualSnapshot}
                    onWordCount={onEditorWordCount}
                  />
                </div>
              </div>
            </div>
          )}

          {view === 'editor' && !currentChapter && (
            <div className="view-pad"><div className="empty-card"><h2>没有打开的章节</h2><p>从左侧目录选择章节，或回到书架。</p><button className="btn primary" onClick={() => { void goShelf(); }}>回到书架</button></div></div>
          )}

          {view === 'settings' && (
            <div className="view-pad settings-view">
              <div className="page-head"><div><h1>编辑设置</h1><p className="muted">设置即时生效，并同步到你的手机和电脑；设置冲突时不会覆盖正文。</p></div><button className="btn" onClick={() => { void runSync(true); }}>同步设置</button></div>
              <div className="settings-grid">
                <div className="settings-col">
                  <section className="card">
                    <div className="card-head"><h3>外观</h3><small>主题 / 字体 / 字号 / 行距 / 段距</small></div>
                    <div className="card-body">
                      <div className="field"><div className="field-label"><b>主题</b><small>日间 / 夜间 / 护眼</small></div>
                        <div className="seg">
                          {(['day', 'night', 'eye'] as const).map((t) => <button key={t} className={settings['editor.theme'] === t ? 'on' : ''} onClick={() => { void updateSetting('editor.theme', t); }}>{t === 'day' ? '日间' : t === 'night' ? '夜间' : '护眼'}</button>)}
                        </div>
                      </div>
                      {plugins.some((p) => p.type === 'theme') && (
                        <div className="field"><div className="field-label"><b>主题插件</b><small>声明式主题包，覆盖内置配色</small></div>
                          <div className="seg">
                            <button className={!settings['theme.plugin'] ? 'on' : ''} onClick={() => { void updateSetting('theme.plugin', ''); }}>不用插件</button>
                            {plugins.filter((p) => p.type === 'theme').map((p) => <button key={p.id} className={settings['theme.plugin'] === p.id ? 'on' : ''} title={p.description} onClick={() => { void updateSetting('theme.plugin', p.id); }}>{p.name}</button>)}
                          </div>
                        </div>
                      )}
                      <div className="field"><div className="field-label"><b>字体</b><small>系统字体栈</small></div>
                        <div className="seg">
                          {(['sans', 'serif', 'mono'] as const).map((f) => <button key={f} className={settings['editor.fontFamily'] === f ? 'on' : ''} onClick={() => { void updateSetting('editor.fontFamily', f); }}>{f === 'sans' ? '无衬线' : f === 'serif' ? '衬线' : '等宽'}</button>)}
                        </div>
                      </div>
                      <div className="field"><div className="field-label"><b>字号</b><small>16 – 28 px</small></div>
                        <div className="range-row"><input type="range" min={16} max={28} step={1} value={settings['editor.fontSize']} onChange={(e) => { void updateSetting('editor.fontSize', Number(e.target.value)); }} /><span>{settings['editor.fontSize']} px</span></div>
                      </div>
                      <div className="field"><div className="field-label"><b>行距</b><small>1.4 – 2.2</small></div>
                        <div className="range-row"><input type="range" min={1.4} max={2.2} step={0.1} value={settings['editor.lineHeight']} onChange={(e) => { void updateSetting('editor.lineHeight', Number(e.target.value)); }} /><span>{settings['editor.lineHeight'].toFixed(1)}</span></div>
                      </div>
                      <div className="field"><div className="field-label"><b>段距</b><small>段落额外间距（em）</small></div>
                        <div className="range-row"><input type="range" min={0} max={1.5} step={0.1} value={settings['editor.paragraphSpacing']} onChange={(e) => { void updateSetting('editor.paragraphSpacing', Number(e.target.value)); }} /><span>{settings['editor.paragraphSpacing'].toFixed(1)}</span></div>
                      </div>
                      <div className="field"><div className="field-label"><b>首行缩进</b><small>回车换段时自动插入两个全角空格</small></div>
                        <button className={`switch ${settings['editor.firstLineIndent'] ? 'on' : ''}`} onClick={() => { void updateSetting('editor.firstLineIndent', !settings['editor.firstLineIndent']); }} aria-label="首行缩进"><i /></button>
                      </div>
                    </div>
                  </section>
                  <section className="card">
                    <div className="card-head"><h3>快捷键栏</h3><small>常用标点与角色名</small></div>
                    <div className="card-body">
                      <div className="field"><div className="field-label"><b>显示快捷栏</b><small>编辑器底部的标点与角色名栏</small></div><button className={`switch ${settings['shortcut.visible'] ? 'on' : ''}`} onClick={() => { void updateSetting('shortcut.visible', !settings['shortcut.visible']); }} aria-label="显示快捷栏"><i /></button></div>
                      <div className="field-column">
                        <b>角色名 / 常用名</b>
                        <div className="chip-list">
                          {settings['shortcut.names'].length === 0 && <span className="muted smalltext">还没有角色名。</span>}
                          {settings['shortcut.names'].map((name, i) => <span key={`${name}-${i}`} className="chip accent">{name}<button onClick={() => moveShortcut('names', i, -1)} disabled={i === 0} aria-label={`${name}上移`}>↑</button><button onClick={() => moveShortcut('names', i, 1)} disabled={i === settings['shortcut.names'].length - 1} aria-label={`${name}下移`}>↓</button><button onClick={() => { const next = settings['shortcut.names'].filter((_, idx) => idx !== i); void updateSetting('shortcut.names', next); }} aria-label={`删除${name}`}>×</button></span>)}
                        </div>
                        <form className="inline-form" onSubmit={(e) => {
                          e.preventDefault();
                          const input = (e.currentTarget.elements.namedItem('newName') as HTMLInputElement);
                          const val = input.value.trim();
                          if (!val) return;
                          if (settings['shortcut.names'].includes(val)) { notify('这个名字已经在列表里'); return; }
                          void updateSetting('shortcut.names', [...settings['shortcut.names'], val].slice(0, 100));
                          input.value = '';
                        }}>
                          <input name="newName" className="input" placeholder="添加角色名，例如：沈青" maxLength={40} />
                          <button className="btn small" type="submit">添加</button>
                        </form>
                      </div>
                      <div className="field-column">
                        <b>标点栏</b>
                        <PunctuationEditor value={settings['shortcut.punctuation']} onSave={(arr) => { void updateSetting('shortcut.punctuation', arr.slice(0, 30)); }} />
                        <span className="muted smalltext">用空格分隔；最多 30 个，每个不超过 8 个字符。</span>
                      </div>
                    </div>
                  </section>
                  <section className="card">
                    <div className="card-head"><h3>键盘快捷键与每日目标</h3><small>桌面端可配；保存 Ctrl+S 由全局处理</small></div>
                    <div className="card-body">
                      <KeymapEditor value={settings['shortcut.keymap']} onSave={(v) => { void updateSetting('shortcut.keymap', v); notify('快捷键已保存并同步'); }} />
                      <div className="field"><div className="field-label"><b>每日目标（字）</b><small>用于「统计」面板的目标与热力图</small></div>
                        <div className="range-row"><input className="input" type="number" min={1} max={100000} defaultValue={settings['stats.dailyGoal']} onBlur={(e) => { const n = Math.max(1, Math.min(100000, Math.trunc(Number(e.target.value) || 2000))); if (n !== settings['stats.dailyGoal']) void updateSetting('stats.dailyGoal', n); }} /><span>{settings['stats.dailyGoal']} 字/天</span></div>
                      </div>
                    </div>
                  </section>
                </div>
                <aside className="settings-col">
                  <section className="card">
                    <div className="card-head"><h3>预览</h3><small>实时</small></div>
                    <div className="card-body">
                      <div className={`preview-paper font-${settings['editor.fontFamily']}`} style={{ fontSize: settings['editor.fontSize'], lineHeight: settings['editor.lineHeight'] }}>
                        <p>　　雨下得很大，风把镇口老槐树的影子按在路面上。沈青拖着行李箱站在路灯下，抬头看见那扇熟悉的木门——门缝里有光。</p>
                        <p>　　他离开这里七年，记忆里的门环已经换成了新的，铜色发亮，像是有人天天擦。</p>
                      </div>
                      <p className="muted smalltext">预览只影响编辑器显示；正文始终以纯文本保存，不会插入隐藏格式。</p>
                    </div>
                  </section>
                  <section className="card">
                    <div className="card-head"><h3>同步与设备</h3><small>自建服务 / basic auth</small></div>
                    <div className="card-body">
                      <div className="field"><div className="field-label"><b>服务地址</b><small>/write/ · 已知站点密码保护；浏览器和 Android 使用同一层 basic auth</small></div></div>
                      <div className="field"><div className="field-label"><b>本机</b><small>{getDeviceInfo().deviceName} · {getDeviceInfo().deviceId.slice(0, 8)}…</small></div><button className="btn small" onClick={() => {
                        const name = window.prompt('设备名称（40 字以内）', getDeviceInfo().deviceName);
                        if (!name?.trim()) return;
                        setDeviceName(name.trim());
                        notify('设备名已保存，下次同步生效');
                      }}>改设备名</button></div>
                      <div className="field"><div className="field-label"><b>状态</b><small>{syncLabel}{syncError ? ` · ${syncError}` : ''}</small></div><button className="btn small" onClick={() => { void runSync(true); }}>立即同步</button></div>
                      <p className="muted smalltext">浏览器登录弹窗（basic auth）由站点统一管理；App 不保存第二套令牌。密码不会写入本地或日志。</p>
                    </div>
                  </section>
                  <section className="card">
                    <div className="card-head"><h3>桌面客户端连接</h3><small>仅桌面版 / 跨源访问时需要</small></div>
                    <div className="card-body">
                      <div className="field-column">
                        <b>服务地址</b>
                        <input className="input" value={desktopBase} onChange={(e) => setDesktopBase(e.target.value)} placeholder="留空 = 同源 /write（浏览器）；桌面端默认 http://127.0.0.1:3090/write" />
                      </div>
                      <div className="field-column">
                        <b>站点 basic auth（可选）</b>
                        <div className="inline-form">
                          <input className="input" value={desktopAuthUser} onChange={(e) => setDesktopAuthUser(e.target.value)} placeholder="用户名" autoComplete="off" />
                          <input className="input" type="password" value={desktopAuthPass} onChange={(e) => setDesktopAuthPass(e.target.value)} placeholder={hasBasicAuth() ? '已保存，留空不修改' : '密码'} autoComplete="new-password" />
                        </div>
                      </div>
                      <div className="inline-form">
                        <button className="btn small primary" onClick={() => {
                          setApiBase(desktopBase);
                          if (desktopAuthUser || desktopAuthPass) setBasicAuth(desktopAuthUser, desktopAuthPass);
                          setDesktopAuthPass('');
                          notify('连接设置已保存（本机）');
                        }}>保存连接设置</button>
                        <button className="btn small" onClick={() => {
                          setDesktopBase(''); setApiBase('');
                          setBasicAuth('', ''); setDesktopAuthUser(''); setDesktopAuthPass('');
                          notify('已恢复同源 / 清除本机凭据');
                        }}>恢复同源并清除凭据</button>
                      </div>
                      <p className="muted smalltext">桌面客户端从本机加载界面，需要显式服务地址；basic auth 凭据只保存在本机浏览器存储里，用于跨源请求头，不写入日志。</p>
                    </div>
                  </section>
                  <AiSettings />
                  <PluginSettings
                    plugins={plugins}
                    errors={pluginErrors}
                    activeTheme={settings['theme.plugin']}
                    onReload={reloadPlugins}
                    onUseTheme={(id) => { void updateSetting('theme.plugin', id); }}
                  />
                </aside>
              </div>
            </div>
          )}

          {view === 'export' && (
            <div className="view-pad export-view">
              <div className="page-head">
                <div><h1>导出与备份</h1><p className="muted">TXT 可在离线时本地生成；MD / EPUB / DOCX / PDF 与全量备份由自建服务生成，需联网。</p></div>
                <div className="sync-pill inline"><i />{syncLabel}</div>
              </div>
              {!currentBook && <div className="empty-card small"><p>请先在左侧书架打开一本作品再导出。</p></div>}
              <div className="export-grid">
                <section className="card">
                  <div className="card-head"><h3>导出作品</h3><small>{currentBook ? `${currentBook.title} · 正文 ${bookBodyWords.toLocaleString('zh-CN')} 字 · 大纲 ${bookOutlineWords.toLocaleString('zh-CN')} 字` : '未选择作品'}</small></div>
                  <div className="card-body">
                    <div className="format-seg">
                      {(['txt', 'md', 'epub', 'docx', 'pdf', 'html'] as const).map((f) => (
                        <button key={f} className={exportFormat === f ? 'on' : ''} onClick={() => setExportFormat(f)}>
                          <b>{f.toUpperCase()}</b><small>{f === 'txt' ? '离线可用 · 逐字节稳定' : f === 'md' ? 'Markdown · 标题层级' : f === 'epub' ? 'EPUB 3 · 阅读器可开' : f === 'docx' ? 'WPS / Word 可开' : f === 'html' ? '图文 HTML · 单文件内嵌图片' : 'A4 · 内嵌 Noto 中文字体'}</small>
                        </button>
                      ))}
                    </div>
                    <div className="field" style={{ marginTop: 10 }}><div className="field-label"><b>导出模板</b><small>供不同平台使用</small></div>
                      <select className="select" value={settings['export.template']} onChange={(e) => { void updateSetting('export.template', e.target.value as 'default' | 'qimao'); }}>
                        <option value="default">默认模板</option>
                        <option value="qimao">七猫模板（书名/作者/简介标签、章节统一编号）</option>
                      </select>
                    </div>
                    <div className="export-options">
                      <label className="check"><input type="checkbox" checked={exportOptions.includeBookHeader} onChange={(e) => setExportOption('includeBookHeader', e.target.checked)} />书名 / 作者 / 简介</label>
                      <label className="check"><input type="checkbox" checked={exportOptions.includeOutline} onChange={(e) => setExportOption('includeOutline', e.target.checked)} />大纲（不计入正文字数）</label>
                      <label className="check"><input type="checkbox" checked={exportOptions.includeVolumeTitles} onChange={(e) => setExportOption('includeVolumeTitles', e.target.checked)} />卷名</label>
                      <label className="check"><input type="checkbox" checked={exportOptions.includeChapterTitles} onChange={(e) => setExportOption('includeChapterTitles', e.target.checked)} />章节标题</label>
                    </div>
                    <div className="warn-note">
                      {exportFormat === 'txt' ? 'TXT 由本机按 txt-v1 规则生成，离线也能用；与服务器同一算法、逐字节一致（默认模板保持黄金哈希）。' : `${exportFormat.toUpperCase()} 需要联网：导出前会先同步，再由服务端生成（保证跨端字节一致与中文字体可靠）。`}
                    </div>
                    <button className="btn primary block" onClick={() => { void doExport(); }} disabled={!currentBook || exportBusy}>{exportBusy ? '导出中…' : `导出 ${exportFormat.toUpperCase()}`}</button>
                    <p className="muted smalltext" style={{ marginTop: 8 }}>文件名：{currentBook ? `${safeFilename(currentBook.title)}_${exportFormat.toUpperCase()}_${stampNow()}.${exportFormat}` : '—'}（时间取导出时）</p>
                    {plugins.some((p) => p.type === 'export') && (
                      <div className="plugin-export">
                        <div className="field-label"><b>插件导出模板</b><small>本机受信任声明式导出插件</small></div>
                        <div className="inline-form">
                          <select className="select" value={exportPluginId} onChange={(e) => setExportPluginId(e.target.value)}>
                            <option value="">选择导出插件…</option>
                            {plugins.filter((p) => p.type === 'export').map((p) => <option key={p.id} value={p.id}>{p.name}（{p.export?.format.toUpperCase()}）</option>)}
                          </select>
                          <button className="btn small" onClick={() => { void doPluginExport(); }} disabled={!currentBook || exportBusy || !exportPluginId}>用插件导出</button>
                        </div>
                        <p className="muted smalltext">插件模板由服务端按有限占位符渲染，不执行脚本、不联网拉取插件。</p>
                      </div>
                    )}
                  </div>
                </section>
                <div className="export-side">
                  <section className="card">
                    <div className="card-head"><h3>全量备份</h3><small>作品 / 卷 / 章 / 快照 / 设置 / 冲突 / 墓碑</small></div>
                    <div className="card-body">
                      <div className="backup-row"><div><b>导出备份 ZIP</b><div className="muted smalltext">manifest.json + data.json，带 sha256 校验；建议导出后保存在本机以外。</div></div><button className="btn primary small" onClick={() => { void doBackupExport(); }}>导出备份</button></div>
                      <div className="backup-row"><div><b>导入备份 ZIP</b><div className="muted smalltext">校验通过后整库替换；导入前服务端自动备份当前库（pre-import）。失败不改数据。</div></div>
                        <input ref={fileInputRef} type="file" accept=".zip,application/zip" style={{ display: 'none' }} onChange={(e) => { void onImportFile(e.target.files?.[0] || null); }} />
                        <button className="btn small" disabled={importBusy} onClick={() => fileInputRef.current?.click()}>{importBusy ? '导入中…' : '选择 ZIP 导入'}</button></div>
                      <div className="backup-row"><div><b>服务端每日备份</b><div className="muted smalltext">每天 03:30 自动热备份，保留 14 天每日 + 6 个月每月一份。</div></div><span className="tag">独立服务端</span></div>
                      <p className="muted smalltext" style={{ marginTop: 10 }}>备份包含全部正文，请保存在只有你能访问的位置；导入会覆盖服务端现有数据，客户端会按新 epoch 全量重拉。</p>
                    </div>
                  </section>
                  <section className="card">
                    <div className="card-head"><h3>异地备份（WebDAV）</h3><small>{remoteStatus ? (remoteStatus.configured ? `已配置 · ${remoteStatus.host || ''}/${remoteStatus.dir}` : '未配置：服务端设置 WRITE_WEBDAV_URL') : '检测中…'}</small></div>
                    <div className="card-body">
                      <p className="muted smalltext">每日 03:30 备份后自动上传（如已配置 WebDAV）；也可手动上传当前备份到远端，或做恢复演练：下载远端最新备份并检查 SQLite 完整性与必需表。</p>
                      <div className="row-gap">
                        <button className="btn small primary" disabled={!remoteStatus?.configured || remoteBusy !== ''} onClick={() => { void runRemoteAction('upload'); }}>{remoteBusy === 'upload' ? '上传中…' : '上传当前备份'}</button>
                        <button className="btn small" disabled={!remoteStatus?.configured || remoteBusy !== ''} onClick={() => { void runRemoteAction('drill'); }}>{remoteBusy === 'drill' ? '演练中…' : '恢复演练'}</button>
                      </div>
                      {remoteMsg && <div className="muted smalltext" style={{ marginTop: 8 }}>{remoteMsg}</div>}
                    </div>
                  </section>
                  <section className="card">
                    <div className="card-head"><h3>当前状态</h3><small>local-first</small></div>
                    <div className="card-body">
                      <p className="muted smalltext" style={{ margin: 0 }}>本地未同步队列：{chapters.filter((c) => c.dirty).length} 个章节有本地改动；网络：{online ? '在线' : '离线'}；冲突：{openConflicts.length} 个待处理。</p>
                      <div className="row-gap"><button className="btn small" onClick={() => { void runSync(true); }}>立即同步</button><button className="btn small" onClick={() => setConflictOpen(true)}>查看冲突</button></div>
                    </div>
                  </section>
                </div>
              </div>
            </div>
          )}

          {view === 'trash' && (
            <div className="view-pad">
              <div className="page-head"><div><h1>回收站</h1><p className="muted">删除的书、卷、章、大纲都在这里，可恢复；P0 不自动过期。</p></div><button className="btn" onClick={() => { void goShelf(); }}>返回书架</button></div>
              {deletedBooks.length + deletedVolumes.length + deletedChapters.length === 0 && <div className="empty-card"><p>回收站是空的。</p></div>}
              {deletedBooks.length > 0 && <section className="vol-block"><div className="vol-head"><h2>作品</h2><span className="muted smalltext">{deletedBooks.length} 项</span></div><div className="chapter-list">{deletedBooks.map((b) => <div className="chapter-row" key={b.id}><span className="chapter-index">书</span><span className="chapter-title-static">{b.title}</span><button className="btn small primary" onClick={() => { void restoreBook(b); }}>恢复</button></div>)}</div></section>}
              {deletedVolumes.length > 0 && <section className="vol-block"><div className="vol-head"><h2>卷</h2><span className="muted smalltext">{deletedVolumes.length} 项</span></div><div className="chapter-list">{deletedVolumes.map((v) => <div className="chapter-row" key={v.id}><span className="chapter-index">卷</span><span className="chapter-title-static">{v.title} <small className="muted">（{books.find((b) => b.id === v.bookId)?.title || '未知作品'}）</small></span><button className="btn small primary" onClick={() => { void restoreVolume(v); }}>恢复</button></div>)}</div></section>}
              {deletedChapters.length > 0 && <section className="vol-block"><div className="vol-head"><h2>章节 / 大纲</h2><span className="muted smalltext">{deletedChapters.length} 项</span></div><div className="chapter-list">{deletedChapters.map((ch) => <div className="chapter-row" key={ch.id}><span className="chapter-index">{ch.kind === 'outline' ? '纲' : '章'}</span><span className="chapter-title-static">{ch.title || '未命名'} <small className="muted">（{books.find((b) => b.id === ch.bookId)?.title || '未知作品'}）</small></span><button className="btn small primary" onClick={() => { void restoreChapter(ch); }}>恢复</button></div>)}</div></section>}
            </div>
          )}
        </main>
      </div>

      {historyOpen && currentChapter && (
        <HistoryModalP1 chapter={currentChapter} currentContent={latestTextRef.current || currentChapter.content} onClose={() => setHistoryOpen(false)} onRestore={restoreSnapshot} onMerge={handleMergeText} />
      )}

      {conflictOpen && (
        <ConflictModal conflicts={conflicts} books={books} chapters={chapters} onResolve={handleResolve} onClose={() => setConflictOpen(false)} />
      )}

      {newBookOpen && (
        <div className="modal-backdrop" role="dialog" aria-modal="true">
          <div className="modal-card">
            <div className="modal-head"><h2>新建作品</h2><button className="icon-btn" onClick={() => setNewBookOpen(false)} aria-label="关闭">✕</button></div>
            <form onSubmit={(e) => { e.preventDefault(); void createBook(); }}>
              <div className="modal-body form-col">
                <label className="field-column"><b>书名</b><input className="input" autoFocus value={newBookForm.title} onChange={(e) => setNewBookForm((f) => ({ ...f, title: e.target.value }))} placeholder="例如：雨夜归人" maxLength={100} /></label>
                <label className="field-column"><b>笔名 / 作者</b><input className="input" value={newBookForm.author} onChange={(e) => setNewBookForm((f) => ({ ...f, author: e.target.value }))} placeholder="可选" maxLength={50} /></label>
                <label className="field-column"><b>简介</b><textarea className="input textarea" rows={3} value={newBookForm.intro} onChange={(e) => setNewBookForm((f) => ({ ...f, intro: e.target.value }))} placeholder="可选" /></label>
                <p className="muted smalltext">作品只保存在本机与你的自建服务器；不会上传到任何第三方。</p>
              </div>
              <div className="modal-actions"><button type="button" className="btn" onClick={() => setNewBookOpen(false)}>取消</button><button type="submit" className="btn primary">创建作品</button></div>
            </form>
          </div>
        </div>
      )}

      {statsOpen && (
        <StatsModal
          goal={settings['stats.dailyGoal']}
          localToday={daily.added}
          onClose={() => setStatsOpen(false)}
          onSetGoal={(n) => { void updateSetting('stats.dailyGoal', n); notify('每日目标已保存'); }}
        />
      )}

      {searchOpen && currentBook && (
        <SearchReplaceModal
          book={currentBook}
          onClose={() => setSearchOpen(false)}
          onDone={async () => { await runSync(true); await refreshLocal(); notify('跨章替换完成，已生成替换前快照'); }}
        />
      )}

      {txtImportOpen && (
        <TxtImportModal onClose={() => setTxtImportOpen(false)} onImported={onTxtImported} />
      )}

      {metaChapter && (
        <ChapterMetaModal
          chapterTitle={metaChapter.title || '未命名章节'}
          initial={chapterMetaMap.get(metaChapter.id) || { note: '', tags: [] }}
          onClose={() => setMetaChapter(null)}
          onSave={(meta) => saveChapterMeta(metaChapter, meta)}
        />
      )}

      {charModal && (
        <CharacterModal initial={charModal} onClose={() => setCharModal(null)} onSave={saveCharacter} />
      )}

      {toast && <div className="toast" role="status">{toast}</div>}
    </div>
  );
}

function PunctuationEditor({ value, onSave }: { value: string[]; onSave: (arr: string[]) => void }) {
  const [draft, setDraft] = useState(value.join(' '));
  useEffect(() => { setDraft(value.join(' ')); }, [value]);
  const move = (i: number, dir: -1 | 1) => {
    const j = i + dir;
    if (j < 0 || j >= value.length) return;
    const arr = [...value];
    [arr[i], arr[j]] = [arr[j], arr[i]];
    onSave(arr);
  };
  return (
    <div className="punct-editor">
      <div className="chip-list">
        {value.map((p, i) => (
          <span key={`${p}-${i}`} className="chip">{p}
            <button type="button" onClick={() => move(i, -1)} disabled={i === 0} aria-label={`${p}上移`}>↑</button>
            <button type="button" onClick={() => move(i, 1)} disabled={i === value.length - 1} aria-label={`${p}下移`}>↓</button>
          </span>
        ))}
      </div>
      <div className="inline-form">
        <input className="input" value={draft} onChange={(e) => setDraft(e.target.value)} onBlur={() => {
          const arr = draft.split(/\s+/).map((s) => s.slice(0, 8)).filter(Boolean).slice(0, 30);
          if (JSON.stringify(arr) !== JSON.stringify(value)) onSave(arr.length ? arr : value);
          else setDraft(value.join(' '));
        }} placeholder="， 。 ！ ？ …" />
        <button className="btn small" type="button" onClick={() => {
          const arr = draft.split(/\s+/).map((s) => s.slice(0, 8)).filter(Boolean).slice(0, 30);
          onSave(arr.length ? arr : value);
        }}>保存标点</button>
      </div>
    </div>
  );
}

function KeymapEditor({ value, onSave }: {
  value: AppSettings['shortcut.keymap'];
  onSave: (v: AppSettings['shortcut.keymap']) => void;
}) {
  const [draft, setDraft] = useState(value);
  useEffect(() => { setDraft(value); }, [value]);
  const fields: { key: keyof AppSettings['shortcut.keymap']; label: string; hint: string }[] = [
    { key: 'save', label: '保存', hint: 'Ctrl+S' },
    { key: 'find', label: '查找', hint: 'Ctrl+F' },
    { key: 'format', label: '一键排版', hint: 'Ctrl+Shift+L' },
    { key: 'undo', label: '撤销', hint: 'Ctrl+Z' },
    { key: 'redo', label: '重做', hint: 'Ctrl+Y' },
  ];
  return (
    <div className="keymap-editor">
      <div className="keymap-grid">
        {fields.map((f) => (
          <label key={f.key} className="field-column"><b>{f.label}</b>
            <input className="input" value={draft[f.key]} placeholder={f.hint} maxLength={40} onChange={(e) => setDraft((d) => ({ ...d, [f.key]: e.target.value }))} />
          </label>
        ))}
      </div>
      <div className="row-gap" style={{ marginTop: 8 }}>
        <button className="btn small primary" type="button" onClick={() => onSave(draft)}>保存快捷键</button>
        <span className="muted smalltext">格式示例：Ctrl+S、Ctrl+Shift+L、Alt+F；保存默认 Ctrl+S。</span>
      </div>
    </div>
  );
}
