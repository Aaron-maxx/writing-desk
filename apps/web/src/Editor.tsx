import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { EditorState, Compartment, Prec } from '@codemirror/state';
import { Decoration, type DecorationSet, EditorView, ViewPlugin, keymap, type ViewUpdate } from '@codemirror/view';
import { defaultKeymap, history, historyKeymap, undo, redo } from '@codemirror/commands';
import type { AppSettings, Chapter } from './types';
import { countWords, formatText } from './shared';
import RichEditor from './RichEditor';
import AiAssistModal from './AiModal';

interface EditorProps {
  chapter: Chapter;
  settings: AppSettings;
  refreshKey: number;
  bookWordCount: number;
  outlineWordCount: number;
  todayAdded: number;
  writingSpeed: number;
  onChange: (text: string) => void;
  onBeforeFormat: (currentText: string) => Promise<void>;
  onManualSnapshot: (currentText: string) => Promise<void>;
  onWordCount: (n: number) => void;
}

interface Match { from: number; to: number }

function escapeRegExp(s: string): string {
  return s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}

function findMatches(text: string, query: string, caseSensitive: boolean): Match[] {
  if (!query) return [];
  const re = new RegExp(escapeRegExp(query), caseSensitive ? 'g' : 'gi');
  const out: Match[] = [];
  let m: RegExpExecArray | null;
  while ((m = re.exec(text)) !== null) {
    if (m[0].length === 0) { re.lastIndex++; continue; }
    out.push({ from: m.index, to: m.index + m[0].length });
    if (out.length >= 5000) break;
  }
  return out;
}

function searchHighlighter(query: string, caseSensitive: boolean) {
  return ViewPlugin.fromClass(class {
    decorations: DecorationSet;
    constructor(view: EditorView) { this.decorations = this.build(view); }
    update(u: ViewUpdate) {
      if (u.docChanged || u.viewportChanged) this.decorations = this.build({ state: u.state });
    }
    build(view: Pick<EditorView, 'state'>): DecorationSet {
      const text = view.state.doc.toString();
      const ms = findMatches(text, query, caseSensitive);
      return Decoration.set(ms.map((m) => Decoration.mark({ class: 'cm-search-hit' }).range(m.from, m.to)), true);
    }
  }, { decorations: (v) => v.decorations });
}

const FONT_STACKS: Record<string, string> = {
  sans: 'ui-sans-serif, -apple-system, "PingFang SC", "Hiragino Sans GB", "Microsoft YaHei", "Noto Sans SC", sans-serif',
  serif: '"Songti SC", "Noto Serif SC", "Source Han Serif SC", "SimSun", serif',
  mono: 'ui-monospace, "SFMono-Regular", Menlo, Consolas, monospace',
};

function toCodeMirrorKey(binding: string, fallback: string): string {
  const raw = (binding || fallback || '').trim();
  const parts = raw.split('+').map((s) => s.trim()).filter(Boolean);
  if (!parts.length) return fallback;
  return parts.map((part, i) => {
    const p = part.toLowerCase();
    if (p === 'ctrl' || p === 'control' || p === 'meta' || p === 'cmd' || p === 'command') return 'Mod';
    if (p === 'shift') return 'Shift';
    if (p === 'alt' || p === 'option') return 'Alt';
    if (p === 'space') return 'Space';
    if (i === parts.length - 1 && part.length === 1) return part.toLowerCase();
    return part;
  }).join('-');
}

function buildP1Keymap(km: AppSettings['shortcut.keymap'], onFind: () => void, onFormat: () => void) {
  return keymap.of([
    { key: toCodeMirrorKey(km.find, 'Ctrl+F'), run: () => { onFind(); return true; } },
    { key: toCodeMirrorKey(km.format, 'Ctrl+Shift+L'), run: () => { onFormat(); return true; } },
    { key: toCodeMirrorKey(km.undo, 'Ctrl+Z'), run: (view) => undo(view) },
    { key: toCodeMirrorKey(km.redo, 'Ctrl+Y'), run: (view) => redo(view) },
  ]);
}

export default function Editor({
  chapter, settings, refreshKey, bookWordCount, outlineWordCount, todayAdded, writingSpeed,
  onChange, onBeforeFormat, onManualSnapshot, onWordCount,
}: EditorProps) {
  const wrapRef = useRef<HTMLDivElement | null>(null);
  const hostRef = useRef<HTMLDivElement | null>(null);
  const viewRef = useRef<EditorView | null>(null);
  const onChangeRef = useRef(onChange);
  const onWordCountRef = useRef(onWordCount);
  const autoIndentRef = useRef(settings['editor.firstLineIndent']);
  const lastRefreshRef = useRef(refreshKey);
  const initialContentRef = useRef(chapter.content);
  const suppressChangeRef = useRef(false);

  const searchCompartment = useMemo(() => new Compartment(), []);
  const keymapCompartment = useMemo(() => new Compartment(), []);
  const openFindRef = useRef<() => void>(() => {});
  const openFormatRef = useRef<() => void>(() => {});
  const [searchOpen, setSearchOpen] = useState(false);
  const [query, setQuery] = useState('');
  const [caseSensitive, setCaseSensitive] = useState(false);
  const [replaceText, setReplaceText] = useState('');
  const [matchCount, setMatchCount] = useState(0);
  const [currentIndex, setCurrentIndex] = useState(-1);
  const [docRev, setDocRev] = useState(0);
  const queryRef = useRef(query);
  const caseRef = useRef(caseSensitive);
  const searchOpenRef = useRef(searchOpen);
  const [chapterWords, setChapterWords] = useState(() => countWords(chapter.content));
  const wordUpdateTimer = useRef<number | null>(null);
  const [formatPreview, setFormatPreview] = useState<{ before: string; after: string } | null>(null);
  const [formatBusy, setFormatBusy] = useState(false);
  const [richMode, setRichMode] = useState(false);
  const [aiOpen, setAiOpen] = useState(false);
  const [notice, setNotice] = useState('');
  const noticeTimer = useRef<number | null>(null);

  useEffect(() => { onChangeRef.current = onChange; }, [onChange]);
  useEffect(() => { onWordCountRef.current = onWordCount; }, [onWordCount]);
  useEffect(() => { autoIndentRef.current = settings['editor.firstLineIndent']; }, [settings]);
  useEffect(() => { queryRef.current = query; caseRef.current = caseSensitive; searchOpenRef.current = searchOpen; }, [query, caseSensitive, searchOpen]);

  const showNotice = useCallback((text: string) => {
    setNotice(text);
    if (noticeTimer.current) window.clearTimeout(noticeTimer.current);
    noticeTimer.current = window.setTimeout(() => setNotice(''), 2200);
  }, []);

  const syncWordCount = useCallback((text: string) => {
    const wc = countWords(text);
    setChapterWords(wc);
    if (wordUpdateTimer.current) window.clearTimeout(wordUpdateTimer.current);
    wordUpdateTimer.current = window.setTimeout(() => onWordCountRef.current(wc), 250);
  }, []);

  useEffect(() => {
    if (!hostRef.current) return;
    const enterKeymap = Prec.highest(keymap.of([{
      key: 'Enter',
      run: (view) => {
        if (!autoIndentRef.current) return false;
        const sel = view.state.selection.main;
        if (!sel.empty) return false;
        const line = view.state.doc.lineAt(sel.from);
        if (sel.from === line.to && line.text.trim() !== '') {
          view.dispatch(view.state.replaceSelection('\n\u3000\u3000'));
          return true;
        }
        return false;
      },
    }]));

    const state = EditorState.create({
      doc: initialContentRef.current,
      extensions: [
        history(),
        enterKeymap,
        keymapCompartment.of(buildP1Keymap(settings['shortcut.keymap'], () => openFindRef.current(), () => openFormatRef.current())),
        keymap.of([...defaultKeymap, ...historyKeymap]),
        EditorView.lineWrapping,
        EditorView.theme({
          '&': { height: '100%', backgroundColor: 'transparent', color: 'var(--ink)' },
          '.cm-scroller': { overflow: 'auto', fontFamily: 'var(--editor-font)', fontSize: 'var(--editor-font-size)', lineHeight: 'var(--editor-line-height)' },
          '.cm-content': { padding: '26px 4px 80px', caretColor: 'var(--accent)', minHeight: '100%' },
          '.cm-line': { padding: '0 4px', paddingBottom: 'var(--editor-para-spacing)' },
          '&.cm-focused': { outline: 'none' },
          '.cm-cursor': { borderLeftColor: 'var(--accent)', borderLeftWidth: '2px' },
          '.cm-selectionBackground, ::selection': { backgroundColor: 'var(--accent-soft)' },
          '.cm-search-hit': { backgroundColor: 'var(--warn-soft)', borderRadius: '2px' },
        }),
        searchCompartment.of(searchHighlighter('', false)),
        EditorView.updateListener.of((u) => {
          if (u.docChanged && !suppressChangeRef.current) {
            const text = u.state.doc.toString();
            onChangeRef.current(text);
            syncWordCount(text);
            if (searchOpenRef.current && queryRef.current) setDocRev((v) => v + 1);
          }
        }),
      ],
    });
    const view = new EditorView({ state, parent: hostRef.current });
    viewRef.current = view;

    const onCompositionEnd = () => {
      // composition 结束后再通知一次当前完整文本，确保输入法上屏的最终结果被保存
      window.setTimeout(() => {
        if (viewRef.current) {
          const text = viewRef.current.state.doc.toString();
          onChangeRef.current(text);
          syncWordCount(text);
        }
      }, 0);
    };
    view.contentDOM.addEventListener('compositionend', onCompositionEnd);
    const onViewportResize = () => { try { viewRef.current?.requestMeasure(); } catch { /* ignore */ } };
    window.visualViewport?.addEventListener('resize', onViewportResize);
    window.addEventListener('resize', onViewportResize);

    return () => {
      view.contentDOM.removeEventListener('compositionend', onCompositionEnd);
      window.visualViewport?.removeEventListener('resize', onViewportResize);
      window.removeEventListener('resize', onViewportResize);
      if (wordUpdateTimer.current) window.clearTimeout(wordUpdateTimer.current);
      if (noticeTimer.current) window.clearTimeout(noticeTimer.current);
      view.destroy();
      viewRef.current = null;
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, []);

  // 外部变更（同步、冲突解决、恢复历史版本等）替换编辑器内容
  useEffect(() => {
    if (refreshKey === lastRefreshRef.current) return;
    lastRefreshRef.current = refreshKey;
    const view = viewRef.current;
    if (!view) return;
    const target = chapter.content;
    const current = view.state.doc.toString();
    if (current !== target) {
      suppressChangeRef.current = true;
      view.dispatch({
        changes: { from: 0, to: view.state.doc.length, insert: target },
        selection: { anchor: Math.min(view.state.selection.main.anchor, target.length) },
      });
      suppressChangeRef.current = false;
      syncWordCount(target);
    }
  }, [refreshKey, chapter.content, syncWordCount]);

  // 搜索高亮与计数
  useEffect(() => {
    const view = viewRef.current;
    if (!view) return;
    view.dispatch({
      effects: searchCompartment.reconfigure(searchOpen && query ? searchHighlighter(query, caseSensitive) : searchHighlighter('', false)),
    });
    if (!searchOpen || !query) {
      setMatchCount(0);
      setCurrentIndex(-1);
      return;
    }
    const ms = findMatches(view.state.doc.toString(), query, caseSensitive);
    setMatchCount(ms.length);
    setCurrentIndex((idx) => (ms.length === 0 ? -1 : (idx >= 0 && idx < ms.length ? idx : -1)));
  }, [query, caseSensitive, searchOpen, searchCompartment, docRev]);

  // 编辑区视觉设置写入 CSS 变量
  useEffect(() => {
    const host = wrapRef.current;
    if (!host) return;
    host.style.setProperty('--editor-font', FONT_STACKS[settings['editor.fontFamily']] || FONT_STACKS.sans);
    host.style.setProperty('--editor-font-size', `${settings['editor.fontSize']}px`);
    host.style.setProperty('--editor-line-height', String(settings['editor.lineHeight']));
    host.style.setProperty('--editor-para-spacing', `${settings['editor.paragraphSpacing']}em`);
    const view = viewRef.current;
    if (view) { try { view.requestMeasure(); } catch { /* ignore */ } }
  }, [settings]);

  // 自定义快捷键变化时重新配置 CodeMirror keymap
  useEffect(() => {
    const view = viewRef.current;
    if (!view) return;
    view.dispatch({
      effects: keymapCompartment.reconfigure(
        buildP1Keymap(settings['shortcut.keymap'], () => openFindRef.current(), () => openFormatRef.current()),
      ),
    });
  }, [settings['shortcut.keymap'], keymapCompartment]);

  const focusEditor = () => viewRef.current?.focus();

  const selectMatch = (index: number) => {
    const view = viewRef.current;
    if (!view) return;
    const ms = findMatches(view.state.doc.toString(), query, caseSensitive);
    if (ms.length === 0) return;
    const i = ((index % ms.length) + ms.length) % ms.length;
    const m = ms[i];
    view.dispatch({ selection: { anchor: m.from, head: m.to }, scrollIntoView: true });
    setCurrentIndex(i);
    view.focus();
  };

  const findNext = (dir: 1 | -1) => {
    const view = viewRef.current;
    if (!view || !query) return;
    const ms = findMatches(view.state.doc.toString(), query, caseSensitive);
    if (!ms.length) return;
    let nextIndex: number;
    if (currentIndex < 0) nextIndex = dir === 1 ? 0 : ms.length - 1;
    else nextIndex = (currentIndex + dir + ms.length) % ms.length;
    selectMatch(nextIndex);
  };

  const replaceCurrent = () => {
    const view = viewRef.current;
    if (!view || !query) return;
    const ms = findMatches(view.state.doc.toString(), query, caseSensitive);
    if (!ms.length) return;
    const idx = currentIndex >= 0 && currentIndex < ms.length ? currentIndex : 0;
    const m = ms[idx];
    view.dispatch({
      changes: { from: m.from, to: m.to, insert: replaceText },
      selection: { anchor: m.from + replaceText.length },
      userEvent: 'input.replace',
    });
    setCurrentIndex(-1);
    view.focus();
  };

  const replaceAll = () => {
    const view = viewRef.current;
    if (!view || !query) return;
    const text = view.state.doc.toString();
    const re = new RegExp(escapeRegExp(query), caseSensitive ? 'g' : 'gi');
    const next = text.replace(re, () => replaceText);
    if (next === text) return;
    const count = findMatches(text, query, caseSensitive).length;
    view.dispatch({
      changes: { from: 0, to: view.state.doc.length, insert: next },
      selection: { anchor: 0 },
      userEvent: 'input.replace.all',
    });
    showNotice(`已替换全部 ${count} 处，可撤销一次恢复`);
    view.focus();
  };

  const openFormatPreview = () => {
    const view = viewRef.current;
    if (!view) return;
    const before = view.state.doc.toString();
    const after = formatText(before);
    setFormatPreview({ before, after });
  };

  openFormatRef.current = openFormatPreview;
  openFindRef.current = () => {
    setSearchOpen(true);
    window.setTimeout(() => document.getElementById('find-input')?.focus(), 30);
  };

  const applyFormat = async () => {
    const view = viewRef.current;
    if (!view) return;
    setFormatBusy(true);
    try {
      const current = view.state.doc.toString();
      const after = formatText(current);
      if (after === current) { showNotice('已是规范格式，无需改动'); setFormatPreview(null); return; }
      await onBeforeFormat(current);
      const v = viewRef.current;
      if (v) {
        v.dispatch({
          changes: { from: 0, to: v.state.doc.length, insert: after },
          selection: { anchor: 0 },
          userEvent: 'input.format',
        });
        v.focus();
      }
      setFormatPreview(null);
      showNotice('已应用一键排版（可撤销，已生成排版前快照）');
    } catch (err) {
      showNotice(`排版前快照失败：${err instanceof Error ? err.message : String(err)}`);
    } finally {
      setFormatBusy(false);
    }
  };

  const insertText = (text: string) => {
    const view = viewRef.current;
    if (!view) return;
    const sel = view.state.selection.main;
    view.dispatch({
      changes: { from: sel.from, to: sel.to, insert: text },
      selection: { anchor: sel.from + text.length },
      userEvent: 'input.insert',
    });
    view.focus();
  };

  const getAiContext = () => {
    const view = viewRef.current;
    if (!view) return { full: chapter.content, selection: '', chapterTitle: chapter.title, bookTitle: '' };
    const sel = view.state.selection.main;
    return {
      full: view.state.doc.toString(),
      selection: sel.empty ? '' : view.state.sliceDoc(sel.from, sel.to),
      chapterTitle: chapter.title,
      bookTitle: '',
    };
  };
  const aiInsert = (text: string) => {
    const view = viewRef.current;
    if (!view) return;
    const sel = view.state.selection.main;
    view.dispatch({
      changes: { from: sel.from, to: sel.from, insert: text },
      selection: { anchor: sel.from + text.length },
      userEvent: 'input.ai',
    });
    view.focus();
  };
  const aiReplaceSelection = (text: string) => {
    const view = viewRef.current;
    if (!view) return;
    const sel = view.state.selection.main;
    if (sel.empty) return;
    view.dispatch({
      changes: { from: sel.from, to: sel.to, insert: text },
      selection: { anchor: sel.from + text.length },
      userEvent: 'input.ai',
    });
    view.focus();
  };

  const changedSegmentCount = formatPreview
    ? formatPreview.before.split('\n').filter((l, i) => ((formatPreview.after.split('\n')[i] ?? '') !== l)).length
    : 0;

  return (
    <div className="editor-wrap" ref={wrapRef}>
      <div className="editor-toolbar">
        <span className="editor-status-dot"><i />自动保存</span>
        <span className="grow" />
        <button className="btn small" onClick={() => { setSearchOpen((v) => !v); if (!searchOpen) window.setTimeout(() => document.getElementById('find-input')?.focus(), 30); }}>查找替换</button>
        <button className="btn small" onClick={openFormatPreview}>一键排版</button>
        <button className={`btn small ${richMode ? 'primary' : ''}`} onClick={() => setRichMode((v) => !v)}>{richMode ? '返回纯文本' : '图文排版'}</button>
        <button className="btn small" onClick={() => setAiOpen(true)}>AI 辅助</button>
        <button className="btn small" onClick={() => { const v = viewRef.current; if (v) onManualSnapshot(v.state.doc.toString()); }}>保存历史版本</button>
        <button className="btn small" onClick={() => { focusEditor(); }}>继续写</button>
      </div>
      {searchOpen && (
        <div className="find-bar">
          <div className="find-row">
            <input id="find-input" className="input" placeholder="查找" value={query} onChange={(e) => { setQuery(e.target.value); setCurrentIndex(-1); }} />
            <span className="find-count">{query ? `${currentIndex >= 0 ? currentIndex + 1 : 0} / ${matchCount}` : '0 / 0'}</span>
            <button className="btn small" onClick={() => findNext(-1)}>上一处</button>
            <button className="btn small" onClick={() => findNext(1)}>下一处</button>
            <label className="check"><input type="checkbox" checked={caseSensitive} onChange={(e) => setCaseSensitive(e.target.checked)} />区分大小写</label>
            <button className="btn small ghost" onClick={() => setSearchOpen(false)}>关闭</button>
          </div>
          <div className="find-row">
            <input className="input" placeholder="替换为" value={replaceText} onChange={(e) => setReplaceText(e.target.value)} />
            <button className="btn small" onClick={replaceCurrent}>替换</button>
            <button className="btn small" onClick={replaceAll}>全部替换</button>
            <span className="muted smalltext">替换全部作为一次可撤销操作</span>
          </div>
        </div>
      )}
      {notice && <div className="editor-notice">{notice}</div>}
      <div className="cm-host" style={richMode ? { display: 'none' } : undefined}>
        <div ref={hostRef} className="cm-mount" />
      </div>
      {richMode && (
        <RichEditor
          chapter={chapter}
          onWritePlainText={(text) => { onChangeRef.current(text); syncWordCount(text); }}
        />
      )}
      <div className="editor-statusbar">
        <span>本章 <b>{chapterWords.toLocaleString('zh-CN')}</b> 字</span>
        <span>全书正文 <b>{bookWordCount.toLocaleString('zh-CN')}</b> 字</span>
        <span>大纲 <b>{outlineWordCount.toLocaleString('zh-CN')}</b> 字</span>
        <span>今日新增 <b>{todayAdded.toLocaleString('zh-CN')}</b></span>
        <span>码字速度 <b>{writingSpeed}</b> 字/分</span>
        <span className="grow" />
        <span className="muted smalltext">{chapter.kind === 'outline' ? '大纲（不计正文）' : '纯文本 · LF'}</span>
      </div>
      {settings['shortcut.visible'] !== false && (
        <div className="shortcut-bar">
          <span className="shortcut-label">标点</span>
          {settings['shortcut.punctuation'].map((p, i) => (
            <button key={`${p}-${i}`} className="key" onMouseDown={(e) => e.preventDefault()} onClick={() => insertText(p)}>{p}</button>
          ))}
          <span className="shortcut-sep" />
          <span className="shortcut-label">角色</span>
          {settings['shortcut.names'].map((name, i) => (
            <button key={`${name}-${i}`} className="key name" onMouseDown={(e) => e.preventDefault()} onClick={() => insertText(name)}>{name}</button>
          ))}
          <button className="key add" onMouseDown={(e) => e.preventDefault()} onClick={() => insertText('　')}>全角空格</button>
        </div>
      )}
      {formatPreview && (
        <div className="modal-backdrop" role="dialog" aria-modal="true">
          <div className="modal-card wide">
            <div className="modal-head">
              <h2>一键排版预览</h2>
              <button className="icon-btn" onClick={() => setFormatPreview(null)} aria-label="关闭">✕</button>
            </div>
            <div className="modal-body">
              <p className="muted smalltext">规则：换行统一 LF；去掉行首尾空白；每个非空段前加两个全角空格；连续空行压成一个；文末恰好一个换行。不改标点与段内空格。排版前会自动创建 beforeFormat 快照，可撤销一次。</p>
              <div className="format-preview-grid">
                <div>
                  <div className="preview-label">原文（前 1,500 字符）</div>
                  <pre className="format-preview">{formatPreview.before.slice(0, 1500)}</pre>
                </div>
                <div>
                  <div className="preview-label">排版后（前 1,500 字符）</div>
                  <pre className="format-preview">{formatPreview.after.slice(0, 1500)}</pre>
                </div>
              </div>
              <p className="muted smalltext">按行位置比较，前后不同的行数：{changedSegmentCount}；应用后状态栏会显示新的字数。</p>
            </div>
            <div className="modal-actions">
              <button className="btn" onClick={() => setFormatPreview(null)} disabled={formatBusy}>取消</button>
              <button className="btn primary" onClick={applyFormat} disabled={formatBusy || formatPreview.after === formatPreview.before}>{formatBusy ? '处理中…' : '应用排版'}</button>
            </div>
          </div>
        </div>
      )}
      {aiOpen && (
        <AiAssistModal
          onClose={() => setAiOpen(false)}
          getContext={getAiContext}
          onInsert={aiInsert}
          onReplaceSelection={aiReplaceSelection}
        />
      )}
    </div>
  );
}
