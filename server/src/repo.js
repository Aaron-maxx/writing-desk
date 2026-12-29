import { rowToBook, rowToVolume, rowToChapter, rowToChapterMeta, rowToSnapshot, rowToConflict, rowToDevice } from './db.js';

export function getBookExportData(db, bookId) {
  const book = rowToBook(db.prepare('SELECT * FROM books WHERE id = ?').get(bookId));
  if (!book || book.deletedAt) return null;
  const volumes = db.prepare('SELECT * FROM volumes WHERE book_id = ? AND deleted_at IS NULL ORDER BY sort_order ASC, created_at ASC').all(bookId).map(rowToVolume);
  const chapters = db.prepare('SELECT * FROM chapters WHERE book_id = ? AND deleted_at IS NULL ORDER BY sort_order ASC, created_at ASC').all(bookId).map(rowToChapter);
  return { book, volumes, chapters };
}

export function getBooksList(db) {
  const books = db.prepare('SELECT * FROM books WHERE deleted_at IS NULL ORDER BY sort_order ASC, updated_at DESC').all().map(rowToBook);
  return books.map((book) => {
    const volumes = db.prepare('SELECT * FROM volumes WHERE book_id = ? AND deleted_at IS NULL ORDER BY sort_order ASC, created_at ASC').all(book.id).map(rowToVolume);
    const chapters = db.prepare('SELECT * FROM chapters WHERE book_id = ? AND deleted_at IS NULL ORDER BY sort_order ASC, created_at ASC').all(book.id).map(rowToChapterMeta);
    return { ...book, volumes, chapters };
  });
}

export function getBookDetail(db, bookId, withContent = false) {
  const book = rowToBook(db.prepare('SELECT * FROM books WHERE id = ?').get(bookId));
  if (!book || book.deletedAt) return null;
  const volumes = db.prepare('SELECT * FROM volumes WHERE book_id = ? AND deleted_at IS NULL ORDER BY sort_order ASC, created_at ASC').all(bookId).map(rowToVolume);
  const mapper = withContent ? rowToChapter : rowToChapterMeta;
  const chapters = db.prepare('SELECT * FROM chapters WHERE book_id = ? AND deleted_at IS NULL ORDER BY sort_order ASC, created_at ASC').all(bookId).map(mapper);
  return { ...book, volumes, chapters };
}

export function getChapter(db, chapterId, includeDeleted = false) {
  const c = rowToChapter(db.prepare('SELECT * FROM chapters WHERE id = ?').get(chapterId));
  if (!c) return null;
  if (!includeDeleted && c.deletedAt) return null;
  return c;
}

export function getSnapshots(db, chapterId, limit = 50, withContent = false) {
  const rows = db.prepare('SELECT * FROM snapshots WHERE chapter_id = ? AND deleted_at IS NULL ORDER BY created_at DESC, rowid DESC LIMIT ?').all(chapterId, limit).map(rowToSnapshot);
  if (withContent) return rows;
  return rows.map(({ content, ...meta }) => meta);
}

export function getConflicts(db, status = 'open') {
  const rows = status === 'all'
    ? db.prepare('SELECT * FROM conflicts ORDER BY created_at DESC').all()
    : db.prepare('SELECT * FROM conflicts WHERE resolved_at IS NULL ORDER BY created_at DESC').all();
  return rows.map(rowToConflict);
}

export function getDevices(db) {
  return db.prepare('SELECT * FROM devices ORDER BY last_seen_at DESC').all().map(rowToDevice);
}
