import test from 'node:test';
import assert from 'node:assert/strict';
import crypto from 'node:crypto';
import {
  countWords, formatText, buildTxtLocal, diffLines, diffChars, buildLineHunks,
  applySelectedHunks, normalizeExportOptions, settingsFromRows, DEFAULT_SETTINGS,
} from '../src/shared.ts';

const sha = (s) => crypto.createHash('sha256').update(Buffer.from(s, 'utf8')).digest('hex');

function fixture() {
  const book = { id: 'b', title: '雨夜归人', author: '鱼鱼', intro: '测试简介。', sortOrder: 100, revision: 1, createdAt: '2026-01-01T00:00:00.000Z', updatedAt: '2026-01-01T00:00:00.000Z' };
  const volumes = [{ id: 'v1', bookId: 'b', title: '第一卷 归来', sortOrder: 100, revision: 1, createdAt: '2026-01-01T00:00:00.000Z', updatedAt: '2026-01-01T00:00:00.000Z' }];
  const chapters = [
    { id: 'o1', bookId: 'b', volumeId: null, kind: 'outline', title: '大纲', content: '主角在雨夜回到小镇。', sortOrder: 100, wordCount: 0, revision: 1, createdAt: '2026-01-01T00:00:00.000Z', updatedAt: '2026-01-01T00:00:00.000Z' },
    { id: 'c1', bookId: 'b', volumeId: 'v1', kind: 'body', title: '第一章 雨夜', content: '　　雨下得很大。\n　　他推开了门。', sortOrder: 100, wordCount: 0, revision: 1, createdAt: '2026-01-01T00:00:00.000Z', updatedAt: '2026-01-01T00:00:00.000Z' },
    { id: 'c2', bookId: 'b', volumeId: 'v1', kind: 'body', title: '第二章 旧信', content: '　　信里只有一句话：别回来。', sortOrder: 200, wordCount: 0, revision: 1, createdAt: '2026-01-01T00:00:00.000Z', updatedAt: '2026-01-01T00:00:00.000Z' },
  ];
  return { book, volumes, chapters };
}

test('F2 字数向量 = 12', () => {
  assert.equal(countWords('你好，world!\n　　A\tB 😀\n'), 12);
  assert.equal(countWords(''), 0);
});

test('F3 一键排版期望输出且幂等', () => {
  const input = '  第一章  雨夜   \n\n\n雨下得很大。  \n　　他推开了门。\n\n\n\n"别回来。"\n\n';
  const expected = '　　第一章  雨夜\n\n　　雨下得很大。\n　　他推开了门。\n\n　　"别回来。"\n';
  const out = formatText(input);
  assert.equal(out, expected);
  assert.equal(formatText(out), out);
});

test('F4 默认导出 TXT 黄金哈希与纯正文模式', () => {
  const { book, volumes, chapters } = fixture();
  const txt = buildTxtLocal(book, volumes, chapters, normalizeExportOptions(null));
  assert.equal(sha(txt), '1ef463df3971998c71c02c036704d47713ec52aae83a7030f5aad588c16fb259');
  const pure = buildTxtLocal(book, volumes, chapters, { includeBookHeader: false, includeOutline: false, includeVolumeTitles: false, includeChapterTitles: false });
  assert.ok(!pure.includes('【正文】'));
  assert.ok(!pure.includes('第一章'));
  assert.equal(pure.trim(), '雨下得很大。\n　　他推开了门。\n\n　　信里只有一句话：别回来。');
  assert.equal(countWords(chapters[1].content) + countWords(chapters[2].content), 24);
});

test('diffLines 产生增删同标记', () => {
  const d = diffLines('a\nb', 'a\nc');
  assert.deepEqual(d.map((x) => x.type), ['same', 'del', 'add']);
});

test('设置行解析合并默认值', () => {
  const s = settingsFromRows([{ key: 'editor.theme', valueJson: '"night"' }]);
  assert.equal(s['editor.theme'], 'night');
  assert.equal(s['editor.fontSize'], DEFAULT_SETTINGS['editor.fontSize']);
  assert.equal(s['stats.dailyGoal'], 2000);
  assert.equal(s['shortcut.keymap'].find, 'Ctrl+F');
  assert.equal(s['export.template'], 'default');
});

test('P1 逐字 diff：相同/删除/新增字符标记', () => {
  const d = diffChars('abc', 'axc');
  assert.deepEqual(d.map((x) => x.type), ['same', 'del', 'add', 'same']);
  assert.deepEqual(d.map((x) => x.text), ['a', 'b', 'x', 'c']);
  assert.equal(d.filter((x) => x.type === 'same').map((x) => x.text).join(''), 'ac');
});

test('P1 局部合并：按 hunk 勾选应用变更，未勾选保留基线', () => {
  const oldText = 'a\nb\nc\nd';
  const newText = 'a\nX\nc\nY';
  const hunks = buildLineHunks(oldText, newText);
  const changes = hunks.filter((h) => h.type === 'change');
  assert.equal(changes.length, 2);
  assert.equal(applySelectedHunks(oldText, hunks, new Set()), oldText);
  assert.equal(applySelectedHunks(oldText, hunks, new Set(changes.map((h) => h.id))), newText);
  assert.equal(applySelectedHunks(oldText, hunks, new Set([changes[0].id])), 'a\nX\nc\nd');
});

test('P1 七猫模板本地 TXT 输出（默认模板黄金哈希不变）', () => {
  const { book, volumes, chapters } = fixture();
  const qimao = buildTxtLocal(book, volumes, chapters, { template: 'qimao' });
  assert.ok(qimao.includes('书名：雨夜归人'));
  assert.ok(qimao.includes('作者：鱼鱼'));
  assert.ok(qimao.includes('【正文】'));
  assert.ok(qimao.includes('第一章 雨夜'));
  assert.notEqual(sha(qimao), '1ef463df3971998c71c02c036704d47713ec52aae83a7030f5aad588c16fb259');
});
