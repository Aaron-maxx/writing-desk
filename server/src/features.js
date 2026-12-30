import {
  nowIso, uuid, countWords, normalizeNewlines, trimBlankEdges, errorResponse, formatLocalDate,
} from './util.js';
import {
  addChange, ensureDevice, rowToBook, rowToChapter, rowToVolume, rowToSnapshot, settingValue,
} from './db.js';

function escapeRegExp(s) {
  return String(s).replace(/[.*+?^${}()|[\]\\]/g, '\\$&');
}

/** P1-01：全书搜索（按章返回命中次数与上下文片段）。 */
export function searchBook(db, { bookId, query, caseSensitive = false } = {}) {
  const bookIdStr = String(bookId || '');
  const q = String(query ?? '');
  if (!bookIdStr) throw errorResponse('bad-request', '缺少 bookId');
  const book = db.prepare('SELECT * FROM books WHERE id = ? AND deleted_at IS NULL').get(bookIdStr);
  if (!book) throw errorResponse('not-found', '作品不存在或已删除');
  const cs = Boolean(caseSensitive);
  if (!q) return { ok: true, bookId: bookIdStr, query: q, caseSensitive: cs, total: 0, matches: [] };
  const needle = cs ? q : q.toLowerCase();
  const rows = db.prepare('SELECT * FROM chapters WHERE book_id = ? AND deleted_at IS NULL ORDER BY kind DESC, sort_order ASC, created_at ASC').all(bookIdStr);
  const matches = [];
  let total = 0;
  for (const r of rows) {
    const text = String(r.content || '');
    const hay = cs ? text : text.toLowerCase();
    let idx = 0;
    let count = 0;
    const snippets = [];
    while (idx <= hay.length) {
      const pos = hay.indexOf(needle, idx);
      if (pos < 0) break;
      count++;
      total++;
      if (snippets.length < 30) {
        const start = Math.max(0, pos - 32);
        const end = Math.min(text.length, pos + q.length + 32);
        snippets.push({
          index: pos, length: q.length,
          before: text.slice(start, pos), match: text.slice(pos, pos + q.length), after: text.slice(pos + q.length, end),
        });
      }
      idx = pos + Math.max(1, q.length);
    }
    if (count) matches.push({ chapterId: r.id, title: r.title, kind: r.kind, volumeId: r.volume_id, count, snippets });
  }
  return { ok: true, bookId: bookIdStr, query: q, caseSensitive: cs, total, matches };
}

/** P1-01：跨章替换，替换前每章生成快照（manual，note 标明跨章替换前）。 */
export function replaceInBook(db, { bookId, query, replacement = '', caseSensitive = false, deviceId = 'server' } = {}) {
  const bookIdStr = String(bookId || '');
  const q = String(query ?? '');
  if (!bookIdStr) throw errorResponse('bad-request', '缺少 bookId');
  if (!q) throw errorResponse('validation-failed', '缺少要替换的文本');
  const rep = String(replacement ?? '');
  if (rep.length > 10_000) throw errorResponse('payload-too-large', '替换文本过长');
  const book = db.prepare('SELECT * FROM books WHERE id = ? AND deleted_at IS NULL').get(bookIdStr);
  if (!book) throw errorResponse('not-found', '作品不存在或已删除');
  const cs = Boolean(caseSensitive);
  const re = new RegExp(escapeRegExp(q), cs ? 'g' : 'gi');
  const device = String(deviceId || 'server').slice(0, 80);
  const rows = db.prepare('SELECT * FROM chapters WHERE book_id = ? AND deleted_at IS NULL ORDER BY sort_order ASC, created_at ASC').all(bookIdStr);
  const chapters = [];
  let totalReplaced = 0;
  const snapshots = [];
  const tx = db.transaction(() => {
    const now = nowIso();
    for (const row of rows) {
      const before = String(row.content || '');
      const matches = before.match(re);
      if (!matches || !matches.length) continue;
      const after = before.replace(re, () => rep);
      if (after === before) continue;
      const count = matches.length;
      const snapId = uuid();
      const note = `跨章替换前快照：${q.slice(0, 80)}`;
      db.prepare(`INSERT INTO snapshots(id, chapter_id, book_id, title, content, word_count, reason, chapter_revision, note, created_at, created_by_device_id)
        VALUES (?, ?, ?, ?, ?, ?, 'manual', ?, ?, ?, ?)`)
        .run(snapId, row.id, row.book_id, row.title, before, countWords(before), row.revision, note, now, device);
      addChange(db, 'snapshot', snapId, null, 'upsert', device, now);
      snapshots.push(rowToSnapshot(db.prepare('SELECT * FROM snapshots WHERE id = ?').get(snapId)));
      const revision = row.revision + 1;
      const wc = countWords(after);
      db.prepare('UPDATE chapters SET content = ?, word_count = ?, revision = ?, updated_at = ?, updated_by_device_id = ? WHERE id = ?')
        .run(after, wc, revision, now, device, row.id);
      addChange(db, 'chapter', row.id, revision, 'upsert', device, now);
      totalReplaced += count;
      chapters.push({
        chapterId: row.id, title: row.title, kind: row.kind, replaced: count,
        snapshotId: snapId, revision, wordCount: wc,
      });
    }
  });
  tx();
  return { ok: true, bookId: bookIdStr, query: q, replacement: rep, totalReplaced, chapters, snapshots };
}

const NUM = '0-9０-９零一二三四五六七八九十百千万两〇';
const VOL_HEAD_RE = new RegExp(`^\\s*第[${NUM}]+卷[^\\n]*$`);
const CH_HEAD_RE = new RegExp(`^\\s*第[${NUM}]+(?:章|回|节)[^\\n]*$`);

/** P1-05：TXT 拆章解析（第X章/回/节 与 第X卷）。 */
export function parseTxtChapters(text, { title = '' } = {}) {
  const normalized = normalizeNewlines(text);
  const lines = normalized.split('\n');
  const hasChapters = lines.some((l) => CH_HEAD_RE.test(l));
  const volumes = [];
  const chapters = [];
  const volumeIndex = new Map();
  const ensureVolume = (name) => {
    const n = name.trim() || '第一卷 正文';
    if (!volumeIndex.has(n)) { volumeIndex.set(n, volumes.length); volumes.push({ title: n }); }
    return n;
  };
  const defaultVolume = '第一卷 正文';
  let curVol = ensureVolume(defaultVolume);
  let cur = null;
  let preface = [];
  const flush = () => {
    if (!cur) return;
    const content = trimBlankEdges(cur.lines.join('\n'));
    chapters.push({ title: cur.title, content, volumeTitle: cur.volumeTitle, wordCount: countWords(content) });
    cur = null;
  };
  if (!hasChapters) {
    // 没有章标题：按卷/章统称标题切分；若没有任何标题则整篇一章。
    const anyHead = lines.some((l) => VOL_HEAD_RE.test(l) || CH_HEAD_RE.test(l));
    if (!anyHead) {
      const content = trimBlankEdges(normalized);
      if (content) {
        chapters.push({ title: '正文', content, volumeTitle: defaultVolume, wordCount: countWords(content) });
      }
      return { volumes: [{ title: defaultVolume }], chapters };
    }
    volumes.length = 0;
    volumeIndex.clear();
    curVol = ensureVolume(defaultVolume);
    for (const line of lines) {
      if (VOL_HEAD_RE.test(line) || CH_HEAD_RE.test(line)) {
        flush();
        const t = line.trim();
        cur = { title: t, volumeTitle: curVol, lines: [] };
      } else if (cur) cur.lines.push(line);
      else preface.push(line);
    }
    flush();
    if (trimBlankEdges(preface.join('\n'))) {
      const content = trimBlankEdges(preface.join('\n'));
      chapters.unshift({ title: '前言', content, volumeTitle: defaultVolume, wordCount: countWords(content) });
    }
    return { volumes, chapters };
  }
  for (const line of lines) {
    if (VOL_HEAD_RE.test(line)) {
      flush();
      curVol = ensureVolume(line.trim());
    } else if (CH_HEAD_RE.test(line)) {
      flush();
      const v = ensureVolume(curVol);
      cur = { title: line.trim(), volumeTitle: v, lines: [] };
    } else if (cur) {
      cur.lines.push(line);
    } else {
      preface.push(line);
    }
  }
  flush();
  const prefaceText = trimBlankEdges(preface.join('\n'));
  if (prefaceText) {
    const firstVol = chapters.length ? chapters[0].volumeTitle : curVol;
    chapters.unshift({ title: '前言', content: prefaceText, volumeTitle: firstVol, wordCount: countWords(prefaceText) });
  }
  if (!chapters.length) {
    const content = trimBlankEdges(normalized);
    if (content) chapters.push({ title: '正文', content, volumeTitle: defaultVolume, wordCount: countWords(content) });
    return { volumes: [{ title: defaultVolume }], chapters };
  }
  // 去重并保持卷顺序；把没有章节的卷过滤掉（避免导出空卷）
  const used = new Set(chapters.map((c) => c.volumeTitle));
  const orderedVolumes = volumes.filter((v) => used.has(v.title));
  for (const c of chapters) if (!orderedVolumes.some((v) => v.title === c.volumeTitle)) orderedVolumes.push({ title: c.volumeTitle });
  return { volumes: orderedVolumes, chapters };
}

/** P1-05：TXT 导入为作品（书 + 卷 + 章），写 change_log 供客户端同步。 */
export function importTxtAsBook(db, { title, author = '', intro = '', text, volumeTitle = '', deviceId = 'txt-import' } = {}) {
  const parsed = parseTxtChapters(text, { title });
  if (!parsed.chapters.length) throw errorResponse('validation-failed', 'TXT 没有可导入的内容');
  const bookTitle = String(title || '').trim().slice(0, 500) || 'TXT 导入作品';
  const bookAuthor = String(author || '').trim().slice(0, 500);
  const bookIntro = String(intro || '').slice(0, 50_000);
  const device = String(deviceId || 'txt-import').slice(0, 80);
  ensureDevice(db, device, 'TXT 导入', 'web');
  const now = nowIso();
  const bookId = uuid();
  const volIdByTitle = new Map();
  const createdVolumes = [];
  const createdChapters = [];
  const tx = db.transaction(() => {
    const maxBook = db.prepare('SELECT COALESCE(MAX(sort_order), 0) AS m FROM books').get();
    db.prepare('INSERT INTO books(id, title, author, intro, sort_order, revision, created_at, updated_at, updated_by_device_id) VALUES (?, ?, ?, ?, ?, 1, ?, ?, ?)')
      .run(bookId, bookTitle, bookAuthor, bookIntro, Number(maxBook.m) + 100, now, now, device);
    addChange(db, 'book', bookId, 1, 'upsert', device, now);
    let vIdx = 0;
    for (const v of parsed.volumes) {
      const vt = (volumeTitle && parsed.volumes.length === 1) ? volumeTitle.trim() : (v.title || '第一卷 正文');
      if (volIdByTitle.has(vt)) continue;
      const id = uuid();
      volIdByTitle.set(vt, id);
      vIdx++;
      db.prepare('INSERT INTO volumes(id, book_id, title, sort_order, revision, created_at, updated_at, updated_by_device_id) VALUES (?, ?, ?, ?, 1, ?, ?, ?)')
        .run(id, bookId, vt, vIdx * 100, now, now, device);
      addChange(db, 'volume', id, 1, 'upsert', device, now);
      createdVolumes.push(rowToVolume(db.prepare('SELECT * FROM volumes WHERE id = ?').get(id)));
    }
    let cIdx = 0;
    for (const c of parsed.chapters) {
      const vt = c.volumeTitle || parsed.volumes[0]?.title || '第一卷 正文';
      let volId = volIdByTitle.get(vt);
      if (!volId) {
        const id = uuid();
        volIdByTitle.set(vt, id);
        vIdx++;
        db.prepare('INSERT INTO volumes(id, book_id, title, sort_order, revision, created_at, updated_at, updated_by_device_id) VALUES (?, ?, ?, ?, 1, ?, ?, ?)')
          .run(id, bookId, vt, vIdx * 100, now, now, device);
        addChange(db, 'volume', id, 1, 'upsert', device, now);
        volId = id;
        createdVolumes.push(rowToVolume(db.prepare('SELECT * FROM volumes WHERE id = ?').get(id)));
      }
      const id = uuid();
      cIdx++;
      db.prepare(`INSERT INTO chapters(id, book_id, volume_id, title, content, kind, sort_order, word_count, revision, created_at, updated_at, updated_by_device_id)
        VALUES (?, ?, ?, ?, ?, 'body', ?, ?, 1, ?, ?, ?)`)
        .run(id, bookId, volId, c.title, c.content, cIdx * 100, countWords(c.content), now, now, device);
      addChange(db, 'chapter', id, 1, 'upsert', device, now);
      createdChapters.push(rowToChapter(db.prepare('SELECT * FROM chapters WHERE id = ?').get(id)));
    }
  });
  tx();
  const book = rowToBook(db.prepare('SELECT * FROM books WHERE id = ?').get(bookId));
  return {
    ok: true, book, volumes: createdVolumes,
    chapters: createdChapters.map(({ content, ...meta }) => meta),
    counts: { volumes: createdVolumes.length, chapters: createdChapters.length },
  };
}

function checkDateStr(s) {
  const str = String(s || '');
  if (!/^\d{4}-\d{2}-\d{2}$/.test(str)) throw errorResponse('validation-failed', 'date 格式必须是 YYYY-MM-DD');
  const d = new Date(`${str}T00:00:00Z`);
  if (Number.isNaN(d.getTime())) throw errorResponse('validation-failed', 'date 非法');
  return str;
}

/** P1-03：按设备记录当天累计新增字数；跨设备在服务端聚合。 */
export function recordDailyStat(db, { deviceId, deviceName = '', date, words } = {}) {
  const devId = String(deviceId || '').slice(0, 80);
  if (!devId) throw errorResponse('bad-request', '缺少 deviceId');
  const dateStr = checkDateStr(date || formatLocalDate());
  const n = Math.trunc(Number(words));
  if (!Number.isFinite(n) || n < 0 || n > 10_000_000) throw errorResponse('validation-failed', 'words 必须是非负整数');
  ensureDevice(db, devId, String(deviceName || '').slice(0, 80), 'web');
  const now = nowIso();
  db.prepare(`INSERT INTO writing_stats(device_id, date, words, updated_at) VALUES (?, ?, ?, ?)
    ON CONFLICT(device_id, date) DO UPDATE SET words = excluded.words, updated_at = excluded.updated_at`)
    .run(devId, dateStr, n, now);
  return { ok: true, deviceId: devId, date: dateStr, words: n };
}

/** P1-03：聚合最近 days 天的跨设备字数与每日目标。 */
export function getDailyStats(db, { days = 90 } = {}) {
  const n = Math.min(366, Math.max(1, Math.trunc(Number(days) || 90)));
  const goalRaw = Number(settingValue(db, 'stats.dailyGoal'));
  const goal = Number.isFinite(goalRaw) && goalRaw > 0 ? Math.trunc(goalRaw) : 2000;
  const rows = db.prepare(`SELECT date, SUM(words) AS words, COUNT(DISTINCT device_id) AS devices
    FROM writing_stats GROUP BY date ORDER BY date ASC`).all();
  const map = new Map(rows.map((r) => [r.date, { words: Number(r.words) || 0, devices: Number(r.devices) || 0 }]));
  const list = [];
  const today = new Date();
  for (let i = n - 1; i >= 0; i--) {
    const d = new Date(today); d.setDate(d.getDate() - i);
    const key = formatLocalDate(d);
    const hit = map.get(key);
    list.push({ date: key, words: hit?.words || 0, devices: hit?.devices || 0, goal });
  }
  const todayKey = formatLocalDate(today);
  const todayWords = map.get(todayKey)?.words || 0;
  const weekWords = list.slice(-7).reduce((s, x) => s + x.words, 0);
  return { ok: true, goal, today: todayWords, weekTotal: weekWords, days: list };
}
