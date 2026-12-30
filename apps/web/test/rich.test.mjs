import test from 'node:test';
import assert from 'node:assert/strict';
import { plainTextToRich, richToPlainText } from '../src/rich.ts';
import { DEFAULT_SETTINGS, settingsFromRows } from '../src/shared.ts';

test('P2-01 Web 图文纯文本往返与默认设置', () => {
  const doc = plainTextToRich('　　第一段。\n\n　　第二段。\n第三段。');
  assert.equal(doc.version, 1);
  assert.equal(doc.blocks.length, 3);
  assert.deepEqual(doc.blocks[0], { type: 'paragraph', text: '　　第一段。' });
  assert.equal(richToPlainText(doc), '　　第一段。\n\n　　第二段。\n\n第三段。');

  const withImage = {
    version: 1,
    blocks: [
      { type: 'heading', text: '小标题', level: 2 },
      { type: 'quote', text: '引用' },
      { type: 'image', assetId: 'a'.repeat(64) + '.png', alt: '插图' },
    ],
  };
  assert.equal(richToPlainText(withImage), '小标题\n\n引用\n\n[图片：插图]');
  assert.equal(richToPlainText(null), '');
  assert.equal(plainTextToRich('').blocks.length, 0);

  // 新设置键 theme.plugin 默认值空，并可从旧数据缺失时回落到默认
  assert.equal(DEFAULT_SETTINGS['theme.plugin'], '');
  const s = settingsFromRows([{ key: 'editor.theme', valueJson: '"night"', revision: 1, updatedAt: '' }]);
  assert.equal(s['editor.theme'], 'night');
  assert.equal(s['theme.plugin'], '');
});
