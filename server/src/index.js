import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { openDb } from './db.js';
import { buildApp } from './app.js';
import { APP_VERSION } from './util.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));
const HOST = process.env.WRITE_HOST || '127.0.0.1';
const PORT = Number(process.env.WRITE_PORT || 3090);
const DB_PATH = process.env.WRITE_DB_PATH || path.resolve(__dirname, '../data/write.db');
const BACKUP_DIR = process.env.WRITE_BACKUP_DIR || '/root/backups/写作台';
const WEB_DIR = process.env.WRITE_WEB_DIR || path.resolve(__dirname, '../../apps/web/dist');
const DATA_DIR = process.env.WRITE_DATA_DIR || path.dirname(DB_PATH);

const db = openDb(DB_PATH);
const app = await buildApp({ db, webDir: WEB_DIR, backupDir: BACKUP_DIR, dataDir: DATA_DIR });

let closing = false;
async function shutdown(signal) {
  if (closing) return;
  closing = true;
  console.log(`[write-server] ${signal} received, shutting down`);
  try { await app.close(); } catch (err) { console.error('[write-server] close error', err?.message || err); }
  try { db.close(); } catch { /* ignore */ }
  process.exit(0);
}
process.on('SIGTERM', () => shutdown('SIGTERM'));
process.on('SIGINT', () => shutdown('SIGINT'));

try {
  await app.listen({ host: HOST, port: PORT });
  console.log(`[write-server] v${APP_VERSION} listening on http://${HOST}:${PORT} db=${DB_PATH} web=${WEB_DIR}`);
} catch (err) {
  console.error('[write-server] failed to start', err);
  process.exit(1);
}
