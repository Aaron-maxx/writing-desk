import { useEffect, useRef, useState } from 'react';
import type { Chapter } from './types';
import { plainTextToRich, richToPlainText, type RichBlock, type RichDoc } from './rich';
import { assetUrl, deleteRichDocApi, fetchRichDoc, saveRichDoc, uploadAsset } from './sync';

function errText(e: unknown): string {
  return e instanceof Error ? e.message : String(e);
}

/** P2-01 图文混排编辑器：与纯文本正文并存；保存为 setting（chapter.rich.<id>）随书同步。 */
export default function RichEditor({ chapter, onWritePlainText }: {
  chapter: Chapter;
  onWritePlainText: (text: string) => void;
}) {
  const [doc, setDoc] = useState<RichDoc>(() => plainTextToRich(chapter.content));
  const [loading, setLoading] = useState(true);
  const [hasSaved, setHasSaved] = useState(false);
  const [dirty, setDirty] = useState(false);
  const [notice, setNotice] = useState('');
  const [busy, setBusy] = useState(false);
  const fileRef = useRef<HTMLInputElement | null>(null);
  const chapterId = chapter.id;

  const show = (text: string) => { setNotice(text); window.setTimeout(() => setNotice(''), 2600); };

  useEffect(() => {
    let active = true;
    setLoading(true);
    setDirty(false);
    (async () => {
      try {
        const res = await fetchRichDoc(chapterId);
        if (!active) return;
        if (res.doc) { setDoc(res.doc); setHasSaved(true); }
        else { setDoc(plainTextToRich(chapter.content)); setHasSaved(false); }
      } catch {
        if (active) { setDoc(plainTextToRich(chapter.content)); setHasSaved(false); }
      } finally { if (active) setLoading(false); }
    })();
    return () => { active = false; };
    // 仅在切换章节时重新加载
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [chapterId]);

  const updateBlock = (i: number, patch: Partial<RichBlock>) => {
    setDoc((d) => ({ ...d, blocks: d.blocks.map((b, idx) => (idx === i ? { ...b, ...patch } : b)) }));
    setDirty(true);
  };
  const addBlock = (block: RichBlock) => {
    setDoc((d) => ({ ...d, blocks: [...d.blocks, block] }));
    setDirty(true);
  };
  const moveBlock = (i: number, dir: -1 | 1) => {
    setDoc((d) => {
      const j = i + dir;
      if (j < 0 || j >= d.blocks.length) return d;
      const blocks = [...d.blocks];
      [blocks[i], blocks[j]] = [blocks[j], blocks[i]];
      return { ...d, blocks };
    });
    setDirty(true);
  };
  const removeBlock = (i: number) => {
    setDoc((d) => ({ ...d, blocks: d.blocks.filter((_, idx) => idx !== i) }));
    setDirty(true);
  };

  const save = async () => {
    setBusy(true);
    try {
      const res = await saveRichDoc(chapterId, doc);
      setHasSaved(true);
      setDirty(false);
      show(`图文已保存（修订 ${res.revision}），随书同步`);
    } catch (e) { show(`保存失败：${errText(e)}`); } finally { setBusy(false); }
  };

  const onPickImage = async (file: File | null) => {
    if (!file) return;
    setBusy(true);
    try {
      const asset = await uploadAsset(file);
      addBlock({ type: 'image', assetId: asset.id, alt: file.name.replace(/\.[^.]+$/, ''), caption: '' });
      show('图片已上传，记得保存图文');
    } catch (e) { show(`上传失败：${errText(e)}`); } finally { setBusy(false); if (fileRef.current) fileRef.current.value = ''; }
  };

  const rebuildFromPlain = () => {
    if (!window.confirm('用当前纯文本正文重建图文块？未保存的图文改动会丢失。')) return;
    setDoc(plainTextToRich(chapter.content));
    setDirty(true);
    show('已从正文重建，请检查后保存');
  };

  const writeBackPlain = () => {
    const plain = richToPlainText(doc);
    if (!window.confirm('把图文内容写回纯文本正文？这会替换当前正文（正文会作为普通保存/同步，可先保存历史版本）。')) return;
    onWritePlainText(plain);
    show('已写回正文（纯文本），请确认保存');
  };

  const removeSaved = async () => {
    if (!window.confirm('删除已保存的图文排版？纯文本正文不受影响。')) return;
    setBusy(true);
    try {
      await deleteRichDocApi(chapterId);
      setHasSaved(false);
      setDirty(false);
      setDoc(plainTextToRich(chapter.content));
      show('已删除图文排版，正文保持不变');
    } catch (e) { show(`删除失败：${errText(e)}`); } finally { setBusy(false); }
  };

  if (loading) return <div className="rich-editor"><p className="muted smalltext">加载图文排版中…</p></div>;

  return (
    <div className="rich-editor">
      <div className="rich-toolbar">
        <button className="btn small" onClick={() => addBlock({ type: 'paragraph', text: '' })}>＋ 段落</button>
        <button className="btn small" onClick={() => addBlock({ type: 'heading', text: '', level: 2 })}>＋ 小标题</button>
        <button className="btn small" onClick={() => addBlock({ type: 'quote', text: '' })}>＋ 引用</button>
        <button className="btn small" onClick={() => fileRef.current?.click()} disabled={busy}>＋ 图片</button>
        <input ref={fileRef} type="file" accept="image/png,image/jpeg,image/webp,image/gif" style={{ display: 'none' }} onChange={(e) => { void onPickImage(e.target.files?.[0] || null); }} />
        <span className="grow" />
        <button className="btn small" onClick={rebuildFromPlain}>从正文重建</button>
        <button className="btn small" onClick={writeBackPlain}>写回正文</button>
        {hasSaved && <button className="btn small danger" onClick={() => { void removeSaved(); }} disabled={busy}>删除图文</button>}
        <button className="btn small primary" onClick={() => { void save(); }} disabled={busy || !dirty}>{busy ? '处理中…' : dirty ? '保存图文' : '已保存'}</button>
      </div>
      {notice && <div className="editor-notice">{notice}</div>}
      <p className="muted smalltext rich-hint">图文排版独立保存并随书同步，纯文本正文始终保留；TXT/DOCX/PDF 导出仍用纯文本，图文 HTML 导出会按本排版内嵌图片。旧数据没有图文排版时自动按正文段落生成。</p>
      <div className="rich-blocks">
        {doc.blocks.length === 0 && <p className="muted smalltext">还没有内容块，点上方按钮添加，或从正文重建。</p>}
        {doc.blocks.map((b, i) => (
          <div key={i} className="rich-block">
            <div className="rich-block-head">
              <span className="rich-block-type">{b.type === 'paragraph' ? '段落' : b.type === 'heading' ? '标题' : b.type === 'quote' ? '引用' : '图片'}</span>
              <span className="grow" />
              <button className="btn small ghost" onClick={() => moveBlock(i, -1)} disabled={i === 0} aria-label="上移">↑</button>
              <button className="btn small ghost" onClick={() => moveBlock(i, 1)} disabled={i === doc.blocks.length - 1} aria-label="下移">↓</button>
              <button className="btn small ghost" onClick={() => removeBlock(i)} aria-label="删除">✕</button>
            </div>
            {b.type === 'image' ? (
              <div className="rich-image-block">
                {b.assetId && <img src={assetUrl(b.assetId)} alt={b.alt || ''} loading="lazy" />}
                <div className="rich-image-fields">
                  <input className="input" placeholder="替代文字（alt）" value={b.alt || ''} onChange={(e) => updateBlock(i, { alt: e.target.value })} />
                  <input className="input" placeholder="图注（可选）" value={b.caption || ''} onChange={(e) => updateBlock(i, { caption: e.target.value })} />
                </div>
              </div>
            ) : (
              <>
                {b.type === 'heading' && (
                  <select className="select rich-level" value={b.level || 2} onChange={(e) => updateBlock(i, { level: Number(e.target.value) })}>
                    <option value={1}>一级标题</option>
                    <option value={2}>二级标题</option>
                    <option value={3}>三级标题</option>
                  </select>
                )}
                <textarea className={`textarea rich-text ${b.type}`} rows={b.type === 'heading' ? 1 : 4} value={b.text || ''} placeholder={b.type === 'quote' ? '引用内容' : '文字内容'} onChange={(e) => updateBlock(i, { text: e.target.value })} />
              </>
            )}
          </div>
        ))}
      </div>
    </div>
  );
}
