export interface RichBlock {
  type: 'paragraph' | 'quote' | 'heading' | 'image';
  text?: string;
  level?: number;
  assetId?: string;
  alt?: string;
  caption?: string;
}
export interface RichDoc { version: number; blocks: RichBlock[] }

/** 与 server/src/rich.js 相同口径：图文文档派生纯文本。 */
export function richToPlainText(doc: RichDoc | null | undefined): string {
  const blocks = Array.isArray(doc?.blocks) ? doc!.blocks : [];
  const parts: string[] = [];
  for (const b of blocks) {
    if (b.type === 'paragraph' || b.type === 'quote' || b.type === 'heading') {
      if (b.text && b.text.trim() !== '') parts.push(b.text);
    } else if (b.type === 'image') {
      parts.push(`[图片：${b.alt || b.assetId || '未命名'}]`);
    }
  }
  return parts.join('\n\n');
}

/** 纯文本 → 图文文档（按非空行拆段）。 */
export function plainTextToRich(text: string): RichDoc {
  const blocks: RichBlock[] = [];
  for (const line of String(text ?? '').replace(/\r\n?/g, '\n').replace(/\uFEFF/g, '').split('\n')) {
    if (line.trim() === '') continue;
    blocks.push({ type: 'paragraph', text: line });
    if (blocks.length >= 2000) break;
  }
  return { version: 1, blocks };
}
