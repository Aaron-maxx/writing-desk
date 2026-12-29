import { openDb } from '../src/db.js';
import { runDailyBackup } from '../src/backup.js';

const DB_PATH = process.env.WRITE_DB_PATH || '/var/lib/write/write.db';
const BACKUP_DIR = process.env.WRITE_BACKUP_DIR || '/root/backups/写作台';

const started = new Date();
const db = openDb(DB_PATH);
try {
  const result = await runDailyBackup(db, BACKUP_DIR);
  console.log(`[write-backup] ${started.toISOString()} ok path=${result.path} integrity=${result.integrity} files=${result.totalFiles}`);
  process.exitCode = 0;
} catch (err) {
  console.error(`[write-backup] ${started.toISOString()} FAILED: ${err?.message || err}`);
  process.exitCode = 1;
} finally {
  try { db.close(); } catch { /* ignore */ }
}
